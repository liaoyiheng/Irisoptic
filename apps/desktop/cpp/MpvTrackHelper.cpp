#include "MpvTrackHelper.h"

#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QUrl>
#include <QVariantMap>

#include <mpv/client.h>

namespace MpvTrackHelper {

ParsedTracks parseTrackListJson(const QByteArray &jsonUtf8)
{
    ParsedTracks result;
    const QJsonDocument doc = QJsonDocument::fromJson(jsonUtf8);
    if (!doc.isArray()) {
        return result;
    }

    const QJsonArray arr = doc.array();
    for (const QJsonValue &val : arr) {
        if (!val.isObject()) {
            continue;
        }
        const QJsonObject obj = val.toObject();
        const QString type = obj.value(QStringLiteral("type")).toString();
        const int id = obj.value(QStringLiteral("id")).toInt(-1);
        if (id < 0) {
            continue;
        }

        const QString title = obj.value(QStringLiteral("title")).toString();
        const QString lang = obj.value(QStringLiteral("lang")).toString();
        const QString codec = obj.value(QStringLiteral("codec")).toString();
        const bool selected = obj.value(QStringLiteral("selected")).toBool(false);
        const bool external = obj.value(QStringLiteral("external")).toBool(false);

        QString label;
        if (!title.isEmpty() && !lang.isEmpty()) {
            label = QStringLiteral("%1 (%2)").arg(title, lang);
        } else if (!title.isEmpty()) {
            label = title;
        } else if (!lang.isEmpty()) {
            label = QStringLiteral("#%1 (%2)").arg(id).arg(lang);
        } else {
            label = QStringLiteral("#%1").arg(id);
        }
        if (!codec.isEmpty()) {
            label += QStringLiteral(" [%1]").arg(codec);
        }

        QVariantMap item;
        item.insert(QStringLiteral("id"), id);
        item.insert(QStringLiteral("type"), type);
        item.insert(QStringLiteral("title"), title);
        item.insert(QStringLiteral("lang"), lang);
        item.insert(QStringLiteral("codec"), codec);
        item.insert(QStringLiteral("label"), label);
        item.insert(QStringLiteral("selected"), selected);
        item.insert(QStringLiteral("external"), external);

        if (type == QStringLiteral("video")) {
            result.video.append(item);
        } else if (type == QStringLiteral("audio")) {
            result.audio.append(item);
        } else if (type == QStringLiteral("sub")) {
            result.subtitle.append(item);
        }
    }

    return result;
}

QString normalizeMediaPath(const QString &rawPath, bool *isHttpOut)
{
    QString trimmed = rawPath.trimmed();
    const bool isHttp = trimmed.startsWith(QStringLiteral("http://"), Qt::CaseInsensitive)
        || trimmed.startsWith(QStringLiteral("https://"), Qt::CaseInsensitive)
        || trimmed.startsWith(QStringLiteral("ffmpeg://http://"), Qt::CaseInsensitive)
        || trimmed.startsWith(QStringLiteral("ffmpeg://https://"), Qt::CaseInsensitive);
    if (isHttpOut) {
        *isHttpOut = isHttp;
    }
    if (isHttp) {
        return trimmed;
    }
    if (trimmed.startsWith(QStringLiteral("file://"), Qt::CaseInsensitive)) {
        const QString local = QUrl(trimmed).toLocalFile();
        if (!local.isEmpty()) {
            return local;
        }
    }
    return trimmed;
}

QString applyAspectMode(mpv_handle *mpv, const QString &mode)
{
    QString normalized = mode.trimmed().toLower();
    QByteArray aspectOverride = "-1";
    double panscan = 0.0;

    if (normalized == QStringLiteral("16:9")) {
        aspectOverride = "16:9";
    } else if (normalized == QStringLiteral("4:3")) {
        aspectOverride = "4:3";
    } else if (normalized == QStringLiteral("fill")) {
        aspectOverride = "-1";
        panscan = 1.0;
    } else {
        normalized = QStringLiteral("auto");
    }

    if (mpv) {
        mpv_set_property_string(mpv, "video-aspect-override", aspectOverride.constData());
        mpv_set_property_async(mpv, 0, "panscan", MPV_FORMAT_DOUBLE, &panscan);
    }
    return normalized;
}

} // namespace MpvTrackHelper
