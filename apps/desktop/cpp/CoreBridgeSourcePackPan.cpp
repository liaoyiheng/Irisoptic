#include "CoreBridgeInternal.h"

extern "C" {
char *iris_desktop_install_or_update_source_pack(BridgeHandle *handle, const char *manifest_url_utf8);
char *iris_desktop_check_source_pack_update(BridgeHandle *handle);
char *iris_desktop_restore_cached_source_pack(BridgeHandle *handle);
char *iris_desktop_get_source_pack_status(BridgeHandle *handle);
char *iris_desktop_uninstall_source_pack(BridgeHandle *handle);
char *iris_desktop_get_pan_capabilities(BridgeHandle *handle);
char *iris_desktop_list_pan_accounts(BridgeHandle *handle);
char *iris_desktop_save_pan_creds(BridgeHandle *handle, const char *pan_id_utf8, const char *creds_json_utf8);
char *iris_desktop_delete_pan_creds(BridgeHandle *handle, const char *pan_id_utf8);
char *iris_desktop_verify_pan_creds(BridgeHandle *handle, const char *pan_id_utf8);
char *iris_desktop_supported_pan_qr_ids(BridgeHandle *handle);
char *iris_desktop_start_pan_qr_login(BridgeHandle *handle, const char *pan_id_utf8);
char *iris_desktop_poll_pan_qr_login(BridgeHandle *handle, const char *session_id_utf8);
char *iris_desktop_cancel_pan_qr_login(BridgeHandle *handle, const char *session_id_utf8);
char *iris_desktop_benchmark_source_pack_search(
    BridgeHandle *handle,
    const char *keyword_utf8,
    uint32_t max_concurrency,
    int64_t cancel_after_ms
);
}

void CoreBridge::applySourcePackStatus(const QVariantMap &status)
{
    if (m_sourcePackStatus == status) {
        return;
    }
    m_sourcePackStatus = status;
    emit sourcePackStatusChanged();
}

void CoreBridge::runSourcePackOperation(std::function<QString(BridgeHandle *)> worker)
{
    runAsyncJson(
        std::move(worker),
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                refreshSourcePackStatus();
                emit sourcePackOperationFinished(false, m_sourcePackStatus, err);
                return;
            }
            applySourcePackStatus(obj.value(QStringLiteral("data")).toObject().toVariantMap());
            setLastError(QString());
            refreshActiveSites();
            emit sourcePackOperationFinished(true, m_sourcePackStatus, QString());
        });
}

void CoreBridge::refreshSourcePackStatus()
{
    if (!m_handle) {
        return;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_source_pack_status(m_handle)), obj, err)) {
        return;
    }
    applySourcePackStatus(obj.value(QStringLiteral("data")).toObject().toVariantMap());
}

void CoreBridge::restoreCachedSourcePackAsync()
{
    runSourcePackOperation([](BridgeHandle *h) {
        return takeDesktopRustString(iris_desktop_restore_cached_source_pack(h));
    });
}

void CoreBridge::installOrUpdateSourcePackAsync(const QString &manifestUrl)
{
    const QString trimmed = manifestUrl.trimmed();
    if (trimmed.isEmpty()) {
        const QString err = QStringLiteral("Manifest URL is empty");
        setLastError(err);
        emit sourcePackOperationFinished(false, m_sourcePackStatus, err);
        return;
    }
    const QByteArray urlUtf8 = trimmed.toUtf8();
    runSourcePackOperation([urlUtf8](BridgeHandle *h) {
        return takeDesktopRustString(iris_desktop_install_or_update_source_pack(h, urlUtf8.constData()));
    });
}

void CoreBridge::checkSourcePackUpdateAsync()
{
    runSourcePackOperation([](BridgeHandle *h) {
        return takeDesktopRustString(iris_desktop_check_source_pack_update(h));
    });
}

bool CoreBridge::uninstallSourcePack()
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_uninstall_source_pack(m_handle)), obj, err)) {
        setLastError(err);
        return false;
    }
    applySourcePackStatus(obj.value(QStringLiteral("data")).toObject().toVariantMap());
    setLastError(QString());
    refreshActiveSites();
    return true;
}

void CoreBridge::loadPanCapabilitiesAsync()
{
    runAsyncJson(
        [](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_get_pan_capabilities(h));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit panCapabilitiesLoaded(false, {}, err);
                return;
            }
            setLastError(QString());
            emit panCapabilitiesLoaded(true, obj.value(QStringLiteral("data")).toArray().toVariantList(), QString());
        });
}

QVariantList CoreBridge::listPanAccounts() const
{
    if (!m_handle) {
        return {};
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_list_pan_accounts(m_handle)), obj, err)) {
        return {};
    }
    return obj.value(QStringLiteral("data")).toArray().toVariantList();
}

