#pragma once
#include "FeaturePresenter.h"
#include <QTimer>

namespace iris::desktop {
class PlaybackPresenter;
class LivePresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantList rooms MEMBER rooms_ NOTIFY changed)
    Q_PROPERTY(int roomsRevision READ roomsRevision NOTIFY changed)
    Q_PROPERTY(QVariantList categories MEMBER categories_ NOTIFY changed)
    Q_PROPERTY(QVariantList danmaku MEMBER danmaku_ NOTIFY danmakuChanged)
    Q_PROPERTY(bool roomsBusy READ roomsBusy NOTIFY changed)
    Q_PROPERTY(QStringList loadingPlatforms READ loadingPlatforms NOTIFY changed)
    Q_PROPERTY(QVariantMap qr MEMBER qr_ NOTIFY changed)
    Q_PROPERTY(QVariantList accounts MEMBER accounts_ NOTIFY changed)
    Q_PROPERTY(QString platform MEMBER platform_ NOTIFY changed)
    Q_PROPERTY(QVariantMap activeRoom MEMBER activeRoom_ NOTIFY changed)
    Q_PROPERTY(QVariantList activeQualities MEMBER activeQualities_ NOTIFY changed)
public:
    explicit LivePresenter(CoreBridge& core);
    int roomsRevision() const { return roomsRevision_; }
    bool roomsBusy() const { return roomsBusy_; }
    QStringList loadingPlatforms() const { return loadingPlatforms_; }
    Q_INVOKABLE void browse(const QString& platform);
    Q_INVOKABLE void category(const QString& categoryId, int page);
    Q_INVOKABLE void enter(const QVariantMap& room, const QString& quality);
    Q_INVOKABLE bool tryNextStream();
    Q_INVOKABLE void leave();
    Q_INVOKABLE void startQr();
    Q_INVOKABLE void cancelQr();
    Q_INVOKABLE void refreshAccounts();
    Q_INVOKABLE void clearAccount(const QString& platform);
signals:
    void playRequested(const QVariantMap& request, const QVariantMap& metadata);
    void stopRequested();
    void qrLoginSucceeded();
    void danmakuChanged();
private:
    void loadPlaza(bool retainRooms);
    void mergePlatformRooms();
    void loadRooms(const QString& method, const QVariantMap& params, bool append);
    void stopGeneration(const QVariant& generation);
    void pollQr();
    QString platform_;
    QStringList loadingPlatforms_;
    QHash<QString, QVariantList> platformRooms_;
    QHash<QString, QString> platformErrors_;
    QVariant generation_;
    QHash<qulonglong, QVariantList> earlyDanmaku_;
    QVariantList rooms_, categories_, danmaku_, accounts_, activeQualities_, fallbackRequests_;
    QVariantMap qr_, activeRoom_, activeMetadata_;
    QTimer poll_;
    int roomsRevision_ = 0;
    bool polling_ = false, roomsBusy_ = false;
    quint64 roomSelection_ = 0, roomsGeneration_ = 0, qrGeneration_ = 0;
};

class IptvPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantList sources MEMBER sources_ NOTIFY changed)
    Q_PROPERTY(QVariantList channels MEMBER channels_ NOTIFY changed)
    Q_PROPERTY(QVariantMap epg MEMBER epg_ NOTIFY changed)
    Q_PROPERTY(QString sourceId MEMBER sourceId_ NOTIFY changed)
    Q_PROPERTY(int channelIndex MEMBER channelIndex_ NOTIFY changed)
    Q_PROPERTY(int channelsRevision READ channelsRevision NOTIFY changed)
    Q_PROPERTY(QVariantMap sourceErrors MEMBER sourceErrors_ NOTIFY changed)
    Q_PROPERTY(bool busy READ busy NOTIFY changed)
