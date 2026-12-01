#include "CoreBridge.h"
#include "HeadlessSniffer.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QMetaObject>
#include <QThread>
#include <QThreadPool>
#include <QUrl>
#include <QWindow>

#include <cstdint>

extern "C" {
BridgeHandle *iris_bridge_create(const char *db_path_utf8);
void iris_bridge_destroy(BridgeHandle *handle);
char *iris_bridge_core_version(BridgeHandle *handle);
char *iris_bridge_import_and_activate_json(BridgeHandle *handle, const char *config_id, const char *name, const char *source_url, const char *raw_text);
char *iris_bridge_active_sites_json(BridgeHandle *handle);
char *iris_bridge_set_site_enabled(BridgeHandle *handle, const char *site_key, bool enabled);
char *iris_bridge_demo_resolve_play_json(BridgeHandle *handle, const char *site_key, const char *item_id, const char *episode_key, const char *line_key, const char *test_url);
void iris_bridge_free_string(char *ptr);
bool iris_bridge_smtc_init(BridgeHandle *handle, void *hwnd_ptr);
void iris_bridge_smtc_update_metadata(BridgeHandle *handle, const char *title, const char *artist, int64_t duration_ms);
void iris_bridge_smtc_set_playback(BridgeHandle *handle, bool is_playing, int64_t position_ms);
int32_t iris_bridge_smtc_poll_action(BridgeHandle *handle);

char *iris_bridge_import_config_url_json(BridgeHandle *handle, const char *id, const char *name, const char *url);
char *iris_bridge_site_home_json(BridgeHandle *handle, const char *site_key);
char *iris_bridge_site_list_json(BridgeHandle *handle, const char *site_key, const char *category_id, const char *filters_json, uint32_t page);
char *iris_bridge_site_detail_json(BridgeHandle *handle, const char *site_key, const char *item_id);
char *iris_bridge_search_active_sites_json(BridgeHandle *handle, const char *keyword);
char *iris_bridge_resolve_episode_json(BridgeHandle *handle, const char *site_key, const char *item_id, const char *line_key, const char *ep_key, const char *ep_name, const char *ep_token);
char *iris_bridge_list_favorites_json(BridgeHandle *handle, uint32_t limit);
char *iris_bridge_upsert_favorite_json(BridgeHandle *handle, const char *fav_json);
char *iris_bridge_remove_favorite_json(BridgeHandle *handle, const char *config_id, const char *site_key, const char *item_id);
char *iris_bridge_list_watch_history_json(BridgeHandle *handle, uint32_t limit);
char *iris_bridge_save_watch_history_json(BridgeHandle *handle, const char *rec_json);
char *iris_bridge_start_lan_server_json(BridgeHandle *handle, const char *device_name);
char *iris_bridge_export_backup_json(BridgeHandle *handle);

using IrisSiteSearchCallback = void (*)(void *user_data, const char *item_json);
void iris_desktop_free_string(char *ptr);
char *iris_desktop_douban_recommendations(BridgeHandle *handle, const char *category_utf8, uint32_t page);
char *iris_desktop_get_home_recommend_mode(BridgeHandle *handle);
char *iris_desktop_set_home_recommend_mode(BridgeHandle *handle, const char *mode_utf8);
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
QJsonValue nullableJsonString(const QString &value)
{
    return value.isEmpty() ? QJsonValue(QJsonValue::Null) : QJsonValue(value);
}

void extractMediaKey(const QVariantMap &item, QString &configId, QString &siteKey, QString &itemId)
{
    const QVariantMap mk = item.value(QStringLiteral("media_key")).toMap();
    configId = mk.value(QStringLiteral("config_id"), item.value(QStringLiteral("configId"), QStringLiteral("desktop-active-config"))).toString();
    siteKey = mk.value(QStringLiteral("site_key"), item.value(QStringLiteral("siteKey"), item.value(QStringLiteral("site"), QStringLiteral("local")))).toString();
    itemId = mk.value(QStringLiteral("item_id"), item.value(QStringLiteral("itemId"), item.value(QStringLiteral("id")))).toString();
}

struct StreamSearchCtx {
    CoreBridge *bridge;
    QPointer<CoreBridge> target;
    const std::atomic<uint64_t> *searchGen;
    uint64_t gen;
};
} // namespace

