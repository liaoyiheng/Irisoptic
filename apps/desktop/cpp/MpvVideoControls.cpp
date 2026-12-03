#include "MpvVideoItem.h"
#include "HistoryThumbStore.h"
#include "MpvStreamFilter.h"
#include "MpvTrackHelper.h"

#include <QQuickWindow>
#include <QSGRendererInterface>

#include <algorithm>

void MpvVideoItem::togglePause()
{
    if (!m_mpv) {
        return;
    }
    const char *cmd[] = {"cycle", "pause", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::setPaused(bool paused)
{
    if (!m_mpv) {
        return;
    }
    int flag = paused ? 1 : 0;
    mpv_set_property_async(m_mpv.get(), 0, "pause", MPV_FORMAT_FLAG, &flag);
}

void MpvVideoItem::stop()
{
    if (m_streamFilter) {
        m_streamFilter->cancelPending();
    }
    if (!m_mpv) {
        return;
    }
    const char *cmd[] = {"stop", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
    m_fileLoaded = false;
    m_seeking = false;
    m_pausedForCache = false;
    setPlaying(false);
    m_lastEmittedPosition = -1.0;
    m_positionEmitTimer.invalidate();
    setPosition(0.0, true);
    setDuration(0.0);
    setBufferingPercent(100);
    setStateText(QStringLiteral("Stopped"));
}

void MpvVideoItem::seekTo(double seconds)
{
    if (!m_mpv) {
        return;
    }
    const double clamped = std::max(0.0, seconds);
    const QByteArray posStr = QByteArray::number(clamped, 'f', 3);
    const char *cmd[] = {"seek", posStr.constData(), "absolute+keyframes", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
    m_seeking = true;
    syncPlaybackStateText();
}

void MpvVideoItem::seekRelative(double deltaSeconds)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray deltaStr = QByteArray::number(deltaSeconds, 'f', 3);
    const char *cmd[] = {"seek", deltaStr.constData(), "relative+keyframes", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
    m_seeking = true;
    syncPlaybackStateText();
}

void MpvVideoItem::setSpeed(double value)
{
    const double clamped = std::clamp(value, 0.5, 3.0);
    if (!qFuzzyCompare(m_speed + 1.0, clamped + 1.0)) {
        m_speed = clamped;
        emit speedChanged();
    }
    if (m_mpv) {
        double v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "speed", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setVolume(double value)
{
    const double clamped = std::clamp(value, 0.0, 100.0);
    if (!qFuzzyCompare(m_volume + 1.0, clamped + 1.0)) {
        m_volume = clamped;
        emit volumeChanged();
    }
    if (m_mpv) {
        double v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "volume", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setMuted(bool value)
{
    if (m_muted != value) {
        m_muted = value;
        emit mutedChanged();
    }
    if (m_mpv) {
        int flag = value ? 1 : 0;
        mpv_set_property_async(m_mpv.get(), 0, "mute", MPV_FORMAT_FLAG, &flag);
    }
}

void MpvVideoItem::setAspectMode(const QString &mode)
{
    const QString normalized = MpvTrackHelper::applyAspectMode(m_mpv.get(), mode);
    if (m_aspectMode != normalized) {
        m_aspectMode = normalized;
        emit aspectModeChanged();
    }
}

void MpvVideoItem::selectAudioTrack(int id)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray val = id <= 0 ? QByteArrayLiteral("no") : QByteArray::number(id);
    mpv_set_property_string(m_mpv.get(), "aid", val.constData());
}

void MpvVideoItem::selectSubtitleTrack(int id)
{
    if (!m_mpv) {
        return;
    }
    const QByteArray val = id <= 0 ? QByteArrayLiteral("no") : QByteArray::number(id);
    mpv_set_property_string(m_mpv.get(), "sid", val.constData());
}

void MpvVideoItem::loadExternalSubtitle(const QString &path)
{
    if (!m_mpv) {
        return;
    }
    const QString local = MpvTrackHelper::normalizeMediaPath(path);
    if (local.isEmpty()) {
        return;
    }
    const QByteArray pathBytes = local.toUtf8();
    const char *cmd[] = {"sub-add", pathBytes.constData(), "select", nullptr};
    mpv_command_async(m_mpv.get(), 0, cmd);
}

void MpvVideoItem::setSubtitleDelay(double seconds)
{
    if (!qFuzzyCompare(m_subtitleDelay + 1.0, seconds + 1.0)) {
        m_subtitleDelay = seconds;
        emit subtitleDelayChanged();
    }
    if (m_mpv) {
        double v = seconds;
        mpv_set_property_async(m_mpv.get(), 0, "sub-delay", MPV_FORMAT_DOUBLE, &v);
    }
}

void MpvVideoItem::setBrightness(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_brightness != clamped) {
        m_brightness = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "brightness", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::setContrast(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_contrast != clamped) {
        m_contrast = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "contrast", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::setSaturation(int value)
{
    const int clamped = std::clamp(value, -100, 100);
    if (m_saturation != clamped) {
        m_saturation = clamped;
        emit videoFiltersChanged();
    }
    if (m_mpv) {
        int64_t v = clamped;
        mpv_set_property_async(m_mpv.get(), 0, "saturation", MPV_FORMAT_INT64, &v);
    }
}

void MpvVideoItem::resetVideoFilters()
{
    setBrightness(0);
    setContrast(0);
    setSaturation(0);
}

bool MpvVideoItem::applyMpvOption(const QString &key, const QString &value)
{
    if (!m_mpv) {
        return false;
    }
    const QString trimmedKey = key.trimmed();
    const QByteArray keyBytes = trimmedKey.toUtf8();
    if (keyBytes.isEmpty()) {
        return false;
    }
    QString effectiveValue = value;
    if (trimmedKey == QLatin1String("hwdec")
        && value == QLatin1String("d3d11va-copy,auto-copy")
        && QQuickWindow::graphicsApi() == QSGRendererInterface::Direct3D11) {
        effectiveValue = QStringLiteral("d3d11va,auto-safe");
    }
    const QByteArray valBytes = effectiveValue.toUtf8();
    const bool ok = mpv_set_property_string(m_mpv.get(), keyBytes.constData(), valBytes.constData()) >= 0;
    if (ok && trimmedKey == QLatin1String("hwdec")) {
        setHwdecMode(effectiveValue);
    }
    return ok;
}

void MpvVideoItem::captureHistoryThumbnail(const QString &siteKey, const QString &itemId, bool sync)
{
    if (!m_mpv || !m_fileLoaded || m_seeking || m_pausedForCache) {
        return;
    }
    if (siteKey.trimmed().isEmpty() || itemId.trimmed().isEmpty()) {
        return;
    }
    if (sync) {
        if (m_thumbCaptureInFlight && m_thumbCaptureInFlight->load(std::memory_order_acquire)) {
            return;
        }
        HistoryThumbStore::captureFromMpvSync(m_mpv.get(), siteKey, itemId);
        return;
    }
    HistoryThumbStore::captureFromMpvAsync(m_mpv, m_alive, m_thumbCaptureInFlight, siteKey, itemId);
}

void MpvVideoItem::updateTracksFromJson(const QByteArray &jsonUtf8)
{
    const auto parsed = MpvTrackHelper::parseTrackListJson(jsonUtf8);
    m_videoTracks = parsed.video;
    m_audioTracks = parsed.audio;
    m_subtitleTracks = parsed.subtitle;
    emit tracksChanged();
}

void MpvVideoItem::refreshTracks()
{
    if (!m_mpv) {
        return;
    }
    char *json = mpv_get_property_string(m_mpv.get(), "track-list");
    if (json) {
        updateTracksFromJson(QByteArray(json));
        mpv_free(json);
    }
}
