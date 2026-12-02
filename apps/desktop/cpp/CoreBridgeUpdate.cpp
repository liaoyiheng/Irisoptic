#include "CoreBridgeInternal.h"
extern "C" {
char *iris_desktop_get_app_update_config(BridgeHandle *handle);
char *iris_desktop_save_app_update_config(
    BridgeHandle *handle,
    const char *manifest_url_utf8,
    const char *mirror_urls_json_utf8
);
char *iris_desktop_set_ignored_update_version(BridgeHandle *handle, const char *version_utf8);
char *iris_desktop_check_app_update(
    BridgeHandle *handle,
    const char *current_version_utf8,
    uint8_t include_ignored
);
char *iris_desktop_download_app_update(
    BridgeHandle *handle,
    const char *version_utf8,
    const char *package_json_utf8,
    const char *cache_dir_utf8
);
char *iris_desktop_get_app_update_download_status(BridgeHandle *handle);
char *iris_desktop_cancel_app_update_download(BridgeHandle *handle);
char *iris_desktop_reset_app_update_download_status(BridgeHandle *handle);
}

namespace {

QString resolveUpdateCacheDir()
{
    QString base = QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation);
    if (base.isEmpty()) {
        base = QDir::tempPath() + QStringLiteral("/Irisoptic");
    }
    return QDir(base).filePath(QStringLiteral("cache"));
}

QVariantMap defaultDownloadStatusMap()
{
    return {
        {QStringLiteral("state"), QStringLiteral("idle")},
        {QStringLiteral("version"), QString()},
        {QStringLiteral("package_type"), QString()},
        {QStringLiteral("downloaded_bytes"), qint64(0)},
        {QStringLiteral("total_bytes"), qint64(0)},
        {QStringLiteral("percent"), 0},
        {QStringLiteral("speed_bytes_per_sec"), qint64(0)},
        {QStringLiteral("local_path"), QVariant()},
        {QStringLiteral("error"), QVariant()}
    };
}

QVariantMap makeUpdateErrorResult(const QString &error)
{
    return {
        {QStringLiteral("ok"), false},
        {QStringLiteral("error"), error}
    };
}

bool writePortableZipUpdaterScript(const QString &scriptPath)
{
    // Pure ASCII PowerShell script to wait for app exit, unpack portable zip, and relaunch.
    static const char kScript[] =
        "param(\n"
        "    [Parameter(Mandatory=$true)][int]$TargetPid,\n"
        "    [Parameter(Mandatory=$true)][string]$ZipPath,\n"
        "    [Parameter(Mandatory=$true)][string]$AppDir,\n"
        "    [Parameter(Mandatory=$true)][string]$ExePath\n"
        ")\n"
        "$ErrorActionPreference = 'Stop'\n"
        "for ($i = 0; $i -lt 60; $i++) {\n"
        "    if (-not (Get-Process -Id $TargetPid -ErrorAction SilentlyContinue)) { break }\n"
        "    Start-Sleep -Milliseconds 500\n"
        "}\n"
        "$extractDir = Join-Path $env:TEMP ('irisoptic-extract-' + [Guid]::NewGuid().ToString('N'))\n"
        "try {\n"
        "    New-Item -ItemType Directory -Path $extractDir -Force | Out-Null\n"
        "    Expand-Archive -LiteralPath $ZipPath -DestinationPath $extractDir -Force\n"
        "    $entries = @(Get-ChildItem -LiteralPath $extractDir -Force)\n"
        "    $srcDir = $extractDir\n"
        "    if ($entries.Count -eq 1 -and $entries[0].PSIsContainer) {\n"
        "        $srcDir = $entries[0].FullName\n"
        "    }\n"
        "    Copy-Item -LiteralPath (Get-ChildItem -LiteralPath $srcDir -Force).FullName -Destination $AppDir -Recurse -Force\n"
        "    Start-Sleep -Milliseconds 300\n"
        "    Start-Process -FilePath $ExePath -WorkingDirectory $AppDir\n"
        "} finally {\n"
        "    if (Test-Path -LiteralPath $extractDir) {\n"
        "        Remove-Item -LiteralPath $extractDir -Recurse -Force -ErrorAction SilentlyContinue\n"
        "    }\n"
        "}\n";

    QFile file(scriptPath);
    if (!file.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        return false;
    }
    const qint64 written = file.write(kScript, static_cast<qint64>(sizeof(kScript) - 1));
    file.close();
    return written == static_cast<qint64>(sizeof(kScript) - 1);
}

} // namespace

