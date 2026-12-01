#pragma once

#include <QList>
#include <QObject>
#include <QPointer>
#include <QSet>
#include <QString>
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

    Q_INVOKABLE QString posterImageUrl(const QString &rawUrl) const;
    Q_INVOKABLE QString getHomeRecommendMode() const;
    Q_INVOKABLE bool setHomeRecommendMode(const QString &mode);
    Q_INVOKABLE void loadDoubanRecommendationsAsync(const QString &category, int page = 1);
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
    Q_INVOKABLE QString startLanServer(const QString &deviceName = QStringLiteral("Irisoptic Desktop"));
    Q_INVOKABLE QString exportBackupJson();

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

    void configImportFinished(bool ok, int siteCount, const QString &error);
    void siteHomeLoaded(bool ok, const QVariantMap &data, const QString &error);
    void siteListLoaded(bool ok, const QVariantMap &data, const QString &error);
    void doubanRecommendationsLoaded(bool ok, const QVariantMap &data, const QString &error);
    void searchSiteUpdated(const QVariantMap &siteEntry);
    void searchCompleted(bool ok, const QVariantList &siteResults, const QString &error);
    void siteDetailLoaded(bool ok, const QVariantMap &detail, const QString &error);
    void episodeResolved(bool ok, const QVariantMap &outcome, const QString &error);
    void playLinesProbed(bool ok, const QVariantList &statuses, const QString &error);
    void danmakuLoaded(bool ok, const QVariantList &items, const QString &error);
    void mediaSniffed(
        bool ok,
        const QString &mediaUrl,
        const QVariantList &headers,
        const QString &formatHint,
        const QString &error
    );

private slots:
    void onPollSmtcTimer();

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
    static QString favoriteLookupKey(const QString &siteKey, const QString &itemId);

    BridgeHandle *m_handle = nullptr;
    HeadlessSniffer *m_sniffer = nullptr;
    QString m_coreVersion;
    QVariantList m_activeSites;
    QString m_lastError;
    QString m_sampleConfigPath;
    bool m_smtcReady = false;
    QString m_lanServerUrl;
    QString m_homeRecommendMode = QStringLiteral("douban");
    std::atomic<uint64_t> m_searchGen{0};
    QTimer m_smtcPollTimer;
    std::shared_ptr<std::atomic<int>> m_inFlightTasks = std::make_shared<std::atomic<int>>(0);
    QSet<QString> m_favoriteKeys;
};