public:
    using FeaturePresenter::FeaturePresenter;
    bool busy() const { return FeaturePresenter::busy() || refreshing_.contains(sourceId_); }
    int channelsRevision() const { return channelsRevision_; }
    Q_INVOKABLE void start();
    Q_INVOKABLE void add(const QString& name, const QString& url, const QString& epgUrl);
    Q_INVOKABLE void remove(const QString& sourceId);
    Q_INVOKABLE void source(const QString& sourceId);
    Q_INVOKABLE void refresh(const QString& targetSourceId = QString());
    Q_INVOKABLE void select(int index, int line);
    Q_INVOKABLE void selectByNumber(int number);
    Q_INVOKABLE void leave();
    Q_INVOKABLE void step(int delta);
    Q_INVOKABLE void restore();
    void confirm(const QVariantMap& request, const QVariantMap& metadata);
signals:
    void playRequested(const QVariantMap& request, const QVariantMap& metadata);
private:
    void setSourceId(const QString& id);
    void snapshot(const QVariantMap& result);
    void maybeRestore();
    QVariantList sources_, channels_;
    QVariantMap epg_, last_, sourceErrors_;
    QHash<QString, quint64> refreshing_;
    quint64 refreshGeneration_ = 0;
    QString sourceId_;
    int channelIndex_ = -1, channelsRevision_ = 0;
    bool sourceLoaded_ = false;
};

class CastPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(QVariantList devices MEMBER devices_ NOTIFY changed)
    Q_PROPERTY(QVariantMap receiver MEMBER receiver_ NOTIFY changed)
    Q_PROPERTY(QString state MEMBER state_ NOTIFY changed)
    Q_PROPERTY(QString target READ target NOTIFY changed)
    Q_PROPERTY(qint64 remotePosition READ remotePosition NOTIFY changed)
    Q_PROPERTY(qint64 remoteDuration READ remoteDuration NOTIFY changed)
    Q_PROPERTY(bool supportsProgressReport READ supportsProgressReport NOTIFY changed)
    Q_PROPERTY(QString castTitle READ castTitle NOTIFY changed)
    Q_PROPERTY(QString castSubtitle READ castSubtitle NOTIFY changed)
    Q_PROPERTY(QString castScene READ castScene NOTIFY changed)
    Q_PROPERTY(QString incomingSender READ incomingSender NOTIFY changed)
    Q_PROPERTY(bool canSeek READ canSeek NOTIFY changed)
    Q_PROPERTY(bool canCast READ canCast NOTIFY changed)
public:
    CastPresenter(CoreBridge& core, PlaybackPresenter& playback);
    bool canCast() const;
    QString target() const { return target_; }
    qint64 remotePosition() const { return remotePosition_; }
    qint64 remoteDuration() const { return remoteDuration_; }
    bool supportsProgressReport() const { return supportsProgressReport_; }
    QString castTitle() const { return castTitle_; }
    QString castSubtitle() const { return castSubtitle_; }
    QString castScene() const { return castScene_; }
    QString incomingSender() const { return incomingSender_; }
    bool canSeek() const { return canSeek_; }
    Q_INVOKABLE void discover();
    Q_INVOKABLE void start(const QVariantMap& device);
    Q_INVOKABLE void control(const QString& action, qint64 position);
    Q_INVOKABLE void setReceiver(bool running);
    Q_INVOKABLE void stopIncomingPlayback();
signals:
    void receivedMedia();
private:
    void updateState(const QVariantMap& result);
    void handleIncomingCommand(const QVariantMap& event);
    void syncReceiverFeedback();
    void publishReceiverFeedback();
    PlaybackPresenter& playback_;
    QVariantList devices_;
    QVariantMap receiver_{{"running", false}};
    QString state_ = "idle";
    QString target_, castTitle_, castSubtitle_, castScene_, incomingSender_;
    QVariantMap castRequest_;
    QTimer feedback_, receiverFeedback_;
    QVariant receiverGeneration_;
    bool receiverFeedbackPending_ = false;
    qint64 remotePosition_ = -1;
    qint64 remoteDuration_ = -1;
    bool canSeek_ = false;
    bool supportsProgressReport_ = true;
};
}