QString CoreBridge::appVersion() const
{
#ifdef IRISOPTIC_APP_VERSION
    const QString ver = QStringLiteral(IRISOPTIC_APP_VERSION).trimmed();
    return ver.isEmpty() ? QStringLiteral("0.1.0") : ver;
#else
    return QStringLiteral("0.1.0");
#endif
}

QVariantMap CoreBridge::getAppUpdateConfig()
{
    QVariantMap defaults{
        {QStringLiteral("manifest_url"), QString()},
        {QStringLiteral("mirror_urls"), QVariantList{}},
        {QStringLiteral("ignored_version"), QString()}
    };
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return defaults;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_app_update_config(m_handle)), obj, err)) {
        setLastError(err);
        return defaults;
    }
    setLastError(QString());
    QVariantMap data = obj.value(QStringLiteral("data")).toObject().toVariantMap();
    if (!data.contains(QStringLiteral("manifest_url"))) data.insert(QStringLiteral("manifest_url"), QString());
    if (!data.contains(QStringLiteral("mirror_urls"))) data.insert(QStringLiteral("mirror_urls"), QVariantList{});
    if (!data.contains(QStringLiteral("ignored_version"))) data.insert(QStringLiteral("ignored_version"), QString());
    return data;
}

QVariantMap CoreBridge::saveAppUpdateConfig(const QString &manifestUrl, const QVariantList &mirrorUrls)
{
    if (!m_handle) {
        const QString err = QStringLiteral("Rust bridge is not initialized");
        setLastError(err);
        return makeUpdateErrorResult(err);
    }
    QJsonArray mirrorArray;
    for (const QVariant &item : mirrorUrls) {
        const QString trimmed = item.toString().trimmed();
        if (!trimmed.isEmpty()) {
            mirrorArray.append(trimmed);
        }
    }
    const QByteArray manifestUtf8 = manifestUrl.trimmed().toUtf8();
    const QByteArray mirrorsUtf8 = QJsonDocument(mirrorArray).toJson(QJsonDocument::Compact);
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_save_app_update_config(
                m_handle, manifestUtf8.constData(), mirrorsUtf8.constData())),
            obj, err)) {
        setLastError(err);
        return makeUpdateErrorResult(err);
    }
    setLastError(QString());
    return {
        {QStringLiteral("ok"), true},
        {QStringLiteral("data"), obj.value(QStringLiteral("data")).toObject().toVariantMap()},
        {QStringLiteral("error"), QString()}
    };
}

bool CoreBridge::setIgnoredUpdateVersion(const QString &version)
{
    if (!m_handle) {
        setLastError(QStringLiteral("Rust bridge is not initialized"));
        return false;
    }
    const QString trimmed = version.trimmed();
    const QByteArray verUtf8 = trimmed.toUtf8();
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(
            takeDesktopRustString(iris_desktop_set_ignored_update_version(m_handle, verUtf8.constData())),
            obj, err)) {
        setLastError(err);
        return false;
    }
    setLastError(QString());
    if (!trimmed.isEmpty() && m_appUpdateAvailable) {
        m_appUpdateAvailable = false;
        emit appUpdateAvailableChanged();
    }
    return true;
}

