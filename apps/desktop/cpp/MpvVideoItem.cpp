#include "MpvVideoItem.h"
#include "MpvRenderer.h"
#include "MpvStreamFilter.h"
#include "MpvTrackHelper.h"

#include <QList>
#include <QMetaObject>
#include <QPair>
#include <QPointer>
#include <QSet>
#include <QVariantMap>

#include <algorithm>
#include <clocale>
#include <vector>

namespace {

struct InlineTokenDef {
    const char *marker;
    const char *canonicalName;
};

constexpr InlineTokenDef kInlineHeaderTokens[] = {
    {"@referer=", "Referer"},
    {"@user-agent=", "User-Agent"},
    {"@cookie=", "Cookie"},
    {"@origin=", "Origin"},
    {"@authorization=", "Authorization"},
};

struct InlineTokenHit {
    qsizetype pos = 0;
    qsizetype valueStart = 0;
    QString canonicalName;
};

QString stripInlineHeaders(const QString &rawUrl, QList<QPair<QString, QString>> &extractedHeaders)
{
    QList<InlineTokenHit> hits;
    for (const auto &def : kInlineHeaderTokens) {
        const QString marker = QString::fromLatin1(def.marker);
        qsizetype searchFrom = 0;
        while (searchFrom < rawUrl.size()) {
            const qsizetype idx = rawUrl.indexOf(marker, searchFrom, Qt::CaseInsensitive);
            if (idx < 0) {
                break;
            }
            hits.append(InlineTokenHit{idx, idx + marker.size(), QString::fromLatin1(def.canonicalName)});
            searchFrom = idx + marker.size();
        }
    }
    if (hits.isEmpty()) {
        return rawUrl;
    }
    std::sort(hits.begin(), hits.end(), [](const InlineTokenHit &a, const InlineTokenHit &b) {
        return a.pos < b.pos;
    });

    const QString cleanUrl = rawUrl.left(hits.first().pos).trimmed();
    for (qsizetype i = 0; i < hits.size(); ++i) {
        const qsizetype endPos = (i + 1 < hits.size()) ? hits[i + 1].pos : rawUrl.size();
        const QString val = rawUrl.mid(hits[i].valueStart, endPos - hits[i].valueStart).trimmed();
        if (!val.isEmpty()) {
            extractedHeaders.append(qMakePair(hits[i].canonicalName, val));
        }
    }
    return cleanUrl;
}

QString sanitizeHeaderToken(const QString &raw)
{
    QString out = raw.trimmed();
    out.remove(QLatin1Char('\r'));
    out.remove(QLatin1Char('\n'));
    return out;
}

void setHttpHeaderFieldsArray(mpv_handle *mpv, const QList<QByteArray> &fields)
{
    std::vector<mpv_node> nodes;
    nodes.reserve(static_cast<size_t>(fields.size()));
    for (const QByteArray &field : fields) {
        mpv_node item{};
        item.format = MPV_FORMAT_STRING;
        item.u.string = const_cast<char *>(field.constData());
        nodes.push_back(item);
    }

    mpv_node_list list{};
    list.num = static_cast<int>(nodes.size());
    list.values = nodes.empty() ? nullptr : nodes.data();
    list.keys = nullptr;

    mpv_node arrayNode{};
    arrayNode.format = MPV_FORMAT_NODE_ARRAY;
    arrayNode.u.list = &list;

    mpv_set_property(mpv, "http-header-fields", MPV_FORMAT_NODE, &arrayNode);
}

} // namespace

