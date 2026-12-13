#include <iris/player/MpvTrackHelper.h>
#include <iris/player/MpvVideoItem.h>

#include "MpvCore.h"

#include <QDebug>
#include <QRegularExpression>
#include <QThreadPool>

#include <cmath>
#include <limits>

namespace iris::player {
namespace {

template<class Type, class Notify>
void publish(Type& slot, Type value, Notify notify)
{
    if (slot != value) {
        slot = std::move(value);
        notify();
    }
}

const mpv_node* field(const mpv_node& node, const QByteArray& name)
{
    if (node.format != MPV_FORMAT_NODE_MAP)
        return nullptr;
    for (int index = 0; index < node.u.list->num; ++index) {
        if (name == node.u.list->keys[index])
            return &node.u.list->values[index];
    }
    return nullptr;
}

std::pair<double, double> cacheWindow(const mpv_node& state, double position)
{
    const auto* ranges = field(state, "seekable-ranges");
    if (!ranges || ranges->format != MPV_FORMAT_NODE_ARRAY)
        return {-1, -1};
    std::pair<double, double> latest{-1, -1};
    for (int index = 0; index < ranges->u.list->num; ++index) {
        const auto& range = ranges->u.list->values[index];
        const auto* start = field(range, "start");
        const auto* end = field(range, "end");
        if (!start || !end || start->format != MPV_FORMAT_DOUBLE || end->format != MPV_FORMAT_DOUBLE
            || end->u.double_ <= start->u.double_)
            continue;
        if (start->u.double_ <= position && position <= end->u.double_)
            return {start->u.double_, end->u.double_};
        if (end->u.double_ > latest.second)
            latest = {start->u.double_, end->u.double_};
    }
    return latest;
}

qint64 bitrate(double value)
{
    return std::isfinite(value) && value >= 0 && value < std::numeric_limits<qint64>::max() / 2.0
        ? qRound64(value) : -1;
}

void addSubtitle(MpvCore& core, const QVariant& input)
{
    const auto subtitle = input.toMap();
    const auto uri = subtitle.isEmpty() ? input.toString() : subtitle.value(QStringLiteral("uri")).toString();
    if (uri.isEmpty())
        return;
    const auto title = subtitle.value(QStringLiteral("title")).toString().toUtf8();
    const auto lang = subtitle.value(QStringLiteral("lang")).toString().toUtf8();
    const bool selected = subtitle.value(QStringLiteral("selected")).toBool();
    core.command({"sub-add", playerUri(uri).toUtf8(), selected ? "select" : "auto", title, lang});
}

} // namespace

QString sanitizeMpvLog(QString text)
{
    static const QRegularExpression credential(QStringLiteral("cookie|token|authorization"),
                                               QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression url(QStringLiteral(R"(https?://\S*)"),
                                        QRegularExpression::CaseInsensitiveOption);
    // Header values can contain whitespace or span several lines.
    if (text.contains(credential))
        return QStringLiteral("[redacted]");
    return text.replace(url, QStringLiteral("[url]")).trimmed();
}

void MpvVideoItem::drainEvents(qulonglong generation)
{
    const auto core = core_;
    if (!core || core->generation != generation)
        return;
    core->wakePosted = false;
    while (generation == generation_) {
        const auto* event = mpv_wait_event(core->handle, 0);
        if (event->event_id == MPV_EVENT_NONE)
            break;
        handleEvent(*core, *event);
    }
}

void MpvVideoItem::handleEvent(MpvCore& core, const mpv_event& event)
{
    if (event.event_id == MPV_EVENT_COMMAND_REPLY) {
        if (!captures_.contains(event.reply_userdata))
            return;
        const auto capture = captures_.take(event.reply_userdata);
        const auto* command = static_cast<const mpv_event_command*>(event.data);
        auto image = event.error >= 0 && command ? extractScreenshotImage(command->result) : QImage{};
        if (image.isNull()) {
            emit frameCaptured(capture.requestId, capture.path, capture.positionMs, false);
            return;
        }
        QThreadPool::globalInstance()->start([mailbox = mailbox_, capture, image = std::move(image)] {
            const auto thumbnail = image.width() > 640 ? image.scaledToWidth(480, Qt::FastTransformation) : image;
            const bool ok = writeScreenshotPng(thumbnail, capture.path);
            mailbox->post([capture, ok](MpvVideoItem& item) {
                emit item.frameCaptured(capture.requestId, capture.path, capture.positionMs, ok);
            });
        });
        return;
    }
    if (event.event_id == MPV_EVENT_LOG_MESSAGE) {
        const auto& log = *static_cast<const mpv_event_log_message*>(event.data);
        if (log.log_level <= MPV_LOG_LEVEL_WARN) {
            qWarning().noquote().nospace() << "[mpv:" << sanitizeMpvLog(QString::fromUtf8(log.prefix))
                                         << "] " << sanitizeMpvLog(QString::fromUtf8(log.text));
        }
        return;
    }
    if (phase_ == QStringLiteral("ended") || phase_ == QStringLiteral("failed"))
        return;
    switch (event.event_id) {
    case MPV_EVENT_FILE_LOADED:
        core.fileLoaded = true;
        for (const auto& subtitle : core.load.subtitles)
            addSubtitle(core, subtitle);
        break;
    case MPV_EVENT_PLAYBACK_RESTART:
        core.playbackRestarted = true;
        break;
    case MPV_EVENT_END_FILE: {
        const auto& end = *static_cast<const mpv_event_end_file*>(event.data);
        if (end.reason == MPV_END_FILE_REASON_ERROR) {
            fail(QStringLiteral("playback_error"), engineError(end.error));
        } else if (end.reason == MPV_END_FILE_REASON_EOF) {
            const bool naturalEnd = !core.load.isLive && core.firstFrame.confirmed();
            setPhase(QStringLiteral("ended"));
            if (naturalEnd && generation_ == core.generation)
                emit naturalEndReached(core.requestId);
        }
        return;
    }
    case MPV_EVENT_PROPERTY_CHANGE: {
        const auto& property = *static_cast<const mpv_event_property*>(event.data);
        applyProperty(QString::fromLatin1(property.name), property.format, property.data);
        break;
    }
    case MPV_EVENT_SHUTDOWN:
        fail(QStringLiteral("mpv_shutdown"), QStringLiteral("播放器意外中断，请重试播放"));
        return;
    case MPV_EVENT_QUEUE_OVERFLOW:
        fail(QStringLiteral("mpv_event_overflow"), QStringLiteral("播放器状态繁忙，请重试播放"));
        return;
    default:
        return;
    }
    if (generation_ == core.generation)
        refreshPlaybackState();
}

void MpvVideoItem::applyProperty(const QString& name, int format, const void* data)
{
    const auto stat = [this] { emit statisticsChanged(); };
    const auto refreshSeek = [this] { refreshSeekWindow(); };
    const bool flag = format == MPV_FORMAT_FLAG && *static_cast<const int*>(data);
    const double number = format == MPV_FORMAT_DOUBLE ? *static_cast<const double*>(data) : -1;
    const qint64 integer = format == MPV_FORMAT_INT64 ? *static_cast<const int64_t*>(data) : -1;
    const QString text = format == MPV_FORMAT_STRING ? QString::fromUtf8(*static_cast<char* const*>(data)) : QString();

    if (name == QStringLiteral("pause"))
        publish(paused_, flag, [this] { emit pausedChanged(); });
    else if (name == QStringLiteral("core-idle"))
        coreIdle_ = format != MPV_FORMAT_FLAG || flag;
    else if (name == QStringLiteral("idle-active"))
        idle_ = format != MPV_FORMAT_FLAG || flag;
    else if (name == QStringLiteral("paused-for-cache"))
        cachePaused_ = flag;
    else if (name == QStringLiteral("seekable"))
        publish(engineSeekable_, flag, refreshSeek);
    else if (name == QStringLiteral("time-pos") && number >= 0)
        publish(positionMs_, qMax<qint64>(0, milliseconds(number)), [this] { emit positionMsChanged(); });
    else if (name == QStringLiteral("duration")) {
        const auto generation = generation_;
        publish(durationMs_, qMax<qint64>(0, milliseconds(number)), [this] { emit durationMsChanged(); });
        if (generation == generation_)
            refreshSeekWindow();
    } else if (name == QStringLiteral("video-out-params/w"))
        publish(videoWidth_, int(qBound(qint64(0), integer, qint64(std::numeric_limits<int>::max()))), stat);
    else if (name == QStringLiteral("video-out-params/h"))
        publish(videoHeight_, int(qBound(qint64(0), integer, qint64(std::numeric_limits<int>::max()))), stat);
    else if (name == QStringLiteral("video-format"))
        publish(videoCodec_, text, stat);
    else if (name == QStringLiteral("audio-codec-name"))
        publish(audioCodec_, text, stat);
    else if (name == QStringLiteral("container-fps"))
        publish(fps_, qMax(0.0, number), stat);
    else if (name == QStringLiteral("hwdec-current"))
        publish(hwDecode_, text, stat);
    else if (name == QStringLiteral("demuxer-cache-duration"))
        publish(bufferedMs_, milliseconds(number), stat);
    else if (name == QStringLiteral("cache-buffering-state"))
        publish(cachePercent_, qBound(-1.0, number, 100.0), stat);
    else if (name == QStringLiteral("cache-speed"))
        publish(downloadSpeed_, localFile_ ? qint64(-1) : qMax<qint64>(-1, integer), stat);
    else if (name == QStringLiteral("video-bitrate"))
        publish(videoBitrate_, bitrate(number), [this] { refreshBitrate(); });
    else if (name == QStringLiteral("audio-bitrate"))
        publish(audioBitrate_, bitrate(number), [this] { refreshBitrate(); });
    else if (name == QStringLiteral("demuxer-cache-state") && core_->load.isLive) {
        const auto range = format == MPV_FORMAT_NODE ? cacheWindow(*static_cast<const mpv_node*>(data), positionMs_ / 1000.0)
                                                    : std::pair<double, double>{-1, -1};
        core_->cacheSeekStart = range.first;
        core_->cacheSeekEnd = range.second;
        refreshSeekWindow();
    } else if (name == QStringLiteral("track-list")) {
        auto tracks = format == MPV_FORMAT_NODE ? MpvTrackHelper::parse(*static_cast<const mpv_node*>(data))
                                               : MpvTrackLists{};
        if (audioTracks_ != tracks.audio || subtitleTracks_ != tracks.subtitles || videoTracks_ != tracks.video) {
            audioTracks_ = std::move(tracks.audio);
            subtitleTracks_ = std::move(tracks.subtitles);
            videoTracks_ = std::move(tracks.video);
            emit tracksChanged();
        }
    }
}

void MpvVideoItem::refreshBitrate()
{
    const qint64 total = videoBitrate_ < 0 && audioBitrate_ < 0
        ? -1 : qMax<qint64>(0, videoBitrate_) + qMax<qint64>(0, audioBitrate_);
    publish(mediaBitrate_, total, [this] { emit statisticsChanged(); });
}

void MpvVideoItem::refreshSeekWindow()
{
    const bool live = core_->load.isLive;
    const qint64 start = live ? milliseconds(core_->cacheSeekStart) : 0;
    const qint64 end = live ? milliseconds(core_->cacheSeekEnd) : durationMs_ > 0 ? durationMs_ : -1;
    const bool seekable = live ? start >= 0 && end > start : engineSeekable_;
    const qint64 nextStart = seekable ? start : -1;
    const qint64 nextEnd = seekable ? end : -1;
    if (seekable_ != seekable || seekStartMs_ != nextStart || seekEndMs_ != nextEnd) {
        seekable_ = seekable;
        seekStartMs_ = nextStart;
        seekEndMs_ = nextEnd;
        emit seekWindowChanged();
    }
}

void MpvVideoItem::refreshPlaybackState()
{
    const auto core = core_;
    if (!core || phase_ == QStringLiteral("ended") || phase_ == QStringLiteral("failed"))
        return;
    const bool running = core->fileLoaded && core->playbackRestarted && !idle_ && !coreIdle_ && !paused_ && !cachePaused_;
    const bool detectedAudioOnly = core->load.audioOnly
        || (!audioCodec_.isEmpty() && videoCodec_.isEmpty() && videoTracks_.isEmpty());
    const bool confirmed = core->firstFrame.confirm(core->requestId, running, videoWidth_ > 0 && videoHeight_ > 0,
                                                    detectedAudioOnly && !audioCodec_.isEmpty());
    if (cachePaused_)
        setPhase(QStringLiteral("buffering"));
    else if (!core->fileLoaded)
        setPhase(QStringLiteral("connecting"));
    else if (paused_)
        setPhase(QStringLiteral("paused"));
    else
        setPhase(core->firstFrame.confirmed() ? QStringLiteral("playing") : QStringLiteral("waitingFirstFrame"));

    if (confirmed && core->generation == generation_) {
        emit hasConfirmedFirstFrameChanged();
        if (core->generation == generation_)
            emit firstFrameConfirmed(core->requestId);
    }
}

void MpvVideoItem::setPhase(const QString& phase)
{
    publish(phase_, phase, [this] { emit phaseChanged(); });
}

void MpvVideoItem::fail(const QString& code, const QString& message)
{
    if (phase_ == QStringLiteral("failed"))
        return;
    const auto generation = generation_;
    const auto id = requestId_;
    if (core_ && core_->loadSubmitted)
        core_->stopAsync();
    const auto cancelled = std::exchange(captures_, {});
    error_ = message;
    setPhase(QStringLiteral("failed"));
    if (generation == generation_) {
        emit errorMessageChanged();
        if (generation == generation_)
            emit playbackFailed(id, code, message);
    }
    for (const auto& capture : cancelled)
        emit frameCaptured(capture.requestId, capture.path, capture.positionMs, false);
}

} // namespace iris::player
