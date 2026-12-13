#pragma once

#include <QHash>
#include <QQuickFramebufferObject>
#include <QString>
#include <QVariant>

#include <memory>

struct mpv_event;

namespace iris::player {

class MpvCore;
class MpvRenderer;
class MpvMailbox;
struct MpvLoad;

class MpvVideoItem : public QQuickFramebufferObject {
    Q_OBJECT
    Q_PROPERTY(qulonglong requestId READ requestId NOTIFY requestIdChanged FINAL)
    Q_PROPERTY(QString phase READ phase NOTIFY phaseChanged FINAL)
    Q_PROPERTY(bool hasConfirmedFirstFrame READ hasConfirmedFirstFrame NOTIFY hasConfirmedFirstFrameChanged FINAL)
    Q_PROPERTY(bool paused READ paused NOTIFY pausedChanged FINAL)
    Q_PROPERTY(int volume READ volume NOTIFY volumeChanged FINAL)
    Q_PROPERTY(bool muted READ muted NOTIFY mutedChanged FINAL)
    Q_PROPERTY(double speed READ speed NOTIFY speedChanged FINAL)
    Q_PROPERTY(QString aspectRatio READ aspectRatio NOTIFY aspectRatioChanged FINAL)
    Q_PROPERTY(qint64 positionMs READ positionMs NOTIFY positionMsChanged FINAL)
    Q_PROPERTY(qint64 durationMs READ durationMs NOTIFY durationMsChanged FINAL)
    Q_PROPERTY(bool seekable READ seekable NOTIFY seekWindowChanged FINAL)
    Q_PROPERTY(qint64 seekWindowStartMs READ seekWindowStartMs NOTIFY seekWindowChanged FINAL)
    Q_PROPERTY(qint64 seekWindowEndMs READ seekWindowEndMs NOTIFY seekWindowChanged FINAL)
    Q_PROPERTY(int videoWidth READ videoWidth NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(int videoHeight READ videoHeight NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(QString videoCodec READ videoCodec NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(QString audioCodec READ audioCodec NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(double fps READ fps NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(QString hwDecode READ hwDecode NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(qint64 bufferedDurationMs READ bufferedDurationMs NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(double cacheBufferingPercent READ cacheBufferingPercent NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(qint64 downloadBytesPerSec READ downloadBytesPerSec NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(qint64 mediaBitrateBps READ mediaBitrateBps NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(bool isLocalFile READ isLocalFile NOTIFY statisticsChanged FINAL)
    Q_PROPERTY(QString renderBackend READ renderBackend NOTIFY renderBackendChanged FINAL)
    Q_PROPERTY(QVariantList audioTracks READ audioTracks NOTIFY tracksChanged FINAL)
    Q_PROPERTY(QVariantList subtitleTracks READ subtitleTracks NOTIFY tracksChanged FINAL)
    Q_PROPERTY(QVariantList videoTracks READ videoTracks NOTIFY tracksChanged FINAL)
    Q_PROPERTY(QString errorMessage READ errorMessage NOTIFY errorMessageChanged FINAL)

public:
    explicit MpvVideoItem(QQuickItem* parent = nullptr);
    ~MpvVideoItem() override;

    // Call before constructing the first Qt Quick window.
    static void registerQmlTypes();
    Renderer* createRenderer() const override;

    qulonglong requestId() const { return requestId_; }
    QString phase() const { return phase_; }
    bool hasConfirmedFirstFrame() const;
    bool paused() const { return paused_; }
    int volume() const { return volume_; }
    bool muted() const { return muted_; }
    double speed() const { return speed_; }
    QString aspectRatio() const { return aspect_; }
    qint64 positionMs() const { return positionMs_; }
    qint64 durationMs() const { return durationMs_; }
    bool seekable() const { return seekable_; }
    qint64 seekWindowStartMs() const { return seekStartMs_; }
    qint64 seekWindowEndMs() const { return seekEndMs_; }
    int videoWidth() const { return videoWidth_; }
    int videoHeight() const { return videoHeight_; }
    QString videoCodec() const { return videoCodec_; }
    QString audioCodec() const { return audioCodec_; }
    double fps() const { return fps_; }
    QString hwDecode() const { return hwDecode_; }
    qint64 bufferedDurationMs() const { return bufferedMs_; }
    double cacheBufferingPercent() const { return cachePercent_; }
    qint64 downloadBytesPerSec() const { return downloadSpeed_; }
    qint64 mediaBitrateBps() const { return mediaBitrate_; }
    bool isLocalFile() const { return localFile_; }
    QString renderBackend() const { return QStringLiteral("opengl"); }
    QVariantList audioTracks() const { return audioTracks_; }
    QVariantList subtitleTracks() const { return subtitleTracks_; }
    QVariantList videoTracks() const { return videoTracks_; }
    QString errorMessage() const { return error_; }

    Q_INVOKABLE void loadMedia(qulonglong requestId, const QString& uri, const QString& deliveryMode,
                               const QString& formatHint, const QVariantMap& headers, qint64 startPositionMs,
                               bool isLive, const QVariantList& subtitles);
    Q_INVOKABLE void play();
    Q_INVOKABLE void pause();
    Q_INVOKABLE void togglePause();
    Q_INVOKABLE void seekTo(qint64 positionMs);
    Q_INVOKABLE void setSpeed(double speed);
    Q_INVOKABLE void setVolume(int volume);
    Q_INVOKABLE void setMuted(bool muted);
    Q_INVOKABLE void setAspectRatio(const QString& aspect);
    Q_INVOKABLE void selectAudioTrack(int id);
    Q_INVOKABLE void selectSubtitleTrack(int id);
    Q_INVOKABLE void selectVideoTrack(int id);
    Q_INVOKABLE void addExternalSubtitle(const QString& uri, const QString& title);
    Q_INVOKABLE void stop();
    Q_INVOKABLE void reportExternalError(const QString& code, const QString& message);
    Q_INVOKABLE void captureFrameToFile(const QString& outputPath, qulonglong requestId, qint64 positionMs);

signals:
    void requestIdChanged();
    void phaseChanged();
    void hasConfirmedFirstFrameChanged();
    void pausedChanged();
    void volumeChanged();
    void mutedChanged();
    void speedChanged();
    void aspectRatioChanged();
    void positionMsChanged();
    void durationMsChanged();
    void seekWindowChanged();
    void statisticsChanged();
    void renderBackendChanged();
    void tracksChanged();
    void errorMessageChanged();
    void firstFrameConfirmed(qulonglong requestId);
    void naturalEndReached(qulonglong requestId);
    void playbackFailed(qulonglong requestId, const QString& errorCode, const QString& message);
    void frameCaptured(qulonglong requestId, const QString& path, qint64 positionMs, bool ok);

private:
    friend class MpvCore;
    friend class MpvRenderer;

    struct Capture { qulonglong requestId; QString path; qint64 positionMs; };
    void retireCore();
    void resetState(qulonglong requestId, const QString& phase, bool localFile);
    void onRendererReady(qulonglong generation, int error);
    void onRenderedFrame(qulonglong generation);
    void drainEvents(qulonglong generation);
    void handleEvent(MpvCore& core, const mpv_event& event);
    void applyProperty(const QString& name, int format, const void* data);
    void refreshBitrate();
    void refreshSeekWindow();
    void refreshPlaybackState();
    void setPhase(const QString& phase);
    void fail(const QString& code, const QString& message);
    void setPaused(bool paused);
    bool applyAspectRatio(const QString& aspect);
    void selectTrack(const char* property, int id);

    std::shared_ptr<MpvMailbox> mailbox_;
    std::shared_ptr<MpvCore> core_;
    qulonglong generation_ = 0;
    qulonglong requestId_ = 0;
    QString phase_ = QStringLiteral("idle");
    bool paused_ = false;
    bool pauseRequested_ = false;
    bool seekable_ = false;
    bool localFile_ = false;
    bool cachePaused_ = false;
    bool coreIdle_ = true;
    bool idle_ = true;
    bool engineSeekable_ = false;
    qint64 positionMs_ = 0;
    qint64 durationMs_ = 0;
    qint64 seekStartMs_ = -1;
    qint64 seekEndMs_ = -1;
    int videoWidth_ = 0;
    int videoHeight_ = 0;
    QString videoCodec_;
    QString audioCodec_;
    QString hwDecode_;
    double fps_ = 0;
    qint64 bufferedMs_ = -1;
    double cachePercent_ = -1;
    qint64 downloadSpeed_ = -1;
    qint64 mediaBitrate_ = -1;
    qint64 videoBitrate_ = -1;
    qint64 audioBitrate_ = -1;
    QVariantList audioTracks_;
    QVariantList subtitleTracks_;
    QVariantList videoTracks_;
    QString error_;
    double speed_ = 1;
    int volume_ = 100;
    bool muted_ = false;
    QString aspect_ = QStringLiteral("-1");
    QHash<qulonglong, Capture> captures_;
    qulonglong nextCapture_ = 1;
};

} // namespace iris::player