QVariantMap CoreBridge::savePanCreds(const QString &panId, const QVariantMap &creds)
{
    if (!m_handle) {
        const QString err = QStringLiteral("Rust bridge is not initialized");
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    const QString trimmedId = panId.trimmed();
    if (trimmedId.isEmpty()) {
        const QString err = QStringLiteral("Pan ID is empty");
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    QJsonObject credsObj;
    for (auto it = creds.cbegin(); it != creds.cend(); ++it) {
        credsObj.insert(it.key(), it.value().toString());
    }
    const QByteArray idUtf8 = trimmedId.toUtf8();
    const QByteArray credsUtf8 = QJsonDocument(credsObj).toJson(QJsonDocument::Compact);
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_save_pan_creds(m_handle, idUtf8.constData(), credsUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return {{QStringLiteral("ok"), false}, {QStringLiteral("error"), err}};
    }
    setLastError(QString());
    QVariantMap result = obj.value(QStringLiteral("data")).toObject().toVariantMap();
    result.insert(QStringLiteral("ok"), true);
    return result;
}

bool CoreBridge::deletePanCreds(const QString &panId)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmedId = panId.trimmed();
    if (trimmedId.isEmpty()) {
        setLastError(QStringLiteral("Pan ID is empty"));
        return false;
    }
    const QByteArray idUtf8 = trimmedId.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_delete_pan_creds(m_handle, idUtf8.constData())), obj, err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    return true;
}

void CoreBridge::verifyPanCredsAsync(const QString &panId)
{
    const QString trimmedId = panId.trimmed();
    if (trimmedId.isEmpty()) {
        const QString err = QStringLiteral("Pan ID is empty");
        setLastError(err);
        emit panCredsVerified(false, trimmedId, {}, err);
        return;
    }
    const QByteArray idUtf8 = trimmedId.toUtf8();
    runAsyncJson(
        [idUtf8](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_verify_pan_creds(h, idUtf8.constData()));
        },
        [this, trimmedId](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit panCredsVerified(false, trimmedId, {}, err);
                return;
            }
            setLastError(QString());
            emit panCredsVerified(
                true, trimmedId, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::benchmarkSourcePackSearchAsync(const QString &keyword, int maxConcurrency, int cancelAfterMs)
{
    const QString trimmedKeyword = keyword.trimmed();
    if (trimmedKeyword.isEmpty()) {
        const QString err = QStringLiteral("Benchmark keyword is empty");
        setLastError(err);
        emit sourcePackBenchmarked(false, {}, err);
        return;
    }
    const QByteArray kwUtf8 = trimmedKeyword.toUtf8();
    const uint32_t concurrency = static_cast<uint32_t>(maxConcurrency > 0 ? maxConcurrency : 10);
    const int64_t cancelMs = static_cast<int64_t>(cancelAfterMs);
    runAsyncJson(
        [kwUtf8, concurrency, cancelMs](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_benchmark_source_pack_search(
                h, kwUtf8.constData(), concurrency, cancelMs));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit sourcePackBenchmarked(false, {}, err);
                return;
            }
            setLastError(QString());
            emit sourcePackBenchmarked(true, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

QStringList CoreBridge::supportedPanQrIds() const
{
    if (!m_handle) {
        return {};
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_supported_pan_qr_ids(m_handle)), obj, err)) {
        return {};
    }
    QStringList ids;
    const QJsonArray arr = obj.value(QStringLiteral("data")).toArray();
    ids.reserve(arr.size());
    for (const QJsonValue &val : arr) {
        const QString id = val.toString().trimmed();
        if (!id.isEmpty()) {
            ids.append(id);
        }
    }
    return ids;
}

void CoreBridge::startPanQrLoginAsync(const QString &panId)
{
    const QString trimmedId = panId.trimmed();
    if (trimmedId.isEmpty()) {
        const QString err = QStringLiteral("Pan ID is empty");
        setLastError(err);
        emit panQrLoginStarted(false, trimmedId, {}, err);
        return;
    }
    const QByteArray idUtf8 = trimmedId.toUtf8();
    runAsyncJson(
        [idUtf8](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_start_pan_qr_login(h, idUtf8.constData()));
        },
        [this, trimmedId](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit panQrLoginStarted(false, trimmedId, {}, err);
                return;
            }
            setLastError(QString());
            emit panQrLoginStarted(
                true, trimmedId, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

void CoreBridge::pollPanQrLoginAsync(const QString &sessionId)
{
    const QString trimmedSessionId = sessionId.trimmed();
    if (trimmedSessionId.isEmpty()) {
        const QString err = QStringLiteral("Session ID is empty");
        setLastError(err);
        emit panQrLoginPolled(false, trimmedSessionId, {}, err);
        return;
    }
    const QByteArray sessionUtf8 = trimmedSessionId.toUtf8();
    runAsyncJson(
        [sessionUtf8](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_poll_pan_qr_login(h, sessionUtf8.constData()));
        },
        [this, trimmedSessionId](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                setLastError(err);
                emit panQrLoginPolled(false, trimmedSessionId, {}, err);
                return;
            }
            setLastError(QString());
            emit panQrLoginPolled(
                true, trimmedSessionId, obj.value(QStringLiteral("data")).toObject().toVariantMap(), QString());
        });
}

bool CoreBridge::cancelPanQrLogin(const QString &sessionId)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmedSessionId = sessionId.trimmed();
    if (trimmedSessionId.isEmpty()) {
        setLastError(QStringLiteral("Session ID is empty"));
        return false;
    }
    const QByteArray sessionUtf8 = trimmedSessionId.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_cancel_pan_qr_login(m_handle, sessionUtf8.constData())),
            obj,
            err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    return dataVal.isObject()
        ? dataVal.toObject().value(QStringLiteral("cancelled")).toBool()
        : dataVal.toBool();
}
