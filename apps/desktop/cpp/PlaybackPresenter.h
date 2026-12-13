#pragma once
#include "FeaturePresenter.h"
#include <iris/player/HistoryThumbStore.h>
#include <iris/player/MpvVideoItem.h>
#include <QPointer>
#include <QTimer>
#include <QUrl>

namespace iris::desktop {
class SettingsPresenter;
class PlaybackPresenter final : public FeaturePresenter {
    Q_OBJECT
    Q_PROPERTY(bool active READ active NOTIFY changed)
    Q_PROPERTY(QString scene READ scene NOTIFY changed)
    Q_PROPERTY(QVariantMap metadata READ metadata NOTIFY changed)
    Q_PROPERTY(bool autoNext READ autoNext NOTIFY changed)
    Q_PROPERTY(bool infoPinned READ infoPinned NOTIFY changed)
    Q_PROPERTY(bool danmakuEnabled READ danmakuEnabled NOTIFY changed)
    Q_PROPERTY(int danmakuFontSize READ danmakuFontSize NOTIFY changed)
    Q_PROPERTY(double danmakuOpacity READ danmakuOpacity NOTIFY changed)
    Q_PROPERTY(bool initialized READ initialized NOTIFY changed)
    Q_PROPERTY(qint64 proxySpeed READ proxySpeed NOTIFY statisticsChanged)
public:
    PlaybackPresenter(CoreBridge& core, QString thumbs, SettingsPresenter& settings);
    bool active() const { return !request_.isEmpty(); }
    QString scene() const { return request_.value("scene").toString(); }
    QVariantMap metadata() const { return metadata_; }
    QVariantMap request() const { return request_; }
    bool autoNext() const { return autoNext_; }
    bool infoPinned() const;
    bool danmakuEnabled() const { return danmakuEnabled_; }
    int danmakuFontSize() const { return danmakuFontSize_; }
    double danmakuOpacity() const { return danmakuOpacity_; }
    bool initialized() const { return engine_; }
    qint64 proxySpeed() const { return proxySpeed_; }
    qint64 position() const;
    QVariantMap receiverFeedback() const;
    Q_INVOKABLE void attach(QObject* engine);
    Q_INVOKABLE void refresh();
    Q_INVOKABLE void stop();
    Q_INVOKABLE void retry();
    Q_INVOKABLE void setAutoNext(bool enabled);
    Q_INVOKABLE void setInfoPinned(bool enabled);
    Q_INVOKABLE void setDanmakuEnabled(bool enabled);
    Q_INVOKABLE void setDanmakuFontSize(int px);
    Q_INVOKABLE void setDanmakuOpacity(double opacity);
    Q_INVOKABLE void openLocalFile(const QUrl& fileUrl);
    Q_INVOKABLE void switchLine(const QVariantMap& line);
    void load(const QVariantMap& request, const QVariantMap& metadata);
    void remoteCommand(const QVariantMap& command);
    void pauseLocal();
    void resumeLocal(qint64 position);
    void flushProgress();
signals:
    void statisticsChanged();
    void firstFrame(const QVariantMap& request, const QVariantMap& metadata);
    void nextEpisode(const QVariantMap& target);
    void lineSelected(const QVariantMap& line, const QVariantMap& episode, const QVariantMap& response);
    void retryTarget(const QString& scene, const QVariantMap& metadata);
private:
    void firstFrameRendered(qulonglong requestId);
    void sendEvent(const QString& type, const QVariantMap& extra = {});
    void captureForCommit(const QVariantMap& commit);
    void findCheckpoint(qulonglong generation);
    void sampleProxy();
    void captureFinished(qulonglong requestId, const QString& path, qint64 position, bool ok);
    QVariantMap seekWindow() const;
    bool current(qulonglong id) const;
    SettingsPresenter& settings_;
    QPointer<iris::player::MpvVideoItem> engine_;
    iris::player::HistoryThumbStore thumbs_;
    QVariantMap request_, metadata_, capture_;
    QTimer checkpoint_, stats_;
    qint64 proxySpeed_ = -1;
    bool statsPending_ = false;
    qulonglong generation_ = 0;
    qulonglong coreId_ = 0;
    qulonglong seq_ = 0;
    bool autoNext_ = true;
    bool danmakuEnabled_ = true;
    int danmakuFontSize_ = 18;
    double danmakuOpacity_ = 0.9;
    bool confirmed_ = false;
};
}