MpvVideoItem::MpvVideoItem(QQuickItem *parent)
    : QQuickFramebufferObject(parent)
    , m_alive(std::make_shared<std::atomic<bool>>(true))
{
    std::setlocale(LC_NUMERIC, "C");

    mpv_handle *raw = mpv_create();
    if (!raw) {
        m_stateText = QStringLiteral("mpv_create failed");
        return;
    }

    mpv_set_option_string(raw, "terminal", "no");
    mpv_set_option_string(raw, "vo", "libmpv");
    mpv_set_option_string(raw, "hwdec", "auto-safe");
    mpv_set_option_string(raw, "keep-open", "yes");
    mpv_set_option_string(raw, "ytdl", "no");
    mpv_set_option_string(raw, "tls-verify", "no");
    mpv_set_option_string(raw, "network-timeout", "20");
    mpv_set_option_string(raw, "demuxer-lavf-o", "protocol_whitelist=[file,http,https,tcp,tls,crypto,data,pipe,mpv]");

    if (mpv_initialize(raw) < 0) {
        mpv_destroy(raw);
        m_stateText = QStringLiteral("mpv_initialize failed");
        return;
    }

    m_streamFilter = std::make_unique<MpvStreamFilter>(this);
    m_streamFilter->registerProtocol(raw);

    m_mpv = std::shared_ptr<mpv_handle>(raw, [](mpv_handle *h) {
        if (h) {
            mpv_terminate_destroy(h);
        }
    });

    char *ver = mpv_get_property_string(m_mpv.get(), "mpv-version");
    if (ver) {
        m_mpvVersion = QString::fromUtf8(ver);
        mpv_free(ver);
    } else {
        const unsigned long apiVer = mpv_client_api_version();
        m_mpvVersion = QStringLiteral("libmpv API %1.%2")
                           .arg(apiVer >> 16)
                           .arg(apiVer & 0xFFFF);
    }

    mpv_observe_property(m_mpv.get(), 0, "pause", MPV_FORMAT_FLAG);
    mpv_observe_property(m_mpv.get(), 0, "time-pos", MPV_FORMAT_DOUBLE);
    mpv_observe_property(m_mpv.get(), 0, "duration", MPV_FORMAT_DOUBLE);
    mpv_observe_property(m_mpv.get(), 0, "core-idle", MPV_FORMAT_FLAG);
    mpv_observe_property(m_mpv.get(), 0, "speed", MPV_FORMAT_DOUBLE);
    mpv_observe_property(m_mpv.get(), 0, "volume", MPV_FORMAT_DOUBLE);
    mpv_observe_property(m_mpv.get(), 0, "mute", MPV_FORMAT_FLAG);
    mpv_observe_property(m_mpv.get(), 0, "cache-buffering-state", MPV_FORMAT_INT64);
    mpv_observe_property(m_mpv.get(), 0, "track-list", MPV_FORMAT_STRING);

    mpv_request_log_messages(raw, "warn");
    mpv_set_wakeup_callback(m_mpv.get(), wakeupCallback, this);
    m_stateText = QStringLiteral("Ready");
}

MpvVideoItem::~MpvVideoItem()
{
    m_alive->store(false, std::memory_order_release);
    if (m_streamFilter) {
        m_streamFilter->cancelPending();
    }
    if (m_mpv) {
        mpv_set_wakeup_callback(m_mpv.get(), nullptr, nullptr);
        m_mpv.reset();
    }
}

QQuickFramebufferObject::Renderer *MpvVideoItem::createRenderer() const
{
    return new MpvRenderer(const_cast<MpvVideoItem *>(this));
}

void MpvVideoItem::loadMedia(const QString &url, const QString &userAgent, const QString &referer)
{
    QVariantList headers;
    const QString trimmedUa = userAgent.trimmed();
    if (!trimmedUa.isEmpty()) {
        QVariantMap uaEntry;
        uaEntry.insert(QStringLiteral("name"), QStringLiteral("User-Agent"));
        uaEntry.insert(QStringLiteral("value"), trimmedUa);
        headers.append(uaEntry);
    }
    const QString trimmedReferer = referer.trimmed();
    if (!trimmedReferer.isEmpty()) {
        QVariantMap refEntry;
        refEntry.insert(QStringLiteral("name"), QStringLiteral("Referer"));
        refEntry.insert(QStringLiteral("value"), trimmedReferer);
        headers.append(refEntry);
    }
    loadMediaWithHeaders(url, headers);
}

