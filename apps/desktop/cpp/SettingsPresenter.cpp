#include "SettingsPresenter.h"
#include <QCoreApplication>
#include <QFile>
#include <QPointer>
#include <QThreadPool>
#include <QJsonDocument>
#include <QSaveFile>

namespace iris::desktop {
SettingsPresenter::SettingsPresenter(CoreBridge& core, const QString& themeFile)
    : FeaturePresenter(core), settings_(themeFile, QSettings::IniFormat),
      dark_(settings_.value("appearance/dark", true).toBool()),
      reducedMotion_(settings_.value("appearance/reducedMotion", false).toBool()),
      statsAlwaysOn_(settings_.value("player/statsAlwaysOn", false).toBool()),
      sideCollapsed_(settings_.value("layout/sideCollapsed", false).toBool()) {}

void SettingsPresenter::setDark(bool dark) {
    settings_.setValue("appearance/dark", dark);
    settings_.sync();
    if (settings_.status() != QSettings::NoError) {
        setError(tr("无法保存主题设置。"));
        return;
    }
    dark_ = dark;
    emit changed();
}

bool SettingsPresenter::saveFlag(const QString& key, bool value, bool& current) {
    settings_.setValue(key, value);
    settings_.sync();
    if (settings_.status() != QSettings::NoError) {
        setError(tr("无法保存桌面设置。"));
        return false;
    }
    current = value;
    setError({});
    return true;
}

void SettingsPresenter::setReducedMotion(bool enabled) {
    saveFlag("appearance/reducedMotion", enabled, reducedMotion_);
}

void SettingsPresenter::setStatsAlwaysOn(bool enabled) {
    const bool previous = statsAlwaysOn_;
    if (saveFlag("player/statsAlwaysOn", enabled, statsAlwaysOn_) && previous != statsAlwaysOn_)
        emit statsAlwaysOnChanged();
}

void SettingsPresenter::setSideCollapsed(bool collapsed) {
    saveFlag("layout/sideCollapsed", collapsed, sideCollapsed_);
}

void SettingsPresenter::clearNotice() {
    notice_.clear();
    emit changed();
}

void SettingsPresenter::load() {
    if (!tmdbBusy_)
        fetch("tmdb", "catalog.get_tmdb_config", {}, [this](const auto& data) { tmdb_ = data; });
    if (!bangumiBusy_)
        fetch("bangumi", "catalog.get_bangumi_config", {}, [this](const auto& data) { bangumi_ = data; });
    loadPans();
}

void SettingsPresenter::loadPans() {
    fetch("pans", "pan.capabilities", {}, [this](const auto& data) { pans_ = data.value("capabilities").toList(); });
    fetch("accounts", "pan.accounts", {}, [this](const auto& data) { accounts_ = data.value("accounts").toList(); });
}

bool SettingsPresenter::beginOperation(bool& busy) {
    if (busy)
        return false;
    busy = true;
    notice_.clear();
    setError({});
    return true;
}

void SettingsPresenter::runOperation(bool& busy, const QString& method, const QVariantMap& input, Result receive) {
    core_.call(method, input, this, [this, &busy, receive = std::move(receive)](const auto& data, const auto& error) {
        busy = false;
        if (!error.isEmpty()) {
            setError(error);
            return;
        }
        receive(data.toMap());
        emit changed();
    });
}

void SettingsPresenter::updateCatalog(bool tmdb, const QString& method, const QVariantMap& input, const QString& notice) {
    auto& busy = tmdb ? tmdbBusy_ : bangumiBusy_;
    if (!beginOperation(busy))
        return;
    const auto channel = tmdb ? "tmdb" : "bangumi";
    invalidate(channel);
    core_.call(method, input, this, [this, tmdb, &busy, notice](const auto&, const auto& error) {
        if (!error.isEmpty()) {
            busy = false;
            setError(error);
            return;
        }
        runOperation(busy, tmdb ? "catalog.get_tmdb_config" : "catalog.get_bangumi_config", {},
                     [this, tmdb, notice](const auto& result) {
            (tmdb ? tmdb_ : bangumi_) = result;
            notice_ = notice;
            emit catalogSettingsChanged();
        });
    });
}

void SettingsPresenter::saveTmdb(const QVariantMap& input) {
    updateCatalog(true, "catalog.set_tmdb_config", input, tr("TMDB 配置已保存。"));
}

void SettingsPresenter::clearTmdb() {
    updateCatalog(true, "catalog.clear_tmdb_credentials", {}, tr("已清除 TMDB 凭据。"));
}

void SettingsPresenter::testTmdb() {
    if (beginOperation(tmdbBusy_))
        runOperation(tmdbBusy_, "catalog.test_tmdb", {}, [this](const auto& result) {
            notice_ = result.value("ok").toBool() ? tr("TMDB 连接成功。") : tr("TMDB 测试失败。");
        });
}

void SettingsPresenter::saveBangumi(const QVariantMap& input) {
    updateCatalog(false, "catalog.set_bangumi_config", input, tr("Bangumi 配置已保存。"));
}

void SettingsPresenter::panAction(const QString& action, const QString& panId) {
    const QStringList actions{"verify", "delete_creds", "cleanup_temp_copies"};
    if (!actions.contains(action) || !beginOperation(panBusy_))
        return;
    runOperation(panBusy_, "pan." + action, {{"panId", panId}}, [this, action](const auto& data) {
        QString verificationError;
        if (action == "delete_creds")
            notice_ = tr("已清除本机网盘凭据。");
        else if (action == "cleanup_temp_copies")
            notice_ = tr("已清理 %1 个临时文件。").arg(data.value("deletedCount").toInt());
        else {
            const auto state = data.value("account").toMap().value("state", data.value("state")).toString();
            if (state == "ready") notice_ = tr("网盘凭据验证有效。");
            else if (state == "missing") notice_ = tr("网盘尚未配置凭据。");
            else if (state == "expired") notice_ = tr("网盘凭据已过期。");
            else
                verificationError = tr("无法验证网盘凭据，请检查后重试。");
        }
        panBusy_ = true;
        invalidate("accounts");
        runOperation(panBusy_, "pan.accounts", {}, [this, verificationError](const auto& result) {
            accounts_ = result.value("accounts").toList();
            if (!verificationError.isEmpty())
                setError(verificationError);
        });
    });
}

void SettingsPresenter::exportBackup(const QUrl& file) {
    if (!beginOperation(backupBusy_))
        return;
    core_.call("backup.export", {}, this, [this, path = file.toLocalFile()](const auto& payload, const auto& error) {
        if (!error.isEmpty()) {
            backupBusy_ = false;
            setError(error);
            return;
        }
        QThreadPool::globalInstance()->start([guard = QPointer(this), path, payload] {
            QSaveFile destination(path);
            const auto json = QJsonDocument::fromVariant(payload).toJson();
            const bool saved = destination.open(QIODevice::WriteOnly) &&
                               destination.write(json) == json.size() && destination.commit();
            QMetaObject::invokeMethod(QCoreApplication::instance(), [guard, saved] {
                if (!guard)
                    return;
                guard->backupBusy_ = false;
                if (saved) {
                    guard->notice_ = tr("备份已保存。");
                    emit guard->changed();
                } else {
                    guard->setError(tr("无法写入备份文件。"));
                }
            }, Qt::QueuedConnection);
        });
    });
}

void SettingsPresenter::restoreBackup(const QUrl& file, bool overwrite) {
    if (!beginOperation(backupBusy_))
        return;
    QThreadPool::globalInstance()->start([guard = QPointer(this), path = file.toLocalFile(), overwrite] {
        constexpr qint64 maxSize = 20 * 1024 * 1024;
        QFile source(path);
        QVariant payload;
        QString error;
        if (!source.open(QIODevice::ReadOnly) || source.size() > maxSize) {
            error = tr("无法读取备份文件，或文件超过 20 MB。");
        } else {
            const auto bytes = source.read(maxSize + 1);
            if (source.error() != QFileDevice::NoError || bytes.size() > maxSize) {
                error = tr("无法读取备份文件，或文件超过 20 MB。");
            } else {
                const auto json = QJsonDocument::fromJson(bytes);
                if (json.isObject())
                    payload = json.toVariant();
                else
                    error = tr("备份文件须包含 JSON 对象。");
            }
        }
        QMetaObject::invokeMethod(QCoreApplication::instance(), [guard, payload, error, overwrite] {
            if (!guard)
                return;
            if (!error.isEmpty()) {
                guard->backupBusy_ = false;
                guard->setError(error);
                return;
            }
            guard->runOperation(guard->backupBusy_, "backup.restore", {{"payload", payload}, {"overwriteExisting", overwrite}},
                                [guard](const auto&) {
                guard->notice_ = tr("备份已恢复。");
                emit guard->backupRestored();
            });
        }, Qt::QueuedConnection);
    });
}
}
