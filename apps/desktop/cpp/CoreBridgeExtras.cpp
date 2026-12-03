#include "CoreBridgeInternal.h"
#include "HistoryThumbStore.h"
extern "C" {
char *iris_desktop_list_configs(BridgeHandle *handle);
char *iris_desktop_set_active_config(BridgeHandle *handle, const char *config_id_utf8);
char *iris_desktop_get_active_config_meta(BridgeHandle *handle);
char *iris_desktop_benchmark_sites(BridgeHandle *handle);
char *iris_desktop_parse_live_playlist(BridgeHandle *handle, const char *url_or_text_utf8);
char *iris_desktop_parse_xmltv_guide(BridgeHandle *handle, const char *url_or_xml_utf8);
char *iris_desktop_get_setting(BridgeHandle *handle, const char *key_utf8);
char *iris_desktop_set_setting(BridgeHandle *handle, const char *key_utf8, const char *value_utf8);
char *iris_desktop_get_skip_intro_outro(BridgeHandle *handle, const char *site_key_utf8, const char *item_id_utf8);
char *iris_desktop_set_skip_intro_outro(
    BridgeHandle *handle,
    const char *site_key_utf8,
    const char *item_id_utf8,
    int64_t intro_ms,
    int64_t outro_ms
);
char *iris_desktop_restore_backup_json(BridgeHandle *handle, const char *json_utf8, uint8_t overwrite);
char *iris_desktop_delete_watch_history(BridgeHandle *handle, const char *site_key_utf8, const char *item_id_utf8);
char *iris_desktop_save_credential(const char *key_utf8, const char *secret_utf8);
char *iris_desktop_get_credential(const char *key_utf8);
char *iris_desktop_delete_credential(const char *key_utf8);
}

namespace {
constexpr auto kSelectedParserSettingKey = "desktop_selected_parser_id";
} // namespace

void CoreBridge::refreshConfigMetadata()
{
    if (!m_handle) {
        return;
    }

    QJsonObject reposObj;
    QString reposErr;
    if (parseBridgeJson(takeDesktopRustString(iris_desktop_list_configs(m_handle)), reposObj, reposErr)) {
        const QVariantList nextRepos = reposObj.value(QStringLiteral("data")).toArray().toVariantList();
        if (m_configRepos != nextRepos) {
            m_configRepos = nextRepos;
            emit configReposChanged();
        }
    }

    QJsonObject metaObj;
    QString metaErr;
    QVariantList nextLives;
    QVariantList nextParsers;
    if (parseBridgeJson(takeDesktopRustString(iris_desktop_get_active_config_meta(m_handle)), metaObj, metaErr)) {
        const QJsonObject meta = metaObj.value(QStringLiteral("data")).toObject();
        nextLives = meta.value(QStringLiteral("lives")).toArray().toVariantList();
        const QJsonArray parsersArr = meta.contains(QStringLiteral("parsers"))
            ? meta.value(QStringLiteral("parsers")).toArray()
            : meta.value(QStringLiteral("parses")).toArray();
        nextParsers = parsersArr.toVariantList();
    }
    if (m_activeLives != nextLives) {
        m_activeLives = nextLives;
        emit activeLivesChanged();
    }
    if (m_activeParsers != nextParsers) {
        m_activeParsers = nextParsers;
        emit activeParsersChanged();
    }

    const QString nextSelectedParser = getSetting(QLatin1String(kSelectedParserSettingKey), QString()).trimmed();
    if (m_selectedParserId != nextSelectedParser) {
        m_selectedParserId = nextSelectedParser;
        emit selectedParserIdChanged();
    }
}

void CoreBridge::setSelectedParserId(const QString &parserId)
{
    const QString trimmed = parserId.trimmed();
    if (m_selectedParserId == trimmed) {
        return;
    }
    if (m_handle && !setSetting(QLatin1String(kSelectedParserSettingKey), trimmed)) {
        return;
    }
    if (m_selectedParserId != trimmed) {
        m_selectedParserId = trimmed;
        emit selectedParserIdChanged();
    }
}

QVariantList CoreBridge::listConfigRepos()
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return {};
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_list_configs(m_handle)), obj, err)) {
        setLastError(err);
        return {};
    }
    const QVariantList repos = obj.value(QStringLiteral("data")).toArray().toVariantList();
    if (m_configRepos != repos) {
        m_configRepos = repos;
        emit configReposChanged();
    }
    setLastError(QString());
    return m_configRepos;
}

