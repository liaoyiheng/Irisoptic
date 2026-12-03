#pragma once

#include "PosterDiskCache.h"

#include <QByteArray>
#include <QCache>
#include <QHash>
#include <QImage>
#include <QList>
#include <QMutex>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QObject>
#include <QPointer>
#include <QQuickAsyncImageProvider>
#include <QRunnable>
#include <QSize>
#include <QString>
#include <QThreadPool>

#include <atomic>
#include <memory>

class PosterFlightRelay;
class PosterImageResponse;

struct PosterCache {
    QMutex mutex;
    QCache<QString, QImage> entries;

    explicit PosterCache(qsizetype maxCostBytes) : entries(maxCostBytes) {}
};

struct PosterInFlightState {
    QMutex mutex;
    QHash<QString, QList<QPointer<PosterImageResponse>>> entries;
    QHash<QString, QList<std::shared_ptr<std::atomic<bool>>>> waiterFlags;
    QHash<QString, QPointer<PosterFlightRelay>> relays;
    QHash<QString, std::shared_ptr<std::atomic<bool>>> groupCancelFlags;
};

class PosterDecodeTask : public QObject, public QRunnable
{
    Q_OBJECT

public:
    PosterDecodeTask(
        QString diskCacheKey,
        QString cacheKey,
        QString diskCacheDir,
        QByteArray rawBytes,
        QSize targetSize,
        std::shared_ptr<PosterCache> cache,
        std::shared_ptr<std::atomic<bool>> cancelFlag);

    void run() override;

signals:
    void decoded(const QImage &image, const QString &error);

private:
    QString m_diskCacheKey;
    QString m_cacheKey;
    QString m_diskCacheDir;
    QByteArray m_rawBytes;
    QSize m_targetSize;
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
};

class PosterDiskProbeTask : public QObject, public QRunnable
{
    Q_OBJECT

public:
    PosterDiskProbeTask(
        QString diskCacheKey,
        QString cacheKey,
        QString diskCacheDir,
        QSize targetSize,
        std::shared_ptr<PosterCache> cache,
        std::shared_ptr<std::atomic<bool>> cancelFlag);

    void run() override;

signals:
    void diskHit(const QImage &image, const QString &error);
    void diskMiss();
    void cancelled();

private:
    QString m_diskCacheKey;
    QString m_cacheKey;
    QString m_diskCacheDir;
    QSize m_targetSize;
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
};

class PosterFetchJob : public QObject
{
    Q_OBJECT

public:
    PosterFetchJob(
        const QString &diskCacheKey,
        const QString &cacheKey,
        const QString &diskCacheDir,
        const PosterDiskCache::ParsedPosterUrl &parsed,
        const QSize &targetSize,
        std::shared_ptr<PosterCache> cache,
        QThreadPool *decodePool,
        std::shared_ptr<std::atomic<bool>> shuttingDown,
        std::shared_ptr<std::atomic<bool>> cancelFlag);
    ~PosterFetchJob() override;

    void attachNetworkManager(QNetworkAccessManager *nam);

public slots:
    void startNetwork();
    void cancel();
    void discard();

signals:
    void completed(const QImage &image, const QString &error);

private slots:
    void onReplyFinished();
    void onDecoded(const QImage &image, const QString &error);

private:
    bool isCancelled() const;
    void sendRequest(bool useFallbackOriginReferer);

    QString m_diskCacheKey;
    QString m_cacheKey;
    QString m_diskCacheDir;
    PosterDiskCache::ParsedPosterUrl m_parsed;
    QSize m_targetSize;
    std::shared_ptr<PosterCache> m_cache;
    QThreadPool *m_decodePool = nullptr;
    std::shared_ptr<std::atomic<bool>> m_shuttingDown;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
    QPointer<QNetworkAccessManager> m_nam;
    QPointer<QNetworkReply> m_reply;
    bool m_cancelled = false;
    bool m_retriedWithReferer = false;
};

class PosterFlightRelay : public QObject
{
    Q_OBJECT

public:
    PosterFlightRelay(
        QString cacheKey,
        std::shared_ptr<PosterInFlightState> inFlight,
        std::shared_ptr<std::atomic<bool>> groupCancelFlag,
        QObject *parent = nullptr);

    void attachJob(PosterFetchJob *job);

public slots:
    void finish(const QImage &image, const QString &error);
    void finishCancelled();
    void onWaiterCancelled();

signals:
    void completed(const QImage &image, const QString &error);

private:
    void clearInFlightEntry();

    QString m_cacheKey;
    std::shared_ptr<PosterInFlightState> m_inFlight;
    std::shared_ptr<std::atomic<bool>> m_groupCancelFlag;
    QPointer<PosterFetchJob> m_job;
    std::atomic<bool> m_finished{false};
};

class PosterNetworkWorker : public QObject
{
    Q_OBJECT

public:
    explicit PosterNetworkWorker(QObject *parent = nullptr);

    Q_INVOKABLE void registerJob(PosterFetchJob *job, PosterFlightRelay *relay, bool startImmediately);

private:
    QNetworkAccessManager *m_nam = nullptr;
};

class PosterImageResponse : public QQuickImageResponse
{
    Q_OBJECT

public:
    PosterImageResponse();
    ~PosterImageResponse() override;

    std::shared_ptr<std::atomic<bool>> cancelFlag() const { return m_cancelFlag; }
    QQuickTextureFactory *textureFactory() const override;
    QString errorString() const override;
    void cancel() override;

public slots:
    void complete(const QImage &image, const QString &error);

signals:
    void cancelRequested();

private:
    mutable QMutex m_mutex;
    QImage m_image;
    QString m_error;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
    std::atomic<bool> m_finished{false};
};
