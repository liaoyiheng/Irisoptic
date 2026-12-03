#include "CoreBridgeInternal.h"
#include "HeadlessSniffer.h"
#include "HistoryThumbStore.h"

#include <QMetaObject>
#include <QThread>
#include <QThreadPool>
#include <QUrl>

extern "C" {
BridgeHandle *iris_bridge_create(const char *db_path_utf8);
void iris_bridge_destroy(BridgeHandle *handle);
char *iris_bridge_core_version(BridgeHandle *handle);
char *iris_bridge_import_and_activate_json(
    BridgeHandle *handle,
    const char *config_id,
    const char *name,
    const char *source_url,
    const char *raw_text
);
char *iris_bridge_active_sites_json(BridgeHandle *handle);
char *iris_bridge_set_site_enabled(BridgeHandle *handle, const char *site_key, bool enabled);
void iris_bridge_free_string(char *ptr);
char *iris_bridge_import_config_url_json(
    BridgeHandle *handle,
    const char *id,
    const char *name,
    const char *url
);
char *iris_desktop_get_home_recommend_mode(BridgeHandle *handle);
char *iris_desktop_set_home_recommend_mode(BridgeHandle *handle, const char *mode_utf8);
}

CoreBridge::CoreBridge(const QString &dbPath, QObject *parent)
    : QObject(parent), m_sampleConfigPath(locateSampleConfigPath())
{
    m_smtcPollTimer.setInterval(150);
    connect(&m_smtcPollTimer, &QTimer::timeout, this, &CoreBridge::onPollSmtcTimer);
    m_appUpdatePollTimer.setInterval(250);
    connect(&m_appUpdatePollTimer, &QTimer::timeout, this, &CoreBridge::onPollAppUpdateTimer);

    m_sniffer = new HeadlessSniffer(this);
    connect(
        m_sniffer,
        &HeadlessSniffer::sniffCompleted,
        this,
        [this](bool ok, const QString &mediaUrl, const QVariantList &headers, const QString &formatHint, const QString &error) {
            QString truncUrl = mediaUrl;
            if (truncUrl.size() > 100) {
                truncUrl = truncUrl.left(97) + QStringLiteral("...");
            }
            qInfo() << "[CoreBridge] sniffCompleted ok:" << ok
                    << "mediaUrl:" << truncUrl
                    << "formatHint:" << formatHint
                    << "error:" << error;
            emit mediaSniffed(ok, mediaUrl, headers, formatHint, error);
        });

    const QByteArray dbPathUtf8 = dbPath.trimmed().toUtf8();
    m_handleOwner = std::shared_ptr<BridgeHandle>(
        iris_bridge_create(dbPathUtf8.isEmpty() ? nullptr : dbPathUtf8.constData()),
        iris_bridge_destroy);
    m_handle = m_handleOwner.get();
    if (!m_handle) {
        setLastError(QStringLiteral("Failed to initialize Rust iris-core bridge"));
        return;
    }
    m_coreVersion = takeRustString(iris_bridge_core_version(m_handle));
    m_homeRecommendMode = getHomeRecommendMode();
    refreshTmdbConfig();
    refreshActiveSites();
    refreshFavoritesCache();
    refreshConfigMetadata();
    refreshSourcePackStatus();
    restoreCachedSourcePackAsync();
}

CoreBridge::~CoreBridge()
{
    m_searchGen.fetch_add(1, std::memory_order_relaxed);
    m_smtcPollTimer.stop();
    if (m_appUpdatePollTimer.isActive()) {
        m_appUpdatePollTimer.stop();
        cancelAppUpdateDownload();
    }
    if (m_sniffer) {
        m_sniffer->cancel();
    }
    for (int waitedMs = 0;
         m_inFlightTasks && m_inFlightTasks->load(std::memory_order_acquire) > 0 && waitedMs < 5000;
         waitedMs += 10) {
        QThread::msleep(10);
    }
    m_handle = nullptr;
    m_handleOwner.reset();
}

QString CoreBridge::takeRustString(char *ptr)
{
    if (!ptr) {
        return QString();
    }
    QString result = QString::fromUtf8(ptr);
    iris_bridge_free_string(ptr);
    return result;
}

QString CoreBridge::takeDesktopRustString(char *ptr)
{
    if (!ptr) {
        return QString();
    }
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
        if (QFileInfo::exists(candidate)) {
            return QDir::cleanPath(candidate);
        }
        if (!dir.cdUp()) {
            break;
        }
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
    QThreadPool::globalInstance()->start(
        [self, handle, inFlight, worker = std::move(worker), onDone = std::move(onDone)]() mutable {
            struct InFlightGuard {
                std::shared_ptr<std::atomic<int>> counter;
                ~InFlightGuard() {
                    if (counter) {
                        counter->fetch_sub(1, std::memory_order_acq_rel);
                    }
                }
            } guard{inFlight};

            const QString resultJson = worker(handle);
            if (!self) {
                return;
            }
            QMetaObject::invokeMethod(
                self,
                [self, resultJson, onDone = std::move(onDone)]() {
                    if (self) {
                        onDone(resultJson);
                    }
                },
                Qt::QueuedConnection);
        });
}

