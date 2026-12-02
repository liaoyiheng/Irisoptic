#include "PosterImageProvider.h"

#include <QBuffer>
#include <QCache>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QHash>
#include <QImage>
#include <QImageReader>
#include <QList>
#include <QMetaObject>
#include <QMutex>
#include <QMutexLocker>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QPointer>
#include <QQuickTextureFactory>
#include <QRunnable>
#if QT_CONFIG(ssl)
#include <QSslError>
#endif
#include <QStandardPaths>
#include <QThread>
#include <QThreadPool>
#include <QTimer>
#include <QUrl>

#include <algorithm>
#include <atomic>
#include <utility>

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

namespace {
constexpr qsizetype kMaxCacheMemoryBytes = 128 * 1024 * 1024;
constexpr int kDefaultBucketDimension = 640;
constexpr int kMaxPosterDimension = 2560;
constexpr int kHugeReaderScaleThreshold = 3000;
constexpr int kDecodeThreadCount = 4;
constexpr int kPosterTimeoutMs = 15000;
constexpr qint64 kMaxDiskCacheItemBytes = 4 * 1024 * 1024;
constexpr int kMaxDiskCacheFiles = 500;
constexpr int kPruneDiskCacheTarget = 400;

std::atomic<uint32_t> g_diskWriteCounter{0};

const QByteArray kChromeUserAgent = QByteArrayLiteral(
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
);
const QByteArray kAcceptHeader = QByteArrayLiteral(
    "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"
);

struct ParsedPosterUrl {
    QString cleanUrl;
    QByteArray explicitReferer;
    QByteArray explicitUserAgent;
};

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

QSize normalizeBucketSize(QSize requested)
{
    if (!requested.isValid() || (requested.width() <= 0 && requested.height() <= 0)) {
        return QSize(kDefaultBucketDimension, kDefaultBucketDimension);
    }
    const int w = requested.width() > 0 ? snapBucketDimension(requested.width()) : snapBucketDimension(requested.height());
    const int h = requested.height() > 0 ? snapBucketDimension(requested.height()) : snapBucketDimension(requested.width());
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
        decoded = decoded.scaled(
            fallbackSize,
            Qt::KeepAspectRatio,
            Qt::SmoothTransformation
        );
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
        QDir dir(cacheDir);
        QFileInfoList files = dir.entryInfoList({QStringLiteral("*.img")}, QDir::Files);
        if (files.size() > kMaxDiskCacheFiles) {
            std::sort(files.begin(), files.end(), [](const QFileInfo &a, const QFileInfo &b) {
                return a.lastModified() < b.lastModified();
            });
            const int toRemove = files.size() - kPruneDiskCacheTarget;
            for (int i = 0; i < toRemove; ++i) {
                QFile::remove(files[i].absoluteFilePath());
            }
        }
    }
}
} // namespace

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

    void run() override
    {
        if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
            emit decoded(QImage(), QStringLiteral("Cancelled"));
            return;
        }

        const QImage img = decodeBoundedImage(m_rawBytes, m_targetSize);
        if (img.isNull()) {
            emit decoded(QImage(), QStringLiteral("Failed to decode poster image"));
            return;
        }

        writeDiskCacheIfEligible(m_diskCacheDir, m_diskCacheKey, m_rawBytes);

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

    void run() override
    {
        if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
            emit cancelled();
            return;
        }

        const QString path = diskCacheFilePath(m_diskCacheDir, m_diskCacheKey);
        if (!path.isEmpty() && QFileInfo::exists(path)) {
            QFile file(path);
            if (file.open(QIODevice::ReadOnly)) {
                const QByteArray data = file.readAll();
                file.close();
                const QImage img = decodeBoundedImage(data, m_targetSize);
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

        if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
            emit cancelled();
            return;
        }
        emit diskMiss();
    }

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
        const ParsedPosterUrl &parsed,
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

    ~PosterFetchJob() override
    {
        if (m_reply) {
            m_reply->abort();
            m_reply->deleteLater();
            m_reply = nullptr;
        }
    }

    void attachNetworkManager(QNetworkAccessManager *nam)
    {
        m_nam = nam;
    }

