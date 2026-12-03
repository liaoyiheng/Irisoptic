#include "PosterDiskCache.h"

#include <QBuffer>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QImageReader>
#include <QStandardPaths>
#include <QStringList>

#include <algorithm>
#include <atomic>

namespace PosterDiskCache {
namespace {

constexpr int kDefaultBucketDimension = 640;
constexpr int kMaxPosterDimension = 2560;
constexpr int kHugeReaderScaleThreshold = 3000;
constexpr qint64 kMaxDiskCacheItemBytes = 4 * 1024 * 1024;
constexpr qint64 kMaxDiskCacheBytes = 300LL * 1024 * 1024;
constexpr qint64 kPruneDiskCacheTargetBytes = 240LL * 1024 * 1024;

std::atomic<uint32_t> g_diskWriteCounter{0};

int snapBucketDimension(int dim)
{
    if (dim <= 0) {
        return kDefaultBucketDimension;
    }
    if (dim <= 128) {
        return 128;
    }
    if (dim <= 400) {
        return 400;
    }
    if (dim <= 600) {
        return 600;
    }
    if (dim <= 900) {
        return 900;
    }
    if (dim <= 1280) {
        return 1280;
    }
    if (dim <= 1920) {
        return 1920;
    }
    return kMaxPosterDimension;
}

QSize computeCoverDecodeSize(const QSize &origSize, const QSize &boundedTarget)
{
    if (!origSize.isValid() || origSize.width() <= 0 || origSize.height() <= 0) {
        return origSize;
    }

    QSize desired = origSize;
    if (origSize.width() > boundedTarget.width() && origSize.height() > boundedTarget.height()) {
        const QSize coverSize = origSize.scaled(boundedTarget, Qt::KeepAspectRatioByExpanding);
        if (coverSize.isValid()
            && coverSize.width() > 0
            && coverSize.height() > 0
            && coverSize.width() < origSize.width()
            && coverSize.height() < origSize.height()) {
            desired = coverSize;
        }
    }

    if (desired.width() > kMaxPosterDimension || desired.height() > kMaxPosterDimension) {
        desired = desired.scaled(QSize(kMaxPosterDimension, kMaxPosterDimension), Qt::KeepAspectRatio);
    }

    return desired;
}

void pruneDiskCacheIfNeeded(const QString &cacheDir)
{
    QDir dir(cacheDir);
    const QFileInfoList allFiles = dir.entryInfoList({QStringLiteral("*.img")}, QDir::Files);
    const QDateTime nowUtc = QDateTime::currentDateTimeUtc();
    QFileInfoList retained;
    retained.reserve(allFiles.size());
    qint64 totalBytes = 0;
    for (const QFileInfo &info : allFiles) {
        if (info.lastModified().secsTo(nowUtc) > kMaxDiskCacheAgeSecs) {
            QFile::remove(info.absoluteFilePath());
        } else {
            totalBytes += info.size();
            retained.push_back(info);
        }
    }
    if (totalBytes <= kMaxDiskCacheBytes) {
        return;
    }
    std::sort(retained.begin(), retained.end(), [](const QFileInfo &a, const QFileInfo &b) {
        return a.lastModified() < b.lastModified();
    });
    for (const QFileInfo &info : retained) {
        if (totalBytes <= kPruneDiskCacheTargetBytes) {
            break;
        }
        if (QFile::remove(info.absoluteFilePath())) {
            totalBytes -= info.size();
        }
    }
}

} // namespace

const QByteArray &chromeUserAgent()
{
    static const QByteArray kChromeUserAgent = QByteArrayLiteral(
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    );
    return kChromeUserAgent;
}

const QByteArray &acceptHeader()
{
    static const QByteArray kAcceptHeader = QByteArrayLiteral(
        "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
    );
    return kAcceptHeader;
}

ParsedPosterUrl parsePosterUrl(const QString &input)
{
    ParsedPosterUrl out;
    QString normalized = input.trimmed();
    if (normalized.startsWith(QStringLiteral("//"))) {
        normalized.prepend(QStringLiteral("https:"));
    }

    static const QStringList kHeaderMarkers = {
        QStringLiteral("@referer="),
        QStringLiteral("@user-agent="),
        QStringLiteral("@cookie="),
        QStringLiteral("@origin=")
    };

    const QString lower = normalized.toLower();
    int firstMarker = -1;
    for (const QString &marker : kHeaderMarkers) {
        const int idx = lower.indexOf(marker);
        if (idx >= 0 && (firstMarker < 0 || idx < firstMarker)) {
            firstMarker = idx;
        }
    }

    if (firstMarker < 0) {
        out.cleanUrl = normalized;
        return out;
    }

    out.cleanUrl = normalized.left(firstMarker).trimmed();
    const QString suffix = normalized.mid(firstMarker + 1);
    const QStringList segments = suffix.split(QLatin1Char('@'), Qt::SkipEmptyParts);
    for (const QString &segment : segments) {
        const int eqPos = segment.indexOf(QLatin1Char('='));
        if (eqPos <= 0) {
            continue;
        }
        const QString key = segment.left(eqPos).trimmed().toLower();
        const QString value = segment.mid(eqPos + 1).trimmed();
        if (value.isEmpty()) {
            continue;
        }
        if (key == QStringLiteral("referer")) {
            out.explicitReferer = value.toUtf8();
        } else if (key == QStringLiteral("user-agent")) {
            out.explicitUserAgent = value.toUtf8();
        }
    }
    return out;
}

QByteArray extractImageOriginReferer(const QUrl &url)
{
    if (url.scheme().isEmpty() || url.host().isEmpty()) {
        return QByteArray();
    }
    return QStringLiteral("%1://%2/").arg(url.scheme(), url.host()).toUtf8();
}

QSize normalizeBucketSize(QSize requested)
{
    if (!requested.isValid() || (requested.width() <= 0 && requested.height() <= 0)) {
        return QSize(kDefaultBucketDimension, kDefaultBucketDimension);
    }
    const int w = requested.width() > 0
        ? snapBucketDimension(requested.width())
        : snapBucketDimension(requested.height());
    const int h = requested.height() > 0
        ? snapBucketDimension(requested.height())
        : snapBucketDimension(requested.width());
    return QSize(w, h);
}

QString resolveDiskCacheDir()
{
    const QString base = QStandardPaths::writableLocation(QStandardPaths::CacheLocation);
    if (base.isEmpty()) {
        return QString();
    }
    const QString dirPath = QDir(base).filePath(QStringLiteral("iris_posters"));
    QDir().mkpath(dirPath);
    return dirPath;
}

QString diskCacheFilePath(const QString &cacheDir, const QString &cacheKey)
{
    if (cacheDir.isEmpty() || cacheKey.isEmpty()) {
        return QString();
    }
    const QByteArray hash = QCryptographicHash::hash(cacheKey.toUtf8(), QCryptographicHash::Sha256).toHex();
    return QDir(cacheDir).filePath(QString::fromLatin1(hash) + QStringLiteral(".img"));
}

QImage decodeBoundedImage(const QByteArray &data, const QSize &targetSize)
{
    if (data.isEmpty()) {
        return QImage();
    }
    const QSize normalizedTarget = normalizeBucketSize(targetSize);
    const QSize boundedTarget(
        std::min(normalizedTarget.width(), kMaxPosterDimension),
        std::min(normalizedTarget.height(), kMaxPosterDimension)
    );

    QBuffer buffer;
    buffer.setData(data);
    buffer.open(QIODevice::ReadOnly);

    QImageReader reader(&buffer);
    reader.setAutoTransform(true);
    const QSize origSize = reader.size();
    const QSize desired = computeCoverDecodeSize(origSize, boundedTarget);
    // Avoid libjpeg DCT fractional pre-scaling softness on standard HD images;
    // only engage QImageReader::setScaledSize for ultra-high-res (>3000px) sources.
    if (desired != origSize
        && desired.isValid()
        && (origSize.width() > kHugeReaderScaleThreshold || origSize.height() > kHugeReaderScaleThreshold)) {
        reader.setScaledSize(desired);
    }

    QImage decoded = reader.read();
    if (decoded.isNull()) {
        return QImage();
    }
    const QSize fallbackSize = computeCoverDecodeSize(decoded.size(), boundedTarget);
    if (fallbackSize != decoded.size() && fallbackSize.isValid()) {
        decoded = decoded.scaled(fallbackSize, Qt::KeepAspectRatio, Qt::SmoothTransformation);
    }
    return decoded;
}

void writeDiskCacheIfEligible(const QString &cacheDir, const QString &diskCacheKey, const QByteArray &data)
{
    if (cacheDir.isEmpty() || data.isEmpty() || data.size() > kMaxDiskCacheItemBytes) {
        return;
    }
    const QString path = diskCacheFilePath(cacheDir, diskCacheKey);
    if (path.isEmpty()) {
        return;
    }
    const uint32_t seq = g_diskWriteCounter.fetch_add(1, std::memory_order_relaxed);
    const QString tmpPath = path + QStringLiteral(".%1.tmp").arg(seq);
    QFile file(tmpPath);
    if (file.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        const qint64 written = file.write(data);
        file.close();
        if (written == data.size()) {
            QFile::remove(path);
            if (!QFile::rename(tmpPath, path)) {
                QFile::remove(tmpPath);
            }
        } else {
            QFile::remove(tmpPath);
        }
    }

    if ((seq & 63u) == 0u) {
        pruneDiskCacheIfNeeded(cacheDir);
    }
}

} // namespace PosterDiskCache
