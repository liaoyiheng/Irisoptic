#include "CoreBridgeInternal.h"

extern "C" {
char *iris_desktop_discover_dlna_renderers(BridgeHandle *handle, uint64_t timeout_ms);
char *iris_desktop_cast_to_dlna_renderer(BridgeHandle *handle, const char *location, const char *uri, const char *metadata_nullable);
char *iris_desktop_report_playback_verified(BridgeHandle *handle, const char *candidate_id, int64_t startup_latency_ms_or_minus_one, int64_t checked_at_ms);
char *iris_desktop_playback_health(BridgeHandle *handle, const char *candidate_id);
}

void CoreBridge::discoverDlnaRenderersAsync(int timeoutMs)
{
    const auto timeout = static_cast<uint64_t>(timeoutMs > 0 ? timeoutMs : 3000);
    runAsyncJson(
        // Discovery can outlive the destructor's bounded wait.
        [timeout, handle = m_handleOwner](BridgeHandle *) {
            return takeDesktopRustString(iris_desktop_discover_dlna_renderers(handle.get(), timeout));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString error;
            const bool ok = parseBridgeJson(jsonText, obj, error);
            const auto devices = obj.value(QStringLiteral("data")).toArray().toVariantList();
            emit dlnaRenderersDiscovered(ok, devices, error);
        });
}

void CoreBridge::castToDlnaRendererAsync(QString location, QString uri, QString metadata)
{
    const QByteArray locationUtf8 = location.toUtf8();
    const QByteArray uriUtf8 = uri.toUtf8();
    const QByteArray metadataUtf8 = metadata.toUtf8();
    runAsyncJson(
        [locationUtf8, uriUtf8, metadataUtf8, handle = m_handleOwner](BridgeHandle *) {
            return takeDesktopRustString(iris_desktop_cast_to_dlna_renderer(
                handle.get(), locationUtf8.constData(), uriUtf8.constData(),
                metadataUtf8.isEmpty() ? nullptr : metadataUtf8.constData()));
        },
        [this](const QString &jsonText) {
            QJsonObject obj;
            QString error;
            const bool ok = parseBridgeJson(jsonText, obj, error);
            emit dlnaCastFinished(ok, error);
        });
}

void CoreBridge::reportPlaybackVerified(QString candidateId, int startupLatencyMs)
{
    const QByteArray candidateUtf8 = candidateId.toUtf8();
    const QString jsonText = takeDesktopRustString(iris_desktop_report_playback_verified(
        m_handle, candidateUtf8.constData(), startupLatencyMs, QDateTime::currentMSecsSinceEpoch()));
    QJsonObject obj;
    QString error;
    if (!parseBridgeJson(jsonText, obj, error)) {
        setLastError(error);
    }
}

QVariantMap CoreBridge::playbackHealth(QString candidateId)
{
    const QByteArray candidateUtf8 = candidateId.toUtf8();
    const QString jsonText = takeDesktopRustString(iris_desktop_playback_health(m_handle, candidateUtf8.constData()));
    QJsonObject obj;
    QString error;
    if (!parseBridgeJson(jsonText, obj, error)) {
        setLastError(error);
        return {};
    }
    return obj.value(QStringLiteral("data")).toObject().toVariantMap();
}
