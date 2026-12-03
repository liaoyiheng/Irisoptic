#include "PosterImageWorkers.h"

#include <QDateTime>
#include <QFile>
#include <QFileInfo>
#include <QMutexLocker>
#include <QNetworkRequest>
#include <QQuickTextureFactory>
#if QT_CONFIG(ssl)
#include <QSslError>
#endif
#include <QUrl>

#include <algorithm>
#include <utility>

PosterDecodeTask::PosterDecodeTask(
    QString diskCacheKey,
    QString cacheKey,
    QString diskCacheDir,
    QByteArray rawBytes,
    QSize targetSize,
    std::shared_ptr<PosterCache> cache,
    std::shared_ptr<std::atomic<bool>> cancelFlag)
    : m_diskCacheKey(std::move(diskCacheKey))
    , m_cacheKey(std::move(cacheKey))
    , m_diskCacheDir(std::move(diskCacheDir))
    , m_rawBytes(std::move(rawBytes))
    , m_targetSize(targetSize)
    , m_cache(std::move(cache))
    , m_cancelFlag(std::move(cancelFlag))
{
    setAutoDelete(true);
}

void PosterDecodeTask::run()
{
    if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
        emit decoded(QImage(), QStringLiteral("Cancelled"));
        return;
    }

    const QImage img = PosterDiskCache::decodeBoundedImage(m_rawBytes, m_targetSize);
    if (img.isNull()) {
        emit decoded(QImage(), QStringLiteral("Failed to decode poster image"));
        return;
    }

    PosterDiskCache::writeDiskCacheIfEligible(m_diskCacheDir, m_diskCacheKey, m_rawBytes);

    if (m_cache) {
        const qsizetype cost = std::max<qsizetype>(1, img.sizeInBytes());
        QMutexLocker locker(&m_cache->mutex);
        m_cache->entries.insert(m_cacheKey, new QImage(img), cost);
    }

    if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
        emit decoded(QImage(), QStringLiteral("Cancelled"));
        return;
    }

    emit decoded(img, QString());
}

PosterDiskProbeTask::PosterDiskProbeTask(
    QString diskCacheKey,
    QString cacheKey,
    QString diskCacheDir,
    QSize targetSize,
    std::shared_ptr<PosterCache> cache,
    std::shared_ptr<std::atomic<bool>> cancelFlag)
    : m_diskCacheKey(std::move(diskCacheKey))
    , m_cacheKey(std::move(cacheKey))
    , m_diskCacheDir(std::move(diskCacheDir))
    , m_targetSize(targetSize)
    , m_cache(std::move(cache))
    , m_cancelFlag(std::move(cancelFlag))
{
    setAutoDelete(true);
}

void PosterDiskProbeTask::run()
{
    if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
        emit cancelled();
        return;
    }

    const QString path = PosterDiskCache::diskCacheFilePath(m_diskCacheDir, m_diskCacheKey);
    const QFileInfo fileInfo(path);
    if (!path.isEmpty() && fileInfo.exists()) {
        if (fileInfo.lastModified().secsTo(QDateTime::currentDateTimeUtc()) > PosterDiskCache::kMaxDiskCacheAgeSecs) {
            QFile::remove(path);
        } else {
            QFile file(path);
            if (file.open(QIODevice::ReadOnly)) {
                const QByteArray data = file.readAll();
                file.close();
                const QImage img = PosterDiskCache::decodeBoundedImage(data, m_targetSize);
                if (!img.isNull()) {
                    if (m_cache) {
                        const qsizetype cost = std::max<qsizetype>(1, img.sizeInBytes());
                        QMutexLocker locker(&m_cache->mutex);
                        m_cache->entries.insert(m_cacheKey, new QImage(img), cost);
                    }
                    if (!m_cancelFlag || !m_cancelFlag->load(std::memory_order_acquire)) {
                        emit diskHit(img, QString());
                    }
                    return;
                }
                QFile::remove(path);
            }
        }
    }

    if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
        emit cancelled();
        return;
    }
    emit diskMiss();
}

PosterFetchJob::PosterFetchJob(
    const QString &diskCacheKey,
    const QString &cacheKey,
    const QString &diskCacheDir,
    const PosterDiskCache::ParsedPosterUrl &parsed,
    const QSize &targetSize,
    std::shared_ptr<PosterCache> cache,
    QThreadPool *decodePool,
    std::shared_ptr<std::atomic<bool>> shuttingDown,
    std::shared_ptr<std::atomic<bool>> cancelFlag)
    : m_diskCacheKey(diskCacheKey)
    , m_cacheKey(cacheKey)
    , m_diskCacheDir(diskCacheDir)
    , m_parsed(parsed)
    , m_targetSize(targetSize)
    , m_cache(std::move(cache))
    , m_decodePool(decodePool)
    , m_shuttingDown(std::move(shuttingDown))
    , m_cancelFlag(std::move(cancelFlag))
{
}