extern "C" void irisDesktopSiteSearchCallback(void *userData, const char *itemJson)
{
    if (!userData || !itemJson) return;
    auto *ctx = static_cast<StreamSearchCtx *>(userData);
    if (ctx->searchGen->load(std::memory_order_relaxed) != ctx->gen) return;
    const QString jsonCopy = QString::fromUtf8(itemJson);
    const QPointer<CoreBridge> target = ctx->target;
    const std::atomic<uint64_t> *searchGen = ctx->searchGen;
    const uint64_t itemGen = ctx->gen;
    QMetaObject::invokeMethod(ctx->bridge, [target, searchGen, itemGen, jsonCopy]() {
        if (!target || searchGen->load(std::memory_order_relaxed) != itemGen) return;
        QJsonParseError pe;
        const QJsonDocument doc = QJsonDocument::fromJson(jsonCopy.toUtf8(), &pe);
        if (pe.error != QJsonParseError::NoError || !doc.isObject()) return;
        QVariantMap entry = doc.object().toVariantMap();
        entry.insert(QStringLiteral("searchId"), QVariant::fromValue(static_cast<qulonglong>(itemGen)));
        emit target->searchSiteUpdated(entry);
    }, Qt::QueuedConnection);
}

CoreBridge::CoreBridge(const QString &dbPath, QObject *parent)
    : QObject(parent), m_sampleConfigPath(locateSampleConfigPath())
{
    m_smtcPollTimer.setInterval(150);
    connect(&m_smtcPollTimer, &QTimer::timeout, this, &CoreBridge::onPollSmtcTimer);

    m_sniffer = new HeadlessSniffer(this);
    connect(m_sniffer, &HeadlessSniffer::sniffCompleted, this, &CoreBridge::mediaSniffed);

    const QByteArray dbPathUtf8 = dbPath.trimmed().toUtf8();
    m_handle = iris_bridge_create(dbPathUtf8.isEmpty() ? nullptr : dbPathUtf8.constData());
    if (!m_handle) {
        setLastError(QStringLiteral("Failed to initialize Rust iris-core bridge"));
        return;
    }
    m_coreVersion = takeRustString(iris_bridge_core_version(m_handle));
    m_homeRecommendMode = getHomeRecommendMode();
    refreshActiveSites();
    refreshFavoritesCache();
}

CoreBridge::~CoreBridge()
{
    m_searchGen.fetch_add(1, std::memory_order_relaxed);
    m_smtcPollTimer.stop();
    if (m_sniffer) m_sniffer->cancel();
    for (int waitedMs = 0; m_inFlightTasks && m_inFlightTasks->load(std::memory_order_acquire) > 0 && waitedMs < 5000; waitedMs += 10) {
        QThread::msleep(10);
    }
    if (m_handle) {
        iris_bridge_destroy(m_handle);
        m_handle = nullptr;
    }
}

QString CoreBridge::takeRustString(char *ptr)
{
    if (!ptr) return QString();
    QString result = QString::fromUtf8(ptr);
    iris_bridge_free_string(ptr);
    return result;
}

QString CoreBridge::takeDesktopRustString(char *ptr)
{
    if (!ptr) return QString();
    QString result = QString::fromUtf8(ptr);
    iris_desktop_free_string(ptr);
    return result;
}

QString CoreBridge::locateSampleConfigPath()
{
    const QString relPath = QStringLiteral("shared/fixtures/sample_tvbox_config.json");
    QDir dir(QCoreApplication::applicationDirPath());
    for (int depth = 0; depth < 6; ++depth) {
        const QString candidate = dir.filePath(relPath);
        if (QFileInfo::exists(candidate)) return QDir::cleanPath(candidate);
        if (!dir.cdUp()) break;
    }
    const QString cwdCandidate = QDir::current().filePath(relPath);
    return QFileInfo::exists(cwdCandidate) ? QDir::cleanPath(cwdCandidate) : QString();
}

