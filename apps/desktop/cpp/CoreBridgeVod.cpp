#include "CoreBridgeInternal.h"
#include "HeadlessSniffer.h"

#include <QMetaObject>

extern "C" {
char *iris_bridge_demo_resolve_play_json(
    BridgeHandle *handle,
    const char *site_key,
    const char *item_id,
    const char *episode_key,
    const char *line_key,
    const char *test_url
);
char *iris_bridge_site_home_json(BridgeHandle *handle, const char *site_key);
char *iris_bridge_site_list_json(
    BridgeHandle *handle,
    const char *site_key,
    const char *category_id,
    const char *filters_json,
    uint32_t page
);
char *iris_bridge_site_detail_json(BridgeHandle *handle, const char *site_key, const char *item_id);
char *iris_bridge_resolve_episode_json(
    BridgeHandle *handle,
    const char *site_key,
    const char *item_id,
    const char *line_key,
    const char *ep_key,
    const char *ep_name,
    const char *ep_token
);

using IrisSiteSearchCallback = void (*)(void *user_data, const char *item_json);
char *iris_desktop_get_tmdb_config(BridgeHandle *handle);
char *iris_desktop_set_tmdb_config(BridgeHandle *handle, const char *config_json_utf8);
char *iris_desktop_test_tmdb_connection(BridgeHandle *handle, const char *config_json_utf8);
char *iris_desktop_tmdb_home_feed(BridgeHandle *handle);
char *iris_desktop_tmdb_detail(BridgeHandle *handle, const char *media_type_utf8, uint64_t tmdb_id);
char *iris_desktop_tmdb_season_detail(BridgeHandle *handle, uint64_t series_id, uint32_t season_number);
char *iris_desktop_tmdb_collection_detail(BridgeHandle *handle, uint64_t collection_id);
char *iris_desktop_list_search_history(BridgeHandle *handle, uint32_t limit);
char *iris_desktop_clear_search_history(BridgeHandle *handle);
char *iris_desktop_search_active_sites_stream(
    BridgeHandle *handle,
    const char *keyword_utf8,
    int64_t now_ms,
    IrisSiteSearchCallback on_site_cb,
    void *user_data
);
char *iris_desktop_probe_play_lines(void *handle, const char *lines_json_utf8, uint32_t max_lines);
char *iris_desktop_fetch_danmaku(
    void *handle,
    const char *title_utf8,
    const char *episode_name_utf8,
    const char *year_utf8,
    const char *direct_url_utf8
);
}

namespace {
struct StreamSearchCtx {
    CoreBridge *bridge;
    QPointer<CoreBridge> target;
    const std::atomic<uint64_t> *searchGen;
    uint64_t gen;
};
} // namespace

extern "C" void irisDesktopSiteSearchCallback(void *userData, const char *itemJson)
{
    if (!userData || !itemJson) {
        return;
    }
    auto *ctx = static_cast<StreamSearchCtx *>(userData);
    if (ctx->searchGen->load(std::memory_order_relaxed) != ctx->gen) {
        return;
    }
    const QString jsonCopy = QString::fromUtf8(itemJson);
    const QPointer<CoreBridge> target = ctx->target;
    const std::atomic<uint64_t> *searchGen = ctx->searchGen;
    const uint64_t itemGen = ctx->gen;
    QMetaObject::invokeMethod(
        ctx->bridge,
        [target, searchGen, itemGen, jsonCopy]() {
            if (!target || searchGen->load(std::memory_order_relaxed) != itemGen) {
                return;
            }
            QJsonParseError pe;
            const QJsonDocument doc = QJsonDocument::fromJson(jsonCopy.toUtf8(), &pe);
            if (pe.error != QJsonParseError::NoError || !doc.isObject()) {
                return;
            }
            QVariantMap entry = doc.object().toVariantMap();
            entry.insert(QStringLiteral("searchId"), QVariant::fromValue(static_cast<qulonglong>(itemGen)));
            emit target->searchSiteUpdated(entry);
        },
        Qt::QueuedConnection);
}

