#include "BrowsePresenters.h"
#include "LoginQr.h"
#include <algorithm>

namespace iris::desktop {
SourceSearchPresenter::SourceSearchPresenter(CoreBridge& core) : FeaturePresenter(core) {
    panPoll_.setSingleShot(true);
    connect(&panPoll_, &QTimer::timeout, this, &SourceSearchPresenter::pollAuth);
    connect(&core, &CoreBridge::eventReceived, this, [this](const QVariantMap& event) {
        if (event.value("collection") == "source_favorites")
            refreshFavorites();
    });
    refreshFavorites();
}
void SourceSearchPresenter::refresh() { fetch("pack", "source_pack.status", {}, [this](const auto& result) { pack_ = result; }); }
void SourceSearchPresenter::startupRefreshAndCheck() {
    core_.call("source_pack.status", {}, this, [this](const auto& response, const auto& error) {
        if (!error.isEmpty()) return;
        pack_ = response.toMap();
        emit changed();
        if (startupUpdateChecked_ || !pack_.value("installed").toBool() || !pack_.value("canCheckUpdate").toBool()) return;
        startupUpdateChecked_ = true;
        checkUpdate(true);
    });
}
void SourceSearchPresenter::checkUpdate(bool silent) {
    if (!silent) return changePack("source_pack.check_update", tr("点播源包已更新。"));
    core_.call("source_pack.check_update", {}, this, [this](const auto& response, const auto& error) {
        if (!error.isEmpty()) return;
        const auto result = response.toMap();
        pack_ = result.value("status").toMap();
        if (!result.value("unchanged304").toBool()) notice_ = tr("点播源包已自动更新。");
        emit changed();
    });
}
void SourceSearchPresenter::changePack(const QString& method, const QString& notice, const QVariantMap& params) {
    cancel();
    notice_.clear();
    fetch("pack", method, params, [this, notice](const auto& result) {
        notice_ = result.value("unchanged304").toBool() ? tr("当前已是最新版本。") : notice;
        if (result.contains("status")) pack_ = result.value("status").toMap();
        else refresh();
    });
}
void SourceSearchPresenter::install(const QString& subscription) {
    if (!subscription.trimmed().isEmpty())
        changePack("source_pack.install_or_update", tr("点播源包已更新。"), {{"subscriptionUrl", subscription.trimmed()}});
}
void SourceSearchPresenter::rollback() { changePack("source_pack.rollback", tr("点播源包已回滚。")); }
void SourceSearchPresenter::installFixture() { changePack("source_pack.install_fixture", tr("离线样例源包已安装。")); }
void SourceSearchPresenter::uninstall() { changePack("source_pack.uninstall", tr("点播源包已卸载。")); }
void SourceSearchPresenter::setSiteEnabled(const QString& siteKey, bool enabled) {
    fetch("siteSettings", "source_pack.set_site_enabled", {{"siteKey", siteKey}, {"enabled", enabled},
          {"configId", field(pack_, "configId", "config_id")}}, [this](const auto&) { refresh(); });
}
void SourceSearchPresenter::search(const QString& query, const QString& scope) {
    cancel();
    const auto keyword = query.trimmed();
    if (keyword.isEmpty())
        return;
    scope_ = scope;
    searchId_.clear();
    resetDetail();
    cancelSelection();
    invalidate("suggestions");
    suggestions_.clear();
    hits_.clear();
    siteResults_.clear();
    outcome_.clear();
    searching_ = true;
    catalogSearching_ = true;
    catalogPendingCount_ = 2;
    const auto generation = catalogSearchGeneration_;
    setError({});
    fetch("searchHistory", "library.add_search_history", {{"keyword", keyword}});
    core_.call("catalog.tmdb_search", {{"query", keyword}, {"scope", "multi"}, {"page", 1}}, this,
               [this, generation](const auto& data, const auto& error) {
        acceptCatalog(tmdbCatalogHits_, data, error, generation);
    });
    core_.call("catalog.bangumi_search", {{"keyword", keyword}, {"offset", 0}, {"limit", 8}}, this,
               [this, generation](const auto& data, const auto& error) {
        acceptCatalog(bangumiCatalogHits_, data, error, generation);
    });
    core_.search({{"query", keyword}}, this, [this](const auto& data, const auto& error) {
        const auto event = data.toMap();
        if (event.contains("requestId"))
            searchId_ = event.value("requestId");
        if (!error.isEmpty() || event.value("kind") == "search_finished") {
            searching_ = false;
            outcome_ = event.value("outcome").toString();
            setError(error);
            emit searchFinished(outcome_);
        } else if (event.value("kind") == "search_site_finished") {
            acceptSite(event.value("event").toMap());
        }
    });
}
void SourceSearchPresenter::acceptCatalog(QVariantList& source, const QVariant& response, const QString& error, quint64 generation) {
    if (generation != catalogSearchGeneration_)
        return;
    source = error.isEmpty() ? response.toMap().value("items").toList() : QVariantList{};
    catalogHits_.clear();
    QSet<QString> keys;
    for (const auto* hits : {&tmdbCatalogHits_, &bangumiCatalogHits_}) {
        for (const auto& item : *hits) {
            if (catalogHits_.size() >= 16)
                break;
            const auto key = item.toMap().value("key").toMap();
            const auto id = QStringLiteral("%1:%2:%3").arg(key.value("provider").toString(), key.value("kind").toString(), key.value("id").toString());
            if (keys.contains(id))
                continue;
            keys.insert(id);
            catalogHits_.append(item);
        }
    }
    catalogSearching_ = --catalogPendingCount_ > 0;
    emit changed();
}
void SourceSearchPresenter::acceptSite(const QVariantMap& event) {
    const auto site = event.value("siteKey");
    siteResults_.erase(std::remove_if(siteResults_.begin(), siteResults_.end(), [&](const QVariant& old) {
        return old.toMap().value("siteKey") == site;
    }), siteResults_.end());
    hits_.erase(std::remove_if(hits_.begin(), hits_.end(), [&](const QVariant& old) {
        return mediaKey(old.toMap()).value("site_key") == site;
    }), hits_.end());
    siteResults_.append(event);
    hits_.append(event.value("items").toList());
    emit changed();
    emit siteFinished(event);
}
void SourceSearchPresenter::cancel() {
    core_.cancelSearch();
    ++catalogSearchGeneration_;
    catalogHits_.clear();
    tmdbCatalogHits_.clear();
    bangumiCatalogHits_.clear();
    catalogSearching_ = false;
    catalogPendingCount_ = 0;
    searching_ = false;
    invalidate("retrySite");
}
void SourceSearchPresenter::retrySite(const QString& siteKey) {
    fetch("retrySite", "source_pack.retry_site_search", {{"requestId", searchId_}, {"siteKey", siteKey}},
          [this](const auto& result) { acceptSite(result.value("event").toMap()); });
}
void SourceSearchPresenter::leave() {
    cancel();
    resetDetail();
    invalidate("suggestions");
    cancelSelection();
}
void SourceSearchPresenter::cancelSelection() {
    ++resolveGeneration_;
    resolving_ = false;
    pendingEpisode_.clear();
    files_.clear();
    cancelAuth();
}
void SourceSearchPresenter::suggest(const QString& prefix) {
    suggestions_.clear();
    invalidate("suggestions");
    if (!prefix.trimmed().isEmpty()) {
        fetch("suggestions", "catalog.suggest_titles", {{"mode", "sources"}, {"prefix", prefix}, {"limit", 7}},
              [this](const auto& data) { suggestions_ = data.value("suggestions").toList(); });
    }
}
void SourceSearchPresenter::resetDetail() {
    ++detailGeneration_;
    detailBusy_ = false;
    detailError_.clear();
    detailCard_.clear();
    detail_.clear();
    shareAuth_.clear();
}
void SourceSearchPresenter::open(QVariantMap card, const QString& scope) {
    scope_ = scope;
    resetDetail();
    const auto generation = detailGeneration_;
    const auto key = mediaKey(card);
    detailCard_ = std::move(card);
    detailBusy_ = true;
    cancelSelection();
    core_.call("source_pack.site_detail", {{"mediaKey", key}}, this, [this, generation](const auto& response, const auto& error) {
        if (generation != detailGeneration_)
            return;
        const auto result = response.toMap();
        detailBusy_ = false;
        detail_ = result.value("detail").toMap();
        shareAuth_ = result.value("authRequirement").toMap();
        detailError_ = error;
        if (detailError_.isEmpty() && detail_.value("card").toMap().isEmpty())
            detailError_ = tr("片源未返回有效详情，请重试。");
        emit changed();
    });
}
void SourceSearchPresenter::retryDetail() {
    if (!detailBusy_ && !detailCard_.isEmpty()) open(detailCard_, scope_);
}
QVariantMap SourceSearchPresenter::episodeParams(const QVariantMap& line, const QVariantMap& episode, qint64 position) const {
    const auto card = detail_.value("card").toMap();
    const auto title = card.value("title").toString().trimmed().isEmpty() ? detailCard_.value("title").toString() : card.value("title").toString();
    const auto cardPoster = field(card, "posterUrl", "poster_url").toString();
    const auto posterUrl = cardPoster.isEmpty() ? field(detailCard_, "posterUrl", "poster_url").toString() : cardPoster;
    QVariantMap params{{"mediaKey", mediaKey(card)}, {"lineKey", line.value("key").toString()}, {"lineName", line.value("name")},
                       {"episodeKey", episode.value("key")}, {"episodeName", episode.value("name")},
                       {"episodeToken", episode.value("token")}, {"title", title},
                       {"posterUrl", posterUrl}, {"historyScope", scope_}};
    if (position >= 0)
        params.insert("startPositionMs", position);
    return params;
}
void SourceSearchPresenter::play(const QVariantMap& line, const QVariantMap& episode, qint64 position) { resolve(episodeParams(line, episode, position)); }
void SourceSearchPresenter::acceptLine(const QVariantMap& line, const QVariantMap& episode, const QVariantMap& response) {
    if (response.value("outcome").isValid()) {
        pendingEpisode_ = episodeParams(line, episode, response.value("seekTargetMs").toLongLong());
        acceptResolution(response);
    } else {
        play(line, episode, response.value("seekTargetMs").toLongLong());
    }
}
void SourceSearchPresenter::playTarget(const QVariantMap& target) {
    scope_ = target.value("historyScope", scope_).toString();
    resolve(target);
}
void SourceSearchPresenter::resume(const QVariantMap& history) {
    resetDetail();
    cancelSelection();
    scope_ = field(history, "historyScope", "history_scope").toString();
    if (scope_.isEmpty())
        scope_ = "drama";
    detailCard_ = history;
    detailBusy_ = true;
    const auto generation = detailGeneration_;
    setError({});
    core_.call("source_pack.site_detail", {{"mediaKey", mediaKey(history)}}, this,
               [this, history, generation](const auto& data, const auto& error) {
        if (generation != detailGeneration_)
            return;
        detailBusy_ = false;
        detailError_ = error;
        if (!error.isEmpty()) {
            emit changed();
            return;
        }
        detail_ = data.toMap().value("detail").toMap();
        for (const auto& lineValue : detail_.value("lines").toList()) {
            const auto line = lineValue.toMap();
            if (line.value("key") != field(history, "lineKey", "line_key"))
                continue;
            for (const auto& episodeValue : line.value("episodes").toList()) {
                const auto episode = episodeValue.toMap();
                if (episode.value("key") == field(history, "episodeKey", "episode_key")) {
                    play(line, episode, field(history, "positionMs", "position_ms").toLongLong());
                    return;
                }
            }
        }
        detailError_ = tr("原线路或剧集已不可用，请重新选集。");
        setError(detailError_);
    });
}
void SourceSearchPresenter::resolve(const QVariantMap& params) {
    const auto generation = ++resolveGeneration_;
    resolving_ = true;
    cancelAuth();
    pendingEpisode_ = params;
    files_.clear();
    setError({});
    emit resolvingEpisode();
    core_.call("source_pack.resolve_episode", params, this, [this, generation](const auto& data, const auto& error) {
        if (generation != resolveGeneration_)
            return;
        resolving_ = false;
        if (error.isEmpty())
            acceptResolution(data.toMap());
        else
            setError(error);
        emit changed();
    }, CoreBridge::Lane::Playback);
}
void SourceSearchPresenter::acceptResolution(const QVariantMap& result) {
    const auto outcome = result.value("outcome").toString();
    if (outcome == "media") {
        requestPlay(result);
    } else if (outcome == "needsAuth") {
        offerAuth(result.value("authRequirement").toMap(), "playback");
    } else if (outcome == "fileChoices") {
        files_ = result.value("files").toList();
        emit fileSelectionRequested();
    } else if (outcome == "needsParser") {
        auto message = tr("当前线路需要外部解析器，请切换其他线路。");
        const auto url = result.value("parserUrl").toString();
        if (!url.isEmpty())
            message += QStringLiteral("\n") + url;
        setError(message);
    } else {
        setError(result.value("error").toMap().value("message", tr("无法解析此集，请选择其他线路。")).toString());
    }
}
void SourceSearchPresenter::requestPlay(const QVariantMap& result) {
    auto request = result.value("playRequest").toMap();
    if (request.isEmpty())
        return;
    const auto metadata = std::exchange(pendingEpisode_, {});
    if (result.contains("loadToken"))
        request.insert("loadToken", result.value("loadToken"));
    emit playRequested(request, metadata);
}
void SourceSearchPresenter::chooseFile(const QVariantMap& file) {
    if (!file.value("playRequest").toMap().isEmpty()) {
        requestPlay(file);
        return;
    }
    auto id = file.value("fileId").toString();
    if (id.isEmpty())
        id = file.value("file_id").toString();
    if (id.isEmpty())
        id = file.value("id").toString();
    if (pendingEpisode_.isEmpty() || id.isEmpty()) {
        setError(tr("无法识别此文件，请重新选集。"));
        return;
    }
    auto params = pendingEpisode_;
    params["fileId"] = id;
    resolve(params);
}
void SourceSearchPresenter::offerAuth(const QVariantMap& requirement, const QString& entry) {
    const auto pending = pendingEpisode_;
    cancelAuth();
    pendingEpisode_ = pending;
    fetch("auth", "pan.open_auth", {{"entry", entry}, {"panId", field(requirement, "panId", "pan")},
          {"requirementId", field(requirement, "requirementId", "id")}}, [this](const auto& result) {
        auth_ = result;
        emit changed();
        emit authenticationRequested();
    });
}
void SourceSearchPresenter::openAuth(const QString& panId) {
    pendingEpisode_.clear();
    offerAuth({{"panId", panId}}, "settings");
}
void SourceSearchPresenter::authorizeShare() {
    if (!shareAuth_.isEmpty()) offerAuth(shareAuth_, "playback");
}
void SourceSearchPresenter::startAuth(const QString& methodId) {
    if (methodId.isEmpty() || !auth_.value("requestId").isValid())
        return;
    stopAuthPolling();
    for (const auto* key : {"authAttemptId", "challenge", "state", "qrImage", "qrError", "qrScanUrl", "retryAfterMs", "expiresAtMs"})
        auth_.remove(key);
    auth_.insert("methodId", methodId);
    fetch("auth", "pan.start_auth", {{"requestId", auth_.value("requestId")}, {"methodId", methodId}},
          [this](const auto& result) { acceptAuth(result); });
}
void SourceSearchPresenter::advanceAuth(const QVariantMap& input) {
    if (panPolling_ || !auth_.value("authAttemptId").isValid())
        return;
    stopAuthPolling();
    fetch("auth", "pan.advance_auth", {{"authAttemptId", auth_.value("authAttemptId")}, {"input", input}},
          [this](const auto& result) { acceptAuth(result); }, CoreBridge::Lane::Playback);
}
void SourceSearchPresenter::acceptAuth(const QVariantMap& result) {
    for (auto it = result.cbegin(); it != result.cend(); ++it)
        auth_.insert(it.key(), it.value());
    const auto challenge = auth_.value("challenge").toMap();
    const auto type = challenge.value("type").toString();
    const bool qrLike = type == "qr" || type == "device";
    const auto scanUrl = field(challenge, "scanUrl", "verificationUri").toString();
    const auto state = auth_.value("state").toString();
    if (qrLike && !scanUrl.isEmpty() && scanUrl != auth_.value("qrScanUrl").toString()) {
        auth_.insert("qrScanUrl", scanUrl);
        const auto image = loginQrImage(scanUrl);
        auth_.insert("qrImage", image);
        auth_.insert("qrError", image.isEmpty() ? tr("二维码内容过长，请改用浏览器或手动填写") : QString());
    }
    if (qrLike && (state == "awaitingUser" || state == "awaitingConfirmation"))
        panPoll_.start(qMax(1, auth_.value("retryAfterMs").isNull() ? 2000 : auth_.value("retryAfterMs").toInt()));
    else
        stopAuthPolling();
    const auto continuation = result.value("continuationResult");
    if (state == "authorized")
        emit authorizationFinished();
    if (state == "authorized" && !result.value("playRequest").toMap().isEmpty()) {
        requestPlay(result);
    } else if (continuation == "select_episode" || (state == "authorized" && !result.value("files").toList().isEmpty())) {
        const auto detail = result.value("detail").toMap();
        files_ = result.value("files").toList();
        if (!detail.isEmpty()) {
            detail_ = detail;
            shareAuth_.clear();
        }
        if (!files_.isEmpty())
            emit fileSelectionRequested();
        else
            pendingEpisode_.clear();
    } else if (continuation == "stale" || continuation == "resolved") {
        pendingEpisode_.clear();
        setError(tr("授权已完成，请重新选择原集。"));
    } else if (continuation == "retryable_failure") {
        setError(tr("续接失败，可重试原操作。"));
    }
}
void SourceSearchPresenter::pollAuth() {
    const auto id = auth_.value("authAttemptId");
    if (panPolling_ || id.isNull())
        return;
    panPolling_ = true;
    const auto generation = authGeneration_;
    core_.call("pan.advance_auth", {{"authAttemptId", id}, {"input", QVariantMap{{"type", "poll"}}}}, this,
               [this, generation](const auto& data, const auto& error) {
        if (generation != authGeneration_)
            return;
        panPolling_ = false;
        if (error.isEmpty()) {
            acceptAuth(data.toMap());
            emit changed();
        } else {
            setError(error);
        }
    }, CoreBridge::Lane::Playback);
}
void SourceSearchPresenter::stopAuthPolling() {
    panPoll_.stop();
    panPolling_ = false;
    ++authGeneration_;
}
void SourceSearchPresenter::cancelAuth() {
    stopAuthPolling();
    const auto id = auth_.value("authAttemptId");
    const auto previousState = auth_.value("state");
    invalidate("auth");
    auth_.clear();
    if (previousState != "authorized") pendingEpisode_.clear();
    if (id.isValid() && !id.isNull() && previousState != "authorized")
        fetch("cancelAuth", "pan.cancel_auth", {{"authAttemptId", id}});
    emit changed();
}
}