bool CoreBridge::parseBridgeJson(const QString &jsonText, QJsonObject &outObj, QString &outError)
{
    QJsonParseError parseError;
    const QJsonDocument doc = QJsonDocument::fromJson(jsonText.toUtf8(), &parseError);
    if (parseError.error != QJsonParseError::NoError || !doc.isObject()) {
        outError = QStringLiteral("Invalid JSON from Rust bridge: %1").arg(parseError.errorString());
        return false;
    }
    outObj = doc.object();
    if (!outObj.value(QStringLiteral("ok")).toBool(false)) {
        outError = outObj.value(QStringLiteral("error")).toString(QStringLiteral("Unknown Rust bridge error"));
        return false;
    }
    outError.clear();
    return true;
}

void CoreBridge::runAsyncJson(
    std::function<QString(BridgeHandle *)> worker,
    std::function<void(const QString &)> onDone)
{
    if (!m_handle) {
        onDone(QStringLiteral(R"({"ok":false,"error":"Rust bridge is not initialized"})"));
        return;
    }
    BridgeHandle *handle = m_handle;
    QPointer<CoreBridge> self(this);
    auto inFlight = m_inFlightTasks;
    inFlight->fetch_add(1, std::memory_order_acq_rel);
    QThreadPool::globalInstance()->start([self, handle, inFlight, worker = std::move(worker), onDone = std::move(onDone)]() mutable {
        struct InFlightGuard {
            std::shared_ptr<std::atomic<int>> counter;
            ~InFlightGuard() {
                if (counter) counter->fetch_sub(1, std::memory_order_acq_rel);
            }
        } guard{inFlight};

        const QString resultJson = worker(handle);
        if (!self) return;
        QMetaObject::invokeMethod(self, [self, resultJson, onDone = std::move(onDone)]() {
            if (self) onDone(resultJson);
        }, Qt::QueuedConnection);
    });
}

void CoreBridge::setLastError(const QString &error)
{
    if (m_lastError == error) return;
    m_lastError = error;
    emit lastErrorChanged();
}

bool CoreBridge::applySitesResponse(const QString &jsonText)
{
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(jsonText, obj, err)) {
        setLastError(err);
        return false;
    }
    m_activeSites = obj.value(QStringLiteral("sites")).toArray().toVariantList();
    setLastError(QString());
    emit activeSitesChanged();
    return true;
}

void CoreBridge::refreshActiveSites()
{
    if (m_handle) applySitesResponse(takeRustString(iris_bridge_active_sites_json(m_handle)));
}

bool CoreBridge::importConfigFile(const QString &filePath)
{
    QString localPath = filePath.trimmed();
    if (localPath.isEmpty()) {
        setLastError(QStringLiteral("Config file path is empty"));
        return false;
    }
    if (localPath.startsWith(QStringLiteral("file:"), Qt::CaseInsensitive)) localPath = QUrl(localPath).toLocalFile();
    QFile file(localPath);
    if (!file.open(QIODevice::ReadOnly | QIODevice::Text)) {
        setLastError(QStringLiteral("Cannot open config file: %1").arg(localPath));
        return false;
    }
    return importConfigText(QUrl::fromLocalFile(QFileInfo(localPath).absoluteFilePath()).toString(), QString::fromUtf8(file.readAll()));
}

bool CoreBridge::importConfigText(const QString &sourceUrl, const QString &rawText)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString normalizedUrl = sourceUrl.trimmed().isEmpty() ? QStringLiteral("local://manual-config.json") : sourceUrl.trimmed();
    const QFileInfo info(QUrl(normalizedUrl).path());
    const QByteArray idUtf8 = QByteArrayLiteral("desktop-active-config");
    const QByteArray nameUtf8 = (info.fileName().isEmpty() ? QStringLiteral("Desktop Local Config") : info.fileName()).toUtf8();
    const QByteArray urlUtf8 = normalizedUrl.toUtf8();
    const QByteArray rawUtf8 = rawText.toUtf8();
    return applySitesResponse(takeRustString(iris_bridge_import_and_activate_json(
        m_handle, idUtf8.constData(), nameUtf8.constData(), urlUtf8.constData(), rawUtf8.constData())));
}

