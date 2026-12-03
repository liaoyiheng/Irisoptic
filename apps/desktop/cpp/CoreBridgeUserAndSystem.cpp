#include "CoreBridgeInternal.h"
#include "HistoryThumbStore.h"

#include <QWindow>

extern "C" {
char *iris_bridge_list_favorites_json(BridgeHandle *handle, uint32_t limit);
char *iris_bridge_upsert_favorite_json(BridgeHandle *handle, const char *fav_json);
char *iris_bridge_remove_favorite_json(
    BridgeHandle *handle,
    const char *config_id,
    const char *site_key,
    const char *item_id
);
char *iris_bridge_list_watch_history_json(BridgeHandle *handle, uint32_t limit);
char *iris_bridge_save_watch_history_json(BridgeHandle *handle, const char *rec_json);
char *iris_desktop_clear_watch_history(BridgeHandle *handle);
char *iris_bridge_start_lan_server_json(BridgeHandle *handle, const char *device_name);
char *iris_bridge_export_backup_json(BridgeHandle *handle);
bool iris_bridge_smtc_init(BridgeHandle *handle, void *hwnd_ptr);
void iris_bridge_smtc_update_metadata(
    BridgeHandle *handle,
    const char *title,
    const char *artist,
    int64_t duration_ms
);
void iris_bridge_smtc_set_playback(BridgeHandle *handle, bool is_playing, int64_t position_ms);
int32_t iris_bridge_smtc_poll_action(BridgeHandle *handle);
}

namespace {
QJsonValue nullableJsonString(const QString &value)
{
    return value.isEmpty() ? QJsonValue(QJsonValue::Null) : QJsonValue(value);
}

void extractMediaKey(const QVariantMap &item, QString &configId, QString &siteKey, QString &itemId)
{
    const QVariantMap mk = item.value(QStringLiteral("media_key")).toMap();
    configId = mk.value(
                     QStringLiteral("config_id"),
                     item.value(QStringLiteral("configId"), QStringLiteral("desktop-active-config")))
                   .toString();
    siteKey = mk.value(
                    QStringLiteral("site_key"),
                    item.value(QStringLiteral("siteKey"), item.value(QStringLiteral("site"), QStringLiteral("local"))))
                  .toString();
    itemId = mk.value(
                   QStringLiteral("item_id"),
                   item.value(QStringLiteral("itemId"), item.value(QStringLiteral("id"))))
                 .toString();
}
} // namespace

QString CoreBridge::favoriteLookupKey(const QString &siteKey, const QString &itemId)
{
    return siteKey.trimmed() + QLatin1Char('\x1f') + itemId.trimmed();
}

void CoreBridge::refreshFavoritesCache()
{
    m_favoriteKeys.clear();
    m_favoritesInitialized = false;
    listFavorites(500);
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
    if (!m_handle) {
        return {};
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeRustString(iris_bridge_list_favorites_json(m_handle, static_cast<uint32_t>(limit > 0 ? limit : 100))),
            obj,
            err)) {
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
        m_favoritesInitialized = true;
    }
    return list;
}

bool CoreBridge::toggleFavorite(const QVariantMap &item)
{
    if (!m_handle) {
        return false;
    }
    QString configId;
    QString siteKey;
    QString itemId;
    extractMediaKey(item, configId, siteKey, itemId);
    if (itemId.isEmpty()) {
        return false;
    }

    if (!m_favoritesInitialized) {
        refreshFavoritesCache();
    }

    const QString lookupKey = favoriteLookupKey(siteKey, itemId);
    if (m_favoriteKeys.contains(lookupKey)) {
        const QByteArray c = configId.toUtf8();
        const QByteArray s = siteKey.toUtf8();
        const QByteArray i = itemId.toUtf8();
        QJsonObject obj;
        QString err;
        if (!parseBridgeJson(
                takeRustString(iris_bridge_remove_favorite_json(m_handle, c.constData(), s.constData(), i.constData())),
                obj,
                err)) {
            setLastError(err);
            return true;
        }
        m_favoriteKeys.remove(lookupKey);
        return false;
    }

    const QString poster = item.value(QStringLiteral("posterUrl"), item.value(QStringLiteral("poster_url"))).toString();
    const QString remarks = item.value(QStringLiteral("remarks"), item.value(QStringLiteral("badge"))).toString();
    QJsonObject payload{
        {QStringLiteral("media_key"), QJsonObject{
            {QStringLiteral("config_id"), configId},
            {QStringLiteral("site_key"), siteKey},
            {QStringLiteral("item_id"), itemId}}},
        {QStringLiteral("title"), item.value(QStringLiteral("title"), QStringLiteral("未命名影片")).toString()},
        {QStringLiteral("poster_url"), nullableJsonString(poster)},
        {QStringLiteral("remarks"), nullableJsonString(remarks)},
        {QStringLiteral("added_at_ms"), QDateTime::currentMSecsSinceEpoch()}
    };
    const QByteArray raw = QJsonDocument(payload).toJson(QJsonDocument::Compact);
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_upsert_favorite_json(m_handle, raw.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    m_favoriteKeys.insert(lookupKey);
    return true;
}

QVariantList CoreBridge::listWatchHistory(int limit)
{
    if (!m_handle) {
        return {};
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeRustString(iris_bridge_list_watch_history_json(
                m_handle, static_cast<uint32_t>(limit > 0 ? limit : 100))),
            obj,
            err)) {
        setLastError(err);
        return {};
    }
    return obj.value(QStringLiteral("history")).toArray().toVariantList();
}

