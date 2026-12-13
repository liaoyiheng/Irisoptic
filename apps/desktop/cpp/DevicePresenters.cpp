#include "DevicePresenters.h"
#include "LoginQr.h"
#include <algorithm>

namespace iris::desktop {
using Lane = CoreBridge::Lane;
namespace {
const QStringList plazaPlatforms{"bilibili", "huya", "douyu"};
}

LivePresenter::LivePresenter(CoreBridge& core) : FeaturePresenter(core) {
    poll_.setInterval(2000);
    connect(&poll_, &QTimer::timeout, this, &LivePresenter::pollQr);
    connect(&core, &CoreBridge::eventReceived, this, [this](const auto& event) {
        if (event.value("kind") != "live_danmaku")
            return;
        const auto items = event.value("items").toList();
        const auto id = event.value("generation");
        if (id != generation_) {
            if (!generation_.isValid()) {
                earlyDanmaku_.clear();
                earlyDanmaku_.insert(id.toULongLong(), items.mid(std::max<qsizetype>(0, items.size() - 12)));
            }
            return;
        }
        danmaku_.append(items);
        while (danmaku_.size() > 12)
            danmaku_.removeFirst();
        emit danmakuChanged();
    });
}

void LivePresenter::browse(const QString& platform) {
    const bool retainRooms = platform.isEmpty() && platform_.isEmpty();
    platform_ = platform;
    if (!retainRooms) {
        rooms_.clear();
        ++roomsRevision_;
    }
    categories_.clear();
    if (platform.isEmpty()) {
        loadPlaza(retainRooms);
        invalidate("categories");
        return;
    }
    platformRooms_.clear();
    platformErrors_.clear();
    const QVariantMap params{{"platform", platform}};
    loadRooms("live.recommended", params, false);
    fetch("categories", "live.categories", params, [this](const auto& data) { categories_ = data.value("categories").toList(); });
}

void LivePresenter::loadPlaza(bool retainRooms) {
    const auto generation = ++roomsGeneration_;
    platformRooms_.clear();
    platformErrors_.clear();
    if (retainRooms) {
        for (const auto& room : rooms_) {
            const auto platform = room.toMap().value("key").toMap().value("platform").toString();
            platformRooms_[platform].append(room);
        }
    }
    loadingPlatforms_ = plazaPlatforms;
    roomsBusy_ = true;
    setError({});
    for (const auto& platform : plazaPlatforms) {
        core_.call("live.recommended", {{"platform", platform}}, this,
                   [this, generation, platform](const auto& response, const auto& error) {
            if (generation != roomsGeneration_)
                return;
            const auto data = response.toMap();
            const auto failures = data.value("platformErrors").toMap();
            if (error.isEmpty() && failures.isEmpty()) {
                platformRooms_[platform] = data.value("rooms").toList();
            } else {
                platformErrors_[platform] = error.isEmpty() ? failures.value(platform).toMap().value("message").toString() : error;
            }
            mergePlatformRooms();
            loadingPlatforms_.removeOne(platform);
            roomsBusy_ = !loadingPlatforms_.isEmpty();
            if (roomsBusy_ || platformErrors_.isEmpty())
                emit changed();
            else if (platformErrors_.size() < plazaPlatforms.size())
                setError(tr("部分平台房间暂时无法载入。"));
            else
                setError(tr("全部平台房间暂时无法载入。"));
        });
    }
}

void LivePresenter::mergePlatformRooms() {
    rooms_.clear();
    QSet<QString> keys;
    for (const auto& platform : plazaPlatforms) {
        const auto rows = platformRooms_.value(platform);
        for (const auto& room : rows) {
            const auto key = room.toMap().value("key").toMap();
            const auto id = key.value("platform").toString() + ':' + field(key, "roomId", "room_id").toString();
            if (keys.contains(id))
                continue;
            keys.insert(id);
            rooms_.append(room);
        }
    }
    ++roomsRevision_;
}

void LivePresenter::category(const QString& categoryId, int page) {
    loadRooms("live.category_rooms", {{"platform", platform_}, {"categoryId", categoryId}, {"page", page}}, page > 1);
}

void LivePresenter::loadRooms(const QString& method, const QVariantMap& params, bool append) {
    const auto generation = ++roomsGeneration_;
    loadingPlatforms_ = platform_.isEmpty() ? QStringList{} : QStringList{platform_};
    roomsBusy_ = true;
    setError({});
    core_.call(method, params, this, [this, generation, append](const auto& response, const auto& error) {
        if (generation != roomsGeneration_)
            return;
        loadingPlatforms_.clear();
        roomsBusy_ = false;
        if (!error.isEmpty()) {
            setError(error);
            return;
        }
        const auto data = response.toMap();
        if (!append)
            rooms_.clear();
        rooms_.append(data.value("rooms").toList());
        ++roomsRevision_;
        if (data.value("platformErrors").toMap().isEmpty())
            emit changed();
        else
            setError(tr("部分平台房间暂时无法载入。"));
    });
}

void LivePresenter::stopGeneration(const QVariant& generation) {
    if (generation.isValid() && !generation.isNull())
        core_.call("live.stop_room", {{"generation", generation}}, this, {}, Lane::Control);
}

void LivePresenter::leave() {
    ++roomSelection_;
    stopGeneration(generation_);
    generation_.clear();
    earlyDanmaku_.clear();
    danmaku_.clear();
    activeRoom_.clear();
    activeQualities_.clear();
    fallbackRequests_.clear();
    activeMetadata_.clear();
    emit stopRequested();
    emit danmakuChanged();
    emit changed();
}

void LivePresenter::enter(const QVariantMap& room, const QString& quality) {
    leave();
    const auto selection = roomSelection_;
    const auto key = room.value("key").toMap();
    const auto platform = key.value("platform");
    QVariantMap params{{"platform", platform}, {"roomId", field(key, "roomId", "room_id")}};
    if (!quality.isEmpty())
        params.insert("qualityId", quality);
    setError({});
    core_.call("live.enter_room", params, this, [this, room, quality, selection](const QVariant& response, const QString& error) {
        const auto data = response.toMap();
        if (selection != roomSelection_) {
            stopGeneration(data.value("danmakuGeneration"));
            return;
        }
        const auto qualityError = data.value("qualityError").toMap().value("message").toString();
        if (!error.isEmpty()) {
            stopGeneration(data.value("danmakuGeneration"));
            setError(error);
            return;
        }
        generation_ = data.value("danmakuGeneration");
        const auto request = data.value("playRequest").toMap();
        const auto detail = data.value("room").toMap();
        activeRoom_ = room;
        activeQualities_ = detail.value("qualities").toList();
        fallbackRequests_ = data.value("fallbackPlayRequests").toList();
        activeMetadata_ = {{"title", room.value("title")}, {"anchor", room.value("anchorName")},
                           {"room", room}, {"qualities", activeQualities_}, {"lineName", quality}};
        if (!request.isEmpty())
            emit playRequested(request, activeMetadata_);
        const auto early = earlyDanmaku_.take(generation_.toULongLong());
        if (!early.isEmpty()) {
            danmaku_ = early;
            emit danmakuChanged();
        }
        setError(!qualityError.isEmpty() ? qualityError : request.isEmpty() ? tr("房间暂无可播放的媒体。") : QString());
    }, Lane::Playback);
}

bool LivePresenter::tryNextStream() {
    if (fallbackRequests_.isEmpty())
        return false;
    emit playRequested(fallbackRequests_.takeFirst().toMap(), activeMetadata_);
    return true;
}

void LivePresenter::refreshAccounts() {
    fetch("accounts", "live.accounts", {}, [this](const auto& data) { accounts_ = data.value("accounts").toList(); });
}

void LivePresenter::clearAccount(const QString& platform) {
    fetch("accountMutation", "live.clear_account", {{"platform", platform}}, [this](const auto&) { refreshAccounts(); });
}

void LivePresenter::startQr() {
    cancelQr();
    const auto generation = qrGeneration_;
    setError({});
    core_.call("live.start_qr_login", {{"platform", "bilibili"}}, this,
               [this, generation](const auto& response, const auto& error) {
        const auto data = response.toMap();
        if (generation != qrGeneration_) {
            const auto session = data.value("sessionId");
            if (!session.isNull())
                core_.call("live.cancel_qr_login", {{"platform", "bilibili"}, {"sessionId", session}}, this, {});
            return;
        }
        qr_ = data;
        if (!error.isEmpty()) {
            qr_.insert("state", "failed");
            setError(error);
            return;
        }
        const auto image = loginQrImage(field(data, "qrUrl", "url").toString());
        qr_.insert("qrImage", image);
        qr_.insert("state", image.isEmpty() ? "failed" : "waitingScan");
        if (image.isEmpty()) {
            setError(tr("无法生成哔哩哔哩登录二维码，请刷新重试。"));
            return;
        }
        poll_.start();
        emit changed();
    });
}

void LivePresenter::pollQr() {
    if (polling_ || qr_.value("sessionId").isNull())
        return;
    const auto session = qr_.value("sessionId");
    const auto generation = qrGeneration_;
    polling_ = true;
    core_.call("live.poll_qr_login", {{"platform", "bilibili"}, {"sessionId", session}}, this,
               [this, generation](const QVariant& response, const QString& error) {
        if (generation != qrGeneration_)
            return;
        polling_ = false;
        if (!error.isEmpty()) {
            poll_.stop();
            qr_.insert("state", "failed");
            setError(error);
            return;
        }
        const auto result = response.toMap();
        const auto state = result.value("state").toString();
        qr_.insert("state", state);
        const bool succeeded = state == "success" || state == "confirmed" || state == "authenticated";
        if (succeeded || state == "expired" || state == "failed") poll_.stop();
        if (succeeded) {
            qr_.remove("sessionId");
            const auto account = result.value("accountSummary").toMap();
            if (!account.isEmpty())
                accounts_ = {account};
            refreshAccounts();
            emit qrLoginSucceeded();
        }
        emit changed();
    });
}

void LivePresenter::cancelQr() {
    poll_.stop();
    polling_ = false;
    ++qrGeneration_;
    const auto session = qr_.value("sessionId");
    qr_.clear();
    if (!session.isNull())
        core_.call("live.cancel_qr_login", {{"platform", "bilibili"}, {"sessionId", session}}, this, {});
    emit changed();
}

void IptvPresenter::start() {
    fetch("sources", "iptv.list_sources", {}, [this](const auto& data) {
        sources_ = data.value("sources").toList();
        if (sourceId_.isEmpty() && !sources_.isEmpty())
            source(sources_.constFirst().toMap().value("sourceId").toString());
    });
}

void IptvPresenter::add(const QString& name, const QString& url, const QString& epgUrl) {
    QVariantMap params{{"name", name.trimmed()}, {"url", url.trimmed()}};
    if (!epgUrl.trimmed().isEmpty())
        params.insert("epgUrl", epgUrl.trimmed());
    fetch("sourceChanges", "iptv.add_source", params, [this](const auto& data) {
        setSourceId(data.value("source").toMap().value("sourceId").toString());
        snapshot(data);
        start();
    });
}

void IptvPresenter::remove(const QString& id) {
    fetch("sourceChanges", "iptv.remove_source", {{"sourceId", id}}, [this, id](const auto&) {
        refreshing_.remove(id);
        sourceErrors_.remove(id);
        if (id == sourceId_)
            setSourceId({});
        start();
    });
}

void IptvPresenter::setSourceId(const QString& id) {
    if (sourceId_ == id)
        return;
    sourceId_ = id;
    channels_.clear();
    epg_.clear();
    channelIndex_ = -1;
    sourceLoaded_ = false;
    ++channelsRevision_;
    invalidate("snapshot");
    invalidate("selection");
    invalidate("epg");
}

void IptvPresenter::source(const QString& id) {
    if (id.isEmpty())
        return;
    setSourceId(id);
    if (refreshing_.contains(id))
        return;
    sourceLoaded_ = false;
    fetch("snapshot", "iptv.get_snapshot", {{"sourceId", id}}, [this, id](const auto& data) {
        if (data.value("snapshot").toMap().isEmpty())
            refresh(id);
        else
            snapshot(data);
    });
}

void IptvPresenter::refresh(const QString& targetSourceId) {
    const auto id = targetSourceId.isEmpty() ? sourceId_ : targetSourceId;
    if (id.isEmpty())
        return;
    const auto generation = ++refreshGeneration_;
    refreshing_.insert(id, generation);
    if (id == sourceId_) {
        invalidate("snapshot");
        setError({});
    } else {
        emit changed();
    }
    core_.call("iptv.refresh_source", {{"sourceId", id}}, this,
               [this, id, generation](const QVariant& response, const QString& error) {
        if (refreshing_.value(id) != generation)
            return;
        refreshing_.remove(id);
        const auto result = response.toMap();
        auto message = error.isEmpty() ? result.value("error").toMap().value("message").toString() : error;
        if (message.isEmpty() && !result.value("refreshed", true).toBool())
            message = tr("无法刷新电视源。");
        if (message.isEmpty())
            sourceErrors_.remove(id);
        else
            sourceErrors_.insert(id, message);
        if (id == sourceId_ && message.isEmpty())
            snapshot(result);
        if (id == sourceId_ && !message.isEmpty())
            setError(message);
        else
            emit changed();
    });
}

void IptvPresenter::snapshot(const QVariantMap& result) {
    const auto oldKey = channelIndex_ >= 0 && channelIndex_ < channels_.size() ?
        channels_.at(channelIndex_).toMap().value("key") : QVariant();
    const auto value = result.value("snapshot").toMap();
    if (!value.isEmpty()) {
        const auto channels = value.value("channels").toList();
        if (channels_ != channels) {
            channels_ = channels;
            ++channelsRevision_;
        }
        const auto row = std::find_if(channels_.cbegin(), channels_.cend(), [&oldKey](const QVariant& channel) {
            return channel.toMap().value("key") == oldKey;
        });
        channelIndex_ = row == channels_.cend() ? -1 : int(row - channels_.cbegin());
    }
    sourceLoaded_ = true;
    const auto error = result.value("error").toMap().value("message").toString();
    if (!error.isEmpty())
        setError(error);
    maybeRestore();
}

void IptvPresenter::select(int index, int line) {
    if (index < 0 || index >= channels_.size())
        return;
    const auto channel = channels_[index].toMap();
    const auto key = channel.value("key").toMap();
    QVariantMap params{{"sourceId", sourceId_}, {"channelId", field(key, "channelId", "channel_id")},
          {"groupName", field(key, "groupName", "group_name")}, {"lineIndex", line}};
    channelIndex_ = index;
    last_.clear();
    invalidate("lastChannel");
    epg_.clear();
    fetch("epg", "iptv.get_epg", params, [this](const auto& data) { epg_ = data; });
    fetch("selection", "iptv.select_channel", params, [this, params, channel](const auto& data) mutable {
        const auto request = data.value("playRequest").toMap();
        params.insert("title", channel.value("name"));
        params.insert("channelName", channel.value("name"));
        params.insert("lines", channel.value("lines"));
        params.insert("lineName", tr("线路 %1").arg(params.value("lineIndex").toInt() + 1));
        if (!request.isEmpty())
            emit playRequested(request, params);
    }, Lane::Control);
}

void IptvPresenter::selectByNumber(int number) {
    if (number <= 0)
        return;
    const auto row = std::find_if(channels_.cbegin(), channels_.cend(), [number](const QVariant& channel) {
        return channel.toMap().value("number").toInt() == number;
    });
    select(row == channels_.cend() ? number - 1 : int(row - channels_.cbegin()), 0);
}

void IptvPresenter::leave() {
    last_.clear();
    invalidate("lastChannel");
    invalidate("selection");
}

void IptvPresenter::step(int delta) {
    if (channels_.isEmpty() || delta == 0)
        return;
    const int length = int(channels_.size());
    select(channelIndex_ < 0 ? (delta < 0 ? length - 1 : 0) : (channelIndex_ + delta + length) % length, 0);
}

void IptvPresenter::restore() {
    fetch("lastChannel", "iptv.get_last_channel", {}, [this](const auto& data) {
        last_ = data.value("record").toMap();
        const auto key = last_.value("key", last_).toMap();
        const auto id = field(key, "sourceId", "source_id").toString();
        if (id.isEmpty())
            return;
        if (id != sourceId_)
            source(id);
        else
            maybeRestore();
    });
}

void IptvPresenter::maybeRestore() {
    if (!sourceLoaded_ || last_.isEmpty())
        return;
    const auto last = std::exchange(last_, {});
    const auto savedKey = last.value("key", last).toMap();
    const auto id = field(savedKey, "channelId", "channel_id");
    const auto group = field(savedKey, "groupName", "group_name");
    for (int index = 0; index < channels_.size(); ++index) {
        const auto channel = channels_.at(index).toMap();
        const auto key = channel.value("key").toMap();
        if (id != field(key, "channelId", "channel_id") || group != field(key, "groupName", "group_name"))
            continue;
        const auto lines = channel.value("lines").toList();
        for (int line = 0; line < lines.size(); ++line) {
            if (lines.at(line).toMap().value("lineId") == last.value("lineId")) {
                select(index, line);
                return;
            }
        }
        select(index, 0);
        return;
    }
    setError(tr("上次频道已不在当前节目表中。"));
}

void IptvPresenter::confirm(const QVariantMap& request, const QVariantMap& metadata) {
    if (request.value("scene") != "iptv")
        return;
    fetch("confirmation", "iptv.confirm_first_frame", {{"requestId", request.value("requestId")},
          {"sourceId", metadata.value("sourceId")}, {"groupName", metadata.value("groupName")},
          {"channelId", metadata.value("channelId")}, {"channelName", metadata.value("channelName")},
          {"lineIndex", metadata.value("lineIndex")}}, {}, Lane::Playback);
}

}
