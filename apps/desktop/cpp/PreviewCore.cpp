#include "PreviewCore.h"
#include "FeaturePresenter.h"
#include <QDateTime>
#include <QDir>
#include <QSaveFile>
#include <QUrl>
#include <algorithm>

namespace iris::desktop {
namespace {
QVariantMap response(const QString& key, const QVariant& value) { return {{key, value}}; }
const QString lightArt = QStringLiteral("qrc:/qt/qml/Irisoptic/Desktop/resources/brand/brand_icon_light_512.png");
const QString darkArt = QStringLiteral("qrc:/qt/qml/Irisoptic/Desktop/resources/brand/brand_icon_dark_512.png");

QVariantList catalogItems(bool anime) {
    const auto title = [anime](const QString& kind, const QString& id, const QString& name) {
        return QVariantMap{{"key", QVariantMap{{"provider", anime ? "bangumi" : "tmdb"}, {"kind", kind}, {"id", id}}},
                           {"title", name}, {"year", 2025}, {"rating", 8.2}, {"posterUrl", lightArt}};
    };
    return anime ? QVariantList{title("subject", "1", QStringLiteral("星河漫游")), title("subject", "2", QStringLiteral("森林邮差"))}
                 : QVariantList{title("tv", "1", QStringLiteral("岛屿来信")), title("movie", "2", QStringLiteral("黎明列车"))};
}

QVariantMap previewPerson(bool anime, const QString& kind = QStringLiteral("person")) {
    return {{"key", QVariantMap{{"provider", anime ? "bangumi" : "tmdb"}, {"kind", kind}, {"id", "3"}}},
            {"name", kind == "character" ? QStringLiteral("星野") : QStringLiteral("林青")}, {"imageUrl", lightArt},
            {"biography", kind == "character" ? QStringLiteral("驾驶邮船穿越星河的故事主角。") : QStringLiteral("参与多部离线预览作品的演员。")}};
}

QVariantMap catalogDetail(const QVariantMap& params, bool anime, const QVariantList& items) {
    const auto kind = params.value("kind").toString();
    if (kind == "person" || kind == "character") {
        const auto person = previewPerson(anime, kind);
        auto item = person;
        item["title"] = person.value("name");
        return {{"person", person}, {"item", item}, {"overview", person.value("biography")}, {"related", items}, {"appearances", items}};
    }
    const auto person = previewPerson(anime);
    QVariantMap detail{{"item", items[params.value("id").toString() == "2" ? 1 : 0]},
        {"overview", QStringLiteral("离线预览作品。可以收藏，或进入片源搜索观看样片。")}, {"related", items},
        {"credits", QVariantList{QVariantMap{{"person", person}, {"role", QStringLiteral("演员")}}}},
        {"backdropUrl", darkArt}, {"stills", QVariantList{darkArt, lightArt}}, {"airDate", "2025-04-12"}};
    if (anime) {
        QVariantMap counts;
        for (int score = 1; score <= 10; ++score)
            counts.insert(QString::number(score), score * score * 2);
        const QVariantList episodes{QVariantMap{{"id", "11"}, {"ep", 1}, {"sort", 1}, {"epType", 0},
            {"nameCn", QStringLiteral("星夜之信")}, {"airDate", "2025-04-12"}, {"duration", "24m"}},
            QVariantMap{{"id", "12"}, {"sort", 1}, {"epType", 1}, {"nameCn", QStringLiteral("星夜特辑")}}};
        detail.insert("rank", 25);
        detail.insert("ratingCounts", counts);
        detail.insert("episodes", episodes);
        detail.insert("characters", QVariantList{QVariantMap{{"person", previewPerson(true, "character")},
                      {"relation", QStringLiteral("主角")}, {"actors", QVariantList{person}}}});
    } else {
        detail.insert("trailers", QVariantList{QVariantMap{{"id", "preview"}, {"name", QStringLiteral("预告片")},
            {"site", "YouTube"}, {"key", "aqz-KE-bpKQ"}, {"kind", "Trailer"}, {"url", "https://www.youtube.com/watch?v=aqz-KE-bpKQ"}}});
    }
    return detail;
}

QVariantList matchingCatalogItems(const QVariantList& items, const QString& query, int limit) {
    QVariantList rows;
    for (const auto& item : items) {
        if (rows.size() >= limit)
            break;
        if (item.toMap().value("title").toString().contains(query.trimmed(), Qt::CaseInsensitive))
            rows.append(item);
    }
    return rows;
}

QVariantMap unifiedCatalog(const QVariantMap& params) {
    const auto query = params.value("query").toString();
    const auto limit = std::clamp(params.value("limit", 10).toInt(), 0, 20);
    const auto tmdb = matchingCatalogItems(catalogItems(false), query, limit);
    const auto bangumi = matchingCatalogItems(catalogItems(true), query, limit);
    return {{"rawQuery", query}, {"tmdb", tmdb}, {"bangumi", bangumi}, {"items", tmdb + bangumi}, {"partialErrors", QVariantList{}}};
}
QVariantMap card() {
    return {{"mediaKey", QVariantMap{{"configId", "preview"}, {"siteKey", "studio"}, {"itemId", "1"}}},
            {"title", QStringLiteral("岛屿来信")}, {"siteName", QStringLiteral("预览片库")}, {"remarks", QStringLiteral("两集")}};
}
QVariantList lines() {
    const QVariantList episodes{QVariantMap{{"key", "1"}, {"name", QStringLiteral("第 1 集")}, {"token", "1"}},
                                QVariantMap{{"key", "2"}, {"name", QStringLiteral("第 2 集")}, {"token", "2"}}};
    return {QVariantMap{{"key", "primary"}, {"name", QStringLiteral("主线路")}, {"episodes", episodes}},
            QVariantMap{{"key", "backup"}, {"name", QStringLiteral("备用线路")}, {"episodes", episodes}}};
}
QVariantMap room(const QString& platform, const QString& name) {
    return {{"key", QVariantMap{{"platform", platform}, {"roomId", "1"}}},
            {"title", name}, {"anchorName", QStringLiteral("离线节目")}, {"isLive", true}};
}
QVariantList channels(const QString& id) {
    QVariantList rows;
    for (const auto& name : {QStringLiteral("城市频道"), QStringLiteral("自然频道"), QStringLiteral("电影频道")}) {
        rows.append(QVariantMap{{"key", QVariantMap{{"sourceId", id}, {"channelId", QString::number(rows.size() + 1)},
                         {"groupName", QStringLiteral("综合")}}}, {"name", name},
                         {"lines", QVariantList{QVariantMap{{"lineId", "1"}}, QVariantMap{{"lineId", "2"}}}}});
    }
    return rows;
}
QVariantMap snapshot(const QString& id) {
    return response("snapshot", QVariantMap{{"sourceId", id}, {"channels", channels(id)}});
}
QString writeClip(const QString& cache) {
    QDir().mkpath(cache);
    const auto path = QDir(cache).filePath("preview.y4m");
    QSaveFile clip(path);
    if (!clip.open(QIODevice::WriteOnly))
        return {};
    clip.write("YUV4MPEG2 W192 H108 F15:1 Ip A1:1 C420jpeg\n");
    for (int frame = 0; frame < 150; ++frame) {
        QByteArray y(192 * 108, 0);
        for (int row = 0; row < 108; ++row) {
            for (int col = 0; col < 192; ++col)
                y[row * 192 + col] = char(35 + ((col + frame * 2) / 2 + row) % 160);
        }
        clip.write("FRAME\n");
        clip.write(y);
        clip.write(QByteArray(96 * 54, char(108 + frame % 20)));
        clip.write(QByteArray(96 * 54, char(132 + frame % 25)));
    }
    return clip.commit() ? QUrl::fromLocalFile(path).toString() : QString();
}
}

PreviewCore::PreviewCore(QString cache) : clip_(writeClip(cache)) {
    sources_.append(QVariantMap{{"sourceId", "preview-tv"}, {"name", QStringLiteral("预览电视源")}, {"enabled", true}});
}

QVariantMap PreviewCore::play(const QString& scene, const QVariantMap& params) {
    return {{"requestId", ++nextId_}, {"scene", scene}, {"engineUri", clip_}, {"delivery", "localFile"},
            {"formatHint", "y4m"}, {"startPositionMs", params.value("startPositionMs", 0)},
            {"lineKey", params.value("lineKey")}, {"episodeKey", params.value("episodeKey")}};
}

QList<QVariantMap> PreviewCore::search() {
    QMutexLocker lock(&mutex_);
    const auto id = ++nextId_;
    if (!pack_)
        return {{{"kind", "search_finished"}, {"requestId", id}, {"outcome", "empty"}}};
    return {{{"kind", "search_site_finished"}, {"requestId", id},
             {"event", QVariantMap{{"siteKey", "studio"}, {"status", "ready"}, {"items", QVariantList{card()}}}}},
            {{"kind", "search_finished"}, {"requestId", id}, {"outcome", "completed"}}};
}

QVariant PreviewCore::call(const QString& method, const QVariantMap& params, QString& error) {
    QMutexLocker lock(&mutex_);
    QVariant result;
    if (method == "core.status")
        return QVariantMap{{"coreReady", true}, {"dbMode", "memory"}, {"appVersion", "0.1.0"}, {"activePackInstalled", pack_}};
    if (method.startsWith("catalog.")) result = catalog(method, params);
    else if (method.startsWith("source_pack.") || method.startsWith("pan.")) result = source(method, params);
    else if (method.startsWith("library.") || method.startsWith("backup.")) result = library(method, params);
    else if (method.startsWith("settings.")) {
        const auto key = params.value("key").toString();
        if (method == "settings.get") return response("value", settings_.value(key));
        if (method == "settings.set") {
            settings_[key] = params.value("value");
            return response("saved", true);
        }
        if (method == "settings.set_auto_next") settings_["autoNext"] = params.value("enabled");
        return response("enabled", settings_.value("autoNext", true));
    } else if (method == "playback.engine_event") {
        const auto type = params.value("type");
        if (params.value("requestId") == pending_.value("requestId") && (type == "firstFrame" || type == "progress")) {
            pending_["positionMs"] = params.value("positionMs");
            pending_["durationMs"] = params.value("durationMs");
            if (type == "firstFrame")
                pending_["checkpointId"] = QString::number(params.value("requestId").toULongLong());
            const auto key = pending_.value("mediaKey");
            history_.erase(std::remove_if(history_.begin(), history_.end(), [&](const QVariant& row) {
                return row.toMap().value("mediaKey") == key;
            }), history_.end());
            history_.prepend(pending_);
            if (type == "firstFrame")
                return response("commits", QVariantList{pending_});
        }
        return QVariantMap();
    } else if (method == "playback.bind_thumb") {
        for (auto& row : history_) {
            auto item = row.toMap();
            if (item.value("checkpointId") == params.value("checkpointId")) {
                item["thumbRef"] = params.value("thumbRef");
                row = item;
                return response("bound", true);
            }
        }
        return response("bound", false);
    } else if (method == "playback.line_switch") {
        return QVariantMap{{"matchedEpisode", pending_.value("episodeKey")}, {"canSeek", params.contains("seekWindow")},
                           {"seekTargetMs", params.value("currentPositionMs")}};
    } else if (method == "playback.stop") return QVariantMap();
    else result = devices(method, params);
    if (!result.isValid())
        error = QStringLiteral("此功能在离线预览中不可用。");
    return result;
}

QVariant PreviewCore::catalog(const QString& method, const QVariantMap& params) {
    if (method == "catalog.get_tmdb_config") return response("configured", true);
    if (method == "catalog.get_bangumi_config") return response("hasToken", false);
    if (method == "catalog.test_tmdb") return response("ok", true);
    if (method.startsWith("catalog.set_") || method == "catalog.clear_tmdb_credentials") return response("saved", true);
    if (method == "catalog.unified_search") return unifiedCatalog(params);
    const bool anime = method.contains("bangumi") || params.value("mode") == "bangumi";
    const auto items = catalogItems(anime);
    if (method == "catalog.suggest_titles") return response("suggestions", items);
    if (method == "catalog.bangumi_detail_core") {
        auto detail = catalogDetail(params, true, items);
        detail.insert("cached", true);
        detail.insert("complete", true);
        return detail;
    }
    if (method == "catalog.bangumi_detail_section") {
        const auto section = params.value("section").toString();
        const auto detail = catalogDetail(params, true, items);
        QVariantMap result{{"section", section}};
        if (section == "related" || section == "subjects") {
            result.insert("related", detail.value("related"));
            if (section == "related")
                result.insert("relatedSubjects", detail.value("relatedSubjects", detail.value("related")));
            else {
                result.insert("subjects", detail.value("subjects", detail.value("related")));
                result.insert("appearances", detail.value("appearances", QVariantList{}));
            }
        } else {
            result.insert(section, detail.value(section, QVariantList{}));
        }
        return result;
    }
    if (method.endsWith("_detail")) return catalogDetail(params, anime, items);
    if (method == "catalog.tmdb_search" || method == "catalog.bangumi_search") {
        const auto query = params.value(anime ? "keyword" : "query").toString();
        const auto rows = matchingCatalogItems(items, query, params.value("limit", 20).toInt());
        return QVariantMap{{"items", rows}, {"total", rows.size()}, {"totalPages", rows.isEmpty() ? 0 : 1}};
    }
    if (method == "catalog.bangumi_browse") {
        const auto season = params.value("season").toString();
        const auto rows = season.isEmpty() || season == "Q2" ? items : QVariantList{};
        return QVariantMap{{"items", rows}, {"total", rows.size()}};
    }
    if (method == "catalog.bangumi_calendar") {
        QVariantList days;
        for (int day = 1; day <= 7; ++day)
            days.append(QVariantMap{{"weekday", day}, {"items", items}});
        return QVariantMap{{"todayWeekday", 1}, {"days", days}};
    }
    if (method.endsWith("_home") || method.endsWith("_discover") || method.endsWith("_browse") || method.endsWith("_search"))
        return response("items", items);
    return {};
}

QVariant PreviewCore::source(const QString& method, const QVariantMap& params) {
    if (method == "source_pack.uninstall") pack_ = false;
    if (method == "source_pack.install_fixture" || method == "source_pack.install_or_update" || method == "source_pack.rollback") pack_ = true;
    if (method == "source_pack.status" || method == "source_pack.install_fixture" || method == "source_pack.install_or_update" ||
        method == "source_pack.rollback" || method == "source_pack.uninstall" || method == "source_pack.check_update") {
        const QVariantList sites{QVariantMap{{"siteKey", "studio"}, {"name", QStringLiteral("预览片库")}, {"enabled", true}}};
        const QVariantMap statusMap{{"installed", pack_}, {"configId", "preview"}, {"name", QStringLiteral("离线样例包")},
                                    {"version", "1.0"}, {"siteCount", 1}, {"sites", sites}};
        if (method == "source_pack.check_update")
            return QVariantMap{{"status", statusMap}, {"unchanged304", true}, {"updated", false}};
        return statusMap;
    }
    if (method == "source_pack.set_site_enabled") return response("saved", true);
    if (method == "source_pack.site_detail") return response("detail", QVariantMap{{"card", card()}, {"lines", lines()}});
    if (method == "source_pack.resolve_episode") {
        pending_ = params;
        auto request = play("vod", params);
        pending_["requestId"] = request.value("requestId");
        return QVariantMap{{"outcome", "media"}, {"playRequest", request}};
    }
    if (method == "pan.capabilities") {
        QVariantList pans;
        for (const auto& pan : {"quark", "uc", "aliyun", "baidu", "115", "189", "123", "139", "xunlei"})
            pans.append(QVariantMap{{"panId", pan}, {"name", pan}});
        return response("capabilities", pans);
    }
    if (method == "pan.accounts") return response("accounts", QVariantList());
    if (method == "pan.open_auth") {
        const auto provider = params.value("panId");
        const auto hint = QStringLiteral("离线预览支持扫码或填写示例凭据。");
        const QVariantList methods{
            QVariantMap{{"id", "provider_qr"}, {"name", QStringLiteral("扫码登录")},
                        {"label", QStringLiteral("扫码登录")}, {"description", hint}},
            QVariantMap{{"id", "manual"}, {"name", QStringLiteral("手动填写凭据")},
                        {"label", QStringLiteral("手动填写凭据")}, {"description", hint}}};
        return QVariantMap{{"requestId", "preview"}, {"panId", provider}, {"providerName", provider},
                           {"webLoginUrl", "https://example.com/"}, {"manualHint", hint},
                           {"purpose", params.value("entry")}, {"accountState", "missing"}, {"methods", methods}};
    }
    if (method == "pan.start_auth") {
        const bool qr = params.value("methodId") == "provider_qr";
        const QVariantList fields{QVariantMap{{"key", "token"}, {"label", "Token"}, {"secret", true}, {"required", true}}};
        const auto challenge = qr ? QVariantMap{{"type", "qr"}, {"scanUrl", "https://example.com/preview-pan"}}
                                  : QVariantMap{{"type", "manual"}, {"fields", fields}};
        return QVariantMap{{"authAttemptId", "preview"}, {"state", "awaitingUser"}, {"challenge", challenge},
                           {"expiresAtMs", QDateTime::currentMSecsSinceEpoch() + 120000}, {"retryAfterMs", 2000}};
    }
    if (method == "pan.advance_auth") return response("state", "authorized");
    if (method == "pan.cancel_auth") return response("cancelled", true);
    return {};
}

QVariant PreviewCore::library(const QString& method, const QVariantMap& params) {
    if (method == "library.continue_watching" || method == "library.watch_history") {
        QVariantList rows;
        for (const auto& item : history_) {
            if (method == "library.watch_history" || item.toMap().value("historyScope") == params.value("scope"))
                rows.append(item);
        }
        return response("items", rows);
    }
    if (method == "library.clear_watch_history") {
        history_.clear();
        return response("cleared", true);
    }
    if (method == "library.add_search_history") return response("saved", true);
    if (method == "backup.export") return QVariantMap{{"catalog", catalogFavorites_}, {"sources", sourceFavorites_}, {"history", history_}};
    if (method == "backup.restore") {
        const auto payload = params.value("payload").toMap();
        if (params.value("overwriteExisting").toBool()) { catalogFavorites_.clear(); sourceFavorites_.clear(); history_.clear(); }
        catalogFavorites_.append(payload.value("catalog").toList());
        sourceFavorites_.append(payload.value("sources").toList());
        history_.append(payload.value("history").toList());
        return response("restored", true);
    }
    auto& rows = method.contains("catalog") ? catalogFavorites_ : method == "library.remove_watch_history" ? history_ : sourceFavorites_;
    if (method.startsWith("library.list_")) {
        const auto provider = params.value("provider").toString();
        if (method != "library.list_catalog_favorites" || provider.isEmpty())
            return response("items", rows);
        QVariantList filtered;
        for (const auto& row : rows) {
            if (row.toMap().value("key").toMap().value("provider") == provider)
                filtered.append(row);
        }
        return response("items", filtered);
    }
    const QString key = params.contains("key") ? "key" : "mediaKey";
    rows.erase(std::remove_if(rows.begin(), rows.end(), [&](const QVariant& row) {
        return row.toMap().value(key) == params.value(key);
    }), rows.end());
    const bool desired = params.value("desired").toBool();
    if (desired) rows.prepend(params);
    return response("favorited", desired);
}

QVariant PreviewCore::devices(const QString& method, const QVariantMap& params) {
    if (method == "live.recommended" || method == "live.category_rooms") {
        QVariantList rooms;
        const auto platform = params.value("platform").toString();
        if (platform.isEmpty() || platform == "bilibili") rooms.append(room("bilibili", QStringLiteral("手作工作台")));
        if (platform.isEmpty() || platform == "huya") rooms.append(room("huya", QStringLiteral("周末游戏场")));
        if (platform.isEmpty() || platform == "douyu") rooms.append(room("douyu", QStringLiteral("城市窗景")));
        return response("rooms", rooms);
    }
    if (method == "live.categories") return response("categories", QVariantList{QVariantMap{{"id", "all"}, {"name", QStringLiteral("推荐")}}});
    if (method == "live.enter_room") return QVariantMap{{"playRequest", play("platformLive", {})}, {"danmakuGeneration", nextId_}};
    if (method == "live.stop_room") return response("stopped", true);
    static const QString accountKey = QStringLiteral("previewBilibiliAccount");
    static const QString sessionKey = QStringLiteral("previewBilibiliSession");
    if (method == "live.start_qr_login") {
        const auto session = QString::number(++nextId_);
        settings_[sessionKey] = session;
        return QVariantMap{{"platform", "bilibili"}, {"sessionId", session},
                           {"qrUrl", "https://example.com/preview-bilibili"},
                           {"expiresAtMs", QDateTime::currentMSecsSinceEpoch() + 120000}};
    }
    if (method == "live.poll_qr_login") {
        if (params.value("sessionId") != settings_.value(sessionKey))
            return response("state", "expired");
        settings_.remove(sessionKey);
        const auto name = QStringLiteral("预览账号");
        const QVariantMap account{{"platform", "bilibili"}, {"accountRef", "preview"},
                                  {"displayName", name}, {"authenticated", true}};
        settings_[accountKey] = account;
        return QVariantMap{{"state", "confirmed"}, {"nickname", name}, {"accountSummary", account}};
    }
    if (method == "live.cancel_qr_login") {
        if (params.value("sessionId") == settings_.value(sessionKey))
            settings_.remove(sessionKey);
        return response("cancelled", true);
    }
    if (method == "live.accounts") {
        const auto account = settings_.value(accountKey);
        return response("accounts", account.isValid() ? QVariantList{account} : QVariantList());
    }
    if (method == "live.clear_account") {
        settings_.remove(accountKey);
        return response("cleared", true);
    }
    if (method == "iptv.list_sources") return response("sources", sources_);
    if (method == "iptv.get_snapshot" || method == "iptv.refresh_source") return snapshot(params.value("sourceId").toString());
    if (method == "iptv.add_source") {
        const auto id = QString::number(++nextId_);
        QVariantMap source{{"sourceId", id}, {"name", params.value("name")}, {"enabled", true}};
        sources_.append(source);
        auto result = snapshot(id);
        result.insert("source", source);
        return result;
    }
    if (method == "iptv.remove_source") {
        sources_.erase(std::remove_if(sources_.begin(), sources_.end(), [&](const QVariant& row) {
            return row.toMap().value("sourceId") == params.value("sourceId");
        }), sources_.end());
        return response("removed", true);
    }
    if (method == "iptv.select_channel") return response("playRequest", play("iptv", {}));
    if (method == "iptv.get_epg") return QVariantMap{{"current", response("title", QStringLiteral("城市纪事"))},
                                                    {"next", response("title", QStringLiteral("世界风景"))}};
    if (method == "iptv.get_last_channel") return response("record", lastChannel_);
    if (method == "iptv.confirm_first_frame") {
        lastChannel_ = params;
        return response("committed", true);
    }
    if (method == "cast.discover") return response("devices", QVariantList());
    return {};
}
}
