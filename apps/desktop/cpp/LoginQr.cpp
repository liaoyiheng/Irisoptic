#include "LoginQr.h"

#include <QBuffer>
#include <QImage>
#include <QPainter>
#include <algorithm>
#include <array>
#include <cstdint>
#include <vector>

namespace iris::desktop {
namespace {
struct Version {
    int dataWords, ecPerBlock, g1Blocks, g1Data, g2Blocks, g2Data;
    std::array<int, 4> centers;
};

// QR Model 2 ECC-L block structure and alignment centers, ordered by version.
constexpr std::array<Version, 20> versions{{
    {19, 7, 1, 19, 0, 0, {}},
    {34, 10, 1, 34, 0, 0, {6, 18}},
    {55, 15, 1, 55, 0, 0, {6, 22}},
    {80, 20, 1, 80, 0, 0, {6, 26}},
    {108, 26, 1, 108, 0, 0, {6, 30}},
    {136, 18, 2, 68, 0, 0, {6, 34}},
    {156, 20, 2, 78, 0, 0, {6, 22, 38}},
    {194, 24, 2, 97, 0, 0, {6, 24, 42}},
    {232, 30, 2, 116, 0, 0, {6, 26, 46}},
    {274, 18, 2, 68, 2, 69, {6, 28, 50}},
    {324, 20, 4, 81, 0, 0, {6, 30, 54}},
    {370, 24, 2, 92, 2, 93, {6, 32, 58}},
    {428, 26, 4, 107, 0, 0, {6, 34, 62}},
    {461, 30, 3, 115, 1, 116, {6, 26, 46, 66}},
    {523, 22, 5, 87, 1, 88, {6, 26, 48, 70}},
    {589, 24, 5, 98, 1, 99, {6, 26, 50, 74}},
    {647, 28, 1, 107, 5, 108, {6, 30, 54, 78}},
    {721, 30, 5, 120, 1, 121, {6, 30, 56, 82}},
    {795, 28, 3, 113, 4, 114, {6, 30, 58, 86}},
    {861, 28, 3, 107, 5, 108, {6, 34, 62, 90}},
}};
using Bytes = std::vector<std::uint8_t>;

constexpr int lengthBits(int version) { return version < 10 ? 8 : 16; }

int chooseVersion(qsizetype length) {
    for (int version = 1; version <= int(versions.size()); ++version) {
        const int headerAndTerminator = 8 + lengthBits(version);
        if (length <= versions[version - 1].dataWords - headerAndTerminator / 8)
            return version;
    }
    return 0;
}

constexpr unsigned versionBits(unsigned version) {
    unsigned remainder = version;
    for (int i = 0; i < 12; ++i)
        remainder = (remainder << 1) ^ ((remainder >> 11) * 0x1F25);
    return (version << 12) | remainder;
}
static_assert(versionBits(10) == 0x0A4D3);

void appendBits(Bytes& bits, unsigned value, int length) {
    for (int i = length - 1; i >= 0; --i)
        bits.push_back((value >> i) & 1);
}

std::uint8_t multiply(std::uint8_t x, std::uint8_t y) {
    unsigned result = 0;
    for (int i = 7; i >= 0; --i) {
        result = (result << 1) ^ ((result >> 7) * 0x11D);
        result ^= ((y >> i) & 1) * x;
    }
    return std::uint8_t(result);
}

Bytes parity(const Bytes& block, int parityWords) {
    Bytes divisor(parityWords), result(parityWords);
    divisor.back() = 1;
    std::uint8_t root = 1;
    for (int i = 0; i < parityWords; ++i) {
        for (int j = 0; j < parityWords; ++j) {
            divisor[j] = multiply(divisor[j], root);
            if (j + 1 < parityWords)
                divisor[j] ^= divisor[j + 1];
        }
        root = multiply(root, 2);
    }
    for (const auto value : block) {
        const auto factor = value ^ result.front();
        std::rotate(result.begin(), result.begin() + 1, result.end());
        result.back() = 0;
        for (int i = 0; i < parityWords; ++i)
            result[i] ^= multiply(divisor[i], factor);
    }
    return result;
}

Bytes encoded(const QByteArray& url, int version) {
    const auto& spec = versions[version - 1];
    Bytes bits;
    appendBits(bits, 4, 4);
    appendBits(bits, unsigned(url.size()), lengthBits(version));
    for (const auto byte : url)
        appendBits(bits, std::uint8_t(byte), 8);
    appendBits(bits, 0, 4);
    Bytes data;
    for (size_t i = 0; i < bits.size(); i += 8) {
        std::uint8_t word = 0;
        for (size_t j = i; j < i + 8; ++j)
            word = (word << 1) | bits[j];
        data.push_back(word);
    }
    for (std::uint8_t pad = 0xEC; data.size() < size_t(spec.dataWords); pad ^= 0xEC ^ 0x11)
        data.push_back(pad);
    const int blockCount = spec.g1Blocks + spec.g2Blocks;
    std::vector<Bytes> blocks, checks;
    auto start = data.cbegin();
    for (int i = 0; i < blockCount; ++i) {
        const auto next = start + (i < spec.g1Blocks ? spec.g1Data : spec.g2Data);
        blocks.emplace_back(start, next);
        checks.push_back(parity(blocks.back(), spec.ecPerBlock));
        start = next;
    }
    Bytes output;
    const auto longest = size_t(std::max(spec.g1Data, spec.g2Data));
    for (size_t i = 0; i < longest; ++i) {
        for (const auto& block : blocks) {
            if (i < block.size())
                appendBits(output, block[i], 8);
        }
    }
    for (int i = 0; i < spec.ecPerBlock; ++i) {
        for (const auto& check : checks)
            appendBits(output, check[i], 8);
    }
    return output;
}

struct Matrix {
    explicit Matrix(int version) : size(17 + version * 4), pixels(size * size), fixed(size * size) {}

