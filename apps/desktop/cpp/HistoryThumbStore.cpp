#include "HistoryThumbStore.h"

#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QHash>
#include <QMutex>
#include <QMutexLocker>
#include <QRgb>
#include <QStandardPaths>
#include <QThreadPool>
#include <QUrl>

#include <algorithm>
#include <cstring>

namespace {

constexpr int kThumbMaxWidth = 640;
constexpr int kThumbMaxHeight = 360;
constexpr int kThumbJpegQuality = 82;
constexpr int kBlankGridSize = 8;
constexpr double kBlankAvgLumaMax = 14.0;
constexpr double kBlankPeakLumaMax = 36.0;
constexpr double kFlatDarkSpreadMax = 6.0;
constexpr double kFlatDarkAvgLumaMax = 24.0;

struct ThumbIndexState {
    QMutex mutex;
    bool initialized = false;
    QString dirPath;
    QHash<QString, QString> latestPathByHash;
};

ThumbIndexState &indexState()
{
    static ThumbIndexState state;
    return state;
}

QString resolveStorageDirLocked(ThumbIndexState &state)
{
    if (!state.dirPath.isEmpty()) {
        return state.dirPath;
    }
    QString base = QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation);
    if (base.isEmpty()) {
        base = QStandardPaths::writableLocation(QStandardPaths::CacheLocation);
    }
    if (base.isEmpty()) {
        return QString();
    }
    const QString dir = QDir(base).filePath(QStringLiteral("history_thumbs"));
    QDir().mkpath(dir);
    state.dirPath = dir;
    return dir;
}

void hydrateIndexLocked(ThumbIndexState &state)
{
    if (state.initialized) {
        return;
    }
    state.initialized = true;
    const QString dirPath = resolveStorageDirLocked(state);
    if (dirPath.isEmpty()) {
        return;
    }
    QDir dir(dirPath);
    const QFileInfoList files = dir.entryInfoList(
        {QStringLiteral("*.jpg")},
        QDir::Files | QDir::NoDotAndDotDot,
        QDir::Name
    );
    QHash<QString, qint64> bestTsByHash;
    for (const QFileInfo &info : files) {
        if (info.size() <= 0) {
            continue;
        }
        const QString base = info.completeBaseName();
        const qsizetype sep = base.indexOf(QLatin1Char('_'));
        if (sep <= 0) {
            continue;
        }
        const QString hash = base.left(sep);
        bool ok = false;
        const qint64 ts = base.mid(sep + 1).toLongLong(&ok);
        const qint64 effectiveTs = ok ? ts : info.lastModified().toMSecsSinceEpoch();
        if (!bestTsByHash.contains(hash) || effectiveTs >= bestTsByHash.value(hash)) {
            bestTsByHash.insert(hash, effectiveTs);
            state.latestPathByHash.insert(hash, info.absoluteFilePath());
        }
    }
}

void pruneOlderVersions(const QString &dirPath, const QString &hash, const QString &keepFileName)
{
    QDir dir(dirPath);
    const QStringList entries = dir.entryList(
        {hash + QStringLiteral("_*.jpg"), hash + QStringLiteral("_*.tmp")},
        QDir::Files | QDir::NoDotAndDotDot
    );
    for (const QString &name : entries) {
        if (name != keepFileName) {
            QFile::remove(dir.filePath(name));
        }
    }
}