public slots:
    void startNetwork()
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

    void cancel()
    {
        m_cancelled = true;
        if (m_cancelFlag) {
            m_cancelFlag->store(true, std::memory_order_release);
        }
        if (m_reply) {
            m_reply->abort();
        }
    }

    void discard()
    {
        m_cancelled = true;
        if (m_reply) {
            m_reply->abort();
        }
        deleteLater();
    }

signals:
    void completed(const QImage &image, const QString &error);

private slots:
    void onReplyFinished()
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

        const int httpStatus = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        if (reply->error() != QNetworkReply::NoError) {
            const QUrl url(m_parsed.cleanUrl);
            const bool canRetryWithReferer = !m_retriedWithReferer
                && m_parsed.explicitReferer.isEmpty()
                && (httpStatus == 403 || httpStatus == 418)
                && !url.scheme().isEmpty()
                && !url.host().isEmpty()
                && m_nam != nullptr;

            if (canRetryWithReferer) {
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

    void onDecoded(const QImage &image, const QString &error)
    {
        if (!isCancelled()) {
            emit completed(image, error);
        }
        deleteLater();
    }

private:
    bool isCancelled() const
    {
        return m_cancelled
            || (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire))
            || (m_shuttingDown && m_shuttingDown->load(std::memory_order_acquire));
    }

    void sendRequest(bool useFallbackOriginReferer)
    {
        const QUrl url(m_parsed.cleanUrl);
        QNetworkRequest req(url);
        req.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
        req.setTransferTimeout(kPosterTimeoutMs);
        req.setRawHeader(
            "User-Agent",
            m_parsed.explicitUserAgent.isEmpty() ? kChromeUserAgent : m_parsed.explicitUserAgent
        );
        req.setRawHeader("Accept", kAcceptHeader);

        if (!m_parsed.explicitReferer.isEmpty()) {
            req.setRawHeader("Referer", m_parsed.explicitReferer);
        } else if (useFallbackOriginReferer && !url.scheme().isEmpty() && !url.host().isEmpty()) {
            const QByteArray ref = QStringLiteral("%1://%2/").arg(url.scheme(), url.host()).toUtf8();
            req.setRawHeader("Referer", ref);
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

    QString m_diskCacheKey;
    QString m_cacheKey;
    QString m_diskCacheDir;
    ParsedPosterUrl m_parsed;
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
        QObject *parent = nullptr)
        : QObject(parent)
        , m_cacheKey(std::move(cacheKey))
        , m_inFlight(std::move(inFlight))
        , m_groupCancelFlag(std::move(groupCancelFlag))
    {
    }

    void attachJob(PosterFetchJob *job)
    {
        m_job = job;
    }

public slots:
    void finish(const QImage &image, const QString &error)
    {
        if (m_finished.exchange(true, std::memory_order_acq_rel)) {
            return;
        }
        clearInFlightEntry();
        emit completed(image, error);
        deleteLater();
    }

    void finishCancelled()
    {
        finish(QImage(), QStringLiteral("Cancelled"));
    }

    void onWaiterCancelled()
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

signals:
    void completed(const QImage &image, const QString &error);

private:
    void clearInFlightEntry()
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
    explicit PosterNetworkWorker(QObject *parent = nullptr)
        : QObject(parent)
    {
    }

    Q_INVOKABLE void registerJob(PosterFetchJob *job, PosterFlightRelay *relay, bool startImmediately)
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

private:
    QNetworkAccessManager *m_nam = nullptr;
};

class PosterImageResponse : public QQuickImageResponse
{
    Q_OBJECT

public:
    PosterImageResponse()
        : m_cancelFlag(std::make_shared<std::atomic<bool>>(false))
    {
    }

    ~PosterImageResponse() override
    {
        if (m_cancelFlag) {
            m_cancelFlag->store(true, std::memory_order_release);
        }
    }

    std::shared_ptr<std::atomic<bool>> cancelFlag() const { return m_cancelFlag; }

    QQuickTextureFactory *textureFactory() const override
    {
        QMutexLocker locker(&m_mutex);
        return m_image.isNull() ? nullptr : QQuickTextureFactory::textureFactoryForImage(m_image);
    }

    QString errorString() const override
    {
        QMutexLocker locker(&m_mutex);
        return m_error;
    }

    void cancel() override
    {
        if (m_cancelFlag) {
            m_cancelFlag->store(true, std::memory_order_release);
        }
        emit cancelRequested();
        complete(QImage(), QStringLiteral("Cancelled"));
    }

public slots:
    void complete(const QImage &image, const QString &error)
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

signals:
    void cancelRequested();

private:
    mutable QMutex m_mutex;
    QImage m_image;
    QString m_error;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
    std::atomic<bool> m_finished{false};
};

PosterImageProvider::PosterImageProvider()
    : m_cache(std::make_shared<PosterCache>(kMaxCacheMemoryBytes))
    , m_inFlight(std::make_shared<PosterInFlightState>())
    , m_shuttingDown(std::make_shared<std::atomic<bool>>(false))
    , m_diskCacheDir(resolveDiskCacheDir())
{
    m_decodePool.setMaxThreadCount(kDecodeThreadCount);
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
    const ParsedPosterUrl parsedReq = parsePosterUrl(rawUrl);
    const QUrl parsed(parsedReq.cleanUrl);
    const QString scheme = parsed.scheme().toLower();
    if (!parsed.isValid() || (scheme != QStringLiteral("http") && scheme != QStringLiteral("https"))) {
        QTimer::singleShot(0, response, [response]() {
            response->complete(QImage(), QStringLiteral("Invalid poster URL"));
        });
        return response;
    }

    const QSize bucketSize = normalizeBucketSize(requestedSize);
    const QString cacheKey = QStringLiteral("%1|%2x%3").arg(rawUrl).arg(bucketSize.width()).arg(bucketSize.height());

    if (m_cache) {
        QMutexLocker locker(&m_cache->mutex);
        if (QImage *cached = m_cache->entries.object(cacheKey)) {
            const QImage imgCopy(*cached);
            QTimer::singleShot(0, response, [response, imgCopy]() {
                response->complete(imgCopy, QString());
            });
            return response;
        }
    }

    if (!m_netThread || !m_worker || !m_inFlight
        || (m_shuttingDown && m_shuttingDown->load(std::memory_order_acquire))) {
        QTimer::singleShot(0, response, [response]() {
            response->complete(QImage(), QStringLiteral("Poster network worker unavailable"));
        });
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
                QObject::connect(
                    existingRelay.data(),
                    &PosterFlightRelay::completed,
                    response,
                    &PosterImageResponse::complete,
                    Qt::QueuedConnection);
                QObject::connect(
                    response,
                    &PosterImageResponse::cancelRequested,
                    existingRelay.data(),
                    &PosterFlightRelay::onWaiterCancelled,
                    Qt::QueuedConnection);
                QObject::connect(
                    response,
                    &QObject::destroyed,
                    existingRelay.data(),
                    &PosterFlightRelay::onWaiterCancelled,
                    Qt::QueuedConnection);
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
                const QImage imgCopy(*cached);
                QTimer::singleShot(0, response, [response, imgCopy]() {
                    response->complete(imgCopy, QString());
                });
                return response;
            }
        }

        groupCancelFlag = std::make_shared<std::atomic<bool>>(false);
        relay = new PosterFlightRelay(cacheKey, m_inFlight, groupCancelFlag);
        m_inFlight->entries.insert(cacheKey, {QPointer<PosterImageResponse>(response)});
        m_inFlight->waiterFlags.insert(cacheKey, {response->cancelFlag()});
        m_inFlight->relays.insert(cacheKey, QPointer<PosterFlightRelay>(relay));
        m_inFlight->groupCancelFlags.insert(cacheKey, groupCancelFlag);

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

#include "PosterImageProvider.moc"
