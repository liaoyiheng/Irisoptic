#include "PosterImageProvider.h"
#include "PosterDiskCache.h"
#include "PosterImageWorkers.h"

#include <QMetaObject>
#include <QMutexLocker>
#include <QThread>
#include <QTimer>
#include <QUrl>

#include <utility>

namespace {

void connectWaiterToRelay(PosterFlightRelay *relay, PosterImageResponse *response)
{
    QObject::connect(
        relay,
        &PosterFlightRelay::completed,
        response,
        &PosterImageResponse::complete,
        Qt::QueuedConnection);
    QObject::connect(
        response,
        &PosterImageResponse::cancelRequested,
        relay,
        &PosterFlightRelay::onWaiterCancelled,
        Qt::QueuedConnection);
    QObject::connect(
        response,
        &QObject::destroyed,
        relay,
        &PosterFlightRelay::onWaiterCancelled,
        Qt::QueuedConnection);
}

void completeAsync(PosterImageResponse *response, const QImage &image, const QString &error)
{
    QTimer::singleShot(0, response, [response, image, error]() {
        response->complete(image, error);
    });
}

} // namespace

PosterImageProvider::PosterImageProvider()
    : m_cache(std::make_shared<PosterCache>(PosterDiskCache::kMaxCacheMemoryBytes))
    , m_inFlight(std::make_shared<PosterInFlightState>())
    , m_shuttingDown(std::make_shared<std::atomic<bool>>(false))
    , m_diskCacheDir(PosterDiskCache::resolveDiskCacheDir())
{
    m_decodePool.setMaxThreadCount(PosterDiskCache::kDecodeThreadCount);
    m_netThread = new QThread();
    m_netThread->setObjectName(QStringLiteral("IrisPosterNetThread"));
    m_worker = new PosterNetworkWorker();
    m_worker->moveToThread(m_netThread);
    QObject::connect(m_netThread, &QThread::finished, m_worker, &QObject::deleteLater);
    m_netThread->start();
}

PosterImageProvider::~PosterImageProvider()
{
    if (m_shuttingDown) {
        m_shuttingDown->store(true, std::memory_order_release);
    }
    if (m_inFlight) {
        QMutexLocker locker(&m_inFlight->mutex);
        for (const auto &flagList : std::as_const(m_inFlight->waiterFlags)) {
            for (const auto &flag : flagList) {
                if (flag) {
                    flag->store(true, std::memory_order_release);
                }
            }
        }
        for (const auto &groupFlag : std::as_const(m_inFlight->groupCancelFlags)) {
            if (groupFlag) {
                groupFlag->store(true, std::memory_order_release);
            }
        }
        m_inFlight->entries.clear();
        m_inFlight->waiterFlags.clear();
        m_inFlight->relays.clear();
        m_inFlight->groupCancelFlags.clear();
    }
    m_decodePool.clear();
    if (m_netThread) {
        m_netThread->quit();
        m_netThread->wait(3000);
        delete m_netThread;
        m_netThread = nullptr;
    }
    m_worker = nullptr;
    m_decodePool.clear();
    m_decodePool.waitForDone();
}

