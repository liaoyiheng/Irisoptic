#pragma once
#include "CoreBridge.h"
#include <QHash>
#include <QSet>

namespace iris::desktop {
class FeaturePresenter : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool busy READ busy NOTIFY changed)
    Q_PROPERTY(QString error READ error NOTIFY changed)
public:
    explicit FeaturePresenter(CoreBridge& core) : core_(core) {}
    bool busy() const { return !pending_.isEmpty(); }
    QString error() const { return error_; }

signals:
    void changed();

protected:
    using Result = std::function<void(const QVariantMap&)>;
    void fetch(const QString& channel, const QString& method, const QVariantMap& params,
               Result receive = {}, CoreBridge::Lane lane = CoreBridge::Lane::General);
    void invalidate(const QString& channel);
    void setError(const QString& error);
    CoreBridge& core_;

private:
    QHash<QString, quint64> generations_;
    QSet<QString> pending_;
    QString error_;
};

QVariant field(const QVariantMap& object, const QString& key, const QString& alias = {});
QVariantMap mediaKey(const QVariantMap& object);
}
