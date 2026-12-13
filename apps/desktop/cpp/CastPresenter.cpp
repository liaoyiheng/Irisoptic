#include "DevicePresenters.h"
#include "PlaybackPresenter.h"
#include <QSysInfo>

namespace iris::desktop {
using Lane = CoreBridge::Lane;

CastPresenter::CastPresenter(CoreBridge& core, PlaybackPresenter& playback)
    : FeaturePresenter(core), playback_(playback) {
    connect(&playback, &FeaturePresenter::changed, this, [this] {
        syncReceiverFeedback();
        emit changed();
    });
    receiverFeedback_.setInterval(2000);
    connect(&receiverFeedback_, &QTimer::timeout, this, &CastPresenter::publishReceiverFeedback);
    feedback_.setInterval(2000);
    connect(&feedback_, &QTimer::timeout, this, [this] {
        if (!busy())
            fetch("cast", "cast.status", {}, [this](const auto& result) { updateState(result); });
    });
    connect(&core, &CoreBridge::eventReceived, this, &CastPresenter::handleIncomingCommand);
}

void CastPresenter::handleIncomingCommand(const QVariantMap& event) {
    if (event.value("kind") != "lan_cast_command" || !receiver_.value("running").toBool())
        return;
    const auto command = event.value("command").toString();
    const auto generation = field(event, "commandGeneration", "commandId");
    if ((command != "set_uri" && !playback_.metadata().value("receiver").toBool()) ||
        generation.toULongLong() < receiverGeneration_.toULongLong())
        return;
    receiverGeneration_ = generation;
    if (command == "set_uri") {
        incomingSender_ = event.value("senderName").toString();
        if (incomingSender_.isEmpty()) incomingSender_ = event.value("deviceName").toString();
        if (incomingSender_.isEmpty()) incomingSender_ = tr("局域网设备");
    } else if (command == "stop") {
        incomingSender_.clear();
    }
    playback_.remoteCommand(event);
    if (command == "set_uri")
        emit receivedMedia();
    if (command == "set_uri" || command == "stop")
        emit changed();
}

bool CastPresenter::canCast() const {
    return target_.isEmpty() && playback_.active() && !playback_.metadata().value("receiver").toBool() &&
           (playback_.scene() == "vod" || playback_.scene() == "iptv");
}

void CastPresenter::discover() {
    fetch("discover", "cast.discover", {{"timeoutMs", 2500}}, [this](const auto& data) { devices_ = data.value("devices").toList(); });
}

void CastPresenter::updateState(const QVariantMap& result) {
    const auto state = result.value("castState");
    state_ = state.toString();
    if (state_.isEmpty())
        state_ = state.toMap().value("state", "idle").toString();
    const auto position = field(result, "positionMs", "remotePositionMs");
    remotePosition_ = !position.isNull() && position.isValid() ? position.toLongLong() : -1;
    bool hasDuration = false;
    const auto duration = field(result, "durationMs", "remoteDurationMs").toLongLong(&hasDuration);
    if (hasDuration)
        remoteDuration_ = duration;
    if (result.contains("supportsProgressReport") && !result.value("supportsProgressReport").toBool())
        supportsProgressReport_ = false;
    if (state_ == "idle") {
        feedback_.stop();
        target_.clear();
        castRequest_.clear();
        castTitle_.clear();
        castSubtitle_.clear();
        castScene_.clear();
        remotePosition_ = remoteDuration_ = -1;
        canSeek_ = false;
        supportsProgressReport_ = true;
    } else if (playback_.request() == castRequest_ && (state_ == "playing" || state_ == "paused")) {
        playback_.pauseLocal();
    }
}

void CastPresenter::start(const QVariantMap& device) {
    if (!canCast())
        return;
    supportsProgressReport_ = true;
    const auto request = playback_.request();
    const auto metadata = playback_.metadata();
    const auto scene = playback_.scene();
    const auto format = request.value("formatHint").toString();
    const QString mime = format == "hls" ? "application/vnd.apple.mpegurl" :
                         format == "mpegts" ? "video/mp2t" : "video/mp4";
    fetch("cast", "cast.start", {{"deviceId", device.value("id")}, {"scene", scene},
          {"mediaUri", request.value("engineUri")}, {"headers", request.value("engineHeaders")}, {"mimeType", mime},
          {"title", metadata.value("title")}, {"startPositionMs", playback_.position()}},
          [this, device, request, metadata, scene](const auto& data) {
        castRequest_ = request;
        target_ = device.value("name").toString();
        canSeek_ = device.value("supportsSeek").toBool();
        castTitle_ = metadata.value("title").toString();
        castSubtitle_ = field(metadata, "subtitle", "episodeName").toString();
        castScene_ = scene;
        remoteDuration_ = -1;
        updateState(data);
        if (!target_.isEmpty()) feedback_.start();
    }, Lane::Playback);
}

void CastPresenter::control(const QString& action, qint64 position) {
    fetch("cast", "cast.control", {{"action", action}, {"positionMs", position}}, [this, action](const auto& data) {
        const bool samePlayback = !castRequest_.isEmpty() && playback_.request() == castRequest_;
        updateState(data);
        if (action == "transfer_back" && samePlayback)
            playback_.resumeLocal(data.value("resumeLocalPositionMs", -1).toLongLong());
        if (action == "stop" && samePlayback)
            playback_.stop();
        if (action == "stop" || action == "transfer_back")
            castRequest_.clear();
    }, Lane::Playback);
}

void CastPresenter::setReceiver(bool running) {
    fetch("receiver", running ? "lan.start_receiver" : "lan.stop_receiver",
          running ? QVariantMap{{"deviceName", "Irisoptic · " + QSysInfo::machineHostName()}} : QVariantMap(),
          [this, running](const auto& data) {
        receiver_ = data;
        if (!running) {
            receiverGeneration_.clear();
            stopIncomingPlayback();
        }
        syncReceiverFeedback();
    });
}

void CastPresenter::syncReceiverFeedback() {
    const bool running = receiver_.value("running").toBool();
    if (running && playback_.metadata().value("receiver").toBool()) {
        if (!receiverFeedback_.isActive())
            receiverFeedback_.start();
    } else if (receiverFeedback_.isActive()) {
        receiverFeedback_.stop();
        if (running)
            publishReceiverFeedback();
    }
}

void CastPresenter::publishReceiverFeedback() {
    if (receiverFeedbackPending_ || receiverGeneration_.isNull())
        return;
    auto params = playback_.receiverFeedback();
    params.insert("commandGeneration", receiverGeneration_);
    receiverFeedbackPending_ = true;
    core_.call("lan.publish_receiver_feedback", params, this, [this](const auto&, const auto&) {
        receiverFeedbackPending_ = false;
    }, Lane::Control);
}

void CastPresenter::stopIncomingPlayback() {
    const bool hadSender = !incomingSender_.isEmpty();
    incomingSender_.clear();
    if (playback_.metadata().value("receiver").toBool())
        playback_.stop();
    else if (hadSender)
        emit changed();
}
}
