#pragma once

#include <QVariantList>

struct mpv_node;
class QByteArray;

namespace iris::player {

struct MpvTrackLists {
    QVariantList audio;
    QVariantList subtitles;
    QVariantList video;
};

class MpvTrackHelper {
public:
    static MpvTrackLists parse(const mpv_node& tracks);
    static MpvTrackLists parseJson(const QByteArray& tracks);
};

} // namespace iris::player
