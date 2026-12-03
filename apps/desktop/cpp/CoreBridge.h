#pragma once

#include <QHash>
#include <QList>
#include <QMutex>
#include <QObject>
#include <QPointer>
#include <QSet>
#include <QString>
#include <QStringList>
#include <QTimer>
#include <QVariantList>
#include <QVariantMap>

#include <atomic>
#include <cstdint>
#include <functional>
#include <memory>

struct BridgeHandle;
class HeadlessSniffer;
class QJsonObject;

class CoreBridge : public QObject
{
    Q_OBJECT

    Q_PROPERTY(QString coreVersion READ coreVersion CONSTANT)
    Q_PROPERTY(QVariantList activeSites READ activeSites NOTIFY activeSitesChanged)
    Q_PROPERTY(QString lastError READ lastError NOTIFY lastErrorChanged)
    Q_PROPERTY(QString sampleConfigPath READ sampleConfigPath CONSTANT)
    Q_PROPERTY(bool smtcReady READ smtcReady NOTIFY smtcReadyChanged)
    Q_PROPERTY(QString lanServerUrl READ lanServerUrl NOTIFY lanServerUrlChanged)
    Q_PROPERTY(QString homeRecommendMode READ homeRecommendMode NOTIFY homeRecommendModeChanged)
    Q_PROPERTY(QVariantMap tmdbConfig READ tmdbConfig NOTIFY tmdbConfigChanged)
    Q_PROPERTY(bool tmdbConfigured READ tmdbConfigured NOTIFY tmdbConfigChanged)
    Q_PROPERTY(QVariantList configRepos READ configRepos NOTIFY configReposChanged)
    Q_PROPERTY(QVariantList activeLives READ activeLives NOTIFY activeLivesChanged)
    Q_PROPERTY(QVariantList activeParsers READ activeParsers NOTIFY activeParsersChanged)
    Q_PROPERTY(QString selectedParserId READ selectedParserId WRITE setSelectedParserId NOTIFY selectedParserIdChanged)
    Q_PROPERTY(QVariantMap sourcePackStatus READ sourcePackStatus NOTIFY sourcePackStatusChanged)
    Q_PROPERTY(QString appVersion READ appVersion CONSTANT)
    Q_PROPERTY(bool appUpdateAvailable READ appUpdateAvailable NOTIFY appUpdateAvailableChanged)

public:
    enum SmtcAction {
        SmtcNone = 0,
        SmtcPlay = 1,
        SmtcPause = 2,
        SmtcToggle = 3,
        SmtcNext = 4,
        SmtcPrev = 5,
        SmtcStop = 6
    };
    Q_ENUM(SmtcAction)

    explicit CoreBridge(const QString &dbPath = QString(), QObject *parent = nullptr);
    ~CoreBridge() override;

    bool isReady() const { return m_handle != nullptr; }
    QString coreVersion() const { return m_coreVersion; }
    QVariantList activeSites() const { return m_activeSites; }
    QString lastError() const { return m_lastError; }
    QString sampleConfigPath() const { return m_sampleConfigPath; }
    bool smtcReady() const { return m_smtcReady; }
    QString lanServerUrl() const { return m_lanServerUrl; }
    QString homeRecommendMode() const { return m_homeRecommendMode; }
    QVariantMap tmdbConfig() const { return m_tmdbConfig; }
    bool tmdbConfigured() const { return !m_tmdbConfig.value(QStringLiteral("api_key")).toString().trimmed().isEmpty(); }
    QVariantList configRepos() const { return m_configRepos; }
    QVariantList activeLives() const { return m_activeLives; }
    QVariantList activeParsers() const { return m_activeParsers; }
    QString selectedParserId() const { return m_selectedParserId; }
    QVariantMap sourcePackStatus() const { return m_sourcePackStatus; }
    QString appVersion() const;
    bool appUpdateAvailable() const { return m_appUpdateAvailable; }
    Q_INVOKABLE void setSelectedParserId(const QString &parserId);

