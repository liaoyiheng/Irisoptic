#pragma once
#include "FeaturePresenter.h"
#include <QTimer>
#include <iris/player/HistoryThumbStore.h>

namespace iris::desktop {
class CatalogPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantList items MEMBER items_ NOTIFY changed)
    Q_PROPERTY(QVariantList days MEMBER days_ NOTIFY changed)
    Q_PROPERTY(QVariantList suggestions MEMBER suggestions_ NOTIFY changed)
    Q_PROPERTY(QVariantList watching MEMBER watching_ NOTIFY changed)
    Q_PROPERTY(QVariantMap favoriteIds MEMBER favoriteIds_ NOTIFY changed)
    Q_PROPERTY(QVariantMap detail MEMBER detail_ NOTIFY changed)
    Q_PROPERTY(bool needsKey MEMBER needsKey_ NOTIFY changed)
    Q_PROPERTY(bool hasMore MEMBER hasMore_ NOTIFY changed)
    Q_PROPERTY(bool busy READ busy NOTIFY changed)
    Q_PROPERTY(bool listBusy READ listBusy NOTIFY changed)
    Q_PROPERTY(bool detailBusy READ detailBusy NOTIFY changed)
    Q_PROPERTY(QStringList detailLoadingSections READ detailLoadingSections NOTIFY changed)
    Q_PROPERTY(QString detailError READ detailError NOTIFY changed)
public:
    CatalogPresenter(CoreBridge& core, bool anime);
    bool busy() const { return FeaturePresenter::busy() || listBusy_ || detailBusy_ || !detailLoadingSections_.isEmpty(); }
    bool listBusy() const { return listBusy_; }
    bool detailBusy() const { return detailBusy_; }
    QStringList detailLoadingSections() const { return detailLoadingSections_; }
    QString detailError() const { return detailError_; }
    Q_INVOKABLE void load(const QString& mode, const QVariantMap& filters);
    Q_INVOKABLE void more();
    Q_INVOKABLE void suggest(const QString& prefix);
    Q_INVOKABLE void open(const QVariantMap& key);
    Q_INVOKABLE void open(const QVariantMap& key, bool force);
    Q_INVOKABLE void favorite(const QVariantMap& item, bool desired);
    Q_INVOKABLE void refreshWatching();
    Q_INVOKABLE void refreshFavorites();
private:
    void loadPage(bool append, quint64 generation);
    void storeList(const QVariantMap& result, bool append);
    void loadBangumiDetail(const QVariantMap& params, const QStringList& sections, quint64 generation);
    bool anime_;
    bool needsKey_ = false, hasMore_ = false;
    bool listBusy_ = false, detailBusy_ = false, detailSectionFailed_ = false;
    int page_ = 1;
    quint64 watchingGeneration_ = 0, listGeneration_ = 0, detailGeneration_ = 0;
    QString mode_, activeDetailKeyId_, detailError_;
    QStringList detailLoadingSections_;
    QVariantMap filters_, detail_, favoriteIds_;
    QVariantList items_, days_, suggestions_, watching_;
};

class SourceSearchPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantMap pack MEMBER pack_ NOTIFY changed)
    Q_PROPERTY(QVariantList hits READ hits NOTIFY changed)
    Q_PROPERTY(QVariantList catalogHits MEMBER catalogHits_ NOTIFY changed)
    Q_PROPERTY(bool catalogSearching READ catalogSearching NOTIFY changed)
    Q_PROPERTY(QVariantList suggestions READ suggestions NOTIFY changed)
    Q_PROPERTY(QVariantList siteResults MEMBER siteResults_ NOTIFY changed)
    Q_PROPERTY(QVariantMap detail MEMBER detail_ NOTIFY changed)
    Q_PROPERTY(bool detailBusy READ detailBusy NOTIFY changed)
    Q_PROPERTY(bool resolving READ resolving NOTIFY changed)
    Q_PROPERTY(QVariantMap favoriteKeys MEMBER favoriteKeys_ NOTIFY changed)
    Q_PROPERTY(QString detailError READ detailError NOTIFY changed)
    Q_PROPERTY(QString notice READ notice NOTIFY changed)
    Q_PROPERTY(QVariantMap auth MEMBER auth_ NOTIFY changed)
    Q_PROPERTY(QVariantMap shareAuth READ shareAuth NOTIFY changed)
    Q_PROPERTY(QVariantList files MEMBER files_ NOTIFY changed)
    Q_PROPERTY(bool searching MEMBER searching_ NOTIFY changed)
    Q_PROPERTY(QString outcome MEMBER outcome_ NOTIFY changed)
    Q_PROPERTY(QString scope MEMBER scope_ NOTIFY changed)