bool captureRawFromMpv(mpv_handle *mpv, QImage &outImage)
{
    mpv_node argItems[2]{};
    argItems[0].format = MPV_FORMAT_STRING;
    argItems[0].u.string = const_cast<char *>("screenshot-raw");
    argItems[1].format = MPV_FORMAT_STRING;
    argItems[1].u.string = const_cast<char *>("video");

    mpv_node_list argList{};
    argList.num = 2;
    argList.values = argItems;
    argList.keys = nullptr;

    mpv_node argsNode{};
    argsNode.format = MPV_FORMAT_NODE_ARRAY;
    argsNode.u.list = &argList;

    mpv_node result{};
    const int err = mpv_command_node(mpv, &argsNode, &result);
    if (err < 0) {
        return false;
    }

    bool ok = false;
    if (result.format == MPV_FORMAT_NODE_MAP && result.u.list != nullptr) {
        int64_t width = 0;
        int64_t height = 0;
        int64_t stride = 0;
        QByteArray format;
        const uchar *pixels = nullptr;
        size_t pixelBytes = 0;

        const mpv_node_list *map = result.u.list;
        for (int i = 0; i < map->num; ++i) {
            const char *k = map->keys ? map->keys[i] : nullptr;
            if (!k) {
                continue;
            }
            const mpv_node &v = map->values[i];
            if (std::strcmp(k, "w") == 0 && v.format == MPV_FORMAT_INT64) {
                width = v.u.int64;
            } else if (std::strcmp(k, "h") == 0 && v.format == MPV_FORMAT_INT64) {
                height = v.u.int64;
            } else if (std::strcmp(k, "stride") == 0 && v.format == MPV_FORMAT_INT64) {
                stride = v.u.int64;
            } else if (std::strcmp(k, "format") == 0 && v.format == MPV_FORMAT_STRING && v.u.string) {
                format = QByteArray(v.u.string).toLower();
            } else if (std::strcmp(k, "data") == 0 && v.format == MPV_FORMAT_BYTE_ARRAY && v.u.ba) {
                pixels = static_cast<const uchar *>(v.u.ba->data);
                pixelBytes = v.u.ba->size;
            }
        }

        if (width > 0 && height > 0 && stride >= width * 4 && pixels != nullptr) {
            const size_t required = static_cast<size_t>(stride) * static_cast<size_t>(height);
            if (pixelBytes >= required) {
                QImage::Format qFmt = QImage::Format_Invalid;
                if (format == "bgr0" || format == "bgra") {
                    qFmt = QImage::Format_RGB32;
                } else if (format == "rgb0" || format == "rgba") {
                    qFmt = QImage::Format_RGBA8888;
                }
                if (qFmt != QImage::Format_Invalid) {
                    QImage wrapped(
                        pixels,
                        static_cast<int>(width),
                        static_cast<int>(height),
                        static_cast<qsizetype>(stride),
                        qFmt
                    );
                    outImage = wrapped.copy();
                    ok = !outImage.isNull();
                }
            }
        }
    }

    mpv_free_node_contents(&result);
    return ok;
}

bool captureViaTempFileFromMpv(mpv_handle *mpv, const QString &dirPath, const QString &hash, QImage &outImage)
{
    if (dirPath.isEmpty()) {
        return false;
    }
    const qint64 ts = QDateTime::currentMSecsSinceEpoch();
    const QString rawPath = QDir(dirPath).filePath(QStringLiteral(".raw_%1_%2.jpg").arg(hash).arg(ts));
    const QByteArray rawUtf8 = rawPath.toUtf8();
    const char *cmd[] = {"screenshot-to-file", rawUtf8.constData(), "video", nullptr};
    const int err = mpv_command(mpv, cmd);
    if (err < 0) {
        QFile::remove(rawPath);
        return false;
    }
    QImage loaded(rawPath);
    QFile::remove(rawPath);
    if (loaded.isNull()) {
        return false;
    }
    outImage = std::move(loaded);
    return true;
}

} // namespace

QString HistoryThumbStore::thumbDirectory()
{
    ThumbIndexState &state = indexState();
    QMutexLocker locker(&state.mutex);
    return resolveStorageDirLocked(state);
}

QString HistoryThumbStore::computeHashKey(const QString &siteKey, const QString &itemId)
{
    const QString s = siteKey.trimmed();
    const QString i = itemId.trimmed();
    if (s.isEmpty() || i.isEmpty()) {
        return QString();
    }
    const QByteArray input = (s + QLatin1Char('|') + i).toUtf8();
    const QByteArray digest = QCryptographicHash::hash(input, QCryptographicHash::Sha256).toHex();
    return QString::fromLatin1(digest.left(24));
}