void CoreBridge::setLastError(const QString &error)
{
    if (m_lastError == error) {
        return;
    }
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
    if (m_handle) {
        applySitesResponse(takeRustString(iris_bridge_active_sites_json(m_handle)));
    }
}

bool CoreBridge::importConfigFile(const QString &filePath)
{
    QString localPath = filePath.trimmed();
    if (localPath.isEmpty()) {
        setLastError(QStringLiteral("Config file path is empty"));
        return false;
    }
    if (localPath.startsWith(QStringLiteral("file:"), Qt::CaseInsensitive)) {
        localPath = QUrl(localPath).toLocalFile();
    }
    QFile file(localPath);
    if (!file.open(QIODevice::ReadOnly | QIODevice::Text)) {
        setLastError(QStringLiteral("Cannot open config file: %1").arg(localPath));
        return false;
    }
    return importConfigText(
        QUrl::fromLocalFile(QFileInfo(localPath).absoluteFilePath()).toString(),
        QString::fromUtf8(file.readAll()));
}

bool CoreBridge::importConfigText(const QString &sourceUrl, const QString &rawText)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString normalizedUrl = sourceUrl.trimmed().isEmpty()
        ? QStringLiteral("local://manual-config.json")
        : sourceUrl.trimmed();
    const QFileInfo info(QUrl(normalizedUrl).path());
    const QByteArray idUtf8 = QByteArrayLiteral("desktop-active-config");
    const QByteArray nameUtf8 = (info.fileName().isEmpty()
                                     ? QStringLiteral("Desktop Local Config")
                                     : info.fileName())
                                    .toUtf8();
    const QByteArray urlUtf8 = normalizedUrl.toUtf8();
    const QByteArray rawUtf8 = rawText.toUtf8();
    const bool ok = applySitesResponse(takeRustString(iris_bridge_import_and_activate_json(
        m_handle, idUtf8.constData(), nameUtf8.constData(), urlUtf8.constData(), rawUtf8.constData())));
    if (ok) {
        refreshConfigMetadata();
    }
    return ok;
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

void CoreBridge::importConfigUrlAsync(const QString &url)
{
    const QString trimmed = url.trimmed();
    const QUrl parsed(trimmed);
    const QByteArray idUtf8 = QByteArrayLiteral("desktop-active-config");
    const QByteArray nameUtf8 = (parsed.host().isEmpty() ? QStringLiteral("远程配置仓") : parsed.host()).toUtf8();
    const QByteArray urlUtf8 = trimmed.toUtf8();
    runAsyncJson(
        [idUtf8, nameUtf8, urlUtf8](BridgeHandle *h) {
            return takeRustString(iris_bridge_import_config_url_json(
                h, idUtf8.constData(), nameUtf8.constData(), urlUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit configImportFinished(false, 0, err);
                return;
            }
            if (obj.value(QStringLiteral("is_source_pack")).toBool()) {
                applySourcePackStatus(obj.value(QStringLiteral("source_pack_status")).toObject().toVariantMap());
                setLastError(QString());
                refreshActiveSites();
                emit configImportFinished(true, m_activeSites.size(), QString());
                emit sourcePackOperationFinished(true, m_sourcePackStatus, QString());
                return;
            }
            const bool ok = applySitesResponse(jsonText);
            if (ok) {
                refreshConfigMetadata();
            }
            emit configImportFinished(ok, ok ? m_activeSites.size() : 0, ok ? QString() : m_lastError);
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

QString CoreBridge::historyArtworkUrl(
    const QString &siteKey,
    const QString &itemId,
    const QString &fallbackPosterUrl) const
{
    const QString localThumb = HistoryThumbStore::resolveThumbUrl(siteKey, itemId);
    if (!localThumb.isEmpty()) {
        return localThumb;
    }
    return posterImageUrl(fallbackPosterUrl);
}

QString CoreBridge::getHomeRecommendMode() const
{
    if (!m_handle) {
        return m_homeRecommendMode;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_home_recommend_mode(m_handle)), obj, err)) {
        return m_homeRecommendMode;
    }
    const QString mode = obj.value(QStringLiteral("data")).toString();
    return mode.isEmpty() ? QStringLiteral("tmdb") : mode;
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
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_set_home_recommend_mode(m_handle, modeUtf8.constData())),
            obj,
            err)) {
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
