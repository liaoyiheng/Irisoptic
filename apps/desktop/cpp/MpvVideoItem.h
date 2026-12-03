#pragma once

#include <QElapsedTimer>
#include <QQuickRhiItem>
#include <QString>
#include <QVariantList>

#include <atomic>
#include <memory>
#include <mutex>

#include <mpv/client.h>

class MpvStreamFilter;
class MpvVideoItem;

struct MpvUpdateGate {
    std::mutex mutex;
    MpvVideoItem *item = nullptr;
    std::atomic<bool> updateQueued{false};
};

class MpvVideoItem : public QQuickRhiItem
{
    Q_OBJECT

    Q_PROPERTY(bool playing READ playing NOTIFY playingChanged)
    Q_PROPERTY(double position READ position NOTIFY positionChanged)
    Q_PROPERTY(double duration READ duration NOTIFY durationChanged)
    Q_PROPERTY(QString stateText READ stateText NOTIFY stateTextChanged)
    Q_PROPERTY(QString mpvVersion READ mpvVersion CONSTANT)
    Q_PROPERTY(double speed READ speed WRITE setSpeed NOTIFY speedChanged)
    Q_PROPERTY(double volume READ volume WRITE setVolume NOTIFY volumeChanged)
    Q_PROPERTY(bool muted READ muted WRITE setMuted NOTIFY mutedChanged)
    Q_PROPERTY(int bufferingPercent READ bufferingPercent NOTIFY bufferingPercentChanged)
    Q_PROPERTY(QString aspectMode READ aspectMode WRITE setAspectMode NOTIFY aspectModeChanged)
    Q_PROPERTY(QString hwdecMode READ hwdecMode NOTIFY hwdecModeChanged)
    Q_PROPERTY(QVariantList videoTracks READ videoTracks NOTIFY tracksChanged)
    Q_PROPERTY(QVariantList audioTracks READ audioTracks NOTIFY tracksChanged)
    Q_PROPERTY(QVariantList subtitleTracks READ subtitleTracks NOTIFY tracksChanged)
    Q_PROPERTY(double subtitleDelay READ subtitleDelay WRITE setSubtitleDelay NOTIFY subtitleDelayChanged)
    Q_PROPERTY(int brightness READ brightness WRITE setBrightness NOTIFY videoFiltersChanged)
    Q_PROPERTY(int contrast READ contrast WRITE setContrast NOTIFY videoFiltersChanged)
    Q_PROPERTY(int saturation READ saturation WRITE setSaturation NOTIFY videoFiltersChanged)

public:
    explicit MpvVideoItem(QQuickItem *parent = nullptr);
    ~MpvVideoItem() override;

    bool playing() const { return m_playing; }
    double position() const { return m_position; }
    double duration() const { return m_duration; }
    QString stateText() const { return m_stateText; }
    QString mpvVersion() const { return m_mpvVersion; }
    bool isMpvReady() const { return m_mpv != nullptr; }

    double speed() const { return m_speed; }
    void setSpeed(double value);

    double volume() const { return m_volume; }
    void setVolume(double value);

    bool muted() const { return m_muted; }
    void setMuted(bool value);

    int bufferingPercent() const { return m_bufferingPercent; }

    QString aspectMode() const { return m_aspectMode; }
    void setAspectMode(const QString &mode);

    QString hwdecMode() const { return m_hwdecMode; }

    QVariantList videoTracks() const { return m_videoTracks; }
    QVariantList audioTracks() const { return m_audioTracks; }
    QVariantList subtitleTracks() const { return m_subtitleTracks; }

    double subtitleDelay() const { return m_subtitleDelay; }
    Q_INVOKABLE void setSubtitleDelay(double seconds);

    int brightness() const { return m_brightness; }
    void setBrightness(int value);

    int contrast() const { return m_contrast; }
    void setContrast(int value);

    int saturation() const { return m_saturation; }
    void setSaturation(int value);