QVariantMap CoreBridge::resolveDemoPlay(const QString &url)
{
    if (!m_handle) {
        const QString err = QStringLiteral("Rust bridge is not initialized");
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    const QByteArray urlUtf8 = url.trimmed().toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeRustString(iris_bridge_demo_resolve_play_json(
                m_handle, "demo_site", "demo_item", "ep_1", "line_1", urlUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    const QJsonObject playReq = obj.value(QStringLiteral("play_request")).toObject();
    QString userAgent;
    QString referer;
    for (const QJsonValue &entryVal : playReq.value(QStringLiteral("headers")).toArray()) {
        const QJsonObject entry = entryVal.toObject();
        const QString hName = entry.value(QStringLiteral("name")).toString();
        if (hName.compare(QStringLiteral("User-Agent"), Qt::CaseInsensitive) == 0) {
            userAgent = entry.value(QStringLiteral("value")).toString();
        } else if (hName.compare(QStringLiteral("Referer"), Qt::CaseInsensitive) == 0) {
            referer = entry.value(QStringLiteral("value")).toString();
        }
    }
    setLastError(QString());
    return {
        {QStringLiteral("ok"), true},
        {QStringLiteral("url"), playReq.value(QStringLiteral("url")).toString()},
        {QStringLiteral("userAgent"), userAgent},
        {QStringLiteral("referer"), referer},
        {QStringLiteral("formatHint"), playReq.value(QStringLiteral("format_hint")).toString()},
        {QStringLiteral("requestGeneration"), playReq.value(QStringLiteral("request_generation")).toVariant()},
        {QStringLiteral("play_request"), playReq.toVariantMap()}
    };
}

void CoreBridge::loadSiteHomeAsync(const QString &siteKey)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    runAsyncJson(
        [keyUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_site_home_json(h, keyUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit siteHomeLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit siteHomeLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::loadSiteListAsync(
    const QString &siteKey,
    const QString &categoryId,
    const QString &filtersJson,
    int page)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    const QByteArray catUtf8 = categoryId.trimmed().toUtf8();
    const QByteArray filtersUtf8 = filtersJson.trimmed().toUtf8();
    const uint32_t pageNum = static_cast<uint32_t>(page > 0 ? page : 1);
    runAsyncJson(
        [keyUtf8, catUtf8, filtersUtf8, pageNum](BridgeHandle *h) {
            return takeRustString(iris_bridge_site_list_json(
                h,
                keyUtf8.constData(),
                catUtf8.constData(),
                filtersUtf8.isEmpty() ? nullptr : filtersUtf8.constData(),
                pageNum));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit siteListLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit siteListLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::refreshTmdbConfig()
{
    if (!m_handle) {
        return;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_tmdb_config(m_handle)), obj, err)) {
        return;
    }
    const QVariantMap updated = obj.value(QStringLiteral("data")).toObject().toVariantMap();
    if (m_tmdbConfig != updated) {
        m_tmdbConfig = updated;
        emit tmdbConfigChanged();
    }
}

void CoreBridge::runTmdbObjectTask(
    std::function<QString(BridgeHandle *)> worker,
    std::function<void(bool, const QVariantMap &, const QString &)> emitSignal)
{
    runAsyncJson(
        std::move(worker),
        [this, emitSignal = std::move(emitSignal)](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emitSignal(false, {}, err);
                return;
            }
            setLastError(QString());
            emitSignal(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

QVariantMap CoreBridge::getTmdbConfig() const
{
    if (!m_handle) {
        return m_tmdbConfig;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_tmdb_config(m_handle)), obj, err)) {
        return m_tmdbConfig;
    }
    return obj.value(QStringLiteral("data")).toObject().toVariantMap();
}

bool CoreBridge::setTmdbConfig(const QVariantMap &config)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QByteArray configJson = QJsonDocument(QJsonObject::fromVariantMap(config)).toJson(QJsonDocument::Compact);
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_set_tmdb_config(m_handle, configJson.constData())),
            obj,
            err)) {
        setLastError(err);
        return false;
    }
    const QVariantMap prev = m_tmdbConfig;
    refreshTmdbConfig();
    if (m_tmdbConfig == prev) {
        emit tmdbConfigChanged();
    }
    setLastError(QString());
    return true;
}

void CoreBridge::testTmdbConnectionAsync(const QVariantMap &overrideConfig)
{
    const bool hasOverride = !overrideConfig.isEmpty();
    const QByteArray configJson = hasOverride
        ? QJsonDocument(QJsonObject::fromVariantMap(overrideConfig)).toJson(QJsonDocument::Compact)
        : QByteArray();
    runAsyncJson(
        [hasOverride, configJson](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_test_tmdb_connection(
                h,
                hasOverride ? configJson.constData() : nullptr));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit tmdbConnectionTested(false, {}, err);
                return;
            }
            const QVariantMap result = obj.value(QStringLiteral("data")).toObject().toVariantMap();
            const bool connOk = result.value(QStringLiteral("ok"), false).toBool();
            const QString connErr = connOk ? QString() : result.value(QStringLiteral("message")).toString();
            setLastError(connErr);
            emit tmdbConnectionTested(connOk, result, connErr);
        });
}

void CoreBridge::loadTmdbHomeFeedAsync()
{
    runTmdbObjectTask(
        [](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_tmdb_home_feed(h));
        },
        [this](bool ok, const QVariantMap &data, const QString &err) {
            emit tmdbHomeFeedLoaded(ok, data, err);
        });
}