void MpvVideoItem::loadMediaWithHeaders(const QString &url, const QVariantList &headers)
{
    m_lastErrorDetail.clear();
    if (!m_mpv) {
        emit playbackError(QStringLiteral("libmpv is not initialized"));
        return;
    }

    QList<QPair<QString, QString>> inlineHeaders;
    const QString strippedUrl = stripInlineHeaders(url.trimmed(), inlineHeaders);
    bool isHttp = false;
    const QString target = MpvTrackHelper::normalizeMediaPath(strippedUrl, &isHttp);
    if (target.isEmpty()) {
        emit playbackError(QStringLiteral("Media URL is empty"));
        return;
    }

    QSet<QString> seenNames;
    QString userAgent;
    QList<QByteArray> headerFields;
    QList<QPair<QString, QString>> extraHeaderPairs;
    auto appendHeader = [&](const QString &rawName, const QString &rawValue) {
        const QString name = sanitizeHeaderToken(rawName);
        const QString value = sanitizeHeaderToken(rawValue);
        if (name.isEmpty() || value.isEmpty()) {
            return;
        }
        const QString lower = name.toLower();
        if (seenNames.contains(lower)) {
            return;
        }
        seenNames.insert(lower);
        if (lower == QStringLiteral("user-agent")) {
            userAgent = value;
        } else {
            headerFields.append(QStringLiteral("%1: %2").arg(name, value).toUtf8());
            extraHeaderPairs.append(qMakePair(name, value));
        }
    };

    for (const QVariant &entry : headers) {
        const QVariantMap map = entry.toMap();
        if (map.isEmpty()) {
            continue;
        }
        QString name = map.value(QStringLiteral("name")).toString();
        if (name.isEmpty()) {
            name = map.value(QStringLiteral("key")).toString();
        }
        appendHeader(name, map.value(QStringLiteral("value")).toString());
    }
    for (const auto &pair : inlineHeaders) {
        appendHeader(pair.first, pair.second);
    }

    QByteArray uaBytes;
    if (isHttp) {
        uaBytes = (userAgent.isEmpty()
            ? QStringLiteral("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
            : userAgent).toUtf8();
        mpv_set_property_string(m_mpv.get(), "user-agent", uaBytes.constData());
        setHttpHeaderFieldsArray(m_mpv.get(), headerFields);
    } else {
        setHttpHeaderFieldsArray(m_mpv.get(), {});
    }

    if (isHttp && m_streamFilter) {
        QString rawHttpTarget = target;
        if (rawHttpTarget.startsWith(QStringLiteral("ffmpeg://"), Qt::CaseInsensitive)) {
            rawHttpTarget = rawHttpTarget.mid(9);
        }
        setStateText(QStringLiteral("Loading..."));
        QPointer<MpvVideoItem> self(this);
        m_streamFilter->prepareUrl(
            rawHttpTarget,
            uaBytes,
            extraHeaderPairs,
            [self](const QString &effectiveTarget) {
                if (self) {
                    self->dispatchMpvLoadFile(effectiveTarget);
                }
            }
        );
        return;
    }

    // Prefix HTTP/HTTPS URLs with ffmpeg:// so libmpv uses FFmpeg's HLS/HTTP demuxer
    // instead of stream_curl (which triggers HTTP 403 on many VOD CDNs).
    const QString effectiveTarget = (isHttp && !target.startsWith(QStringLiteral("ffmpeg://"), Qt::CaseInsensitive))
        ? (QStringLiteral("ffmpeg://") + target)
        : target;
    dispatchMpvLoadFile(effectiveTarget);
}

void MpvVideoItem::dispatchMpvLoadFile(const QString &effectiveTarget)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray targetBytes = effectiveTarget.toUtf8();
    const char *cmd[] = {"loadfile", targetBytes.constData(), "replace", nullptr};
    const int err = mpv_command_async(m_mpv.get(), 0, cmd);
    if (err < 0) {
        const QString msg = QString::fromUtf8(mpv_error_string(err));
        setStateText(QStringLiteral("Error: %1").arg(msg));
        emit playbackError(msg);
        return;
    }

    int unpause = 0;
    mpv_set_property_async(m_mpv.get(), 0, "pause", MPV_FORMAT_FLAG, &unpause);
    setStateText(QStringLiteral("Loading..."));
}

