#pragma once
#include "FeaturePresenter.h"
#include <QSettings>
#include <QUrl>

namespace iris::desktop {
class SettingsPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(bool dark READ dark NOTIFY changed)
    Q_PROPERTY(bool reducedMotion READ reducedMotion NOTIFY changed)
    Q_PROPERTY(bool statsAlwaysOn READ statsAlwaysOn NOTIFY changed)
    Q_PROPERTY(bool sideCollapsed READ sideCollapsed NOTIFY changed)
    Q_PROPERTY(QString defaultEngine READ defaultEngine CONSTANT)
    Q_PROPERTY(QVariantMap tmdb MEMBER tmdb_ NOTIFY changed)
    Q_PROPERTY(QVariantMap bangumi MEMBER bangumi_ NOTIFY changed)
    Q_PROPERTY(QVariantList pans MEMBER pans_ NOTIFY changed)
    Q_PROPERTY(QVariantList accounts MEMBER accounts_ NOTIFY changed)
    Q_PROPERTY(QString notice MEMBER notice_ NOTIFY changed)
    Q_PROPERTY(bool tmdbBusy READ tmdbBusy NOTIFY changed)
    Q_PROPERTY(bool bangumiBusy READ bangumiBusy NOTIFY changed)
    Q_PROPERTY(bool panBusy READ panBusy NOTIFY changed)
    Q_PROPERTY(bool backupBusy READ backupBusy NOTIFY changed)
public:
    SettingsPresenter(CoreBridge& core, const QString& themeFile);
    bool dark() const { return dark_; }
    bool reducedMotion() const { return reducedMotion_; }
    bool statsAlwaysOn() const { return statsAlwaysOn_; }
    bool sideCollapsed() const { return sideCollapsed_; }
    bool tmdbBusy() const { return tmdbBusy_; }
    bool bangumiBusy() const { return bangumiBusy_; }
    bool panBusy() const { return panBusy_; }
    bool backupBusy() const { return backupBusy_; }
    QString defaultEngine() const { return QStringLiteral("libmpv"); }
    bool hasStatsAlwaysOn() const { return settings_.contains("player/statsAlwaysOn"); }
    QSettings::Status themeStatus() const { return settings_.status(); }
    Q_INVOKABLE void setDark(bool dark);
    Q_INVOKABLE void setReducedMotion(bool enabled);
    Q_INVOKABLE void setStatsAlwaysOn(bool enabled);
    Q_INVOKABLE void setSideCollapsed(bool collapsed);
    Q_INVOKABLE void clearNotice();
    Q_INVOKABLE void load();
    Q_INVOKABLE void saveTmdb(const QVariantMap& input);
    Q_INVOKABLE void clearTmdb();
    Q_INVOKABLE void testTmdb();
    Q_INVOKABLE void saveBangumi(const QVariantMap& input);
    Q_INVOKABLE void panAction(const QString& action, const QString& panId);
    Q_INVOKABLE void exportBackup(const QUrl& file);
    Q_INVOKABLE void restoreBackup(const QUrl& file, bool overwrite);
signals:
    void catalogSettingsChanged();
    void backupRestored();
    void statsAlwaysOnChanged();
private:
    bool saveFlag(const QString& key, bool value, bool& current);
    bool beginOperation(bool& busy);
    void runOperation(bool& busy, const QString& method, const QVariantMap& input, Result receive);
    void updateCatalog(bool tmdb, const QString& method, const QVariantMap& input, const QString& notice);
    void loadPans();
    QSettings settings_;
    QVariantMap tmdb_, bangumi_;
    QVariantList pans_, accounts_;
    QString notice_;
    bool dark_;
    bool reducedMotion_;
    bool statsAlwaysOn_;
    bool sideCollapsed_;
    bool tmdbBusy_ = false, bangumiBusy_ = false, panBusy_ = false, backupBusy_ = false;
};
}