void CoreBridge::loadTmdbDetailAsync(const QString &mediaType, qulonglong tmdbId)
{
    const QByteArray typeUtf8 = mediaType.trimmed().toUtf8();
    const uint64_t idVal = static_cast<uint64_t>(tmdbId);
    runTmdbObjectTask(
        [typeUtf8, idVal](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_tmdb_detail(h, typeUtf8.constData(), idVal));
        },
        [this](bool ok, const QVariantMap &data, const QString &err) {
            emit tmdbDetailLoaded(ok, data, err);
        });
}

void CoreBridge::loadTmdbSeasonDetailAsync(qulonglong seriesId, int seasonNumber)
{
    if (seasonNumber < 0) {
        const QString err = QStringLiteral("Invalid TMDB seasonNumber: must be >= 0");
        setLastError(err);
        emit tmdbSeasonDetailLoaded(false, {}, err);
        return;
    }
    const uint64_t idVal = static_cast<uint64_t>(seriesId);
    const uint32_t seasonVal = static_cast<uint32_t>(seasonNumber);
    runTmdbObjectTask(
        [idVal, seasonVal](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_tmdb_season_detail(h, idVal, seasonVal));
        },
        [this](bool ok, const QVariantMap &data, const QString &err) {
            emit tmdbSeasonDetailLoaded(ok, data, err);
        });
}

void CoreBridge::loadTmdbCollectionDetailAsync(qulonglong collectionId)
{
    const uint64_t idVal = static_cast<uint64_t>(collectionId);
    runTmdbObjectTask(
        [idVal](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_tmdb_collection_detail(h, idVal));
        },
        [this](bool ok, const QVariantMap &data, const QString &err) {
            emit tmdbCollectionDetailLoaded(ok, data, err);
        });
}

QVariantList CoreBridge::listSearchHistory(int limit) const
{
    if (!m_handle) {
        return {};
    }
    QJsonObject obj;
    QString err;
    const uint32_t effectiveLimit = static_cast<uint32_t>(limit > 0 ? limit : 12);
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_list_search_history(m_handle, effectiveLimit)),
            obj,
            err)) {
        return {};
    }
    return obj.value(QStringLiteral("data")).toArray().toVariantList();
}

bool CoreBridge::clearSearchHistory()
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_clear_search_history(m_handle)), obj, err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    return true;
}