    std::shared_ptr<mpv_handle> mpvHandle() const { return m_mpv; }
    std::shared_ptr<std::atomic<bool>> aliveToken() const { return m_alive; }
    std::shared_ptr<MpvUpdateGate> updateGate() const { return m_updateGate; }

    bool isRhiRenderActive() const { return m_rhiRenderActive.load(std::memory_order_acquire); }
    QString activeRenderBackend() const;
    void setRhiRenderStatus(bool active, const QString &backendName);

    Q_INVOKABLE void loadMedia(const QString &url, const QString &userAgent = QString(), const QString &referer = QString());
    Q_INVOKABLE void loadMediaWithHeaders(const QString &url, const QVariantList &headers);
    Q_INVOKABLE void togglePause();
    Q_INVOKABLE void setPaused(bool paused);
    Q_INVOKABLE void stop();
    Q_INVOKABLE void seekTo(double seconds);
    Q_INVOKABLE void seekRelative(double deltaSeconds);
    Q_INVOKABLE void selectAudioTrack(int id);
    Q_INVOKABLE void selectSubtitleTrack(int id);
    Q_INVOKABLE void loadExternalSubtitle(const QString &path);
    Q_INVOKABLE void resetVideoFilters();
    Q_INVOKABLE bool applyMpvOption(const QString &key, const QString &value);
    Q_INVOKABLE void captureHistoryThumbnail(const QString &siteKey, const QString &itemId, bool sync = false);

signals:
    void playingChanged();
    void positionChanged();
    void durationChanged();
    void stateTextChanged();
    void speedChanged();
    void volumeChanged();
    void mutedChanged();
    void bufferingPercentChanged();
    void aspectModeChanged();
    void hwdecModeChanged();
    void tracksChanged();
    void subtitleDelayChanged();
    void videoFiltersChanged();
    void playbackError(const QString &detail);

protected:
    QQuickRhiItemRenderer *createRenderer() override;

private slots:
    void onMpvEvents();
    void doUpdate();

private:
    static void wakeupCallback(void *ctx);
    void handleMpvEvent(mpv_event *event);
    void handlePropertyChange(mpv_event_property *prop);
    void updateTracksFromJson(const QByteArray &jsonUtf8);
    void refreshTracks();
    void setPlaying(bool value);
    void setPosition(double value, bool forceEmit = false);
    void flushPositionIfPending();
    void setDuration(double value);
    void setStateText(const QString &value);
    void setBufferingPercent(int value);
    void setHwdecMode(const QString &value);
    void syncPlaybackStateText();
    void dispatchMpvLoadFile(const QString &effectiveTarget);

    std::unique_ptr<MpvStreamFilter> m_streamFilter;
    std::shared_ptr<mpv_handle> m_mpv;
    std::shared_ptr<std::atomic<bool>> m_alive;
    std::shared_ptr<std::atomic<bool>> m_thumbCaptureInFlight;
    std::shared_ptr<MpvUpdateGate> m_updateGate;
    std::atomic<bool> m_rhiRenderActive{false};
    mutable std::mutex m_renderStatusMutex;
    QString m_activeRenderBackend = QStringLiteral("Uninitialized");
    bool m_playing = false;
    bool m_paused = false;
    bool m_fileLoaded = false;
    bool m_seeking = false;
    bool m_pausedForCache = false;
    double m_position = 0.0;
    double m_lastEmittedPosition = -1.0;
    QElapsedTimer m_positionEmitTimer;
    double m_duration = 0.0;
    double m_speed = 1.0;
    double m_volume = 100.0;
    bool m_muted = false;
    int m_bufferingPercent = 100;
    QString m_aspectMode = QStringLiteral("auto");
    QString m_hwdecMode = QStringLiteral("d3d11va,auto-safe");
    QVariantList m_videoTracks;
    QVariantList m_audioTracks;
    QVariantList m_subtitleTracks;
    double m_subtitleDelay = 0.0;
    int m_brightness = 0;
    int m_contrast = 0;
    int m_saturation = 0;
    QString m_stateText = QStringLiteral("Idle");
    QString m_mpvVersion;
    QString m_lastErrorDetail;
};
