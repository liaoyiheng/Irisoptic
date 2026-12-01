#pragma once

#include <QByteArray>
#include <QList>
#include <QObject>
#include <QPair>
#include <QPointer>
#include <QString>

#include <functional>
#include <memory>

#include <mpv/client.h>

class QNetworkAccessManager;
class QNetworkReply;

/// Zero-port in-process M3U8 ad-stripper backed by libmpv `stream_cb` (`irishls://`).
/// Clean ad-free streams pass straight through as `ffmpeg://<url>` with zero overhead;
/// ad-spliced HLS playlists are served from memory with absolute HTTPS segment URIs.
class MpvStreamFilter : public QObject
{
    Q_OBJECT

public:
    explicit MpvStreamFilter(QObject *parent = nullptr);
    ~MpvStreamFilter() override;

    void registerProtocol(mpv_handle *mpv);
    void cancelPending();

    void prepareUrl(
        const QString &httpUrl,
        const QByteArray &userAgent,
        const QList<QPair<QString, QString>> &extraHeaders,
        std::function<void(const QString &effectiveUrl)> onReady
    );

private:
    struct MemoryStore;

    static bool looksLikeM3u8Url(const QString &url);

    void fetchManifest(
        quint64 generation,
        const QString &fetchUrl,
        const QString &originalFallbackUrl,
        const QByteArray &userAgent,
        const QList<QPair<QString, QString>> &extraHeaders,
        int remainingHops,
        std::function<void(const QString &effectiveUrl)> onReady
    );

    std::shared_ptr<MemoryStore> m_store;
    QNetworkAccessManager *m_nam = nullptr;
    QPointer<QNetworkReply> m_activeReply;
    quint64 m_generation = 0;
};