    Q_INVOKABLE QString posterImageUrl(const QString &rawUrl) const;
    Q_INVOKABLE QString historyArtworkUrl(
        const QString &siteKey,
        const QString &itemId,
        const QString &fallbackPosterUrl = QString()
    ) const;
    Q_INVOKABLE QString getHomeRecommendMode() const;
    Q_INVOKABLE bool setHomeRecommendMode(const QString &mode);
    Q_INVOKABLE QVariantMap getTmdbConfig() const;
    Q_INVOKABLE bool setTmdbConfig(const QVariantMap &config);
    Q_INVOKABLE void testTmdbConnectionAsync(const QVariantMap &overrideConfig = QVariantMap());
    Q_INVOKABLE void loadTmdbHomeFeedAsync();
    Q_INVOKABLE void loadTmdbDetailAsync(const QString &mediaType, qulonglong tmdbId);
    Q_INVOKABLE void loadTmdbSeasonDetailAsync(qulonglong seriesId, int seasonNumber);
    Q_INVOKABLE void loadTmdbCollectionDetailAsync(qulonglong collectionId);
    Q_INVOKABLE QVariantList listSearchHistory(int limit = 12) const;
    Q_INVOKABLE bool clearSearchHistory();

    Q_INVOKABLE bool importConfigFile(const QString &filePath);
    Q_INVOKABLE bool importConfigText(const QString &sourceUrl, const QString &rawText);
    Q_INVOKABLE void setSiteEnabled(const QString &siteKey, bool enabled);
    Q_INVOKABLE QVariantMap resolveDemoPlay(const QString &url);

    Q_INVOKABLE void importConfigUrlAsync(const QString &url);
    Q_INVOKABLE void loadSiteHomeAsync(const QString &siteKey);
    Q_INVOKABLE void loadSiteListAsync(
        const QString &siteKey,
        const QString &categoryId,
        const QString &filtersJson = QString(),
        int page = 1
    );
    Q_INVOKABLE void searchActiveSitesAsync(const QString &keyword);
    Q_INVOKABLE void loadSiteDetailAsync(const QString &siteKey, const QString &itemId);
    Q_INVOKABLE void resolveEpisodeAsync(
        const QString &siteKey,
        const QString &itemId,
        const QString &lineKey,
        const QString &epKey,
        const QString &epName,
        const QString &epToken
    );
    Q_INVOKABLE void probePlayLinesAsync(const QVariantList &lines, int maxLines = 6);
    Q_INVOKABLE void discoverDlnaRenderersAsync(int timeoutMs = 3000);
    Q_INVOKABLE void castToDlnaRendererAsync(QString location, QString uri, QString metadata);
    Q_INVOKABLE void reportPlaybackVerified(QString candidateId, int startupLatencyMs);
    Q_INVOKABLE QVariantMap playbackHealth(QString candidateId);
    Q_INVOKABLE void fetchDanmakuAsync(
        const QString &title,
        const QString &episodeName,
        const QString &year = QString(),
        const QString &directUrl = QString()
    );
    Q_INVOKABLE void sniffMediaUrlAsync(
        const QString &pageUrl,
        const QVariantList &headers = {},
        int timeoutMs = 10000
    );
    Q_INVOKABLE void cancelSniff();

    Q_INVOKABLE QVariantList listFavorites(int limit = 100);
    Q_INVOKABLE bool isItemFavorited(const QString &siteKey, const QString &itemId) const;
    Q_INVOKABLE bool toggleFavorite(const QVariantMap &item);
    Q_INVOKABLE QVariantList listWatchHistory(int limit = 100);
    Q_INVOKABLE bool saveWatchHistory(const QVariantMap &rec);
    Q_INVOKABLE bool clearWatchHistory();
    Q_INVOKABLE QString startLanServer(const QString &deviceName = QStringLiteral("Irisoptic Desktop"));
    Q_INVOKABLE QString exportBackupJson();

    Q_INVOKABLE QVariantList listConfigRepos();
    Q_INVOKABLE bool switchConfigRepo(const QString &configId);
    Q_INVOKABLE void benchmarkSitesAsync();
    Q_INVOKABLE void loadLivePlaylistAsync(const QString &urlOrText);
    Q_INVOKABLE void loadXmltvGuideAsync(const QString &urlOrXml);
    Q_INVOKABLE QString getSetting(const QString &key, const QString &defaultValue = QString()) const;
    Q_INVOKABLE bool setSetting(const QString &key, const QString &value);
    Q_INVOKABLE QVariantMap getSkipIntroOutro(const QString &siteKey, const QString &itemId) const;
    Q_INVOKABLE bool setSkipIntroOutro(const QString &siteKey, const QString &itemId, qint64 introMs, qint64 outroMs);
    Q_INVOKABLE QVariantMap restoreBackupJson(const QString &jsonText, bool overwrite = true);
    Q_INVOKABLE bool deleteWatchHistory(const QString &siteKey, const QString &itemId);
    Q_INVOKABLE bool saveCredential(const QString &key, const QString &secret);
    Q_INVOKABLE QString getCredential(const QString &key) const;
    Q_INVOKABLE bool deleteCredential(const QString &key);