void CoreBridge::setSiteEnabled(const QString &siteKey, bool enabled)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return;
    }
    const QByteArray keyUtf8 = siteKey.toUtf8();
    applySitesResponse(takeRustString(iris_bridge_set_site_enabled(m_handle, keyUtf8.constData(), enabled)));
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
    if (!parseBridgeJson(takeRustString(iris_bridge_demo_resolve_play_json(m_handle, "demo_site", "demo_item", "ep_1", "line_1", urlUtf8.constData())), obj, err)) {
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    const QJsonObject playReq = obj.value(QStringLiteral("play_request")).toObject();
    QString userAgent, referer;
    for (const QJsonValue &entryVal : playReq.value(QStringLiteral("headers")).toArray()) {
        const QJsonObject entry = entryVal.toObject();
        const QString hName = entry.value(QStringLiteral("name")).toString();
        if (hName.compare(QStringLiteral("User-Agent"), Qt::CaseInsensitive) == 0) userAgent = entry.value(QStringLiteral("value")).toString();
        else if (hName.compare(QStringLiteral("Referer"), Qt::CaseInsensitive) == 0) referer = entry.value(QStringLiteral("value")).toString();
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

void CoreBridge::importConfigUrlAsync(const QString &url)
{
    const QString trimmed = url.trimmed();
    const QUrl parsed(trimmed);
    const QByteArray idUtf8 = QByteArrayLiteral("desktop-active-config");
    const QByteArray nameUtf8 = (parsed.host().isEmpty() ? QStringLiteral("远程配置仓") : parsed.host()).toUtf8();
    const QByteArray urlUtf8 = trimmed.toUtf8();
    runAsyncJson(
        [idUtf8, nameUtf8, urlUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_import_config_url_json(h, idUtf8.constData(), nameUtf8.constData(), urlUtf8.constData()));
        },
        [this](const QString &jsonText) {
            const bool ok = applySitesResponse(jsonText);
            emit configImportFinished(ok, ok ? m_activeSites.size() : 0, ok ? QString() : m_lastError);
        });
}

void CoreBridge::loadSiteHomeAsync(const QString &siteKey)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    runAsyncJson(
        [keyUtf8](BridgeHandle *h) { return takeRustString(iris_bridge_site_home_json(h, keyUtf8.constData())); },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) { setLastError(err); emit siteHomeLoaded(false, {}, err); return; }
            setLastError(QString());
            emit siteHomeLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::loadSiteListAsync(const QString &siteKey, const QString &categoryId, const QString &filtersJson, int page)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    const QByteArray catUtf8 = categoryId.trimmed().toUtf8();
    const QByteArray filtersUtf8 = filtersJson.trimmed().toUtf8();
    const uint32_t pageNum = static_cast<uint32_t>(page > 0 ? page : 1);
    runAsyncJson(
        [keyUtf8, catUtf8, filtersUtf8, pageNum](BridgeHandle *h) {
            return takeRustString(iris_bridge_site_list_json(
                h, keyUtf8.constData(), catUtf8.constData(), filtersUtf8.isEmpty() ? nullptr : filtersUtf8.constData(), pageNum));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) { setLastError(err); emit siteListLoaded(false, {}, err); return; }
            setLastError(QString());
            emit siteListLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

QString CoreBridge::posterImageUrl(const QString &rawUrl) const
{
    QString trimmed = rawUrl.trimmed();
    if (trimmed.isEmpty()) {
        return QString();
    }
    if (trimmed.startsWith(QStringLiteral("//"))) {
        trimmed.prepend(QStringLiteral("https:"));
    }
    if (trimmed.startsWith(QStringLiteral("http://"), Qt::CaseInsensitive)
        || trimmed.startsWith(QStringLiteral("https://"), Qt::CaseInsensitive)) {
        return QStringLiteral("image://poster/") + QString::fromUtf8(QUrl::toPercentEncoding(trimmed));
    }
    return trimmed;
}

QString CoreBridge::getHomeRecommendMode() const
{
    if (!m_handle) return m_homeRecommendMode;
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_home_recommend_mode(m_handle)), obj, err)) {
        return m_homeRecommendMode;
    }
    const QString mode = obj.value(QStringLiteral("data")).toString();
    return mode.isEmpty() ? QStringLiteral("douban") : mode;
}

bool CoreBridge::setHomeRecommendMode(const QString &mode)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QByteArray modeUtf8 = mode.trimmed().toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_set_home_recommend_mode(m_handle, modeUtf8.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    const QString updated = getHomeRecommendMode();
    if (m_homeRecommendMode != updated) {
        m_homeRecommendMode = updated;
        emit homeRecommendModeChanged();
    }
    setLastError(QString());
    return true;
}