QQuickImageResponse *PosterImageProvider::requestImageResponse(const QString &id, const QSize &requestedSize)
{
    auto *response = new PosterImageResponse();

    const QString rawUrl = QUrl::fromPercentEncoding(id.toUtf8()).trimmed();
    const PosterDiskCache::ParsedPosterUrl parsedReq = PosterDiskCache::parsePosterUrl(rawUrl);
    const QUrl parsed(parsedReq.cleanUrl);
    const QString scheme = parsed.scheme().toLower();
    if (!parsed.isValid() || (scheme != QStringLiteral("http") && scheme != QStringLiteral("https"))) {
        completeAsync(response, QImage(), QStringLiteral("Invalid poster URL"));
        return response;
    }

    const QSize bucketSize = PosterDiskCache::normalizeBucketSize(requestedSize);
    const QString cacheKey = QStringLiteral("%1|%2x%3").arg(rawUrl).arg(bucketSize.width()).arg(bucketSize.height());

    if (m_cache) {
        QMutexLocker locker(&m_cache->mutex);
        if (QImage *cached = m_cache->entries.object(cacheKey)) {
            completeAsync(response, QImage(*cached), QString());
            return response;
        }
    }

    if (!m_netThread || !m_worker || !m_inFlight
        || (m_shuttingDown && m_shuttingDown->load(std::memory_order_acquire))) {
        completeAsync(response, QImage(), QStringLiteral("Poster network worker unavailable"));
        return response;
    }

    std::shared_ptr<std::atomic<bool>> groupCancelFlag;
    PosterFlightRelay *relay = nullptr;
    {
        QMutexLocker locker(&m_inFlight->mutex);
        auto it = m_inFlight->entries.find(cacheKey);
        if (it != m_inFlight->entries.end()) {
            const QPointer<PosterFlightRelay> existingRelay = m_inFlight->relays.value(cacheKey);
            if (existingRelay) {
                it.value().append(QPointer<PosterImageResponse>(response));
                m_inFlight->waiterFlags[cacheKey].append(response->cancelFlag());
                connectWaiterToRelay(existingRelay.data(), response);
                return response;
            }
            m_inFlight->entries.erase(it);
            m_inFlight->waiterFlags.remove(cacheKey);
            m_inFlight->relays.remove(cacheKey);
            m_inFlight->groupCancelFlags.remove(cacheKey);
        }

        if (m_cache) {
            QMutexLocker cacheLocker(&m_cache->mutex);
            if (QImage *cached = m_cache->entries.object(cacheKey)) {
                completeAsync(response, QImage(*cached), QString());
                return response;
            }
        }

        groupCancelFlag = std::make_shared<std::atomic<bool>>(false);
        relay = new PosterFlightRelay(cacheKey, m_inFlight, groupCancelFlag);
        m_inFlight->entries.insert(cacheKey, {QPointer<PosterImageResponse>(response)});
        m_inFlight->waiterFlags.insert(cacheKey, {response->cancelFlag()});
        m_inFlight->relays.insert(cacheKey, QPointer<PosterFlightRelay>(relay));
        m_inFlight->groupCancelFlags.insert(cacheKey, groupCancelFlag);
        connectWaiterToRelay(relay, response);
    }

    auto *job = new PosterFetchJob(
        rawUrl,
        cacheKey,
        m_diskCacheDir,
        parsedReq,
        bucketSize,
        m_cache,
        &m_decodePool,
        m_shuttingDown,
        groupCancelFlag
    );
    relay->attachJob(job);
    QObject::connect(job, &PosterFetchJob::completed, relay, &PosterFlightRelay::finish, Qt::QueuedConnection);
    relay->moveToThread(m_netThread);
    job->moveToThread(m_netThread);

    QPointer<PosterNetworkWorker> worker = m_worker;
    const auto shuttingDown = m_shuttingDown;
    if (m_diskCacheDir.isEmpty()) {
        QMetaObject::invokeMethod(
            worker.data(),
            [worker, job, relay, shuttingDown]() {
                if (worker && !(shuttingDown && shuttingDown->load(std::memory_order_acquire))) {
                    worker->registerJob(job, relay, true);
                } else {
                    job->deleteLater();
                    relay->finish(QImage(), QStringLiteral("Poster network worker unavailable"));
                }
            },
            Qt::QueuedConnection
        );
        return response;
    }

    auto *probeTask = new PosterDiskProbeTask(rawUrl, cacheKey, m_diskCacheDir, bucketSize, m_cache, groupCancelFlag);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskHit, relay, &PosterFlightRelay::finish, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskHit, job, &PosterFetchJob::discard, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::cancelled, job, &PosterFetchJob::discard, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::cancelled, relay, &PosterFlightRelay::finishCancelled, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskMiss, job, &PosterFetchJob::startNetwork, Qt::QueuedConnection);

    QMetaObject::invokeMethod(
        worker.data(),
        [worker, job, relay, probeTask, decodePool = &m_decodePool, shuttingDown]() {
            if (worker && !(shuttingDown && shuttingDown->load(std::memory_order_acquire))) {
                worker->registerJob(job, relay, false);
                decodePool->start(probeTask);
            } else {
                delete probeTask;
                job->deleteLater();
                relay->finish(QImage(), QStringLiteral("Poster network worker unavailable"));
            }
        },
        Qt::QueuedConnection
    );

    return response;
}