public:
    explicit SourceSearchPresenter(CoreBridge& core);
    QVariantList hits() const { return hits_; }
    bool catalogSearching() const { return catalogSearching_; }
    QVariantList suggestions() const { return suggestions_; }
    QVariantMap shareAuth() const { return shareAuth_; }
    bool detailBusy() const { return detailBusy_; }
    bool resolving() const { return resolving_; }
    QString detailError() const { return detailError_; }
    QString notice() const { return notice_; }
    Q_INVOKABLE void refresh();
    Q_INVOKABLE void install(const QString& subscription);
    Q_INVOKABLE void checkUpdate(bool silent = false);
    void startupRefreshAndCheck();
    Q_INVOKABLE void rollback();
    Q_INVOKABLE void installFixture();
    Q_INVOKABLE void uninstall();
    Q_INVOKABLE void setSiteEnabled(const QString& siteKey, bool enabled);
    Q_INVOKABLE void search(const QString& query, const QString& scope);
    Q_INVOKABLE void cancel();
    Q_INVOKABLE void leave();
    Q_INVOKABLE void cancelSelection();
    Q_INVOKABLE void suggest(const QString& prefix);
    Q_INVOKABLE void retrySite(const QString& siteKey);
    Q_INVOKABLE void open(QVariantMap card, const QString& scope);
    Q_INVOKABLE void retryDetail();
    Q_INVOKABLE void favorite(bool desired);
    Q_INVOKABLE void refreshFavorites();
    Q_INVOKABLE void play(const QVariantMap& line, const QVariantMap& episode, qint64 position);
    Q_INVOKABLE void playTarget(const QVariantMap& target);
    Q_INVOKABLE void resume(const QVariantMap& history);
    Q_INVOKABLE void openAuth(const QString& panId);
    Q_INVOKABLE void authorizeShare();
    Q_INVOKABLE void startAuth(const QString& methodId);
    Q_INVOKABLE void advanceAuth(const QVariantMap& input);
    Q_INVOKABLE void cancelAuth();
    Q_INVOKABLE void chooseFile(const QVariantMap& file);
    void acceptLine(const QVariantMap& line, const QVariantMap& episode, const QVariantMap& response);
signals:
    void playRequested(const QVariantMap& request, const QVariantMap& metadata);
    void resolvingEpisode();
    void siteFinished(const QVariantMap& event);
    void searchFinished(const QString& outcome);
    void authenticationRequested();
    void fileSelectionRequested();
    void authorizationFinished();
private:
    void acceptSite(const QVariantMap& event);
    void acceptCatalog(QVariantList& source, const QVariant& response, const QString& error, quint64 generation);
    QVariantMap episodeParams(const QVariantMap& line, const QVariantMap& episode, qint64 position) const;
    void resolve(const QVariantMap& params);
    void acceptResolution(const QVariantMap& result);
    void offerAuth(const QVariantMap& requirement, const QString& entry);
    void acceptAuth(const QVariantMap& result);
    void pollAuth();
    void stopAuthPolling();
    void requestPlay(const QVariantMap& result);
    void changePack(const QString& method, const QString& notice, const QVariantMap& params = {});
    void resetDetail();
    QVariantMap pack_, detail_, auth_, pendingEpisode_, shareAuth_, detailCard_, favoriteKeys_;
    QVariantList hits_, catalogHits_, tmdbCatalogHits_, bangumiCatalogHits_, siteResults_, files_, suggestions_;
    int catalogPendingCount_ = 0;
    bool catalogSearching_ = false;
    QTimer panPoll_;
    quint64 catalogSearchGeneration_ = 0, detailGeneration_ = 0, resolveGeneration_ = 0, authGeneration_ = 0;
    QString scope_ = "drama", outcome_, detailError_, notice_;
    QVariant searchId_;
    bool searching_ = false, detailBusy_ = false, resolving_ = false, panPolling_ = false;
    bool startupUpdateChecked_ = false;
};

class LibraryPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantList items MEMBER items_ NOTIFY changed)
    Q_PROPERTY(bool hasMore MEMBER hasMore_ NOTIFY changed)
public:
    LibraryPresenter(CoreBridge& core, const QString& thumbs);
    Q_INVOKABLE void load(int section);
    Q_INVOKABLE void more();
    Q_INVOKABLE void remove(const QVariantMap& record);
    Q_INVOKABLE void removeHistory(const QVariantMap& record);
    Q_INVOKABLE void clearHistory();
    Q_INVOKABLE QString thumbnail(const QVariantMap& record) const;
signals:
    void historyRemoved();
private:
    friend class CatalogPresenter;
    void list(const QVariantMap& params, bool append);
    void prepareThumbnails(const QVariantList& rows, std::function<void()> ready);
    void applyRows(const QVariantList& rows, bool append, bool hasMore);
    iris::player::HistoryThumbStore thumbs_;
    QHash<QString, QString> thumbCache_;
    quint64 listGeneration_ = 0;
    QVariantList items_;
    int section_ = 0;
    bool hasMore_ = false, loadingThumbs_ = false;
};
}