void CoreBridge::loadDoubanRecommendationsAsync(const QString &category, int page)
{
    const QByteArray catUtf8 = category.trimmed().isEmpty() ? QByteArrayLiteral("all") : category.trimmed().toUtf8();
    const uint32_t pageNum = static_cast<uint32_t>(page > 0 ? page : 1);
    runAsyncJson(
        [catUtf8, pageNum](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_douban_recommendations(h, catUtf8.constData(), pageNum));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit doubanRecommendationsLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit doubanRecommendationsLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

QVariantList CoreBridge::listSearchHistory(int limit) const
{
    if (!m_handle) return {};
    QJsonObject obj;
    QString err;
    const uint32_t effectiveLimit = static_cast<uint32_t>(limit > 0 ? limit : 12);
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_list_search_history(m_handle, effectiveLimit)), obj, err)) {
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
            return takeDesktopRustString(
                iris_desktop_search_active_sites_stream(h, kwUtf8.constData(), nowMs, &irisDesktopSiteSearchCallback, &ctx));
        },
        [this, gen](const QString &jsonText) {
            if (m_searchGen.load(std::memory_order_relaxed) != gen) return;
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) { setLastError(err); emit searchCompleted(false, {}, err); return; }
            setLastError(QString());
            emit searchCompleted(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::loadSiteDetailAsync(const QString &siteKey, const QString &itemId)
{
    const QByteArray keyUtf8 = siteKey.trimmed().toUtf8();
    const QByteArray idUtf8 = itemId.trimmed().toUtf8();
    runAsyncJson(
        [keyUtf8, idUtf8](BridgeHandle *h) { return takeRustString(iris_bridge_site_detail_json(h, keyUtf8.constData(), idUtf8.constData())); },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) { setLastError(err); emit siteDetailLoaded(false, {}, err); return; }
            setLastError(QString());
            emit siteDetailLoaded(true, obj.value(QStringLiteral("detail")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::resolveEpisodeAsync(
    const QString &siteKey, const QString &itemId, const QString &lineKey,
    const QString &epKey, const QString &epName, const QString &epToken)
{
    const QByteArray sUtf8 = siteKey.trimmed().toUtf8(), iUtf8 = itemId.trimmed().toUtf8();
    const QByteArray lUtf8 = lineKey.toUtf8(), kUtf8 = epKey.toUtf8(), nUtf8 = epName.toUtf8(), tUtf8 = epToken.toUtf8();
    runAsyncJson(
        [sUtf8, iUtf8, lUtf8, kUtf8, nUtf8, tUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_resolve_episode_json(
                h, sUtf8.constData(), iUtf8.constData(), lUtf8.constData(), kUtf8.constData(), nUtf8.constData(), tUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) { setLastError(err); emit episodeResolved(false, {}, err); return; }
            setLastError(QString());
            emit episodeResolved(true, obj.value(QStringLiteral("outcome")).toObject().toVariantMap(), QString());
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
    const QString &title, const QString &episodeName, const QString &year, const QString &directUrl)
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
    if (m_sniffer) m_sniffer->cancel();
}

QString CoreBridge::favoriteLookupKey(const QString &siteKey, const QString &itemId)
{
    return siteKey.trimmed() + QLatin1Char('\x1f') + itemId.trimmed();
}

void CoreBridge::refreshFavoritesCache()
{
    m_favoriteKeys.clear();
    const QVariantList favs = listFavorites(500);
    for (const QVariant &entryVar : favs) {
        const QVariantMap mk = entryVar.toMap().value(QStringLiteral("media_key")).toMap();
        const QString sKey = mk.value(QStringLiteral("site_key")).toString();
        const QString iId = mk.value(QStringLiteral("item_id")).toString();
        if (!sKey.isEmpty() && !iId.isEmpty()) {
            m_favoriteKeys.insert(favoriteLookupKey(sKey, iId));
        }
    }
}

bool CoreBridge::isItemFavorited(const QString &siteKey, const QString &itemId) const
{
    if (siteKey.trimmed().isEmpty() || itemId.trimmed().isEmpty()) {
        return false;
    }
    return m_favoriteKeys.contains(favoriteLookupKey(siteKey, itemId));
}

QVariantList CoreBridge::listFavorites(int limit)
{
    if (!m_handle) return {};
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_list_favorites_json(m_handle, static_cast<uint32_t>(limit > 0 ? limit : 100))), obj, err)) {
        setLastError(err);
        return {};
    }
    const QVariantList list = obj.value(QStringLiteral("favorites")).toArray().toVariantList();
    if (limit >= 100) {
        m_favoriteKeys.clear();
        for (const QVariant &entryVar : list) {
            const QVariantMap mk = entryVar.toMap().value(QStringLiteral("media_key")).toMap();
            const QString sKey = mk.value(QStringLiteral("site_key")).toString();
            const QString iId = mk.value(QStringLiteral("item_id")).toString();
            if (!sKey.isEmpty() && !iId.isEmpty()) {
                m_favoriteKeys.insert(favoriteLookupKey(sKey, iId));
            }
        }
    }
    return list;
}

bool CoreBridge::toggleFavorite(const QVariantMap &item)
{
    if (!m_handle) return false;
    QString configId, siteKey, itemId;
    extractMediaKey(item, configId, siteKey, itemId);
    if (itemId.isEmpty()) return false;

    for (const QVariant &entryVar : listFavorites(500)) {
        const QVariantMap emk = entryVar.toMap().value(QStringLiteral("media_key")).toMap();
        if (emk.value(QStringLiteral("config_id")).toString() == configId
            && emk.value(QStringLiteral("site_key")).toString() == siteKey
            && emk.value(QStringLiteral("item_id")).toString() == itemId) {
            const QByteArray c = configId.toUtf8(), s = siteKey.toUtf8(), i = itemId.toUtf8();
            takeRustString(iris_bridge_remove_favorite_json(m_handle, c.constData(), s.constData(), i.constData()));
            m_favoriteKeys.remove(favoriteLookupKey(siteKey, itemId));
            return false;
        }
    }

    const QString poster = item.value(QStringLiteral("posterUrl"), item.value(QStringLiteral("poster_url"))).toString();
    const QString remarks = item.value(QStringLiteral("remarks"), item.value(QStringLiteral("badge"))).toString();
    QJsonObject payload{
        {QStringLiteral("media_key"), QJsonObject{{QStringLiteral("config_id"), configId}, {QStringLiteral("site_key"), siteKey}, {QStringLiteral("item_id"), itemId}}},
        {QStringLiteral("title"), item.value(QStringLiteral("title"), QStringLiteral("未命名影片")).toString()},
        {QStringLiteral("poster_url"), nullableJsonString(poster)},
        {QStringLiteral("remarks"), nullableJsonString(remarks)},
        {QStringLiteral("added_at_ms"), QDateTime::currentMSecsSinceEpoch()}
    };
    const QByteArray raw = QJsonDocument(payload).toJson(QJsonDocument::Compact);
    QJsonObject obj; QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_upsert_favorite_json(m_handle, raw.constData())), obj, err)) { setLastError(err); return false; }
    m_favoriteKeys.insert(favoriteLookupKey(siteKey, itemId));
    return true;
}

