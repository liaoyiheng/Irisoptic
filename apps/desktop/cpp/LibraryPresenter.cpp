#include "BrowsePresenters.h"
#include <QCoreApplication>
#include <QFileInfo>
#include <QPointer>
#include <QUrl>

namespace iris::desktop {
LibraryPresenter::LibraryPresenter(CoreBridge& core, const QString& thumbs)
    : FeaturePresenter(core), thumbs_(thumbs) {
    setParent(&core);
    connect(&core, &CoreBridge::eventReceived, this, [this](const QVariantMap& event) {
        if (event.value("kind") != "library_changed")
            return;
        const auto collection = event.value("collection").toString();
        if (collection.isEmpty() || (collection == "catalog_favorites" && section_ == 0) ||
            (collection == "source_favorites" && section_ == 1) ||
            (collection == "watch_history" && (section_ == 2 || section_ == 3 || section_ == 4)))
            load(section_);
    });
}

void LibraryPresenter::load(int section) {
    if (section_ != section) {
        section_ = section;
        items_.clear();
        hasMore_ = false;
    }
    list({{"limit", 60}}, false);
}

void LibraryPresenter::list(const QVariantMap& params, bool append) {
    static const QStringList methods{"library.list_catalog_favorites", "library.list_source_favorites",
                                    "library.continue_watching", "library.watch_history", "library.continue_watching"};
    const auto generation = ++listGeneration_;
    loadingThumbs_ = false;
    if (section_ < 0 || section_ >= methods.size()) {
        invalidate("list");
        return;
    }
    auto input = params;
    if (section_ == 2 || section_ == 4)
        input.insert("scope", section_ == 2 ? "drama" : "anime");
    fetch("list", methods[section_], input, [this, append, generation](const auto& result) {
        const auto rows = result.value("items").toList();
        const auto hasMore = result.value("hasMore").toBool();
        loadingThumbs_ = true;
        prepareThumbnails(rows, [this, rows, append, hasMore, generation] {
            if (generation != listGeneration_)
                return;
            applyRows(rows, append, hasMore);
            emit changed();
        });
    });
}

void LibraryPresenter::prepareThumbnails(const QVariantList& rows, std::function<void()> ready) {
    QSet<QString> missing;
    for (const auto& row : rows) {
        const auto ref = field(row.toMap(), "thumbRef", "thumb_ref").toString();
        if (!ref.isEmpty() && !thumbCache_.contains(ref))
            missing.insert(ref);
    }
    if (missing.isEmpty()) {
        ready();
        return;
    }
    QThreadPool::globalInstance()->start([guard = QPointer(this), store = thumbs_, missing, ready = std::move(ready)] {
        QHash<QString, QString> found;
        for (const auto& ref : missing) {
            const auto path = store.pathFor(ref);
            if (QFileInfo(path).isFile())
                found.insert(ref, QUrl::fromLocalFile(path).toString());
        }
        QMetaObject::invokeMethod(QCoreApplication::instance(), [guard, found, ready] {
            if (!guard)
                return;
            guard->thumbCache_.insert(found);
            ready();
        }, Qt::QueuedConnection);
    });
}

void LibraryPresenter::applyRows(const QVariantList& rows, bool append, bool hasMore) {
    loadingThumbs_ = false;
    if (!append)
        items_.clear();
    items_.append(rows);
    hasMore_ = hasMore;
}

void LibraryPresenter::more() {
    if (!hasMore_ || busy() || loadingThumbs_ || items_.isEmpty())
        return;
    const auto last = items_.constLast().toMap();
    list({{"limit", 60}, {"cursorUpdatedAtMs", field(last, "updatedAtMs", "updated_at_ms")},
          {"cursorKey", mediaKey(last)}}, true);
}

void LibraryPresenter::remove(const QVariantMap& record) {
    const bool catalog = section_ == 0;
    const auto method = catalog ? "library.set_catalog_favorite" :
        section_ == 1 ? "library.set_source_favorite" : "library.remove_watch_history";
    QVariantMap params{{"desired", false}, {"title", record.value("title")}};
    if (catalog)
        params.insert("key", record.value("key"));
    else
        params.insert("mediaKey", mediaKey(record));
    fetch("mutation", method, params, [this](const auto&) { load(section_); });
}

void LibraryPresenter::removeHistory(const QVariantMap& record) {
    core_.call("library.remove_watch_history", {{"mediaKey", mediaKey(record)}}, this,
               [this](const auto&, const auto& error) {
        if (!error.isEmpty()) {
            setError(error);
            return;
        }
        load(section_);
        emit historyRemoved();
    });
}

void LibraryPresenter::clearHistory() {
    fetch("mutation", "library.clear_watch_history", {}, [this](const auto&) { load(section_); });
}

QString LibraryPresenter::thumbnail(const QVariantMap& record) const {
    return thumbCache_.value(field(record, "thumbRef", "thumb_ref").toString());
}

void CatalogPresenter::refreshWatching() {
    const auto generation = ++watchingGeneration_;
    fetch("watching", "library.continue_watching", {{"scope", anime_ ? "anime" : "drama"}}, [this, generation](const auto& result) {
        const auto rows = result.value("items").toList();
        auto publish = [guard = QPointer(this), rows, generation] {
            if (!guard || guard->watchingGeneration_ != generation)
                return;
            guard->watching_ = rows;
            emit guard->changed();
        };
        if (auto* library = core_.findChild<LibraryPresenter*>(Qt::FindDirectChildrenOnly))
            library->prepareThumbnails(rows, std::move(publish));
        else
            publish();
    });
}

void CatalogPresenter::refreshFavorites() {
    fetch("favorites", "library.list_catalog_favorites", {{"provider", anime_ ? "bangumi" : "tmdb"}, {"limit", 500}},
          [this](const auto& result) {
        favoriteIds_.clear();
        for (const auto& row : result.value("items").toList()) {
            const auto key = row.toMap().value("key").toMap();
            const auto id = key.value("id").toString();
            favoriteIds_.insert(id, true);
            favoriteIds_.insert(QStringLiteral("%1:%2:%3").arg(key.value("provider").toString(), key.value("kind").toString(), id), true);
        }
    });
}

void CatalogPresenter::favorite(const QVariantMap& item, bool desired) {
    fetch("favorite", "library.set_catalog_favorite", {{"key", item.value("key")}, {"desired", desired},
          {"title", item.value("title")}, {"posterUrl", field(item, "posterUrl", "poster_url")}},
          [this](const auto&) { refreshFavorites(); });
}

void SourceSearchPresenter::refreshFavorites() {
    fetch("favorites", "library.list_source_favorites", {{"limit", 500}}, [this](const auto& result) {
        favoriteKeys_.clear();
        for (const auto& row : result.value("items").toList()) {
            const auto key = mediaKey(row.toMap());
            favoriteKeys_.insert(QStringLiteral("%1|%2|%3").arg(key.value("config_id").toString(),
                                 key.value("site_key").toString(), key.value("item_id").toString()), true);
        }
    });
}

void SourceSearchPresenter::favorite(bool desired) {
    auto card = detail_.value("card").toMap();
    fetch("favorite", "library.set_source_favorite", {{"mediaKey", mediaKey(card)}, {"desired", desired},
          {"title", card.value("title")}, {"posterUrl", field(card, "posterUrl", "poster_url")},
          {"siteName", field(card, "siteName", "site_name")}, {"packName", field(card, "packName", "pack_name")},
          {"remarks", card.value("remarks")}}, [this](const auto&) { refreshFavorites(); });
}

}
