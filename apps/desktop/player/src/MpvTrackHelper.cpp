#include <iris/player/MpvTrackHelper.h>

#include <mpv/client.h>

#include <QJsonDocument>
#include <QSet>

#include <limits>

namespace iris::player {
namespace {

QVariant trackField(const mpv_node& node)
{
    switch (node.format) {
    case MPV_FORMAT_INT64: return QVariant::fromValue<qint64>(node.u.int64);
    case MPV_FORMAT_FLAG: return bool(node.u.flag);
    case MPV_FORMAT_STRING: return QString::fromUtf8(node.u.string);
    default: return {};
    }
}

QVariantMap trackMap(const mpv_node& node)
{
    QVariantMap result;
    if (node.format == MPV_FORMAT_NODE_MAP && node.u.list) {
        for (int index = 0; index < node.u.list->num; ++index)
            result.insert(QString::fromUtf8(node.u.list->keys[index]), trackField(node.u.list->values[index]));
    }
    return result;
}

MpvTrackLists normalize(const QVariantList& tracks)
{
    MpvTrackLists result;
    QSet<QPair<QString, int>> seen;
    for (const auto& value : tracks) {
        const auto track = value.toMap();
        const auto type = track.value(QStringLiteral("type")).toString();
        QVariantList* list = nullptr;
        if (type == QStringLiteral("audio"))
            list = &result.audio;
        else if (type == QStringLiteral("sub"))
            list = &result.subtitles;
        else if (type == QStringLiteral("video"))
            list = &result.video;
        if (!list)
            continue;

        bool hasId = false;
        const double idValue = track.value(QStringLiteral("id")).toDouble(&hasId);
        if (!hasId || !(idValue >= 1 && idValue <= std::numeric_limits<int>::max()))
            continue;
        const int id = static_cast<int>(idValue);
        const QPair<QString, int> key(type, id);
        if (id != idValue || seen.contains(key))
            continue;
        seen.insert(key);
        list->append(QVariantMap{
            {QStringLiteral("id"), id},
            {QStringLiteral("title"), track.value(QStringLiteral("title")).toString()},
            {QStringLiteral("lang"), track.value(QStringLiteral("lang")).toString()},
            {QStringLiteral("codec"), track.value(QStringLiteral("codec")).toString()},
            {QStringLiteral("width"), qMax(0, track.value(QStringLiteral("demux-w"),
                                                         track.value(QStringLiteral("width"))).toInt())},
            {QStringLiteral("height"), qMax(0, track.value(QStringLiteral("demux-h"),
                                                          track.value(QStringLiteral("height"))).toInt())},
            {QStringLiteral("selected"), track.value(QStringLiteral("selected")).toBool()}
        });
    }
    return result;
}

} // namespace

MpvTrackLists MpvTrackHelper::parse(const mpv_node& tracks)
{
    QVariantList items;
    if (tracks.format == MPV_FORMAT_NODE_ARRAY && tracks.u.list) {
        for (int index = 0; index < tracks.u.list->num; ++index)
            items.append(trackMap(tracks.u.list->values[index]));
    }
    return normalize(items);
}

MpvTrackLists MpvTrackHelper::parseJson(const QByteArray& tracks)
{
    return normalize(QJsonDocument::fromJson(tracks).toVariant().toList());
}

} // namespace iris::player