QVariantList CoreBridge::listWatchHistory(int limit)
{
    if (!m_handle) return {};
    QJsonObject obj; QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_list_watch_history_json(m_handle, static_cast<uint32_t>(limit > 0 ? limit : 100))), obj, err)) { setLastError(err); return {}; }
    return obj.value(QStringLiteral("history")).toArray().toVariantList();
}

bool CoreBridge::saveWatchHistory(const QVariantMap &rec)
{
    if (!m_handle) return false;
    QString configId, siteKey, itemId;
    extractMediaKey(rec, configId, siteKey, itemId);
    if (itemId.isEmpty()) return false;
    const QString poster = rec.value(QStringLiteral("posterUrl"), rec.value(QStringLiteral("poster_url"))).toString();
    QJsonObject payload{
        {QStringLiteral("media_key"), QJsonObject{{QStringLiteral("config_id"), configId}, {QStringLiteral("site_key"), siteKey}, {QStringLiteral("item_id"), itemId}}},
        {QStringLiteral("title"), rec.value(QStringLiteral("title"), QStringLiteral("未命名影片")).toString()},
        {QStringLiteral("poster_url"), nullableJsonString(poster)},
        {QStringLiteral("line_key"), rec.value(QStringLiteral("line_key"), rec.value(QStringLiteral("lineKey"), QStringLiteral("default"))).toString()},
        {QStringLiteral("episode_key"), rec.value(QStringLiteral("episode_key"), rec.value(QStringLiteral("episodeKey"), QStringLiteral("ep-1"))).toString()},
        {QStringLiteral("episode_name"), rec.value(QStringLiteral("episode_name"), rec.value(QStringLiteral("episodeName"), QStringLiteral("正片"))).toString()},
        {QStringLiteral("position_ms"), static_cast<qint64>(rec.value(QStringLiteral("position_ms"), 0).toLongLong())},
        {QStringLiteral("duration_ms"), rec.contains(QStringLiteral("duration_ms")) ? QJsonValue(static_cast<qint64>(rec.value(QStringLiteral("duration_ms")).toLongLong())) : QJsonValue(QJsonValue::Null)},
        {QStringLiteral("updated_at_ms"), QDateTime::currentMSecsSinceEpoch()}
    };
    const QByteArray raw = QJsonDocument(payload).toJson(QJsonDocument::Compact);
    QJsonObject obj; QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_save_watch_history_json(m_handle, raw.constData())), obj, err)) { setLastError(err); return false; }
    return true;
}

