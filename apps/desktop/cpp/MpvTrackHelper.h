#pragma once

#include <QString>
#include <QVariantList>

struct mpv_handle;

namespace MpvTrackHelper {

struct ParsedTracks {
    QVariantList video;
    QVariantList audio;
    QVariantList subtitle;
};

ParsedTracks parseTrackListJson(const QByteArray &jsonUtf8);
QString normalizeMediaPath(const QString &rawPath, bool *isHttpOut = nullptr);
QString applyAspectMode(mpv_handle *mpv, const QString &mode);

} // namespace MpvTrackHelper
