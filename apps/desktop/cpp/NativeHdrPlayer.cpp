#include "NativeHdrPlayer.h"
#include "MpvTrackHelper.h"

#include <QMetaObject>

#include <clocale>
#include <cstdint>

NativeHdrPlayer::NativeHdrPlayer(QObject *parent)
    : QObject(parent)
    , m_alive(std::make_shared<std::atomic<bool>>(true))
{
    std::setlocale(LC_NUMERIC, "C");
    m_hdrSupported = probeHdrSupport();
}

NativeHdrPlayer::~NativeHdrPlayer()
{
    m_alive->store(false, std::memory_order_release);
    closeNativeHdr();
}

bool NativeHdrPlayer::probeHdrSupport(QString *detailOut) const
{
    mpv_handle *probe = mpv_create();
    if (!probe) {
        if (detailOut) {
            *detailOut = QStringLiteral("mpv_create failed");
        }
        return false;
    }

    int err = 0;
    mpv_set_option_string(probe, "terminal", "no");
    mpv_set_option_string(probe, "idle", "yes");
    mpv_set_option_string(probe, "force-window", "no");
    err = mpv_set_option_string(probe, "vo", "gpu-next");
    if (err < 0) {
        if (detailOut) {
            *detailOut = QStringLiteral("vo=gpu-next unsupported: %1").arg(QString::fromUtf8(mpv_error_string(err)));
        }
        mpv_destroy(probe);
        return false;
    }

    err = mpv_set_option_string(probe, "gpu-api", "d3d11");
    if (err < 0) {
        if (detailOut) {
            *detailOut = QStringLiteral("gpu-api=d3d11 unsupported: %1").arg(QString::fromUtf8(mpv_error_string(err)));
        }
        mpv_destroy(probe);
        return false;
    }

    err = mpv_set_option_string(probe, "target-colorspace-hint", "yes");
    if (err < 0) {
        if (detailOut) {
            *detailOut = QStringLiteral("target-colorspace-hint unsupported: %1")
                             .arg(QString::fromUtf8(mpv_error_string(err)));
        }
        mpv_destroy(probe);
        return false;
    }

    err = mpv_initialize(probe);
    if (err < 0) {
        if (detailOut) {
            *detailOut = QStringLiteral("mpv_initialize failed: %1").arg(QString::fromUtf8(mpv_error_string(err)));
        }
        mpv_destroy(probe);
        return false;
    }

    mpv_terminate_destroy(probe);
    if (detailOut) {
        *detailOut = QStringLiteral("vo=gpu-next gpu-api=d3d11 target-colorspace-hint=yes");
    }
    return true;
}

bool NativeHdrPlayer::verifySmokeInit(QString *detailOut) const
{
    return probeHdrSupport(detailOut);
}

bool NativeHdrPlayer::openNativeHdr(const QString &url, const QString &userAgent, const QString &referer)
{
    if (!m_hdrSupported) {
        const QString msg = QStringLiteral("Native HDR (vo=gpu-next + d3d11) is not supported by this libmpv build");
        setStatusText(msg);
        emit hdrError(msg);
        return false;
    }

    bool isHttp = false;
    const QString target = MpvTrackHelper::normalizeMediaPath(url, &isHttp);
    if (target.isEmpty()) {
        const QString msg = QStringLiteral("Media URL is empty for Native HDR mode");
        setStatusText(msg);
        emit hdrError(msg);
        return false;
    }

    closeNativeHdr();

    m_window = std::make_unique<QWindow>();
    m_window->setTitle(QStringLiteral("Irisoptic Native HDR (D3D11 gpu-next)"));
    m_window->resize(1120, 630);
    m_window->setMinimumSize(QSize(480, 270));
    m_window->create();
    m_window->show();

    connect(m_window.get(), &QWindow::xChanged, this, &NativeHdrPlayer::syncWindowGeometry);
    connect(m_window.get(), &QWindow::yChanged, this, &NativeHdrPlayer::syncWindowGeometry);
    connect(m_window.get(), &QWindow::widthChanged, this, &NativeHdrPlayer::syncWindowGeometry);
    connect(m_window.get(), &QWindow::heightChanged, this, &NativeHdrPlayer::syncWindowGeometry);
    connect(m_window.get(), &QWindow::visibleChanged, this, [this](bool visible) {
        if (!visible && m_hdrActive) {
            QMetaObject::invokeMethod(this, &NativeHdrPlayer::closeNativeHdr, Qt::QueuedConnection);
        }
    });
    syncWindowGeometry();

    mpv_handle *raw = mpv_create();
    if (!raw) {
        closeNativeHdr();
        const QString msg = QStringLiteral("mpv_create failed for Native HDR");
        setStatusText(msg);
        emit hdrError(msg);
        return false;
    }

    int64_t wid = static_cast<int64_t>(m_window->winId());
    mpv_set_option_string(raw, "terminal", "no");
    mpv_set_option_string(raw, "vo", "gpu-next");
    mpv_set_option_string(raw, "gpu-api", "d3d11");
    mpv_set_option_string(raw, "target-colorspace-hint", "yes");
    mpv_set_option_string(raw, "hwdec", "auto-safe");
    mpv_set_option_string(raw, "keep-open", "yes");
    mpv_set_option_string(raw, "ytdl", "no");
    mpv_set_option(raw, "wid", MPV_FORMAT_INT64, &wid);

    const int initErr = mpv_initialize(raw);
    if (initErr < 0) {
        mpv_destroy(raw);
        closeNativeHdr();
        const QString msg = QStringLiteral("Native HDR mpv_initialize failed: %1")
                                .arg(QString::fromUtf8(mpv_error_string(initErr)));
        setStatusText(msg);
        emit hdrError(msg);
        return false;
    }

    m_mpv = raw;
    mpv_observe_property(m_mpv, 0, "pause", MPV_FORMAT_FLAG);
    mpv_set_wakeup_callback(m_mpv, wakeupCallback, this);

    if (isHttp) {
        const QByteArray uaBytes = userAgent.trimmed().toUtf8();
        mpv_set_property_string(m_mpv, "user-agent", uaBytes.constData());
        const QString trimmedReferer = referer.trimmed();
        if (!trimmedReferer.isEmpty()) {
            const QByteArray headerValue = QStringLiteral("Referer: %1").arg(trimmedReferer).toUtf8();
            mpv_set_property_string(m_mpv, "http-header-fields", headerValue.constData());
        }
    }

    const QByteArray targetBytes = target.toUtf8();
    const char *cmd[] = {"loadfile", targetBytes.constData(), "replace", nullptr};
    const int cmdErr = mpv_command_async(m_mpv, 0, cmd);
    if (cmdErr < 0) {
        const QString msg = QString::fromUtf8(mpv_error_string(cmdErr));
        closeNativeHdr();
        setStatusText(QStringLiteral("HDR Error: %1").arg(msg));
        emit hdrError(msg);
        return false;
    }

    m_paused = false;
    setHdrActive(true);
    setPlaying(true);
    setStatusText(QStringLiteral("Native HDR Active (D3D11 gpu-next)"));
    return true;
}