PosterFetchJob::~PosterFetchJob()
{
    if (m_reply) {
        m_reply->abort();
        m_reply->deleteLater();
        m_reply = nullptr;
    }
}

void PosterFetchJob::attachNetworkManager(QNetworkAccessManager *nam)
{
    m_nam = nam;
}

void PosterFetchJob::startNetwork()
{
    if (isCancelled()) {
        deleteLater();
        return;
    }
    if (!m_nam) {
        emit completed(QImage(), QStringLiteral("Network manager unavailable"));
        deleteLater();
        return;
    }
    sendRequest(false);
}

void PosterFetchJob::cancel()
{
    m_cancelled = true;
    if (m_cancelFlag) {
        m_cancelFlag->store(true, std::memory_order_release);
    }
    if (m_reply) {
        m_reply->abort();
    }
}

void PosterFetchJob::discard()
{
    m_cancelled = true;
    if (m_reply) {
        m_reply->abort();
    }
    deleteLater();
}

void PosterFetchJob::onReplyFinished()
{
    QNetworkReply *reply = m_reply;
    m_reply = nullptr;
    if (!reply) {
        deleteLater();
        return;
    }

    if (isCancelled()) {
        reply->deleteLater();
        deleteLater();
        return;
    }

    if (reply->error() != QNetworkReply::NoError) {
        const QUrl url(m_parsed.cleanUrl);
        const QByteArray imageOrigin = PosterDiskCache::extractImageOriginReferer(url);
        const bool canRetryWithImageOrigin = !m_retriedWithReferer
            && !m_parsed.explicitReferer.isEmpty()
            && !imageOrigin.isEmpty()
            && m_parsed.explicitReferer.compare(imageOrigin, Qt::CaseInsensitive) != 0
            && m_nam != nullptr;

        if (canRetryWithImageOrigin) {
            m_retriedWithReferer = true;
            reply->deleteLater();
            sendRequest(true);
            return;
        }

        const QString err = reply->errorString();
        reply->deleteLater();
        emit completed(QImage(), err);
        deleteLater();
        return;
    }

    QByteArray data = reply->readAll();
    reply->deleteLater();

    if (!m_decodePool || (m_shuttingDown && m_shuttingDown->load(std::memory_order_acquire))) {
        emit completed(QImage(), QStringLiteral("Cancelled"));
        deleteLater();
        return;
    }

    auto *decodeTask = new PosterDecodeTask(
        m_diskCacheKey,
        m_cacheKey,
        m_diskCacheDir,
        std::move(data),
        m_targetSize,
        m_cache,
        m_cancelFlag
    );
    connect(decodeTask, &PosterDecodeTask::decoded, this, &PosterFetchJob::onDecoded, Qt::QueuedConnection);
    m_decodePool->start(decodeTask);
}

void PosterFetchJob::onDecoded(const QImage &image, const QString &error)
{
    if (!isCancelled()) {
        emit completed(image, error);
    }
    deleteLater();
}

bool PosterFetchJob::isCancelled() const
{
    return m_cancelled
        || (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire))
        || (m_shuttingDown && m_shuttingDown->load(std::memory_order_acquire));
}

void PosterFetchJob::sendRequest(bool useFallbackOriginReferer)
{
    const QUrl url(m_parsed.cleanUrl);
    QNetworkRequest req(url);
    req.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
    req.setTransferTimeout(PosterDiskCache::kPosterTimeoutMs);
    req.setRawHeader(
        "User-Agent",
        m_parsed.explicitUserAgent.isEmpty() ? PosterDiskCache::chromeUserAgent() : m_parsed.explicitUserAgent
    );
    req.setRawHeader("Accept", PosterDiskCache::acceptHeader());

    const QByteArray imageOrigin = PosterDiskCache::extractImageOriginReferer(url);
    const QByteArray referer = (!useFallbackOriginReferer && !m_parsed.explicitReferer.isEmpty())
        ? m_parsed.explicitReferer
        : imageOrigin;
    if (!referer.isEmpty()) {
        req.setRawHeader("Referer", referer);
    }

    m_reply = m_nam->get(req);
#if QT_CONFIG(ssl)
    connect(m_reply, &QNetworkReply::sslErrors, this, [reply = m_reply](const QList<QSslError> &) {
        if (reply) {
            reply->ignoreSslErrors();
        }
    });
#endif
    connect(m_reply, &QNetworkReply::finished, this, &PosterFetchJob::onReplyFinished);
}

