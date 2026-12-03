#pragma once

#include <QImage>
#include <QString>

#include <atomic>
#include <memory>

#include <mpv/client.h>

class HistoryThumbStore
{
public:
    static QString thumbDirectory();
    static QString computeHashKey(const QString &siteKey, const QString &itemId);
    static QString resolveThumbUrl(const QString &siteKey, const QString &itemId);
    static bool saveImageAtomically(const QString &siteKey, const QString &itemId, const QImage &image);
    static bool isLikelyBlankFrame(const QImage &image);

    static bool captureFromMpvSync(mpv_handle *mpv, const QString &siteKey, const QString &itemId);
    static void captureFromMpvAsync(
        const std::shared_ptr<mpv_handle> &mpv,
        const std::shared_ptr<std::atomic<bool>> &alive,
        const std::shared_ptr<std::atomic<bool>> &inFlight,
        const QString &siteKey,
        const QString &itemId
    );

    static void deleteThumb(const QString &siteKey, const QString &itemId);
    static void clearAll();
};