QString HistoryThumbStore::resolveThumbUrl(const QString &siteKey, const QString &itemId)
{
    const QString hash = computeHashKey(siteKey, itemId);
    if (hash.isEmpty()) {
        return QString();
    }
    ThumbIndexState &state = indexState();
    QString path;
    {
        QMutexLocker locker(&state.mutex);
        hydrateIndexLocked(state);
        path = state.latestPathByHash.value(hash);
    }
    if (path.isEmpty()) {
        return QString();
    }
    const QFileInfo info(path);
    if (!info.exists() || info.size() <= 0) {
        QMutexLocker locker(&state.mutex);
        if (state.latestPathByHash.value(hash) == path) {
            state.latestPathByHash.remove(hash);
        }
        return QString();
    }
    return QUrl::fromLocalFile(path).toString();
}

bool HistoryThumbStore::isLikelyBlankFrame(const QImage &image)
{
    if (image.isNull() || image.width() <= 0 || image.height() <= 0) {
        return true;
    }
    const QImage rgb = (image.format() == QImage::Format_RGB32 || image.format() == QImage::Format_ARGB32)
        ? image
        : image.convertToFormat(QImage::Format_RGB32);
    if (rgb.isNull()) {
        return true;
    }

    const int w = rgb.width();
    const int h = rgb.height();
    const int xStart = std::max(0, static_cast<int>(w * 0.15));
    const int xEnd = std::max(xStart + 1, static_cast<int>(w * 0.85));
    const int yStart = std::max(0, static_cast<int>(h * 0.15));
    const int yEnd = std::max(yStart + 1, static_cast<int>(h * 0.85));

    double sumLuma = 0.0;
    double minLuma = 255.0;
    double maxLuma = 0.0;
    int count = 0;

    for (int gy = 0; gy < kBlankGridSize; ++gy) {
        const int y = std::clamp(
            yStart + ((yEnd - yStart) * (gy * 2 + 1)) / (kBlankGridSize * 2),
            0,
            h - 1
        );
        const auto *row = reinterpret_cast<const QRgb *>(rgb.constScanLine(y));
        for (int gx = 0; gx < kBlankGridSize; ++gx) {
            const int x = std::clamp(
                xStart + ((xEnd - xStart) * (gx * 2 + 1)) / (kBlankGridSize * 2),
                0,
                w - 1
            );
            const QRgb px = row[x];
            const double luma = 0.299 * qRed(px) + 0.587 * qGreen(px) + 0.114 * qBlue(px);
            sumLuma += luma;
            minLuma = std::min(minLuma, luma);
            maxLuma = std::max(maxLuma, luma);
            ++count;
        }
    }

    if (count == 0) {
        return true;
    }
    const double avgLuma = sumLuma / static_cast<double>(count);
    const double spread = maxLuma - minLuma;
    return (avgLuma < kBlankAvgLumaMax && maxLuma < kBlankPeakLumaMax)
        || (spread < kFlatDarkSpreadMax && avgLuma < kFlatDarkAvgLumaMax);
}