void MpvVideoItem::togglePause()
{
    if (!m_mpv) {
        return;
    }
    const char *cmd[] = {"cycle", "pause", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::setPaused(bool paused)
{
    if (!m_mpv) {
        return;
    }
    int flag = paused ? 1 : 0;
    mpv_set_property_async(m_mpv.get(), 0, "pause", MPV_FORMAT_FLAG, &flag);
}

void MpvVideoItem::stop()
{
    if (m_streamFilter) {
        m_streamFilter->cancelPending();
    }
    if (!m_mpv) {
        return;
    }
    const char *cmd[] = {"stop", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
    setPlaying(false);
    setPosition(0.0);
    setDuration(0.0);
    setBufferingPercent(100);
    setStateText(QStringLiteral("Stopped"));
}

void MpvVideoItem::seekTo(double seconds)
{
    if (!m_mpv) {
        return;
    }
    const double clamped = std::max(0.0, seconds);
    const QByteArray posStr = QByteArray::number(clamped, 'f', 3);
    const char *cmd[] = {"seek", posStr.constData(), "absolute", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::seekRelative(double deltaSeconds)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray deltaStr = QByteArray::number(deltaSeconds, 'f', 3);
    const char *cmd[] = {"seek", deltaStr.constData(), "relative", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::setSpeed(double value)
{
    const double clamped = std::clamp(value, 0.5, 3.0);
    if (!qFuzzyCompare(m_speed + 1.0, clamped + 1.0)) {
        m_speed = clamped;
        emit speedChanged();
    }
    if (m_mpv) {
        double v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "speed", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setVolume(double value)
{
    const double clamped = std::clamp(value, 0.0, 100.0);
    if (!qFuzzyCompare(m_volume + 1.0, clamped + 1.0)) {
        m_volume = clamped;
        emit volumeChanged();
    }
    if (m_mpv) {
        double v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "volume", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setMuted(bool value)
{
    if (m_muted != value) {
        m_muted = value;
        emit mutedChanged();
    }
    if (m_mpv) {
        int flag = value ? 1 : 0;
        mpv_set_property_async(m_mpv.get(), 0, "mute", MPV_FORMAT_FLAG, &flag);
    }
}

void MpvVideoItem::setAspectMode(const QString &mode)
{
    const QString normalized = MpvTrackHelper::applyAspectMode(m_mpv.get(), mode);
    if (m_aspectMode != normalized) {
        m_aspectMode = normalized;
        emit aspectModeChanged();
    }
}

void MpvVideoItem::selectAudioTrack(int id)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray val = id <= 0 ? QByteArrayLiteral("no") : QByteArray::number(id);
    mpv_set_property_string(m_mpv.get(), "aid", val.constData());
}

void MpvVideoItem::selectSubtitleTrack(int id)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray val = id <= 0 ? QByteArrayLiteral("no") : QByteArray::number(id);
    mpv_set_property_string(m_mpv.get(), "sid", val.constData());
}

void MpvVideoItem::loadExternalSubtitle(const QString &path)
{
    if (!m_mpv) {
        return;
    }
    const QString local = MpvTrackHelper::normalizeMediaPath(path);
    if (local.isEmpty()) {
        return;
    }
    const QByteArray pathBytes = local.toUtf8();
    const char *cmd[] = {"sub-add", pathBytes.constData(), "select", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::setSubtitleDelay(double seconds)
{
    if (!qFuzzyCompare(m_subtitleDelay + 1.0, seconds + 1.0)) {
        m_subtitleDelay = seconds;
        emit subtitleDelayChanged();
    }
    if (m_mpv) {
        double v = seconds;
        mpv_set_property_async(m_mpv.get(), 0, "sub-delay", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setBrightness(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_brightness != clamped) {
        m_brightness = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "brightness", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::setContrast(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_contrast != clamped) {
        m_contrast = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "contrast", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::setSaturation(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_saturation != clamped) {
        m_saturation = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "saturation", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::resetVideoFilters()
{
    setBrightness(0);
    setContrast(0);
    setSaturation(0);
}

bool MpvVideoItem::applyMpvOption(const QString &key, const QString &value)
{
    if (!m_mpv) {
        return false;
    }
    const QByteArray keyBytes = key.trimmed().toUtf8();
    if (keyBytes.isEmpty()) {
        return false;
    }
    const QByteArray valBytes = value.toUtf8();
    return mpv_set_property_string(m_mpv.get(), keyBytes.constData(), valBytes.constData()) >= 0;
}

void MpvVideoItem::wakeupCallback(void *ctx)
{
    auto *self = static_cast<MpvVideoItem *>(ctx);
    if (!self || !self->m_alive->load(std::memory_order_acquire)) {
        return;
    }
    QMetaObject::invokeMethod(self, "onMpvEvents", Qt::QueuedConnection);
}

void MpvVideoItem::onMpvEvents()
{
    if (!m_mpv) {
        return;
    }
    while (true) {
        mpv_event *event = mpv_wait_event(m_mpv.get(), 0);
        if (!event || event->event_id == MPV_EVENT_NONE) {
            break;
        }
        handleMpvEvent(event);
    }
}

void MpvVideoItem::handleMpvEvent(mpv_event *event)
{
    switch (event->event_id) {
    case MPV_EVENT_PROPERTY_CHANGE:
        handlePropertyChange(static_cast<mpv_event_property *>(event->data));
        break;
    case MPV_EVENT_LOG_MESSAGE: {
        auto *msg = static_cast<mpv_event_log_message *>(event->data);
        if (msg && msg->log_level != MPV_LOG_LEVEL_NONE && msg->log_level <= MPV_LOG_LEVEL_ERROR && msg->text) {
            const QString text = QString::fromUtf8(msg->text).trimmed();
            if (!text.isEmpty()) {
                const bool isGenericOpenErr = text.startsWith(QStringLiteral("Failed to open "), Qt::CaseInsensitive);
                if (!isGenericOpenErr || m_lastErrorDetail.isEmpty()) {
                    const QString prefix = msg->prefix ? QString::fromUtf8(msg->prefix).trimmed() : QString();
                    QString formatted = prefix.isEmpty()
                        ? text
                        : QStringLiteral("[%1] %2").arg(prefix, text);
                    if (formatted.size() > 180) {
                        formatted = formatted.left(177) + QStringLiteral("...");
                    }
                    m_lastErrorDetail = formatted;
                }
            }
        }
        break;
    }
    case MPV_EVENT_START_FILE:
        m_lastErrorDetail.clear();
        setStateText(QStringLiteral("Loading..."));
        break;
    case MPV_EVENT_FILE_LOADED:
        setPlaying(!m_paused);
        setStateText(m_paused ? QStringLiteral("Paused") : QStringLiteral("Playing"));
        refreshTracks();
        break;
    case MPV_EVENT_END_FILE: {
        auto *ef = static_cast<mpv_event_end_file *>(event->data);
        setPlaying(false);
        setBufferingPercent(100);
        if (ef && ef->reason == MPV_END_FILE_REASON_ERROR) {
            const QString baseMsg = QString::fromUtf8(mpv_error_string(ef->error));
            const QString fullMsg = m_lastErrorDetail.isEmpty()
                ? baseMsg
                : QStringLiteral("%1 — %2").arg(baseMsg, m_lastErrorDetail);
            setStateText(QStringLiteral("Error: %1").arg(baseMsg));
            emit playbackError(fullMsg);
        } else if (ef && ef->reason == MPV_END_FILE_REASON_EOF) {
            setStateText(QStringLiteral("Ended"));
        } else {
            setStateText(QStringLiteral("Stopped"));
        }
        break;
    }
    default:
        break;
    }
}

void MpvVideoItem::handlePropertyChange(mpv_event_property *prop)
{
    if (!prop || !prop->name || !prop->data) {
        return;
    }
    const QByteArray name(prop->name);
    if (name == "pause" && prop->format == MPV_FORMAT_FLAG) {
        m_paused = (*static_cast<int *>(prop->data) != 0);
        setPlaying(!m_paused && m_stateText != QStringLiteral("Idle") && m_stateText != QStringLiteral("Stopped"));
        if (m_paused) {
            setStateText(QStringLiteral("Paused"));
        } else if (m_stateText == QStringLiteral("Paused")) {
            setStateText(QStringLiteral("Playing"));
        }
    } else if (name == "time-pos" && prop->format == MPV_FORMAT_DOUBLE) {
        setPosition(*static_cast<double *>(prop->data));
    } else if (name == "duration" && prop->format == MPV_FORMAT_DOUBLE) {
        setDuration(*static_cast<double *>(prop->data));
    } else if (name == "core-idle" && prop->format == MPV_FORMAT_FLAG) {
        const bool idle = (*static_cast<int *>(prop->data) != 0);
        if (!idle && !m_paused) {
            setPlaying(true);
            setStateText(QStringLiteral("Playing"));
        }
    } else if (name == "speed" && prop->format == MPV_FORMAT_DOUBLE) {
        const double v = *static_cast<double *>(prop->data);
        if (!qFuzzyCompare(m_speed + 1.0, v + 1.0)) {
            m_speed = v;
            emit speedChanged();
        }
    } else if (name == "volume" && prop->format == MPV_FORMAT_DOUBLE) {
        const double v = *static_cast<double *>(prop->data);
        if (!qFuzzyCompare(m_volume + 1.0, v + 1.0)) {
            m_volume = v;
            emit volumeChanged();
        }
    } else if (name == "mute" && prop->format == MPV_FORMAT_FLAG) {
        const bool v = (*static_cast<int *>(prop->data) != 0);
        if (m_muted != v) {
            m_muted = v;
            emit mutedChanged();
        }
    } else if (name == "cache-buffering-state" && prop->format == MPV_FORMAT_INT64) {
        setBufferingPercent(static_cast<int>(*static_cast<int64_t *>(prop->data)));
    } else if (name == "track-list" && prop->format == MPV_FORMAT_STRING) {
        const char *json = *static_cast<char **>(prop->data);
        if (json) {
            updateTracksFromJson(QByteArray(json));
        }
    }
}

void MpvVideoItem::updateTracksFromJson(const QByteArray &jsonUtf8)
{
    const auto parsed = MpvTrackHelper::parseTrackListJson(jsonUtf8);
    m_videoTracks = parsed.video;
    m_audioTracks = parsed.audio;
    m_subtitleTracks = parsed.subtitle;
    emit tracksChanged();
}

void MpvVideoItem::refreshTracks()
{
    if (!m_mpv) {
        return;
    }
    char *json = mpv_get_property_string(m_mpv.get(), "track-list");
    if (json) {
        updateTracksFromJson(QByteArray(json));
        mpv_free(json);
    }
}

void MpvVideoItem::doUpdate() { update(); }

void MpvVideoItem::setPlaying(bool value)
{
    if (m_playing == value) return;
    m_playing = value;
    emit playingChanged();
}

void MpvVideoItem::setPosition(double value)
{
    if (qFuzzyCompare(m_position + 1.0, value + 1.0)) return;
    m_position = value;
    emit positionChanged();
}

void MpvVideoItem::setDuration(double value)
{
    if (qFuzzyCompare(m_duration + 1.0, value + 1.0)) return;
    m_duration = value;
    emit durationChanged();
}

void MpvVideoItem::setStateText(const QString &value)
{
    if (m_stateText == value) return;
    m_stateText = value;
    emit stateTextChanged();
}

void MpvVideoItem::setBufferingPercent(int value)
{
    const int clamped = std::clamp(value, 0, 100);
    if (m_bufferingPercent == clamped) return;
    m_bufferingPercent = clamped;
    emit bufferingPercentChanged();
}
