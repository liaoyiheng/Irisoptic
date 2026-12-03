#pragma once

#include <QObject>
#include <QRect>
#include <QString>
#include <QVariantList>
#include <QWindow>

#include <atomic>
#include <memory>

#include <mpv/client.h>

class NativeHdrPlayer : public QObject
{
    Q_OBJECT

    Q_PROPERTY(bool hdrModeSupported READ hdrModeSupported CONSTANT)
    Q_PROPERTY(bool hdrActive READ hdrActive NOTIFY hdrActiveChanged)
    Q_PROPERTY(bool playing READ playing NOTIFY playingChanged)
    Q_PROPERTY(QString statusText READ statusText NOTIFY statusTextChanged)
    Q_PROPERTY(QRect windowGeometry READ windowGeometry NOTIFY windowGeometryChanged)
    Q_PROPERTY(double lastPosition READ lastPosition NOTIFY lastPositionChanged)

public:
    explicit NativeHdrPlayer(QObject *parent = nullptr);
    ~NativeHdrPlayer() override;

    bool hdrModeSupported() const { return m_hdrSupported; }
    bool hdrActive() const { return m_hdrActive; }
    bool playing() const { return m_playing; }
    QString statusText() const { return m_statusText; }
    QRect windowGeometry() const { return m_windowGeometry; }
    double lastPosition() const { return m_lastPosition; }

    Q_INVOKABLE bool openNativeHdr(
        const QString &url,
        const QString &userAgent = QString(),
        const QString &referer = QString()
    );
    Q_INVOKABLE bool openNativeHdrEx(
        const QString &url,
        const QVariantList &headers = QVariantList(),
        double startPositionSeconds = 0.0
    );
    Q_INVOKABLE void closeNativeHdr();
    Q_INVOKABLE void togglePause();
    Q_INVOKABLE void setHistoryTarget(const QString &siteKey, const QString &itemId);

    bool verifySmokeInit(QString *detailOut = nullptr) const;

signals:
    void hdrActiveChanged();
    void playingChanged();
    void statusTextChanged();
    void windowGeometryChanged();
    void lastPositionChanged();
    void nativeHdrClosed(double lastPositionSeconds);
    void hdrError(const QString &detail);

private slots:
    void onMpvEvents();
    void syncWindowGeometry();

private:
    static void wakeupCallback(void *ctx);
    bool probeHdrSupport(QString *detailOut = nullptr) const;
    void closeNativeHdrInternal(bool emitClosed);
    void setHdrActive(bool active);
    void setPlaying(bool playing);
    void setStatusText(const QString &text);
    void setLastPosition(double pos);

    bool m_hdrSupported = false;
    bool m_hdrActive = false;
    bool m_playing = false;
    bool m_paused = false;
    double m_lastPosition = 0.0;
    QString m_statusText = QStringLiteral("Idle");
    QString m_historySiteKey;
    QString m_historyItemId;
    QRect m_windowGeometry;
    std::unique_ptr<QWindow> m_window;
    mpv_handle *m_mpv = nullptr;
    std::shared_ptr<std::atomic<bool>> m_alive;
};