QString CoreBridge::startLanServer(const QString &deviceName)
{
    if (!m_handle) { setLastError(QStringLiteral("Rust bridge is not initialized")); return QString(); }
    const QByteArray nameUtf8 = deviceName.trimmed().toUtf8();
    QJsonObject obj; QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_start_lan_server_json(m_handle, nameUtf8.isEmpty() ? nullptr : nameUtf8.constData())), obj, err)) { setLastError(err); return QString(); }
    const QString url = obj.value(QStringLiteral("url")).toString();
    if (m_lanServerUrl != url) { m_lanServerUrl = url; emit lanServerUrlChanged(); }
    setLastError(QString());
    return m_lanServerUrl;
}

QString CoreBridge::exportBackupJson()
{
    if (!m_handle) { setLastError(QStringLiteral("Rust bridge is not initialized")); return QString(); }
    QJsonObject obj; QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_export_backup_json(m_handle)), obj, err)) { setLastError(err); return QString(); }
    return obj.value(QStringLiteral("backup")).toString();
}

bool CoreBridge::initSmtc(QObject *windowObj)
{
    if (!m_handle) return false;
    void *hwndPtr = nullptr;
    if (auto *window = qobject_cast<QWindow *>(windowObj)) {
        hwndPtr = reinterpret_cast<void *>(static_cast<uintptr_t>(window->winId()));
    }
    const bool ok = iris_bridge_smtc_init(m_handle, hwndPtr);
    if (m_smtcReady != ok) { m_smtcReady = ok; emit smtcReadyChanged(); }
    m_smtcReady ? m_smtcPollTimer.start() : m_smtcPollTimer.stop();
    return ok;
}

void CoreBridge::updateSmtcMetadata(const QString &title, const QString &artist, double durationSeconds)
{
    if (!m_handle || !m_smtcReady) return;
    const QByteArray t = title.toUtf8(), a = artist.toUtf8();
    iris_bridge_smtc_update_metadata(m_handle, t.isEmpty() ? nullptr : t.constData(), a.isEmpty() ? nullptr : a.constData(), durationSeconds > 0.0 ? static_cast<int64_t>(durationSeconds * 1000.0) : 0);
}

void CoreBridge::setSmtcPlayback(bool isPlaying, double positionSeconds)
{
    if (!m_handle || !m_smtcReady) return;
    iris_bridge_smtc_set_playback(m_handle, isPlaying, positionSeconds >= 0.0 ? static_cast<int64_t>(positionSeconds * 1000.0) : -1);
}

int CoreBridge::pollSmtcAction()
{
    return m_handle ? static_cast<int>(iris_bridge_smtc_poll_action(m_handle)) : SmtcNone;
}

void CoreBridge::onPollSmtcTimer()
{
    if (!m_handle || !m_smtcReady) return;
    for (int action = pollSmtcAction(); action != SmtcNone; action = pollSmtcAction()) {
        emit smtcActionReceived(action);
    }
}