bool HistoryThumbStore::saveImageAtomically(const QString &siteKey, const QString &itemId, const QImage &image)
{
    const QString hash = computeHashKey(siteKey, itemId);
    if (hash.isEmpty() || image.isNull() || image.width() <= 0 || image.height() <= 0) {
        return false;
    }
    const QString dirPath = thumbDirectory();
    if (dirPath.isEmpty()) {
        return false;
    }

    QImage scaled = (image.width() > kThumbMaxWidth || image.height() > kThumbMaxHeight)
        ? image.scaled(QSize(kThumbMaxWidth, kThumbMaxHeight), Qt::KeepAspectRatio, Qt::SmoothTransformation)
        : image;
    if (scaled.isNull() || isLikelyBlankFrame(scaled)) {
        return false;
    }

    const qint64 ts = QDateTime::currentMSecsSinceEpoch();
    const QString fileName = QStringLiteral("%1_%2.jpg").arg(hash).arg(ts);
    const QString finalPath = QDir(dirPath).filePath(fileName);
    const QString tmpPath = QDir(dirPath).filePath(QStringLiteral("%1_%2.tmp").arg(hash).arg(ts));

    if (!scaled.save(tmpPath, "JPG", kThumbJpegQuality)) {
        QFile::remove(tmpPath);
        return false;
    }
    if (!QFile::rename(tmpPath, finalPath)) {
        QFile::remove(tmpPath);
        return false;
    }

    {
        ThumbIndexState &state = indexState();
        QMutexLocker locker(&state.mutex);
        hydrateIndexLocked(state);
        state.latestPathByHash.insert(hash, finalPath);
    }

    pruneOlderVersions(dirPath, hash, fileName);
    return true;
}

bool HistoryThumbStore::captureFromMpvSync(mpv_handle *mpv, const QString &siteKey, const QString &itemId)
{
    if (!mpv) {
        return false;
    }
    const QString hash = computeHashKey(siteKey, itemId);
    if (hash.isEmpty()) {
        return false;
    }
    QImage frame;
    if (!captureRawFromMpv(mpv, frame)) {
        const QString dirPath = thumbDirectory();
        if (!captureViaTempFileFromMpv(mpv, dirPath, hash, frame)) {
            return false;
        }
    }
    return saveImageAtomically(siteKey, itemId, frame);
}

void HistoryThumbStore::captureFromMpvAsync(
    const std::shared_ptr<mpv_handle> &mpv,
    const std::shared_ptr<std::atomic<bool>> &alive,
    const std::shared_ptr<std::atomic<bool>> &inFlight,
    const QString &siteKey,
    const QString &itemId)
{
    if (!mpv || !inFlight) {
        return;
    }
    if (computeHashKey(siteKey, itemId).isEmpty()) {
        return;
    }
    if (inFlight->exchange(true, std::memory_order_acq_rel)) {
        return;
    }

    const std::weak_ptr<mpv_handle> weakMpv = mpv;
    QThreadPool::globalInstance()->start([weakMpv, alive, inFlight, siteKey, itemId]() {
        struct FlagGuard {
            std::shared_ptr<std::atomic<bool>> flag;
            ~FlagGuard()
            {
                if (flag) {
                    flag->store(false, std::memory_order_release);
                }
            }
        } guard{inFlight};

        if (alive && !alive->load(std::memory_order_acquire)) {
            return;
        }
        const std::shared_ptr<mpv_handle> locked = weakMpv.lock();
        if (!locked) {
            return;
        }
        captureFromMpvSync(locked.get(), siteKey, itemId);
    });
}

void HistoryThumbStore::deleteThumb(const QString &siteKey, const QString &itemId)
{
    const QString hash = computeHashKey(siteKey, itemId);
    if (hash.isEmpty()) {
        return;
    }
    QString dirPath;
    {
        ThumbIndexState &state = indexState();
        QMutexLocker locker(&state.mutex);
        hydrateIndexLocked(state);
        state.latestPathByHash.remove(hash);
        dirPath = state.dirPath;
    }
    if (!dirPath.isEmpty()) {
        pruneOlderVersions(dirPath, hash, QString());
    }
}

void HistoryThumbStore::clearAll()
{
    QString dirPath;
    {
        ThumbIndexState &state = indexState();
        QMutexLocker locker(&state.mutex);
        dirPath = resolveStorageDirLocked(state);
        state.latestPathByHash.clear();
        state.initialized = true;
    }
    if (dirPath.isEmpty()) {
        return;
    }
    QDir dir(dirPath);
    const QStringList files = dir.entryList(QDir::Files | QDir::NoDotAndDotDot);
    for (const QString &name : files) {
        QFile::remove(dir.filePath(name));
    }
}