void CoreBridge::searchActiveSitesAsync(const QString &keyword)
{
    const QByteArray kwUtf8 = keyword.trimmed().toUtf8();
    const uint64_t gen = m_searchGen.fetch_add(1, std::memory_order_relaxed) + 1;
    const int64_t nowMs = QDateTime::currentMSecsSinceEpoch();
    CoreBridge *bridgePtr = this;
    QPointer<CoreBridge> self(this);

    runAsyncJson(
        [kwUtf8, gen, nowMs, bridgePtr, self, searchGenPtr = &m_searchGen](BridgeHandle *h) {
            StreamSearchCtx ctx{bridgePtr, self, searchGenPtr, gen};
            return takeDesktopRustString(iris_desktop_search_active_sites_stream(
                h, kwUtf8.constData(), nowMs, &irisDesktopSiteSearchCallback, &ctx));
        },
        [this, gen](const QString &jsonText) {
            if (m_searchGen.load(std::memory_order_relaxed) != gen) {
                return;
            }
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit searchCompleted(false, {}, err);
                return;
            }
            setLastError(QString());
            emit searchCompleted(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::loadSiteDetailAsync(const QString &siteKey, const QString &itemId)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    const QByteArray idUtf8 = itemId.trimmed().toUtf8();
    runAsyncJson(
        [keyUtf8, idUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_site_detail_json(h, keyUtf8.constData(), idUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit siteDetailLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit siteDetailLoaded(true, obj.value(QStringLiteral("detail")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::resolveEpisodeAsync(
    const QString &siteKey,
    const QString &itemId,
    const QString &lineKey,
    const QString &epKey,
    const QString &epName,
    const QString &epToken)
{
    const QByteArray sUtf8 = siteKey.trimmed().toUtf8();
    const QByteArray iUtf8 = itemId.trimmed().toUtf8();
    const QByteArray lUtf8 = lineKey.toUtf8();
    const QByteArray kUtf8 = epKey.toUtf8();
    const QByteArray nUtf8 = epName.toUtf8();
    const QByteArray tUtf8 = epToken.toUtf8();
    qInfo() << "[CoreBridge] resolveEpisodeAsync siteKey:" << siteKey
            << "itemId:" << itemId << "lineKey:" << lineKey << "epKey:" << epKey;
    runAsyncJson(
        [sUtf8, iUtf8, lUtf8, kUtf8, nUtf8, tUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_resolve_episode_json(
                h,
                sUtf8.constData(),
                iUtf8.constData(),
                lUtf8.constData(),
                kUtf8.constData(),
                nUtf8.constData(),
                tUtf8.constData()));
        },
        [this, siteKey, lineKey](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                qWarning() << "[CoreBridge] resolveEpisodeAsync FAILED siteKey:" << siteKey
                           << "lineKey:" << lineKey << "err:" << err;
                setLastError(err);
                emit episodeResolved(false, {}, err);
                return;
            }
            setLastError(QString());
            const QJsonObject outcome = obj.value(QStringLiteral("outcome")).toObject();
            const QString kind = outcome.value(QStringLiteral("kind")).toString();
            const QString reason = outcome.value(QStringLiteral("reason")).toString();
            const QString pan = outcome.value(QStringLiteral("pan")).toString();
            const int streamsCount = outcome.value(QStringLiteral("quality_options")).toArray().size();
            const QString targetUrl = outcome.value(QStringLiteral("url")).toString(
                outcome.value(QStringLiteral("target_url")).toString());
            QString truncUrl = targetUrl;
            if (truncUrl.size() > 100) {
                truncUrl = truncUrl.left(97) + QStringLiteral("...");
            }
            qInfo() << "[CoreBridge] resolveEpisodeAsync SUCCESS siteKey:" << siteKey << "lineKey:" << lineKey
                    << "kind:" << kind << "pan:" << pan << "streams:" << streamsCount
                    << "reason:" << reason << "url:" << truncUrl;
            emit episodeResolved(true, outcome.toVariantMap(), QString());
        });
}

void CoreBridge::probePlayLinesAsync(const QVariantList &lines, int maxLines)
{
    if (lines.isEmpty()) {
        emit playLinesProbed(true, {}, QString());
        return;
    }
    const QByteArray linesUtf8 = QJsonDocument(QJsonArray::fromVariantList(lines)).toJson(QJsonDocument::Compact);
    const uint32_t effectiveMax = static_cast<uint32_t>(maxLines > 0 ? maxLines : 6);
    runAsyncJson(
        [linesUtf8, effectiveMax](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_probe_play_lines(h, linesUtf8.constData(), effectiveMax));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                emit playLinesProbed(false, {}, err);
                return;
            }
            emit playLinesProbed(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::fetchDanmakuAsync(
    const QString &title,
    const QString &episodeName,
    const QString &year,
    const QString &directUrl)
{
    const QByteArray titleUtf8 = title.trimmed().toUtf8();
    const QByteArray epUtf8 = episodeName.trimmed().toUtf8();
    const QByteArray yearUtf8 = year.trimmed().toUtf8();
    const QByteArray directUtf8 = directUrl.trimmed().toUtf8();
    if (titleUtf8.isEmpty() && directUtf8.isEmpty()) {
        emit danmakuLoaded(true, {}, QString());
        return;
    }
    runAsyncJson(
        [titleUtf8, epUtf8, yearUtf8, directUtf8](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_fetch_danmaku(
                h,
                titleUtf8.isEmpty() ? nullptr : titleUtf8.constData(),
                epUtf8.isEmpty() ? nullptr : epUtf8.constData(),
                yearUtf8.isEmpty() ? nullptr : yearUtf8.constData(),
                directUtf8.isEmpty() ? nullptr : directUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                emit danmakuLoaded(false, {}, err);
                return;
            }
            emit danmakuLoaded(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::sniffMediaUrlAsync(const QString &pageUrl, const QVariantList &headers, int timeoutMs)
{
    if (!m_sniffer) {
        emit mediaSniffed(false, QString(), {}, QString(), QStringLiteral("Headless sniffer is not initialized"));
        return;
    }
    m_sniffer->sniffUrl(pageUrl, headers, timeoutMs > 0 ? timeoutMs : 10000);
}

void CoreBridge::cancelSniff()
{
    if (m_sniffer) {
        m_sniffer->cancel();
    }
}