    Q_INVOKABLE void restoreCachedSourcePackAsync();
    Q_INVOKABLE void installOrUpdateSourcePackAsync(const QString &manifestUrl);
    Q_INVOKABLE void checkSourcePackUpdateAsync();
    Q_INVOKABLE bool uninstallSourcePack();
    Q_INVOKABLE void refreshSourcePackStatus();
    Q_INVOKABLE void loadPanCapabilitiesAsync();
    Q_INVOKABLE QVariantList listPanAccounts() const;
    Q_INVOKABLE QVariantMap savePanCreds(const QString &panId, const QVariantMap &creds);
    Q_INVOKABLE bool deletePanCreds(const QString &panId);
    Q_INVOKABLE void verifyPanCredsAsync(const QString &panId);
    Q_INVOKABLE QStringList supportedPanQrIds() const;
    Q_INVOKABLE void startPanQrLoginAsync(const QString &panId);
    Q_INVOKABLE void pollPanQrLoginAsync(const QString &sessionId);
    Q_INVOKABLE bool cancelPanQrLogin(const QString &sessionId);
    Q_INVOKABLE void benchmarkSourcePackSearchAsync(
        const QString &keyword,
        int maxConcurrency = 10,
        int cancelAfterMs = 0
    );
    Q_INVOKABLE QVariantMap getAppUpdateConfig();
    Q_INVOKABLE QVariantMap saveAppUpdateConfig(const QString &manifestUrl, const QVariantList &mirrorUrls);
    Q_INVOKABLE bool setIgnoredUpdateVersion(const QString &version);
    Q_INVOKABLE void checkAppUpdateAsync(bool includeIgnored);
    Q_INVOKABLE void startAppUpdateDownloadAsync(const QString &version, const QVariantMap &packageInfo);
    Q_INVOKABLE QVariantMap getAppUpdateDownloadStatus();
    Q_INVOKABLE bool cancelAppUpdateDownload();
    Q_INVOKABLE void resetAppUpdateDownloadStatus();
    Q_INVOKABLE QVariantMap installDownloadedUpdate(const QString &localPath, const QString &packageType);

    Q_INVOKABLE bool initSmtc(QObject *windowObj);
    Q_INVOKABLE void updateSmtcMetadata(const QString &title, const QString &artist, double durationSeconds);
    Q_INVOKABLE void setSmtcPlayback(bool isPlaying, double positionSeconds);
    Q_INVOKABLE int pollSmtcAction();

signals:
    void activeSitesChanged();
    void lastErrorChanged();
    void smtcReadyChanged();
    void smtcActionReceived(int action);
    void lanServerUrlChanged();
    void homeRecommendModeChanged();
    void tmdbConfigChanged();
    void configReposChanged();
    void activeLivesChanged();
    void activeParsersChanged();
    void selectedParserIdChanged();