void CoreBridge::checkAppUpdateAsync(bool includeIgnored)
{
    if (!m_handle) {
        const QString err = QStringLiteral("Rust bridge is not initialized");
        setLastError(err);
        emit appUpdateCheckFinished(false, {}, err);
        return;
    }
    const QByteArray versionUtf8 = appVersion().toUtf8();
    const uint8_t includeFlag = includeIgnored ? 1 : 0;
    runAsyncJson(
        [versionUtf8, includeFlag](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_check_app_update(h, versionUtf8.constData(), includeFlag));
        },
        [this, includeIgnored](const QString &jsonText) {
            QJsonObject obj;
            QString err;
            if (!parseBridgeJson(jsonText, obj, err)) {
                if (includeIgnored) {
                    setLastError(err);
                }
                emit appUpdateCheckFinished(false, {}, err);
                return;
            }
            const QVariantMap result = obj.value(QStringLiteral("data")).toObject().toVariantMap();
            const bool hasUpdate = result.value(QStringLiteral("has_update")).toBool();
            if (m_appUpdateAvailable != hasUpdate) {
                m_appUpdateAvailable = hasUpdate;
                emit appUpdateAvailableChanged();
            }
            setLastError(QString());
            emit appUpdateCheckFinished(true, result, QString());
        });
}

void CoreBridge::startAppUpdateDownloadAsync(const QString &version, const QVariantMap &packageInfo)
{
    const QString trimmedVersion = version.trimmed();
    if (!m_handle || trimmedVersion.isEmpty() || packageInfo.isEmpty()) {
        const QString err = !m_handle
            ? QStringLiteral("Rust bridge is not initialized")
            : QStringLiteral("更新包信息无效");
        setLastError(err);
        QVariantMap status = defaultDownloadStatusMap();
        status.insert(QStringLiteral("state"), QStringLiteral("failed"));
        status.insert(QStringLiteral("error"), err);
        emit appUpdateDownloadStatusChanged(status);
        emit appUpdateDownloadFinished(false, status, err);
        return;
    }

    const QString cacheDir = resolveUpdateCacheDir();
    QDir().mkpath(cacheDir);
    const QByteArray verUtf8 = trimmedVersion.toUtf8();
    const QByteArray pkgUtf8 = QJsonDocument(QJsonObject::fromVariantMap(packageInfo)).toJson(QJsonDocument::Compact);
    const QByteArray cacheUtf8 = cacheDir.toUtf8();

    m_appUpdatePollTimer.start();
    runAsyncJson(
        [verUtf8, pkgUtf8, cacheUtf8](BridgeHandle *h) {
            return takeDesktopRustString(iris_desktop_download_app_update(
                h, verUtf8.constData(), pkgUtf8.constData(), cacheUtf8.constData()));
        },
        [this](const QString &jsonText) {
            m_appUpdatePollTimer.stop();
            QJsonObject obj;
            QString err;
            const bool ok = parseBridgeJson(jsonText, obj, err);
            QVariantMap finalStatus = ok
                ? obj.value(QStringLiteral("data")).toObject().toVariantMap()
                : getAppUpdateDownloadStatus();
            if (!ok && finalStatus.value(QStringLiteral("error")).toString().isEmpty()) {
                finalStatus.insert(QStringLiteral("error"), err);
            }
            emit appUpdateDownloadStatusChanged(finalStatus);
            if (!ok) {
                setLastError(err);
                emit appUpdateDownloadFinished(false, finalStatus, err);
                return;
            }
            setLastError(QString());
            emit appUpdateDownloadFinished(true, finalStatus, QString());
        });
}

QVariantMap CoreBridge::getAppUpdateDownloadStatus()
{
    if (!m_handle) {
        return defaultDownloadStatusMap();
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_get_app_update_download_status(m_handle)), obj, err)) {
        return defaultDownloadStatusMap();
    }
    return obj.value(QStringLiteral("data")).toObject().toVariantMap();
}

bool CoreBridge::cancelAppUpdateDownload()
{
    if (!m_handle) {
        return false;
    }
    QJsonObject obj;
    QString err;
    if (!parseBridgeJson(takeDesktopRustString(iris_desktop_cancel_app_update_download(m_handle)), obj, err)) {
        setLastError(err);
        return false;
    }
    const QJsonValue dataVal = obj.value(QStringLiteral("data"));
    return dataVal.isObject()
        ? dataVal.toObject().value(QStringLiteral("cancelled")).toBool()
        : dataVal.toBool();
}

