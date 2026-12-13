#include "PlaybackPresenter.h"
#include "SettingsPresenter.h"
#include <QFileInfo>
#include <cmath>

namespace iris::desktop {
using Lane = CoreBridge::Lane;

PlaybackPresenter::PlaybackPresenter(CoreBridge& core, QString thumbs, SettingsPresenter& settings)
    : FeaturePresenter(core), settings_(settings), thumbs_(thumbs) {
    connect(&settings_, &SettingsPresenter::statsAlwaysOnChanged, this, &FeaturePresenter::changed);
    stats_.setInterval(1000);
    connect(&stats_, &QTimer::timeout, this, &PlaybackPresenter::sampleProxy);
    checkpoint_.setInterval(5000);
    connect(&checkpoint_, &QTimer::timeout, this, [this] {
        if (confirmed_ && engine_ && !engine_->paused())
            sendEvent("progress");
    });
}

void PlaybackPresenter::attach(QObject* object) {
    auto* engine = qobject_cast<iris::player::MpvVideoItem*>(object);
    if (!engine || engine_)
        return;
    engine_ = engine;
    connect(engine, &iris::player::MpvVideoItem::firstFrameConfirmed, this, &PlaybackPresenter::firstFrameRendered);
    connect(engine, &iris::player::MpvVideoItem::frameCaptured, this, &PlaybackPresenter::captureFinished);
    connect(engine, &iris::player::MpvVideoItem::seekWindowChanged, this, [this] {
        if (confirmed_)
            sendEvent("capabilities");
    });
    connect(engine, &iris::player::MpvVideoItem::naturalEndReached, this, [this](qulonglong id) {
        if (current(id) && confirmed_)
            sendEvent("ended");
    });
    connect(engine, &iris::player::MpvVideoItem::playbackFailed, this,
            [this](qulonglong id, const QString&, const QString& message) {
        if (!current(id))
            return;
        sendEvent("failed", {{"errorCode", "DECODE_FAILED"}});
        setError(message);
    });
    emit changed();
}

void PlaybackPresenter::refresh() {
    fetch("autoNext", "settings.get_auto_next", {}, [this](const auto& data) { autoNext_ = data.value("enabled", true).toBool(); });
    if (!settings_.hasStatsAlwaysOn()) {
        fetch("info", "settings.get", {{"key", "desktop_player_info_pinned"}}, [this](const auto& data) {
            const auto value = data.value("value").toString();
            if (!settings_.hasStatsAlwaysOn() && (value == "true" || value == "false"))
                setInfoPinned(value == "true");
        });
    }
}

void PlaybackPresenter::openLocalFile(const QUrl& fileUrl) {
    const auto localPath = fileUrl.isLocalFile() ? fileUrl.toLocalFile() : fileUrl.toString();
    const QFileInfo file(localPath);
    if (!file.isFile() || file.size() <= 0) {
        setError(tr("请选择存在且非空的本地媒体文件。"));
        return;
    }
    load({{"scene", "local"}, {"engineUri", localPath}, {"delivery", "local_file"}, {"formatHint", "auto"}},
         {{"title", file.fileName()}, {"local", true}});
}

void PlaybackPresenter::load(const QVariantMap& request, const QVariantMap& metadata) {
    if (!engine_) {
        setError(tr("播放器尚未就绪。"));
        return;
    }
    const auto uri = request.value("engineUri").toString();
    ++generation_;
    checkpoint_.stop();
    stats_.stop();
    proxySpeed_ = -1;
    statsPending_ = false;
    emit statisticsChanged();
    seq_ = 0;
    confirmed_ = false;
    if (!capture_.isEmpty())
        thumbs_.remove(capture_.value("thumbRef").toString());
    capture_.clear();
    request_ = request;
    metadata_ = metadata;
    coreId_ = request.value("requestId").toULongLong();
    if (uri.trimmed().isEmpty()) {
        const auto message = tr("播放请求缺少媒体地址。");
        engine_->reportExternalError("invalid_request", message);
        sendEvent("failed", {{"errorCode", "INVALID_INPUT"}});
        setError(message);
        return;
    }
    if (!request.value("proxyTaskId").toString().isEmpty())
        stats_.start();
    auto delivery = request.value("delivery").toString();
    if (delivery == "loopbackProxy") delivery = "loopback_proxy";
    const bool isLive = scene() == "platformLive" || scene() == "iptv";
    setError({});
    engine_->loadMedia(generation_, uri, delivery,
                       request.value("formatHint").toString(), request.value("engineHeaders").toMap(),
                       request.value("startPositionMs").toLongLong(), isLive, request.value("subtitles").toList());
    if (engine_->phase() != "failed")
        sendEvent("resolved");
}

bool PlaybackPresenter::current(qulonglong id) const { return active() && id == generation_; }
qint64 PlaybackPresenter::position() const { return engine_ ? engine_->positionMs() : 0; }

QVariantMap PlaybackPresenter::receiverFeedback() const {
    const bool receiving = engine_ && metadata_.value("receiver").toBool();
    const auto phase = receiving ? engine_->phase() : QString();
    QString state = "STOPPED";
    if (phase == "playing")
        state = "PLAYING";
    else if (phase == "paused")
        state = "PAUSED_PLAYBACK";
    else if (phase == "buffering" || phase == "connecting" || phase == "waitingFirstFrame")
        state = "TRANSITIONING";
    return {{"transportState", state}, {"uri", receiving ? request_.value("engineUri").toString() : QString()},
            {"positionMs", receiving ? qMax<qint64>(0, engine_->positionMs()) : 0},
            {"durationMs", receiving ? qMax<qint64>(0, engine_->durationMs()) : 0},
            {"hasConfirmedFirstFrame", receiving && engine_->hasConfirmedFirstFrame()}};
}

QVariantMap PlaybackPresenter::seekWindow() const {
    if (!engine_ || !engine_->seekable())
        return {};
    return {{"startMs", engine_->seekWindowStartMs()}, {"endMs", engine_->seekWindowEndMs()}};
}

void PlaybackPresenter::sampleProxy() {
    if (statsPending_ || !active())
        return;
    statsPending_ = true;
    const auto generation = generation_;
    core_.call("playback.proxy_stats", {{"taskId", request_.value("proxyTaskId")}}, this,
               [this, generation](const QVariant& data, const QString& error) {
        if (!current(generation))
            return;
        statsPending_ = false;
        const auto speed = data.toMap().value("downloadBytesPerSec");
        const auto rate = error.isEmpty() && speed.isValid() && !speed.isNull() ? speed.toLongLong() : -1;
        if (rate != proxySpeed_) {
            proxySpeed_ = rate;
            emit statisticsChanged();
        }
    });
}

void PlaybackPresenter::firstFrameRendered(qulonglong id) {
    if (!current(id) || confirmed_)
        return;
    confirmed_ = true;
    emit firstFrame(request_, metadata_);
    sendEvent("firstFrame");
    if (scene() == "vod")
        checkpoint_.start();
}

void PlaybackPresenter::sendEvent(const QString& type, const QVariantMap& extra) {
    if (!coreId_ || !engine_)
        return;
    const auto playbackScene = scene();
    if (playbackScene == "iptv" && type == "failed") {
        core_.call("playback.stop", {{"scene", playbackScene}, {"requestId", coreId_}}, this, {}, Lane::Control);
        return;
    }
    if (playbackScene != "vod")
        return;
    const auto generation = generation_;
    QVariantMap params = extra;
    params.insert("type", type);
    params.insert("requestId", coreId_);
    params.insert("seq", ++seq_);
    params.insert("positionMs", engine_->positionMs());
    if (engine_->durationMs() > 0)
        params.insert("durationMs", engine_->durationMs());
    if (!seekWindow().isEmpty())
        params.insert("seekWindow", seekWindow());
    if (request_.contains("loadToken"))
        params.insert("loadToken", request_.value("loadToken"));
    core_.call("playback.engine_event", params, this, [this, generation, type](const QVariant& response, const QString& error) {
        if (!current(generation))
            return;
        if (!error.isEmpty()) {
            if (type == "firstFrame")
                setError(error);
            return;
        }
        const auto result = response.toMap();
        if (type == "firstFrame" && !result.value("commits").toList().isEmpty()) {
            const auto commit = result.value("commits").toList().constFirst().toMap();
            if (field(commit, "checkpointId", "checkpoint_id").isValid())
                captureForCommit(commit);
            else
                findCheckpoint(generation);
        }
        const auto next = result.value("nextEpisodeTarget").toMap();
        if (autoNext_ && type == "ended" && (core_.preview() || !next.isEmpty()))
            emit nextEpisode(next);
    }, Lane::Control);
}

void PlaybackPresenter::findCheckpoint(qulonglong generation) {
    const auto key = mediaKey(metadata_);
    core_.call("library.watch_history", {{"limit", 30}}, this, [this, key, generation](const QVariant& data, const QString& error) {
        if (!current(generation) || !error.isEmpty())
            return;
        for (const auto& value : data.toMap().value("items").toList()) {
            const auto history = value.toMap();
            if (mediaKey(history) == key && field(history, "lineKey", "line_key") == metadata_.value("lineKey") &&
                field(history, "episodeKey", "episode_key") == metadata_.value("episodeKey")) {
                captureForCommit(history);
                return;
            }
        }
    }, Lane::Playback);
}

void PlaybackPresenter::captureForCommit(const QVariantMap& commit) {
    const auto checkpoint = field(commit, "checkpointId", "checkpoint_id").toString();
    if (checkpoint.isEmpty() || !capture_.isEmpty() || !engine_)
        return;
    const auto key = mediaKey(metadata_);
    const auto line = metadata_.value("lineKey").toString();
    const auto episode = metadata_.value("episodeKey").toString();
    const auto file = iris::player::HistoryThumbStore::fileName({key.value("config_id").toString(),
        key.value("site_key").toString(), key.value("item_id").toString(), line, episode, checkpoint});
    if (file.isEmpty())
        return;
    capture_ = {{"mediaKey", key}, {"lineKey", line}, {"episodeKey", episode},
                {"checkpointId", checkpoint}, {"thumbRef", file}};
    engine_->captureFrameToFile(thumbs_.pathFor(file), generation_, position());
}

void PlaybackPresenter::captureFinished(qulonglong id, const QString& path, qint64 position, bool ok) {
    if (!current(id) || capture_.isEmpty() || path != thumbs_.pathFor(capture_.value("thumbRef").toString())) {
        thumbs_.remove(QFileInfo(path).fileName());
        return;
    }
    auto binding = std::exchange(capture_, {});
    if (!ok) {
        thumbs_.remove(binding.value("thumbRef").toString());
        return;
    }
    binding.insert("thumbPositionMs", position);
    core_.call("playback.bind_thumb", binding, this, [this, binding](const QVariant& data, const QString&) {
        if (!data.toMap().value("bound").toBool())
            thumbs_.remove(binding.value("thumbRef").toString());
    }, Lane::Playback);
}

void PlaybackPresenter::flushProgress() {
    if (confirmed_)
        sendEvent("progress");
}

void PlaybackPresenter::stop() {
    if (!active())
        return;
    flushProgress();
    const QString prevScene = scene();
    const qulonglong prevCoreId = coreId_;
    checkpoint_.stop();
    stats_.stop();
    proxySpeed_ = -1;
    statsPending_ = false;
    emit statisticsChanged();
    ++generation_;
    confirmed_ = false;
    if (!capture_.isEmpty())
        thumbs_.remove(capture_.value("thumbRef").toString());
    capture_.clear();
    request_.clear();
    metadata_.clear();
    if (engine_)
        engine_->stop();
    if ((prevScene == "vod" || prevScene == "iptv") && prevCoreId != 0)
        fetch("stop", "playback.stop", {{"scene", prevScene}, {"requestId", prevCoreId}}, {}, Lane::Control);
    else
        emit changed();
}

void PlaybackPresenter::retry() {
    if (active())
        emit retryTarget(scene(), metadata_);
}

void PlaybackPresenter::setAutoNext(bool enabled) {
    fetch("autoNext", "settings.set_auto_next", {{"enabled", enabled}},
          [this](const auto& data) { autoNext_ = data.value("enabled", true).toBool(); }, Lane::Playback);
}

bool PlaybackPresenter::infoPinned() const { return settings_.statsAlwaysOn(); }

void PlaybackPresenter::setInfoPinned(bool enabled) {
    settings_.setStatsAlwaysOn(enabled);
    if (!settings_.error().isEmpty())
        setError(settings_.error());
}

void PlaybackPresenter::setDanmakuEnabled(bool enabled) {
    if (danmakuEnabled_ == enabled)
        return;
    danmakuEnabled_ = enabled;
    emit changed();
}

void PlaybackPresenter::setDanmakuFontSize(int px) {
    const int size = qBound(12, px, 32);
    if (danmakuFontSize_ == size)
        return;
    danmakuFontSize_ = size;
    emit changed();
}

void PlaybackPresenter::setDanmakuOpacity(double opacity) {
    if (std::isnan(opacity))
        return;
    const double bounded = qBound(0.2, opacity, 1.0);
    if (danmakuOpacity_ == bounded)
        return;
    danmakuOpacity_ = bounded;
    emit changed();
}

void PlaybackPresenter::switchLine(const QVariantMap& line) {
    auto episodes = line.value("episodes").toList();
    QVariantList candidates;
    for (const auto& value : episodes) {
        const auto episode = value.toMap();
        candidates.append(QVariantMap{{"episodeKey", episode.value("key")}, {"name", episode.value("name")},
            {"season", field(episode, "seasonNumber", "season_number")},
            {"episode", field(episode, "episodeNumber", "episode_number")}});
    }
    QVariantMap params{{"targetLineKey", line.value("key")}, {"targetLineName", line.value("name")},
                       {"targetEpisodes", candidates}, {"currentPositionMs", position()}};
    if (!seekWindow().isEmpty())
        params.insert("seekWindow", seekWindow());
    flushProgress();
    const auto generation = generation_;
    fetch("line", "playback.line_switch", params, [this, generation, line, episodes](const auto& result) {
        if (!current(generation))
            return;
        auto match = result.value("matchedEpisode");
        if (match.canConvert<QVariantMap>())
            match = field(match.toMap(), "episodeKey", "key");
        for (const auto& candidate : episodes) {
            if (candidate.toMap().value("key") != match)
                continue;
            emit lineSelected(line, candidate.toMap(), result);
            return;
        }
        setError(tr("请在新线路中手动选择剧集。"));
    }, Lane::Playback);
}

void PlaybackPresenter::remoteCommand(const QVariantMap& event) {
    const auto command = event.value("command").toString();
    if (command == "set_uri") {
        const auto uri = QUrl(event.value("uri").toString());
        if (!uri.isValid() || uri.host().isEmpty() || (uri.scheme() != "http" && uri.scheme() != "https")) {
            setError(tr("投屏接收仅支持 HTTP 或 HTTPS 媒体地址。"));
            return;
        }
        const auto title = event.value("title", tr("局域网投屏"));
        load({{"scene", "vod"}, {"engineUri", uri.toString(QUrl::FullyEncoded)}, {"delivery", "direct"}, {"formatHint", "auto"}},
             {{"title", title}, {"receiver", true}});
    } else if (engine_ && metadata_.value("receiver").toBool()) {
        if (command == "play") engine_->play();
        else if (command == "pause") engine_->pause();
        else if (command == "stop") stop();
        else if (command == "seek") engine_->seekTo(event.value("positionMs").toLongLong());
    }
}

void PlaybackPresenter::pauseLocal() { if (engine_) engine_->pause(); }
void PlaybackPresenter::resumeLocal(qint64 target) {
    if (engine_ && active()) {
        if (engine_->seekable() && target >= 0)
            engine_->seekTo(target);
        engine_->play();
    }
}
}
