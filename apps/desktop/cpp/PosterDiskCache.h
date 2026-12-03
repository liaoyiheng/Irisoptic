#pragma once

#include <QByteArray>
#include <QImage>
#include <QSize>
#include <QString>
#include <QUrl>

namespace PosterDiskCache {

inline constexpr qsizetype kMaxCacheMemoryBytes = 128 * 1024 * 1024;
inline constexpr int kDecodeThreadCount = 4;
inline constexpr int kPosterTimeoutMs = 15000;
inline constexpr qint64 kMaxDiskCacheAgeSecs = 30LL * 24 * 60 * 60;

struct ParsedPosterUrl {
    QString cleanUrl;
    QByteArray explicitReferer;
    QByteArray explicitUserAgent;
};

const QByteArray &chromeUserAgent();
const QByteArray &acceptHeader();

ParsedPosterUrl parsePosterUrl(const QString &input);
QByteArray extractImageOriginReferer(const QUrl &url);
QSize normalizeBucketSize(QSize requested);
QString resolveDiskCacheDir();
QString diskCacheFilePath(const QString &cacheDir, const QString &cacheKey);
QImage decodeBoundedImage(const QByteArray &data, const QSize &targetSize);
void writeDiskCacheIfEligible(const QString &cacheDir, const QString &diskCacheKey, const QByteArray &data);

} // namespace PosterDiskCache
