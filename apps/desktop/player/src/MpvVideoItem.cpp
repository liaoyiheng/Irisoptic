#include <iris/player/MpvVideoItem.h>
#include <iris/player/MpvRenderer.h>

#include "MpvCore.h"

#include <QFileInfo>
#include <QQuickWindow>
#include <QStringList>
#include <QUrl>
#include <QtQml/qqml.h>

#include <cmath>
#include <utility>

namespace iris::player {

MpvVideoItem::MpvVideoItem(QQuickItem* parent)
    : QQuickFramebufferObject(parent), mailbox_(std::make_shared<MpvMailbox>(this))
{
}

MpvVideoItem::~MpvVideoItem()
{
    mailbox_->close();
    retireCore();
}

void MpvVideoItem::registerQmlTypes()
{
    QQuickWindow::setGraphicsApi(QSGRendererInterface::OpenGL);
    static const int type = qmlRegisterType<MpvVideoItem>("Irisoptic.Player", 1, 0, "MpvVideoItem");
    Q_UNUSED(type);
}

QQuickFramebufferObject::Renderer* MpvVideoItem::createRenderer() const
{
    return new MpvRenderer;
}

bool MpvVideoItem::hasConfirmedFirstFrame() const
{
    return core_ && core_->firstFrame.confirmed();
}

void MpvVideoItem::retireCore()
{
    if (core_) {
        core_->detach();
        core_.reset();
    }
}

void MpvVideoItem::resetState(qulonglong id, const QString& phase, bool localFile)
{
    const auto cancelled = std::exchange(captures_, {});
    requestId_ = id;
    phase_ = phase;
    paused_ = pauseRequested_ = cachePaused_ = seekable_ = engineSeekable_ = false;
    coreIdle_ = idle_ = true;
    localFile_ = localFile;
    positionMs_ = durationMs_ = 0;
    videoWidth_ = videoHeight_ = 0;
    videoCodec_.clear();
    audioCodec_.clear();
    hwDecode_.clear();
    fps_ = 0;
    seekStartMs_ = seekEndMs_ = bufferedMs_ = downloadSpeed_ = mediaBitrate_ = videoBitrate_ = audioBitrate_ = -1;
    cachePercent_ = -1;
    audioTracks_.clear();
    subtitleTracks_.clear();
    videoTracks_.clear();
    error_.clear();
    update();

    emit requestIdChanged();
    emit phaseChanged();
    emit pausedChanged();
    emit hasConfirmedFirstFrameChanged();
    emit positionMsChanged();
    emit durationMsChanged();
    emit seekWindowChanged();
    emit statisticsChanged();
    emit tracksChanged();
    emit errorMessageChanged();
    for (const auto& capture : cancelled)
        emit frameCaptured(capture.requestId, capture.path, capture.positionMs, false);
}

void MpvVideoItem::loadMedia(qulonglong id, const QString& uri, const QString& deliveryMode,
                            const QString& formatHint, const QVariantMap& headers, qint64 startPositionMs,
                            bool isLive, const QVariantList& subtitles)
{
    const auto generation = ++generation_;
    retireCore();
    const QUrl url(uri);
    const bool windowsDrive = uri.size() >= 3 && uri.at(1) == QLatin1Char(':')
        && (uri.at(2) == QLatin1Char('/') || uri.at(2) == QLatin1Char('\\'));
    const bool localFile = !uri.isEmpty() && (url.isLocalFile() || url.scheme().isEmpty() || windowsDrive);
    resetState(id, QStringLiteral("connecting"), localFile);
    if (generation != generation_)
        return;
    if (uri.trimmed().isEmpty() || uri.contains(QChar::Null)) {
        fail(QStringLiteral("invalid_media"), QStringLiteral("播放地址为空或格式无效，请切换线路重试"));
        return;
    }

    const QString format = formatHint.trimmed().toLower();
    const QString mediaPath = windowsDrive || url.scheme().isEmpty() ? uri : url.path();
    static const QStringList audioExtensions{
        QStringLiteral("mp3"), QStringLiteral("flac"), QStringLiteral("aac"), QStringLiteral("m4a"),
        QStringLiteral("ogg"), QStringLiteral("opus"), QStringLiteral("wav"), QStringLiteral("wma"),
    };
    const bool audioOnly = format == QStringLiteral("audio") || format.startsWith(QStringLiteral("audio/"))
        || ((format.isEmpty() || format == QStringLiteral("auto"))
            && audioExtensions.contains(QFileInfo(mediaPath).suffix(), Qt::CaseInsensitive));
    const bool loopback = deliveryMode == QStringLiteral("loopback_proxy");
    if (!audioOnly && QQuickWindow::graphicsApi() != QSGRendererInterface::OpenGL) {
        fail(QStringLiteral("render_backend"), QStringLiteral("视频渲染环境未就绪，请重启应用后重试"));
        return;
    }
    MpvLoad load{playerUri(uri), format, loopback ? QVariantMap{} : headers,
                 startPositionMs, isLive, audioOnly, subtitles};
    auto core = std::make_shared<MpvCore>(generation, id, std::move(load), mailbox_);
    const int status = core->initialize();
    if (status < 0) {
        fail(QStringLiteral("mpv_initialize"), engineError(status));
        return;
    }
    core_ = std::move(core);
    core_->setString("speed", QByteArray::number(speed_));
    core_->setString("volume", QByteArray::number(volume_));
    core_->setFlag("mute", muted_);
    applyAspectRatio(aspect_);
    core_->setFlag("pause", pauseRequested_);
    core_->observe();
    if (audioOnly)
        onRendererReady(generation, 0);
    else
        update();
}

void MpvVideoItem::onRendererReady(qulonglong generation, int error)
{
    if (!core_ || core_->generation != generation || phase_ == QStringLiteral("failed"))
        return;
    if (error < 0) {
        fail(QStringLiteral("render_backend"), engineError(error));
        return;
    }
    if (core_->loadSubmitted)
        return;
    // mpv updates the playlist synchronously and opens the media in the background.
    const int status = core_->command({"loadfile", core_->load.uri.toUtf8(), "replace"});
    if (status < 0) {
        fail(QStringLiteral("load_failed"), engineError(status));
        return;
    }
    core_->loadSubmitted = true;
}

void MpvVideoItem::onRenderedFrame(qulonglong generation)
{
    if (core_ && core_->generation == generation) {
        core_->firstFrame.rendered(core_->requestId);
        refreshPlaybackState();
    }
}

void MpvVideoItem::stop()
{
    ++generation_;
    retireCore();
    resetState(requestId_ + 1, QStringLiteral("idle"), false);
}

void MpvVideoItem::reportExternalError(const QString& code, const QString& message)
{
    const auto generation = ++generation_;
    retireCore();
    resetState(requestId_, QStringLiteral("idle"), false);
    if (generation == generation_)
        fail(code, message);
}

void MpvVideoItem::play() { setPaused(false); }
void MpvVideoItem::pause() { setPaused(true); }
void MpvVideoItem::togglePause() { setPaused(!pauseRequested_); }

void MpvVideoItem::setPaused(bool paused)
{
    pauseRequested_ = paused;
    if (core_)
        core_->setFlag("pause", paused);
}

void MpvVideoItem::seekTo(qint64 position)
{
    if (!core_ || !seekable_)
        return;
    position = qMax(seekStartMs_, position);
    if (seekEndMs_ >= seekStartMs_)
        position = qMin(seekEndMs_, position);
    core_->command({"seek", QByteArray::number(position / 1000.0, 'f', 3), "absolute+exact"});
}

void MpvVideoItem::setSpeed(double speed)
{
    if (!std::isfinite(speed) || speed <= 0)
        return;
    const auto bounded = qBound(0.01, speed, 100.0);
    if (speed_ == bounded)
        return;
    speed_ = bounded;
    if (core_)
        core_->setString("speed", QByteArray::number(speed_));
    emit speedChanged();
}

void MpvVideoItem::setVolume(int volume)
{
    const auto bounded = qBound(0, volume, 100);
    if (volume_ == bounded)
        return;
    volume_ = bounded;
    if (core_)
        core_->setString("volume", QByteArray::number(volume_));
    emit volumeChanged();
}

void MpvVideoItem::setMuted(bool muted)
{
    if (muted_ == muted)
        return;
    muted_ = muted;
    if (core_)
        core_->setFlag("mute", muted_);
    emit mutedChanged();
}

void MpvVideoItem::setAspectRatio(const QString& aspect)
{
    const auto input = aspect.trimmed();
    const auto setting = input.isEmpty() || input == QStringLiteral("auto") ? QStringLiteral("-1") : input;
    if (aspect_ == setting || !applyAspectRatio(setting))
        return;
    aspect_ = setting;
    emit aspectRatioChanged();
}

bool MpvVideoItem::applyAspectRatio(const QString& aspect)
{
    if (!core_)
        return true;
    const bool fill = aspect == QStringLiteral("fill");
    const bool useSourceAspect = fill || aspect == QStringLiteral("-1");
    const auto override = useSourceAspect ? QByteArray("no") : aspect.toUtf8();
    if (core_->setString("video-aspect-override", override) < 0)
        return false;
    return core_->setString("panscan", fill ? "1.0" : "0.0") >= 0;
}

void MpvVideoItem::selectAudioTrack(int id) { selectTrack("aid", id); }
void MpvVideoItem::selectSubtitleTrack(int id) { selectTrack("sid", id); }
void MpvVideoItem::selectVideoTrack(int id) { selectTrack("vid", id); }

void MpvVideoItem::selectTrack(const char* property, int id)
{
    if (core_)
        core_->setString(property, id < 0 ? QByteArray("auto") : id == 0 ? QByteArray("no") : QByteArray::number(id));
}

void MpvVideoItem::addExternalSubtitle(const QString& uri, const QString& title)
{
    if (core_ && core_->fileLoaded && !uri.isEmpty())
        core_->command({"sub-add", playerUri(uri).toUtf8(), "select", title.toUtf8()});
}

void MpvVideoItem::captureFrameToFile(const QString& outputPath, qulonglong id, qint64 position)
{
    if (!core_ || id != requestId_ || !hasConfirmedFirstFrame() || !core_->firstFrame.hasRendered()
        || phase_ == QStringLiteral("failed") || phase_ == QStringLiteral("ended") || outputPath.isEmpty()) {
        emit frameCaptured(id, outputPath, position, false);
        return;
    }
    const auto token = nextCapture_++;
    const int result = core_->command({"screenshot-raw", "video"}, token);
    if (result < 0) {
        emit frameCaptured(id, outputPath, position, false);
        return;
    }
    captures_.insert(token, {id, outputPath, position});
}

} // namespace iris::player
