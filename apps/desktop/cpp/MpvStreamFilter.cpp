#include "MpvStreamFilter.h"

#include <QHash>
#include <QJsonDocument>
#include <QJsonObject>
#include <QMutex>
#include <QMutexLocker>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#if QT_CONFIG(ssl)
#include <QSslError>
#endif
#include <QUrl>

#include <algorithm>
#include <cstring>
#include <mpv/stream_cb.h>

extern "C" {
char *iris_desktop_strip_m3u8_ads(const char *playlist_utf8, const char *base_url_utf8);
void iris_desktop_free_string(char *ptr);
}

namespace {
constexpr int kMaxCachedPlaylists = 8;
constexpr int kManifestTimeoutMs = 3500;
constexpr qint64 kMaxManifestBytes = 2 * 1024 * 1024;
} // namespace

struct MpvStreamFilter::MemoryStore {
    QMutex mutex;
    QHash<QString, QByteArray> entries;
    QList<QString> insertionOrder;

    void put(const QString &key, const QByteArray &payload)
    {
        QMutexLocker locker(&mutex);
        if (!entries.contains(key)) {
            insertionOrder.append(key);
        }
        entries.insert(key, payload);
        while (insertionOrder.size() > kMaxCachedPlaylists) {
            const QString oldest = insertionOrder.takeFirst();
            entries.remove(oldest);
        }
    }

    bool get(const QString &key, QByteArray &out)
    {
        QMutexLocker locker(&mutex);
        auto it = entries.constFind(key);
        if (it == entries.constEnd()) {
            return false;
        }
        out = it.value();
        return true;
    }
};

namespace {
struct MemoryStreamCookie {
    QByteArray data;
    int64_t pos = 0;
};

int64_t memReadFn(void *cookie, char *buf, uint64_t nbytes)
{
    auto *st = static_cast<MemoryStreamCookie *>(cookie);
    if (!st || !buf) {
        return -1;
    }
    const int64_t remaining = static_cast<int64_t>(st->data.size()) - st->pos;
    if (remaining <= 0) {
        return 0;
    }
    const int64_t toCopy = std::min<int64_t>(remaining, static_cast<int64_t>(nbytes));
    std::memcpy(buf, st->data.constData() + st->pos, static_cast<size_t>(toCopy));
    st->pos += toCopy;
    return toCopy;
}

int64_t memSeekFn(void *cookie, int64_t offset)
{
    auto *st = static_cast<MemoryStreamCookie *>(cookie);
    if (!st || offset < 0) {
        return MPV_ERROR_GENERIC;
    }
    st->pos = std::min<int64_t>(offset, static_cast<int64_t>(st->data.size()));
    return st->pos;
}

int64_t memSizeFn(void *cookie)
{
    auto *st = static_cast<MemoryStreamCookie *>(cookie);
    return st ? static_cast<int64_t>(st->data.size()) : MPV_ERROR_UNSUPPORTED;
}

void memCloseFn(void *cookie)
{
    delete static_cast<MemoryStreamCookie *>(cookie);
}
} // namespace

MpvStreamFilter::MpvStreamFilter(QObject *parent)
    : QObject(parent)
    , m_store(std::make_shared<MemoryStore>())
    , m_nam(new QNetworkAccessManager(this))
{
}

MpvStreamFilter::~MpvStreamFilter()
{
    cancelPending();
}

void MpvStreamFilter::registerProtocol(mpv_handle *mpv)
{
    if (!mpv || !m_store) {
        return;
    }
    auto openFn = [](void *userData, char *uri, mpv_stream_cb_info *info) -> int {
        auto *store = static_cast<MemoryStore *>(userData);
        if (!store || !uri || !info) {
            return MPV_ERROR_LOADING_FAILED;
        }
        QString key = QString::fromUtf8(uri);
        const QString prefix = QStringLiteral("irishls://");
        if (key.startsWith(prefix, Qt::CaseInsensitive)) {
            key = key.mid(prefix.size());
        }
        QByteArray payload;
        if (!store->get(key, payload) || payload.isEmpty()) {
            return MPV_ERROR_LOADING_FAILED;
        }
        auto *cookie = new MemoryStreamCookie{payload, 0};
        info->cookie = cookie;
        info->read_fn = memReadFn;
        info->seek_fn = memSeekFn;
        info->size_fn = memSizeFn;
        info->close_fn = memCloseFn;
        return 0;
    };
    mpv_stream_cb_add_ro(mpv, "irishls", m_store.get(), openFn);
}

void MpvStreamFilter::cancelPending()
{
    ++m_generation;
    if (m_activeReply) {
        m_activeReply->abort();
        m_activeReply->deleteLater();
        m_activeReply = nullptr;
    }
}

bool MpvStreamFilter::looksLikeM3u8Url(const QString &url)
{
    const QString lower = url.trimmed().toLower();
    if (!lower.startsWith(QStringLiteral("http://")) && !lower.startsWith(QStringLiteral("https://"))) {
        return false;
    }
    return lower.contains(QStringLiteral(".m3u8"));
}

