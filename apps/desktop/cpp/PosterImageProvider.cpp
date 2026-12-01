#include "PosterImageProvider.h"

#include <QCache>
#include <QCoreApplication>
#include <QImage>
#include <QMetaObject>
#include <QMutex>
#include <QMutexLocker>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QPointer>
#include <QQuickTextureFactory>
#include <QQuickWindow>
#include <QSGTexture>
#if QT_CONFIG(ssl)
#include <QSslError>
#endif
#include <QTimer>
#include <QUrl>

#include <atomic>

struct PosterCache {
    QMutex mutex;
    QCache<QString, QImage> entries;

    explicit PosterCache(int maxCost) : entries(maxCost) {}
};

namespace {
constexpr int kMaxCachedPosters = 120;
constexpr int kMaxPosterDimension = 1600;
constexpr int kPosterTimeoutMs = 15000;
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
    return img.scaled(requestedSize, Qt::KeepAspectRatio, Qt::SmoothTransformation);
}
} // namespace

class PosterFetchJob : public QObject
{
    Q_OBJECT

public:
    PosterFetchJob(
        const QString &cacheKey,
        const ParsedPosterUrl &parsed,
        const QSize &requestedSize,
        std::shared_ptr<PosterCache> cache)
        : m_cacheKey(cacheKey)
        , m_parsed(parsed)
        , m_requestedSize(requestedSize)
        , m_cache(std::move(cache))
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

    void start(QNetworkAccessManager *nam)
    {
        if (m_cancelled) {
            deleteLater();
            return;
        }
        if (!nam) {
            emit completed(QImage(), QStringLiteral("Network manager unavailable"));
            deleteLater();
            return;
        }
        m_nam = nam;
        sendRequest(false);
    }

public slots:
    void cancel()
    {
        m_cancelled = true;
        if (m_reply) {
            m_reply->abort();
        }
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

        if (m_cancelled) {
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

        const QByteArray data = reply->readAll();
        reply->deleteLater();

        QImage decoded;
        if (!decoded.loadFromData(data) || decoded.isNull()) {
            emit completed(QImage(), QStringLiteral("Failed to decode poster image"));
            deleteLater();
            return;
        }

        if (decoded.width() > kMaxPosterDimension || decoded.height() > kMaxPosterDimension) {
            decoded = decoded.scaled(
                kMaxPosterDimension,
                kMaxPosterDimension,
                Qt::KeepAspectRatio,
                Qt::SmoothTransformation
            );
        }

        if (m_cache) {
            QMutexLocker locker(&m_cache->mutex);
            m_cache->entries.insert(m_cacheKey, new QImage(decoded), 1);
        }

        emit completed(scaleIfRequested(decoded, m_requestedSize), QString());
        deleteLater();
    }

private:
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
    ParsedPosterUrl m_parsed;
    QSize m_requestedSize;
    std::shared_ptr<PosterCache> m_cache;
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
        , m_nam(new QNetworkAccessManager(this))
    {
    }

    Q_INVOKABLE void startJob(PosterFetchJob *job)
    {
        if (!job) {
            return;
        }
        job->setParent(this);
        job->start(m_nam);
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
    PosterImageResponse() = default;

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
    std::atomic<bool> m_finished{false};
};

PosterImageProvider::PosterImageProvider()
    : m_cache(std::make_shared<PosterCache>(kMaxCachedPosters))
{
    m_worker = new PosterNetworkWorker();
    if (QCoreApplication *app = QCoreApplication::instance()) {
        if (m_worker->thread() != app->thread()) {
            m_worker->moveToThread(app->thread());
        }
    }
}

PosterImageProvider::~PosterImageProvider()
{
    if (m_worker) {
        m_worker->deleteLater();
        m_worker = nullptr;
    }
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

    QCoreApplication *app = QCoreApplication::instance();
    if (!app || !m_worker) {
        QTimer::singleShot(0, response, [response]() {
            response->complete(QImage(), QStringLiteral("Poster network worker unavailable"));
        });
        return response;
    }

    auto *job = new PosterFetchJob(rawUrl, parsedReq, requestedSize, m_cache);
    QObject::connect(job, &PosterFetchJob::completed, response, &PosterImageResponse::complete, Qt::QueuedConnection);
    QObject::connect(response, &PosterImageResponse::cancelRequested, job, &PosterFetchJob::cancel, Qt::QueuedConnection);
    job->moveToThread(app->thread());

    QPointer<PosterNetworkWorker> worker = m_worker;
    QMetaObject::invokeMethod(
        worker.data(),
        [worker, job]() {
            if (worker) {
                worker->startJob(job);
            } else {
                job->deleteLater();
            }
        },
        Qt::QueuedConnection
    );

    return response;
}

#include "PosterImageProvider.moc"