    void configImportFinished(bool ok, int siteCount, const QString &error);
    void siteHomeLoaded(bool ok, const QVariantMap &data, const QString &error);
    void siteListLoaded(bool ok, const QVariantMap &data, const QString &error);
    void tmdbConnectionTested(bool ok, const QVariantMap &result, const QString &error);
    void tmdbHomeFeedLoaded(bool ok, const QVariantMap &data, const QString &error);
    void tmdbDetailLoaded(bool ok, const QVariantMap &data, const QString &error);
    void tmdbSeasonDetailLoaded(bool ok, const QVariantMap &data, const QString &error);
    void tmdbCollectionDetailLoaded(bool ok, const QVariantMap &data, const QString &error);
    void searchSiteUpdated(const QVariantMap &siteEntry);
    void searchCompleted(bool ok, const QVariantList &siteResults, const QString &error);
    void siteDetailLoaded(bool ok, const QVariantMap &detail, const QString &error);
    void episodeResolved(bool ok, const QVariantMap &outcome, const QString &error);
    void playLinesProbed(bool ok, const QVariantList &statuses, const QString &error);
    void dlnaRenderersDiscovered(bool ok, const QVariantList &devices, const QString &error);
    void dlnaCastFinished(bool ok, const QString &error);
    void danmakuLoaded(bool ok, const QVariantList &items, const QString &error);
    void sitesBenchmarked(bool ok, const QVariantList &results, const QString &error);
    void livePlaylistLoaded(bool ok, const QVariantList &groups, const QString &error);
    void xmltvGuideLoaded(bool ok, const QVariantMap &guide, const QString &error);
    void mediaSniffed(
        bool ok,
        const QString &mediaUrl,
        const QVariantList &headers,
        const QString &formatHint,
        const QString &error
    );
    void sourcePackStatusChanged();
    void sourcePackOperationFinished(bool ok, const QVariantMap &status, const QString &error);
    void panCapabilitiesLoaded(bool ok, const QVariantList &capabilities, const QString &error);
    void panCredsVerified(bool ok, const QString &panId, const QVariantMap &result, const QString &error);
    void panQrLoginStarted(bool ok, const QString &panId, const QVariantMap &session, const QString &error);
    void panQrLoginPolled(bool ok, const QString &sessionId, const QVariantMap &result, const QString &error);
    void sourcePackBenchmarked(bool ok, const QVariantMap &report, const QString &error);
    void appUpdateAvailableChanged();
    void appUpdateCheckFinished(bool ok, const QVariantMap &result, const QString &error);
    void appUpdateDownloadStatusChanged(const QVariantMap &status);
    void appUpdateDownloadFinished(bool ok, const QVariantMap &status, const QString &error);

private slots:
    void onPollSmtcTimer();
    void onPollAppUpdateTimer();

private:
    static QString takeRustString(char *ptr);
    static QString takeDesktopRustString(char *ptr);
    static QString locateSampleConfigPath();
    static bool parseBridgeJson(const QString &jsonText, QJsonObject &outObj, QString &outError);
    void runAsyncJson(
        std::function<QString(BridgeHandle *)> worker,
        std::function<void(const QString &)> onDone
    );
    bool applySitesResponse(const QString &jsonText);
    void setLastError(const QString &error);
    void refreshActiveSites();
    void refreshFavoritesCache();
    void refreshConfigMetadata();
    void refreshTmdbConfig();
    void runTmdbObjectTask(
        std::function<QString(BridgeHandle *)> worker,
        std::function<void(bool, const QVariantMap &, const QString &)> emitSignal
    );
    void invalidateSettingsCache();
    void applySourcePackStatus(const QVariantMap &status);
    void runSourcePackOperation(std::function<QString(BridgeHandle *)> worker);
    static QString favoriteLookupKey(const QString &siteKey, const QString &itemId);

    std::shared_ptr<BridgeHandle> m_handleOwner;
    BridgeHandle *m_handle = nullptr;
    HeadlessSniffer *m_sniffer = nullptr;
    QString m_coreVersion;
    QVariantList m_activeSites;
    QVariantList m_configRepos;
    QVariantList m_activeLives;
    QVariantList m_activeParsers;
    QString m_selectedParserId;
    QVariantMap m_sourcePackStatus;
    QString m_lastError;
    QString m_sampleConfigPath;
    bool m_smtcReady = false;
    bool m_appUpdateAvailable = false;
    QString m_lanServerUrl;
    QString m_homeRecommendMode = QStringLiteral("tmdb");
    QVariantMap m_tmdbConfig;
    std::atomic<uint64_t> m_searchGen{0};
    QTimer m_smtcPollTimer;
    QTimer m_appUpdatePollTimer;
    std::shared_ptr<std::atomic<int>> m_inFlightTasks = std::make_shared<std::atomic<int>>(0);
    QSet<QString> m_favoriteKeys;
    bool m_favoritesInitialized = false;
    mutable QMutex m_settingsMutex;
    mutable QHash<QString, QString> m_settingsCache;
    mutable QSet<QString> m_missingSettingsCache;
};