bool CoreBridge::switchConfigRepo(const QString &configId)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmed = configId.trimmed();
    if (trimmed.isEmpty()) {
        setLastError(QStringLiteral("Config ID is empty"));
        return false;
    }
    const QByteArray idUtf8 = trimmed.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_set_active_config(m_handle, idUtf8.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    invalidateSettingsCache();
    refreshActiveSites();
    refreshFavoritesCache();
    refreshConfigMetadata();
    setLastError(QString());
    return true;
}

void CoreBridge::benchmarkSitesAsync()
{
    runAsyncJson(
        [handle = m_handleOwner](BridgeHandle *) {
            return takeDesktopRustString(iris_desktop_benchmark_sites(handle.get()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit sitesBenchmarked(false, {}, err);
                return;
            }
            setLastError(QString());
            emit sitesBenchmarked(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::loadLivePlaylistAsync(const QString &urlOrText)
{
    const QString trimmed = urlOrText.trimmed();
    if (trimmed.isEmpty()) {
        const QString err = QStringLiteral("Live playlist URL or content is empty");
        setLastError(err);
        emit livePlaylistLoaded(false, {}, err);
        return;
    }
    const QByteArray inputUtf8 = trimmed.toUtf8();
    runAsyncJson(
        [inputUtf8, handle = m_handleOwner](BridgeHandle *) {
            return takeDesktopRustString(iris_desktop_parse_live_playlist(handle.get(), inputUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit livePlaylistLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit livePlaylistLoaded(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

void CoreBridge::loadXmltvGuideAsync(const QString &urlOrXml)
{
    const QString trimmed = urlOrXml.trimmed();
    if (trimmed.isEmpty()) {
        const QString err = QStringLiteral("XMLTV guide URL or content is empty");
        setLastError(err);
        emit xmltvGuideLoaded(false, {}, err);
        return;
    }
    const QByteArray inputUtf8 = trimmed.toUtf8();
    runAsyncJson(
        [inputUtf8, handle = m_handleOwner](BridgeHandle *) {
            return takeDesktopRustString(iris_desktop_parse_xmltv_guide(handle.get(), inputUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit xmltvGuideLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit xmltvGuideLoaded(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::invalidateSettingsCache()
{
    QMutexLocker locker(&m_settingsMutex);
    m_settingsCache.clear();
    m_missingSettingsCache.clear();
}

QString CoreBridge::getSetting(const QString &key, const QString &defaultValue) const
{
    const QString trimmedKey = key.trimmed();
    if (!m_handle || trimmedKey.isEmpty()) {
        return defaultValue;
    }

    {
        QMutexLocker locker(&m_settingsMutex);
        const auto it = m_settingsCache.constFind(trimmedKey);
        if (it != m_settingsCache.constEnd()) {
            return *it;
        }
        if (m_missingSettingsCache.contains(trimmedKey)) {
            return defaultValue;
        }
    }

    const QByteArray keyUtf8 = trimmedKey.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_setting(m_handle, keyUtf8.constData())), obj, err)) {
        return defaultValue;
    }
    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    if (dataVal.isNull() || dataVal.isUndefined()) {
        QMutexLocker locker(&m_settingsMutex);
        m_missingSettingsCache.insert(trimmedKey);
        return defaultValue;
    }
    const QString resolved = dataVal.isString() ? dataVal.toString() : dataVal.toVariant().toString();
    {
        QMutexLocker locker(&m_settingsMutex);
        m_missingSettingsCache.remove(trimmedKey);
        m_settingsCache.insert(trimmedKey, resolved);
    }
    return resolved;
}

bool CoreBridge::setSetting(const QString &key, const QString &value)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmedKey = key.trimmed();
    if (trimmedKey.isEmpty()) {
        setLastError(QStringLiteral("Setting key is empty"));
        return false;
    }
    const QByteArray keyUtf8 = trimmedKey.toUtf8();
    const QByteArray valueUtf8 = value.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_set_setting(m_handle, keyUtf8.constData(), valueUtf8.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    {
        QMutexLocker locker(&m_settingsMutex);
        m_missingSettingsCache.remove(trimmedKey);
        m_settingsCache.insert(trimmedKey, value);
    }
    if (trimmedKey == QLatin1String(kSelectedParserSettingKey)) {
        const QString normalized = value.trimmed();
        if (m_selectedParserId != normalized) {
            m_selectedParserId = normalized;
            emit selectedParserIdChanged();
        }
    }
    setLastError(QString());
    return true;
}

QVariantMap CoreBridge::getSkipIntroOutro(const QString &siteKey, const QString &itemId) const
{
    const QString trimmedSite = siteKey.trimmed();
    const QString trimmedItem = itemId.trimmed();
    if (!m_handle || trimmedSite.isEmpty() || trimmedItem.isEmpty()) {
        return {};
    }
    const QByteArray siteUtf8 = trimmedSite.toUtf8();
    const QByteArray itemUtf8 = trimmedItem.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_get_skip_intro_outro(m_handle, siteUtf8.constData(), itemUtf8.constData())),
            obj,
            err)) {
        return {};
    }
    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    return dataVal.isObject() ? dataVal.toObject().toVariantMap() : QVariantMap{};
}

bool CoreBridge::setSkipIntroOutro(const QString &siteKey, const QString &itemId, qint64 introMs, qint64 outroMs)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmedSite = siteKey.trimmed();
    const QString trimmedItem = itemId.trimmed();
    if (trimmedSite.isEmpty() || trimmedItem.isEmpty()) {
        setLastError(QStringLiteral("Site key or item ID is empty"));
        return false;
    }
    const QByteArray siteUtf8 = trimmedSite.toUtf8();
    const QByteArray itemUtf8 = trimmedItem.toUtf8();
    const int64_t safeIntro = introMs > 0 ? static_cast<int64_t>(introMs) : 0;
    const int64_t safeOutro = outroMs > 0 ? static_cast<int64_t>(outroMs) : 0;
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_set_skip_intro_outro(
                m_handle, siteUtf8.constData(), itemUtf8.constData(), safeIntro, safeOutro)),
            obj,
            err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    return true;
}

QVariantMap CoreBridge::restoreBackupJson(const QString &jsonText, bool overwrite)
{
    if (!m_handle) {
        const QString err = QStringLiteral("Rust bridge is not initialized");
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    if (jsonText.trimmed().isEmpty()) {
        const QString err = QStringLiteral("Backup JSON is empty");
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    const QByteArray jsonUtf8 = jsonText.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_restore_backup_json(m_handle, jsonUtf8.constData(), overwrite ? 1 : 0)),
            obj,
            err)) {
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }

    invalidateSettingsCache();
    refreshActiveSites();
    refreshFavoritesCache();
    refreshConfigMetadata();
    setLastError(QString());

    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    QVariantMap result = dataVal.isObject() ? dataVal.toObject().toVariantMap() : QVariantMap{};
    result.insert(QStringLiteral("ok"), true);
    if (!result.contains(QStringLiteral("data")) && !dataVal.isUndefined()) {
        result.insert(QStringLiteral("data"), dataVal.toVariant());
    }
    return result;
}

bool CoreBridge::deleteWatchHistory(const QString &siteKey, const QString &itemId)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmedSite = siteKey.trimmed();
    const QString trimmedItem = itemId.trimmed();
    if (trimmedSite.isEmpty() || trimmedItem.isEmpty()) {
        setLastError(QStringLiteral("Site key or item ID is empty"));
        return false;
    }
    const QByteArray siteUtf8 = trimmedSite.toUtf8();
    const QByteArray itemUtf8 = trimmedItem.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_delete_watch_history(m_handle, siteUtf8.constData(), itemUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return false;
    }
    HistoryThumbStore::deleteThumb(trimmedSite, trimmedItem);
    setLastError(QString());
    return true;
}

bool CoreBridge::saveCredential(const QString &key, const QString &secret)
{
    const QString trimmedKey = key.trimmed();
    if (trimmedKey.isEmpty()) {
        setLastError(QStringLiteral("Credential key is empty"));
        return false;
    }
    const QByteArray keyUtf8 = trimmedKey.toUtf8();
    const QByteArray secretUtf8 = secret.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_save_credential(keyUtf8.constData(), secretUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    return true;
}

QString CoreBridge::getCredential(const QString &key) const
{
    const QString trimmedKey = key.trimmed();
    if (trimmedKey.isEmpty()) {
        return QString();
    }
    const QByteArray keyUtf8 = trimmedKey.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_credential(keyUtf8.constData())), obj, err)) {
        return QString();
    }
    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    if (dataVal.isNull() || dataVal.isUndefined()) {
        return QString();
    }
    return dataVal.isString() ? dataVal.toString() : dataVal.toVariant().toString();
}

bool CoreBridge::deleteCredential(const QString &key)
{
    const QString trimmedKey = key.trimmed();
    if (trimmedKey.isEmpty()) {
        setLastError(QStringLiteral("Credential key is empty"));
        return false;
    }
    const QByteArray keyUtf8 = trimmedKey.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_delete_credential(keyUtf8.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    return true;
}