void CoreBridge::resetAppUpdateDownloadStatus()
{
    m_appUpdatePollTimer.stop();
    if (!m_handle) {
        return;
    }
    takeDesktopRustString(iris_desktop_reset_app_update_download_status(m_handle));
    emit appUpdateDownloadStatusChanged(getAppUpdateDownloadStatus());
}

void CoreBridge::onPollAppUpdateTimer()
{
    emit appUpdateDownloadStatusChanged(getAppUpdateDownloadStatus());
}

QVariantMap CoreBridge::installDownloadedUpdate(const QString &localPath, const QString &packageType)
{
    const QString trimmedPath = localPath.trimmed();
    if (trimmedPath.isEmpty()) {
        return makeUpdateErrorResult(QStringLiteral("安装包路径为空"));
    }
    const QFileInfo fileInfo(trimmedPath);
    if (!fileInfo.exists() || !fileInfo.isFile()) {
        return makeUpdateErrorResult(QStringLiteral("安装包文件不存在"));
    }

    const QString updatesDir = QDir(resolveUpdateCacheDir()).filePath(QStringLiteral("updates"));
    const QString canonicalUpdates = QFileInfo(updatesDir).canonicalFilePath();
    const QString cleanUpdates = canonicalUpdates.isEmpty() ? QDir::cleanPath(updatesDir) : canonicalUpdates;
    const QString canonicalFile = fileInfo.canonicalFilePath();
    const QString cleanFile = canonicalFile.isEmpty() ? QDir::cleanPath(fileInfo.absoluteFilePath()) : canonicalFile;
    if (!cleanFile.startsWith(cleanUpdates + QLatin1Char('/'), Qt::CaseInsensitive)) {
        return makeUpdateErrorResult(QStringLiteral("拒绝安装缓存目录以外的文件"));
    }

    const QString ext = fileInfo.suffix().toLower();
    const QString nativeFile = QDir::toNativeSeparators(cleanFile);

    if (packageType == QLatin1String("portable_zip") || ext == QLatin1String("zip")) {
        const QString scriptPath = QDir(QDir::tempPath()).filePath(QStringLiteral("irisoptic-updater.ps1"));
        if (!writePortableZipUpdaterScript(scriptPath)) {
            return makeUpdateErrorResult(QStringLiteral("无法写入便携包更新脚本"));
        }
        const QStringList args{
            QStringLiteral("-NoProfile"),
            QStringLiteral("-ExecutionPolicy"), QStringLiteral("Bypass"),
            QStringLiteral("-WindowStyle"), QStringLiteral("Hidden"),
            QStringLiteral("-File"), QDir::toNativeSeparators(scriptPath),
            QStringLiteral("-TargetPid"), QString::number(QCoreApplication::applicationPid()),
            QStringLiteral("-ZipPath"), nativeFile,
            QStringLiteral("-AppDir"), QDir::toNativeSeparators(QCoreApplication::applicationDirPath()),
            QStringLiteral("-ExePath"), QDir::toNativeSeparators(QCoreApplication::applicationFilePath())
        };
        if (!QProcess::startDetached(QStringLiteral("powershell.exe"), args)) {
            return makeUpdateErrorResult(QStringLiteral("无法启动便携包更新脚本"));
        }
        QTimer::singleShot(300, QCoreApplication::instance(), &QCoreApplication::quit);
        return {{QStringLiteral("ok"), true}};
    }

    if (ext != QLatin1String("exe") && ext != QLatin1String("msi")) {
        return makeUpdateErrorResult(QStringLiteral("不支持的安装包类型：%1").arg(ext));
    }
    const bool launched = (ext == QLatin1String("msi"))
        ? QProcess::startDetached(QStringLiteral("msiexec.exe"), {QStringLiteral("/i"), nativeFile})
        : QProcess::startDetached(nativeFile, {});
    if (!launched) {
        return makeUpdateErrorResult(QStringLiteral("无法启动安装程序"));
    }
    QTimer::singleShot(300, QCoreApplication::instance(), &QCoreApplication::quit);
    return {{QStringLiteral("ok"), true}};
}
