#include "FeaturePresenter.h"

namespace iris::desktop {
void FeaturePresenter::fetch(const QString& channel, const QString& method, const QVariantMap& params,
                             Result receive, CoreBridge::Lane lane) {
    const auto generation = ++generations_[channel];
    pending_.insert(channel);
    error_.clear();
    emit changed();
    core_.call(method, params, this, [this, channel, generation, receive](const QVariant& data, const QString& error) {
        if (generations_.value(channel) != generation)
            return;
        pending_.remove(channel);
        if (!error.isEmpty())
            error_ = error;
        else if (receive)
            receive(data.toMap());
        emit changed();
    }, lane);
}

void FeaturePresenter::invalidate(const QString& channel) {
    ++generations_[channel];
    pending_.remove(channel);
    emit changed();
}

void FeaturePresenter::setError(const QString& error) {
    error_ = error;
    emit changed();
}

QVariant field(const QVariantMap& object, const QString& key, const QString& alias) {
    return object.value(key, object.value(alias));
}

QVariantMap mediaKey(const QVariantMap& object) {
    auto key = field(object, "mediaKey", "media_key").toMap();
    if (key.isEmpty())
        key = object;
    return {{"config_id", field(key, "config_id", "configId")},
            {"site_key", field(key, "site_key", "siteKey")},
            {"item_id", field(key, "item_id", "itemId")}};
}
}