bool CoreBridge::saveWatchHistory(const QVariantMap &rec)
{
    if (!m_handle) {
        return false;
    }
    QString configId;
    QString siteKey;
    QString itemId;
    extractMediaKey(rec, configId, siteKey, itemId);
    if (itemId.isEmpty()) {
        return false;
    }
    const QString poster = rec.value(QStringLiteral("posterUrl"), rec.value(QStringLiteral("poster_url"))).toString();
    QJsonObject payload{
        {QStringLiteral("media_key"), QJsonObject{
            {QStringLiteral("config_id"), configId},
            {QStringLiteral("site_key"), siteKey},
            {QStringLiteral("item_id"), itemId}}},
        {QStringLiteral("title"), rec.value(QStringLiteral("title"), QStringLiteral("未命名影片")).toString()},
        {QStringLiteral("poster_url"), nullableJsonString(poster)},
        {QStringLiteral("line_key"), rec.value(QStringLiteral("line_key"), rec.value(QStringLiteral("lineKey"), QStringLiteral("default"))).toString()},
        {QStringLiteral("episode_key"), rec.value(QStringLiteral("episode_key"), rec.value(QStringLiteral("episodeKey"), QStringLiteral("ep-1"))).toString()},
        {QStringLiteral("episode_name"), rec.value(QStringLiteral("episode_name"), rec.value(QStringLiteral("episodeName"), QStringLiteral("正片"))).toString()},
        {QStringLiteral("position_ms"), static_cast<qint64>(rec.value(QStringLiteral("position_ms"), 0).toLongLong())},
        {QStringLiteral("duration_ms"), rec.contains(QStringLiteral("duration_ms"))
            ? QJsonValue(static_cast<qint64>(rec.value(QStringLiteral("duration_ms")).toLongLong()))
            : QJsonValue(QJsonValue::Null)},
        {QStringLiteral("updated_at_ms"), QDateTime::currentMSecsSinceEpoch()}
    };
    const QByteArray raw = QJsonDocument(payload).toJson(QJsonDocument::Compact);
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_save_watch_history_json(m_handle, raw.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    return true;
}

bool CoreBridge::clearWatchHistory()
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    QJsonObject obj;
    QString err;
    const auto response = takeDesktopRustString(iris_desktop_clear_watch_history(m_handle));
    const bool ok = parseBridgeJson(response, obj, err);
    if (ok) {
        HistoryThumbStore::clearAll();
    }
    setLastError(err);
    return ok;
}

QString CoreBridge::startLanServer(const QString &deviceName)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return QString();
    }
    const QByteArray nameUtf8 = deviceName.trimmed().toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeRustString(iris_bridge_start_lan_server_json(
                m_handle, nameUtf8.isEmpty() ? nullptr : nameUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return QString();
    }
    const QString url = obj.value(QStringLiteral("url")).toString();
    if (m_lanServerUrl != url) {
        m_lanServerUrl = url;
        emit lanServerUrlChanged();
    }
    setLastError(QString());
    return m_lanServerUrl;
}

QString CoreBridge::exportBackupJson()
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return QString();
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeRustString(iris_bridge_export_backup_json(m_handle)), obj, err)) {
        setLastError(err);
        return QString();
    }
    return obj.value(QStringLiteral("backup")).toString();
}

bool CoreBridge::initSmtc(QObject *windowObj)
{
    if (!m_handle) {
        return false;
    }
    void *hwndPtr = nullptr;
    if (auto *window = qobject_cast<QWindow *>(windowObj)) {
        hwndPtr = reinterpret_cast<void *>(static_cast<uintptr_t>(window->winId()));
    }
    const bool ok = iris_bridge_smtc_init(m_handle, hwndPtr);
    if (m_smtcReady != ok) {
        m_smtcReady = ok;
        emit smtcReadyChanged();
    }
    m_smtcReady ? m_smtcPollTimer.start() : m_smtcPollTimer.stop();
    return ok;
}

void CoreBridge::updateSmtcMetadata(const QString &title, const QString &artist, double durationSeconds)
{
    if (!m_handle || !m_smtcReady) {
        return;
    }
    const QByteArray t = title.toUtf8();
    const QByteArray a = artist.toUtf8();
    iris_bridge_smtc_update_metadata(
        m_handle,
        t.isEmpty() ? nullptr : t.constData(),
        a.isEmpty() ? nullptr : a.constData(),
        durationSeconds > 0.0 ? static_cast<int64_t>(durationSeconds * 1000.0) : 0);
}

void CoreBridge::setSmtcPlayback(bool isPlaying, double positionSeconds)
{
    if (!m_handle || !m_smtcReady) {
        return;
    }
    iris_bridge_smtc_set_playback(
        m_handle,
        isPlaying,
        positionSeconds >= 0.0 ? static_cast<int64_t>(positionSeconds * 1000.0) : -1);
}

int CoreBridge::pollSmtcAction()
{
    return m_handle ? static_cast<int>(iris_bridge_smtc_poll_action(m_handle)) : SmtcNone;
}

void CoreBridge::onPollSmtcTimer()
{
    if (!m_handle || !m_smtcReady) {
        return;
    }
    for (int action = pollSmtcAction(); action != SmtcNone; action = pollSmtcAction()) {
        emit smtcActionReceived(action);
    }
}