PosterFlightRelay::PosterFlightRelay(
    QString cacheKey,
    std::shared_ptr<PosterInFlightState> inFlight,
    std::shared_ptr<std::atomic<bool>> groupCancelFlag,
    QObject *parent)
    : QObject(parent)
    , m_cacheKey(std::move(cacheKey))
    , m_inFlight(std::move(inFlight))
    , m_groupCancelFlag(std::move(groupCancelFlag))
{
}

void PosterFlightRelay::attachJob(PosterFetchJob *job)
{
    m_job = job;
}

void PosterFlightRelay::finish(const QImage &image, const QString &error)
{
    if (m_finished.exchange(true, std::memory_order_acq_rel)) {
        return;
    }
    clearInFlightEntry();
    emit completed(image, error);
    deleteLater();
}

void PosterFlightRelay::finishCancelled()
{
    finish(QImage(), QStringLiteral("Cancelled"));
}

void PosterFlightRelay::onWaiterCancelled()
{
    if (m_finished.load(std::memory_order_acquire) || !m_inFlight) {
        return;
    }
    bool shouldCancelGroup = false;
    {
        QMutexLocker locker(&m_inFlight->mutex);
        auto it = m_inFlight->entries.find(m_cacheKey);
        if (it != m_inFlight->entries.end()) {
            auto &responses = it.value();
            auto &flags = m_inFlight->waiterFlags[m_cacheKey];
            for (qsizetype i = responses.size() - 1; i >= 0; --i) {
                const bool dead = responses[i].isNull();
                const bool cancelled = (i < flags.size() && flags[i] && flags[i]->load(std::memory_order_acquire));
                if (dead || cancelled) {
                    responses.removeAt(i);
                    if (i < flags.size()) {
                        flags.removeAt(i);
                    }
                }
            }
            if (responses.isEmpty()) {
                m_inFlight->entries.erase(it);
                m_inFlight->waiterFlags.remove(m_cacheKey);
                m_inFlight->relays.remove(m_cacheKey);
                m_inFlight->groupCancelFlags.remove(m_cacheKey);
                shouldCancelGroup = true;
            }
        }
    }
    if (shouldCancelGroup) {
        if (m_groupCancelFlag) {
            m_groupCancelFlag->store(true, std::memory_order_release);
        }
        if (m_job) {
            m_job->cancel();
        }
        m_finished.store(true, std::memory_order_release);
        deleteLater();
    }
}

void PosterFlightRelay::clearInFlightEntry()
{
    if (!m_inFlight) {
        return;
    }
    QMutexLocker locker(&m_inFlight->mutex);
    m_inFlight->entries.remove(m_cacheKey);
    m_inFlight->waiterFlags.remove(m_cacheKey);
    m_inFlight->relays.remove(m_cacheKey);
    m_inFlight->groupCancelFlags.remove(m_cacheKey);
}

PosterNetworkWorker::PosterNetworkWorker(QObject *parent)
    : QObject(parent)
{
}

void PosterNetworkWorker::registerJob(PosterFetchJob *job, PosterFlightRelay *relay, bool startImmediately)
{
    if (relay) {
        relay->setParent(this);
    }
    if (!job) {
        return;
    }
    if (!m_nam) {
        m_nam = new QNetworkAccessManager(this);
    }
    job->setParent(this);
    job->attachNetworkManager(m_nam);
    if (startImmediately) {
        job->startNetwork();
    }
}

PosterImageResponse::PosterImageResponse()
    : m_cancelFlag(std::make_shared<std::atomic<bool>>(false))
{
}

PosterImageResponse::~PosterImageResponse()
{
    if (m_cancelFlag) {
        m_cancelFlag->store(true, std::memory_order_release);
    }
}

QQuickTextureFactory *PosterImageResponse::textureFactory() const
{
    QMutexLocker locker(&m_mutex);
    return m_image.isNull() ? nullptr : QQuickTextureFactory::textureFactoryForImage(m_image);
}

QString PosterImageResponse::errorString() const
{
    QMutexLocker locker(&m_mutex);
    return m_error;
}

void PosterImageResponse::cancel()
{
    if (m_cancelFlag) {
        m_cancelFlag->store(true, std::memory_order_release);
    }
    emit cancelRequested();
    complete(QImage(), QStringLiteral("Cancelled"));
}

void PosterImageResponse::complete(const QImage &image, const QString &error)
{
    if (m_finished.exchange(true, std::memory_order_acq_rel)) {
        return;
    }
    {
        QMutexLocker locker(&m_mutex);
        m_image = image;
        m_error = error;
    }
    emit finished();
}