void NativeHdrPlayer::closeNativeHdr()
{
    if (m_mpv) {
        mpv_set_wakeup_callback(m_mpv, nullptr, nullptr);
        mpv_terminate_destroy(m_mpv);
        m_mpv = nullptr;
    }
    if (m_window) {
        m_window->disconnect(this);
        m_window->close();
        m_window.reset();
    }
    m_paused = false;
    setPlaying(false);
    setHdrActive(false);
    setStatusText(QStringLiteral("Idle"));
}

void NativeHdrPlayer::togglePause()
{
    if (!m_mpv) {
        return;
    }
    const char *cmd[] = {"cycle", "pause", nullptr};
    mpv_command_async(m_mpv, 0, cmd);
}

void NativeHdrPlayer::wakeupCallback(void *ctx)
{
    auto *self = static_cast<NativeHdrPlayer *>(ctx);
    if (!self || !self->m_alive->load(std::memory_order_acquire)) {
        return;
    }
    QMetaObject::invokeMethod(self, "onMpvEvents", Qt::QueuedConnection);
}

void NativeHdrPlayer::onMpvEvents()
{
    if (!m_mpv) {
        return;
    }
    while (true) {
        mpv_event *event = mpv_wait_event(m_mpv, 0);
        if (!event || event->event_id == MPV_EVENT_NONE) {
            break;
        }
        if (event->event_id == MPV_EVENT_PROPERTY_CHANGE) {
            auto *prop = static_cast<mpv_event_property *>(event->data);
            if (prop && prop->name && QByteArray(prop->name) == "pause"
                && prop->format == MPV_FORMAT_FLAG && prop->data) {
                m_paused = (*static_cast<int *>(prop->data) != 0);
                setPlaying(!m_paused);
                setStatusText(m_paused ? QStringLiteral("Native HDR Paused")
                                       : QStringLiteral("Native HDR Active (D3D11 gpu-next)"));
            }
        } else if (event->event_id == MPV_EVENT_END_FILE) {
            auto *ef = static_cast<mpv_event_end_file *>(event->data);
            setPlaying(false);
            if (ef && ef->reason == MPV_END_FILE_REASON_ERROR) {
                const QString msg = QString::fromUtf8(mpv_error_string(ef->error));
                setStatusText(QStringLiteral("HDR Error: %1").arg(msg));
                emit hdrError(msg);
            }
        }
    }
}

void NativeHdrPlayer::syncWindowGeometry()
{
    if (!m_window) {
        return;
    }
    const QRect next = m_window->geometry();
    if (m_windowGeometry != next) {
        m_windowGeometry = next;
        emit windowGeometryChanged();
    }
}

void NativeHdrPlayer::setHdrActive(bool active)
{
    if (m_hdrActive == active) {
        return;
    }
    m_hdrActive = active;
    emit hdrActiveChanged();
}

void NativeHdrPlayer::setPlaying(bool playing)
{
    if (m_playing == playing) {
        return;
    }
    m_playing = playing;
    emit playingChanged();
}

void NativeHdrPlayer::setStatusText(const QString &text)
{
    if (m_statusText == text) {
        return;
    }
    m_statusText = text;
    emit statusTextChanged();
}
