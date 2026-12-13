#include "BrowsePresenters.h"

namespace iris::desktop {
namespace {
const QHash<QString, QStringList> sectionFields{
    {"episodes", {"episodes"}}, {"characters", {"characters"}}, {"persons", {"persons"}},
    {"related", {"relatedSubjects", "related"}}, {"subjects", {"subjects", "related", "appearances"}},
    {"counterparts", {"counterparts"}}
};
const QSet<QString> detailSectionFields{
    "episodes", "characters", "persons", "relatedSubjects", "subjects", "counterparts", "related", "appearances", "partialErrors"
};
}

CatalogPresenter::CatalogPresenter(CoreBridge& core, bool anime) : FeaturePresenter(core), anime_(anime) {
    connect(&core, &CoreBridge::eventReceived, this, [this](const QVariantMap& event) {
        if (event.value("collection") == "watch_history")
            refreshWatching();
        else if (event.value("collection") == "catalog_favorites")
            refreshFavorites();
    });
    refreshFavorites();
}

void CatalogPresenter::load(const QString& mode, const QVariantMap& filters) {
    const bool sameQuery = mode == mode_ && filters == filters_;
    mode_ = mode;
    filters_ = filters;
    const auto generation = ++listGeneration_;
    if (!sameQuery) {
        page_ = 1;
        hasMore_ = false;
        items_.clear();
        days_.clear();
    }
    listBusy_ = true;
    suggestions_.clear();
    invalidate("suggestions");
    setError({});
    if (anime_) {
        loadPage(false, generation);
    } else {
        core_.call("catalog.get_tmdb_config", {}, this, [this, generation](const auto& result, const auto& error) {
            if (generation != listGeneration_)
                return;
            if (error.isEmpty()) {
                needsKey_ = !result.toMap().value("configured").toBool();
                if (!needsKey_) {
                    emit changed();
                    loadPage(false, generation);
                    return;
                }
            }
            hasMore_ = false;
            listBusy_ = false;
            setError(error);
        });
    }
    refreshWatching();
    refreshFavorites();
}

void CatalogPresenter::loadPage(bool append, quint64 generation) {
    if (generation != listGeneration_)
        return;
    const int page = append ? page_ + 1 : 1;
    QString method;
    QVariantMap params = filters_;
    if (anime_) {
        method = mode_ == "search" ? "catalog.bangumi_search" :
            mode_ == "browse" ? "catalog.bangumi_browse" : "catalog.bangumi_calendar";
        if (mode_ == "browse" && params.value("season").toString().isEmpty())
            params.remove("season");
        if (mode_ != "home") {
            params.insert("offset", (page - 1) * 30);
            params.insert("limit", 30);
        }
    } else {
        method = mode_ == "search" ? "catalog.tmdb_search" :
            mode_ == "browse" ? "catalog.tmdb_discover" : "catalog.tmdb_home";
        params.insert("page", page);
    }
    core_.call(method, params, this, [this, generation, append, page](const auto& result, const auto& error) {
        if (generation != listGeneration_)
            return;
        listBusy_ = false;
        if (error.isEmpty()) {
            page_ = page;
            storeList(result.toMap(), append);
        }
        setError(error);
    });
}

void CatalogPresenter::storeList(const QVariantMap& result, bool append) {
    auto rows = result.value("items").toList();
    days_ = result.value("days").toList();
    if (!days_.isEmpty()) {
        for (const auto& day : days_) {
            if (day.toMap().value("weekday") == result.value("todayWeekday"))
                rows = day.toMap().value("items").toList();
        }
    }
    if (!append)
        items_.clear();
    items_.append(rows);
    hasMore_ = anime_ ? items_.size() < result.value("total").toInt() :
                      page_ < result.value("totalPages").toInt();
}

void CatalogPresenter::more() {
    if (!hasMore_ || listBusy_)
        return;
    const auto generation = ++listGeneration_;
    listBusy_ = true;
    setError({});
    loadPage(true, generation);
}

void CatalogPresenter::suggest(const QString& prefix) {
    suggestions_.clear();
    invalidate("suggestions");
    if (prefix.trimmed().isEmpty())
        return;
    fetch("suggestions", "catalog.suggest_titles", {{"prefix", prefix}, {"limit", 7},
          {"mode", anime_ ? "bangumi" : "tmdb"}}, [this](const auto& result) {
        suggestions_ = result.value("suggestions").toList();
    });
}

void CatalogPresenter::open(const QVariantMap& key) { open(key, false); }

void CatalogPresenter::open(const QVariantMap& key, bool force) {
    const auto provider = key.value("provider").toString();
    const bool bangumi = anime_ || provider == "bangumi";
    auto kind = key.value("kind").toString();
    if (kind.isEmpty())
        kind = bangumi ? "subject" : "tv";
    const auto id = key.value("id");
    const auto keyId = QStringLiteral("%1:%2:%3").arg(provider, kind, id.toString());
    if (!force && keyId == activeDetailKeyId_) {
        if (detailBusy_ || !detailLoadingSections_.isEmpty())
            return;
        if (!detail_.isEmpty() && detailError_.isEmpty() && !detailSectionFailed_)
            return;
    }

    const auto generation = ++detailGeneration_;
    activeDetailKeyId_ = keyId;
    detail_.clear();
    detailError_.clear();
    detailBusy_ = true;
    detailSectionFailed_ = false;
    QStringList sections;
    if (bangumi) {
        sections = kind == "character" || kind == "person" ? QStringList{"subjects", "counterparts"} :
                   QStringList{"episodes", "characters", "persons", "related"};
    }
    detailLoadingSections_ = sections;
    emit changed();
    const QVariantMap params{{"id", id}, {"kind", kind}};
    if (!bangumi) {
        core_.call("catalog.tmdb_detail", params, this, [this, generation](const auto& data, const auto& error) {
            if (generation != detailGeneration_)
                return;
            detail_ = data.toMap();
            detailError_ = error;
            detailBusy_ = false;
            emit changed();
        });
        return;
    }

    auto probe = params;
    probe.insert("cacheOnly", true);
    core_.call("catalog.bangumi_detail_core", probe, this,
               [this, params, sections, generation](const auto& data, const auto& error) {
        if (generation != detailGeneration_)
            return;
        const auto result = data.toMap();
        if (error.isEmpty() && result.value("cached").toBool() && result.value("complete").toBool()) {
            detail_ = result;
            detailBusy_ = false;
            detailLoadingSections_.clear();
            emit changed();
        } else {
            loadBangumiDetail(params, sections, generation);
        }
    });
}

void CatalogPresenter::loadBangumiDetail(const QVariantMap& params, const QStringList& sections, quint64 generation) {
    core_.call("catalog.bangumi_detail_core", params, this, [this, generation](const auto& data, const auto& error) {
        if (generation != detailGeneration_)
            return;
        const auto result = data.toMap();
        for (auto it = result.cbegin(); it != result.cend(); ++it) {
            if (!detailSectionFields.contains(it.key()) || !detail_.contains(it.key()))
                detail_.insert(it.key(), it.value());
        }
        detailError_ = error;
        detailBusy_ = false;
        emit changed();
    });
    for (const auto& section : sections) {
        auto sectionParams = params;
        sectionParams.insert("section", section);
        core_.call("catalog.bangumi_detail_section", sectionParams, this,
                   [this, generation, section](const auto& data, const auto& error) {
            if (generation != detailGeneration_)
                return;
            if (error.isEmpty()) {
                const auto result = data.toMap();
                for (const auto& key : sectionFields.value(section)) {
                    if (result.contains(key))
                        detail_.insert(key, result.value(key));
                }
            } else {
                detailSectionFailed_ = true;
                auto partialErrors = detail_.value("partialErrors").toList();
                partialErrors.append(QVariantMap{{"section", section}, {"message", error}});
                detail_.insert("partialErrors", partialErrors);
            }
            detailLoadingSections_.removeOne(section);
            emit changed();
        });
    }
}
}