void MpvStreamFilter::prepareUrl(
    const QString &httpUrl,
    const QByteArray &userAgent,
    const QList<QPair<QString, QString>> &extraHeaders,
    std::function<void(const QString &effectiveUrl)> onReady)
{
    cancelPending();
    const quint64 gen = m_generation;
    const QString fallback = httpUrl.startsWith(QStringLiteral("ffmpeg://"), Qt::CaseInsensitive)
        ? httpUrl
        : (QStringLiteral("ffmpeg://") + httpUrl);

    if (!looksLikeM3u8Url(httpUrl) || !m_nam) {
        if (onReady) {
            onReady(fallback);
        }
        return;
    }

    fetchManifest(gen, httpUrl, fallback, userAgent, extraHeaders, 1, std::move(onReady));
}

void MpvStreamFilter::fetchManifest(
    quint64 generation,
    const QString &fetchUrl,
    const QString &originalFallbackUrl,
    const QByteArray &userAgent,
    const QList<QPair<QString, QString>> &extraHeaders,
    int remainingHops,
    std::function<void(const QString &effectiveUrl)> onReady)
{
    QNetworkRequest req{QUrl(fetchUrl)};
    req.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
    req.setTransferTimeout(kManifestTimeoutMs);
    if (!userAgent.isEmpty()) {
        req.setRawHeader("User-Agent", userAgent);
    }
    for (const auto &pair : extraHeaders) {
        if (!pair.first.isEmpty() && !pair.second.isEmpty()) {
            req.setRawHeader(pair.first.toUtf8(), pair.second.toUtf8());
        }
    }

    QNetworkReply *reply = m_nam->get(req);
    m_activeReply = reply;
#if QT_CONFIG(ssl)
    connect(reply, &QNetworkReply::sslErrors, this, [reply](const QList<QSslError> &) {
        if (reply) {
            reply->ignoreSslErrors();
        }
    });
#endif

    connect(reply, &QNetworkReply::finished, this, [this, reply, generation, originalFallbackUrl, userAgent, extraHeaders, remainingHops, onReady = std::move(onReady)]() mutable {
        if (m_activeReply == reply) {
            m_activeReply = nullptr;
        }
        const bool stale = (generation != m_generation);
        const QNetworkReply::NetworkError netErr = reply->error();
        const QString finalUrl = reply->url().toString();
        const QByteArray body = (!stale && netErr == QNetworkReply::NoError) ? reply->read(kMaxManifestBytes + 1) : QByteArray();
        reply->deleteLater();

        if (stale) {
            return;
        }
        if (netErr != QNetworkReply::NoError || body.isEmpty() || body.size() > kMaxManifestBytes || !body.contains("#EXTM3U")) {
            if (onReady) {
                onReady(originalFallbackUrl);
            }
            return;
        }

        const QByteArray baseBytes = finalUrl.toUtf8();
        char *rawJson = iris_desktop_strip_m3u8_ads(body.constData(), baseBytes.constData());
        if (!rawJson) {
            if (onReady) {
                onReady(originalFallbackUrl);
            }
            return;
        }
        const QByteArray jsonBytes(rawJson);
        iris_desktop_free_string(rawJson);

        const QJsonObject root = QJsonDocument::fromJson(jsonBytes).object();
        const QJsonObject data = root.value(QStringLiteral("data")).toObject();
        const bool ok = root.value(QStringLiteral("ok")).toBool(false);
        const bool isMaster = data.value(QStringLiteral("is_master")).toBool(false);
        const QString bestVariant = data.value(QStringLiteral("best_variant_url")).toString().trimmed();

        if (ok && isMaster && remainingHops > 0 && !bestVariant.isEmpty()) {
            fetchManifest(
                generation,
                bestVariant,
                originalFallbackUrl,
                userAgent,
                extraHeaders,
                remainingHops - 1,
                std::move(onReady)
            );
            return;
        }

        const int removedSegments = data.value(QStringLiteral("removed_segments")).toInt(0);
        const QString cleaned = data.value(QStringLiteral("cleaned_playlist")).toString();
        if (ok && !isMaster && removedSegments > 0 && !cleaned.isEmpty() && m_store) {
            const QString key = QStringLiteral("mem_%1.m3u8").arg(generation);
            m_store->put(key, cleaned.toUtf8());
            const QString effective = QStringLiteral("irishls://%1").arg(key);
            qInfo() << "[MpvStreamFilter] Ad removed. removedSegments:" << removedSegments << "url:" << finalUrl << "effective:" << effective;
            if (onReady) {
                onReady(effective);
            }
            return;
        }

        qInfo() << "[MpvStreamFilter] Fallback to original url:" << originalFallbackUrl << "removedSegments:" << removedSegments;
        if (onReady) {
            onReady(originalFallbackUrl);
        }
    });
}
