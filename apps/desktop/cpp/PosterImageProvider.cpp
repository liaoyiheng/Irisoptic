#include "PosterImageProvider.h"

#include <QBuffer>
#include <QCache>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QImage>
#include <QImageReader>
#include <QMetaObject>
#include <QMutex>
#include <QMutexLocker>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QPointer>
#include <QQuickTextureFactory>
#include <QQuickWindow>
#include <QRunnable>
#include <QSGTexture>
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

struct PosterCache {
    QMutex mutex;
    QCache<QString, QImage> entries;

    explicit PosterCache(int maxCost) : entries(maxCost) {}
};

namespace {
constexpr int kMaxCachedPosters = 240;
constexpr int kMaxPosterDimension = 1200;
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

bool isDoubanHost(const QString &host)
{
    const QString lowerHost = host.toLower();
    return lowerHost.contains(QStringLiteral("doubanio.com"))
        || lowerHost.contains(QStringLiteral("douban.com"));
}

QImage scaleIfRequested(const QImage &img, const QSize &requestedSize)
{
    if (img.isNull() || !requestedSize.isValid()) {
        return img;
    }
    if (requestedSize.width() <= 0 || requestedSize.height() <= 0) {
        return img;
    }
    if (img.width() <= requestedSize.width() && img.height() <= requestedSize.height()) {
        return img;
    }
    return img.scaled(requestedSize, Qt::KeepAspectRatio, Qt::SmoothTransformation);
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

QImage decodeBoundedImage(const QByteArray &data)
{
    if (data.isEmpty()) {
        return QImage();
    }
    QBuffer buffer;
    buffer.setData(data);
    buffer.open(QIODevice::ReadOnly);

    QImageReader reader(&buffer);
    reader.setAutoTransform(true);
    const QSize origSize = reader.size();
    if (origSize.isValid() && (origSize.width() > kMaxPosterDimension || origSize.height() > kMaxPosterDimension)) {
        reader.setScaledSize(origSize.scaled(kMaxPosterDimension, kMaxPosterDimension, Qt::KeepAspectRatio));
    }

    QImage decoded = reader.read();
    if (decoded.isNull()) {
        return QImage();
    }
    if (decoded.width() > kMaxPosterDimension || decoded.height() > kMaxPosterDimension) {
        decoded = decoded.scaled(
            kMaxPosterDimension,
            kMaxPosterDimension,
            Qt::KeepAspectRatio,
            Qt::SmoothTransformation
        );
    }
    return decoded;
}

void writeDiskCacheIfEligible(const QString &cacheDir, const QString &cacheKey, const QByteArray &data)
{
    if (cacheDir.isEmpty() || data.isEmpty() || data.size() > kMaxDiskCacheItemBytes) {
        return;
    }
    const QString path = diskCacheFilePath(cacheDir, cacheKey);
    if (path.isEmpty()) {
        return;
    }
    const QString tmpPath = path + QStringLiteral(".tmp");
    QFile file(tmpPath);
    if (file.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        const qint64 written = file.write(data);
        file.close();
        if (written == data.size()) {
            QFile::remove(path);
            QFile::rename(tmpPath, path);
        } else {
            QFile::remove(tmpPath);
        }
    }

    if ((g_diskWriteCounter.fetch_add(1, std::memory_order_relaxed) & 63u) == 0u) {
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
        QString cacheKey,
        QString diskCacheDir,
        QByteArray rawBytes,
        QSize requestedSize,
        std::shared_ptr<PosterCache> cache,
        std::shared_ptr<std::atomic<bool>> cancelFlag)
        : m_cacheKey(std::move(cacheKey))
        , m_diskCacheDir(std::move(diskCacheDir))
        , m_rawBytes(std::move(rawBytes))
        , m_requestedSize(requestedSize)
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

        const QImage img = decodeBoundedImage(m_rawBytes);
        if (img.isNull()) {
            emit decoded(QImage(), QStringLiteral("Failed to decode poster image"));
            return;
        }

        writeDiskCacheIfEligible(m_diskCacheDir, m_cacheKey, m_rawBytes);

        if (m_cache) {
            QMutexLocker locker(&m_cache->mutex);
            m_cache->entries.insert(m_cacheKey, new QImage(img), 1);
        }

        if (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire)) {
            emit decoded(QImage(), QStringLiteral("Cancelled"));
            return;
        }

        emit decoded(scaleIfRequested(img, m_requestedSize), QString());
    }

signals:
    void decoded(const QImage &image, const QString &error);

private:
    QString m_cacheKey;
    QString m_diskCacheDir;
    QByteArray m_rawBytes;
    QSize m_requestedSize;
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
};

