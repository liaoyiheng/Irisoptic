#pragma once

#include <QMutex>
#include <QVariant>

namespace iris::desktop {
class PreviewCore {
public:
    explicit PreviewCore(QString cache);
    QVariant call(const QString& method, const QVariantMap& params, QString& error);
    QList<QVariantMap> search();

private:
    QVariant catalog(const QString& method, const QVariantMap& params);
    QVariant source(const QString& method, const QVariantMap& params);
    QVariant library(const QString& method, const QVariantMap& params);
    QVariant devices(const QString& method, const QVariantMap& params);
    QVariantMap play(const QString& scene, const QVariantMap& params);

    QMutex mutex_;
    QString clip_;
    QVariantMap settings_;
    QVariantMap pending_;
    QVariantMap lastChannel_;
    QVariantList catalogFavorites_, sourceFavorites_, history_, sources_;
    qulonglong nextId_ = 0;
    bool pack_ = true;
};
}