    int size;
    Bytes pixels, fixed;
    int index(int x, int y) const { return y * size + x; }
    void set(int x, int y, bool dark) {
        if (x >= 0 && x < size && y >= 0 && y < size) {
            pixels[index(x, y)] = dark;
            fixed[index(x, y)] = true;
        }
    }
    void square(int x, int y, bool finder) {
        const int radius = finder ? 4 : 2;
        for (int dy = -radius; dy <= radius; ++dy) {
            for (int dx = -radius; dx <= radius; ++dx) {
                const int ring = std::max(std::abs(dx), std::abs(dy));
                set(x + dx, y + dy, finder ? ring != 2 && ring != 4 : ring != 1);
            }
        }
    }
    void marking(int version);
    void fill(const Bytes& bits);
};

void Matrix::marking(int version) {
    for (int i = 0; i < size; ++i) {
        set(6, i, i % 2 == 0);
        set(i, 6, i % 2 == 0);
    }
    square(3, 3, true);
    square(size - 4, 3, true);
    square(3, size - 4, true);
    const auto& centers = versions[version - 1].centers;
    for (const int y : centers) {
        for (const int x : centers) {
            const bool overlapsFinder = (x == 6 && (y == 6 || y == size - 7)) || (x == size - 7 && y == 6);
            if (x && y && !overlapsFinder)
                square(x, y, false);
        }
    }
    // BCH-encoded format for ECC-L and mask 0.
    const auto format = [](int bit) { return (0x77C4 >> bit) & 1; };
    for (int i = 0; i < 8; ++i) {
        set(8, i < 6 ? i : i + 1, format(i));
        set(size - 1 - i, 8, format(i));
    }
    for (int i = 8; i < 15; ++i) {
        set(i == 8 ? 7 : 14 - i, 8, format(i));
        set(8, size - 15 + i, format(i));
    }
    set(8, size - 8, true);
    if (version < 7)
        return;
    const auto bits = versionBits(version);
    for (int i = 0; i < 18; ++i) {
        const int x = size - 11 + i % 3, y = i / 3;
        const bool dark = (bits >> i) & 1;
        set(x, y, dark);
        set(y, x, dark);
    }
}

void Matrix::fill(const Bytes& bits) {
    size_t i = 0;
    bool up = true;
    for (int right = size - 1; right > 0; right -= 2, up = !up) {
        if (right == 6) --right;
        for (int row = 0; row < size; ++row) {
            const int y = up ? size - 1 - row : row;
            for (const int x : {right, right - 1}) {
                const int module = index(x, y);
                if (!fixed[module]) {
                    const bool value = i < bits.size() && bits[i++];
                    pixels[module] = value != ((x + y) % 2 == 0);
                }
            }
        }
    }
}
}

QString loginQrImage(const QString& url) {
    const auto bytes = url.toUtf8();
    const int version = chooseVersion(bytes.size());
    if (bytes.isEmpty() || !version)
        return {};
    Matrix matrix(version);
    matrix.marking(version);
    matrix.fill(encoded(bytes, version));
    constexpr int quietZone = 4;
    const int modules = matrix.size + 2 * quietZone;
    const int scale = (290 + modules / 2) / modules;
    const int border = quietZone * scale, pixels = modules * scale;
    QImage image(pixels, pixels, QImage::Format_RGB32);
    image.fill(Qt::white);
    QPainter painter(&image);
    for (int y = 0; y < matrix.size; ++y) {
        for (int x = 0; x < matrix.size; ++x) {
            if (matrix.pixels[matrix.index(x, y)])
                painter.fillRect(x * scale + border, y * scale + border, scale, scale, Qt::black);
        }
    }
    painter.end();
    QBuffer buffer;
    if (!buffer.open(QIODevice::WriteOnly) || !image.save(&buffer, "PNG"))
        return {};
    return QStringLiteral("data:image/png;base64,") + QString::fromLatin1(buffer.data().toBase64());
}
}