class PosterDiskProbeTask : public QObject, public QRunnable
{
    Q_OBJECT

public:
    PosterDiskProbeTask(
        QString cacheKey,
        QString diskCacheDir,
        QSize requestedSize,
        std::shared_ptr<PosterCache> cache,
        std::shared_ptr<std::atomic<bool>> cancelFlag)
        : m_cacheKey(std::move(cacheKey))
        , m_diskCacheDir(std::move(diskCacheDir))
        , m_requestedSize(requestedSize)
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

        const QString path = diskCacheFilePath(m_diskCacheDir, m_cacheKey);
        if (!path.isEmpty() && QFileInfo::exists(path)) {
            QFile file(path);
            if (file.open(QIODevice::ReadOnly)) {
                const QByteArray data = file.readAll();
                file.close();
                const QImage img = decodeBoundedImage(data);
                if (!img.isNull()) {
                    if (m_cache) {
                        QMutexLocker locker(&m_cache->mutex);
                        m_cache->entries.insert(m_cacheKey, new QImage(img), 1);
                    }
                    if (!m_cancelFlag || !m_cancelFlag->load(std::memory_order_acquire)) {
                        emit diskHit(scaleIfRequested(img, m_requestedSize), QString());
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
    QString m_cacheKey;
    QString m_diskCacheDir;
    QSize m_requestedSize;
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
};

class PosterFetchJob : public QObject
{
    Q_OBJECT

public:
    PosterFetchJob(
        const QString &cacheKey,
        const QString &diskCacheDir,
        const ParsedPosterUrl &parsed,
        const QSize &requestedSize,
        std::shared_ptr<PosterCache> cache,
        std::shared_ptr<std::atomic<bool>> cancelFlag)
        : m_cacheKey(cacheKey)
        , m_diskCacheDir(diskCacheDir)
        , m_parsed(parsed)
        , m_requestedSize(requestedSize)
        , m_cache(std::move(cache))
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
                && !isDoubanHost(url.host())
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

        auto *decodeTask = new PosterDecodeTask(
            m_cacheKey,
            m_diskCacheDir,
            std::move(data),
            m_requestedSize,
            m_cache,
            m_cancelFlag
        );
        connect(decodeTask, &PosterDecodeTask::decoded, this, &PosterFetchJob::onDecoded, Qt::QueuedConnection);
        QThreadPool::globalInstance()->start(decodeTask);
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
        return m_cancelled || (m_cancelFlag && m_cancelFlag->load(std::memory_order_acquire));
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
        } else if (isDoubanHost(url.host())) {
            req.setRawHeader("Referer", "https://movie.douban.com/");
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

    QString m_cacheKey;
    QString m_diskCacheDir;
    ParsedPosterUrl m_parsed;
    QSize m_requestedSize;
    std::shared_ptr<PosterCache> m_cache;
    std::shared_ptr<std::atomic<bool>> m_cancelFlag;
    QPointer<QNetworkAccessManager> m_nam;
    QPointer<QNetworkReply> m_reply;
    bool m_cancelled = false;
    bool m_retriedWithReferer = false;
};

class PosterNetworkWorker : public QObject
{
    Q_OBJECT

public:
    explicit PosterNetworkWorker(QObject *parent = nullptr)
        : QObject(parent)
    {
    }

    Q_INVOKABLE void registerJob(PosterFetchJob *job, bool startImmediately)
    {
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

class MipmapPosterTextureFactory : public QQuickTextureFactory
{
public:
    explicit MipmapPosterTextureFactory(const QImage &image)
        : m_image(image)
    {
    }

    QSGTexture *createTexture(QQuickWindow *window) const override
    {
        if (!window || m_image.isNull()) {
            return nullptr;
        }
        QQuickWindow::CreateTextureOptions opts = QQuickWindow::TextureHasMipmaps;
        opts |= m_image.hasAlphaChannel()
            ? QQuickWindow::TextureHasAlphaChannel
            : QQuickWindow::TextureIsOpaque;
        return window->createTextureFromImage(m_image, opts);
    }

    QSize textureSize() const override { return m_image.size(); }
    int textureByteCount() const override { return static_cast<int>(m_image.sizeInBytes()); }
    QImage image() const override { return m_image; }

private:
    QImage m_image;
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
        return m_image.isNull() ? nullptr : new MipmapPosterTextureFactory(m_image);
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
    : m_cache(std::make_shared<PosterCache>(kMaxCachedPosters))
    , m_diskCacheDir(resolveDiskCacheDir())
{
    m_netThread = new QThread();
    m_netThread->setObjectName(QStringLiteral("IrisPosterNetThread"));
    m_worker = new PosterNetworkWorker();
    m_worker->moveToThread(m_netThread);
    QObject::connect(m_netThread, &QThread::finished, m_worker, &QObject::deleteLater);
    m_netThread->start();
}

PosterImageProvider::~PosterImageProvider()
{
    if (m_netThread) {
        m_netThread->quit();
        m_netThread->wait(3000);
        delete m_netThread;
        m_netThread = nullptr;
    }
    m_worker = nullptr;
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

    if (m_cache) {
        QMutexLocker locker(&m_cache->mutex);
        if (QImage *cached = m_cache->entries.object(rawUrl)) {
            const QImage imgCopy = scaleIfRequested(*cached, requestedSize);
            QTimer::singleShot(0, response, [response, imgCopy]() {
                response->complete(imgCopy, QString());
            });
            return response;
        }
    }

    if (!m_netThread || !m_worker) {
        QTimer::singleShot(0, response, [response]() {
            response->complete(QImage(), QStringLiteral("Poster network worker unavailable"));
        });
        return response;
    }

    const auto cancelFlag = response->cancelFlag();
    auto *job = new PosterFetchJob(rawUrl, m_diskCacheDir, parsedReq, requestedSize, m_cache, cancelFlag);
    QObject::connect(job, &PosterFetchJob::completed, response, &PosterImageResponse::complete, Qt::QueuedConnection);
    QObject::connect(response, &PosterImageResponse::cancelRequested, job, &PosterFetchJob::cancel, Qt::QueuedConnection);
    job->moveToThread(m_netThread);

    QPointer<PosterNetworkWorker> worker = m_worker;
    if (m_diskCacheDir.isEmpty()) {
        QMetaObject::invokeMethod(
            worker.data(),
            [worker, job]() {
                if (worker) {
                    worker->registerJob(job, true);
                } else {
                    job->deleteLater();
                }
            },
            Qt::QueuedConnection
        );
        return response;
    }

    auto *probeTask = new PosterDiskProbeTask(rawUrl, m_diskCacheDir, requestedSize, m_cache, cancelFlag);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskHit, response, &PosterImageResponse::complete, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskHit, job, &PosterFetchJob::discard, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::cancelled, job, &PosterFetchJob::discard, Qt::QueuedConnection);
    QObject::connect(probeTask, &PosterDiskProbeTask::diskMiss, job, &PosterFetchJob::startNetwork, Qt::QueuedConnection);

    QMetaObject::invokeMethod(
        worker.data(),
        [worker, job, probeTask]() {
            if (worker) {
                worker->registerJob(job, false);
                QThreadPool::globalInstance()->start(probeTask);
            } else {
                delete probeTask;
                job->deleteLater();
            }
        },
        Qt::QueuedConnection
    );

    return response;
}

#include "PosterImageProvider.moc"
