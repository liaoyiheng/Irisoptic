#include <iris/player/HistoryThumbStore.h>
#include <iris/player/MpvTrackHelper.h>
#include <iris/player/MpvVideoItem.h>

#include "../src/FirstFrameGate.h"
#include "../src/MpvCore.h"

#include <mpv/client.h>

#include <QFile>
#include <QGuiApplication>
#include <QLibrary>
#include <QQuickWindow>
#include <QTemporaryDir>
#include <QTextStream>
#include <QUrl>

#include <functional>

using namespace iris::player;

namespace {

bool jsonTracks()
{
    const auto tracks = MpvTrackHelper::parseJson(R"([
        {"type":"video","id":1,"codec":"h264","demux-w":1920,"demux-h":1080,"selected":true},
        {"type":"audio","id":1,"title":"Main","lang":"zh","codec":"aac","selected":true},
        {"type":"sub","id":2,"title":"English","lang":"en"},
        {"type":"video","id":1},{"type":"other","id":3},{"type":"audio","id":0},
        {"type":"audio","id":2.5},{"type":"audio"},null
    ])");
    if (tracks.audio.size() != 1 || tracks.subtitles.size() != 1 || tracks.video.size() != 1)
        return false;
    return tracks.audio.first().toMap() == QVariantMap{{"id", 1}, {"title", "Main"}, {"lang", "zh"},
        {"codec", "aac"}, {"width", 0}, {"height", 0}, {"selected", true}}
        && tracks.video.first().toMap().value("width").toInt() == 1920
        && tracks.video.first().toMap().value("height").toInt() == 1080
        && !tracks.subtitles.first().toMap().value("selected").toBool()
        && MpvTrackHelper::parseJson("{bad JSON}").audio.isEmpty();
}

bool nativeTracks()
{
    char typeKey[] = "type";
    char idKey[] = "id";
    char titleKey[] = "title";
    char selectedKey[] = "selected";
    char subtitle[] = "sub";
    char title[] = "External";
    char* keys[]{typeKey, idKey, titleKey, selectedKey};
    mpv_node fields[4]{};
    fields[0].format = MPV_FORMAT_STRING;
    fields[0].u.string = subtitle;
    fields[1].format = MPV_FORMAT_INT64;
    fields[1].u.int64 = 4;
    fields[2].format = MPV_FORMAT_STRING;
    fields[2].u.string = title;
    fields[3].format = MPV_FORMAT_FLAG;
    fields[3].u.flag = 1;
    mpv_node_list map{4, fields, keys};
    mpv_node item{};
    item.format = MPV_FORMAT_NODE_MAP;
    item.u.list = &map;
    mpv_node_list array{1, &item, nullptr};
    mpv_node root{};
    root.format = MPV_FORMAT_NODE_ARRAY;
    root.u.list = &array;
    const auto result = MpvTrackHelper::parse(root);
    return result.audio.isEmpty() && result.video.isEmpty() && result.subtitles.size() == 1
        && result.subtitles.first().toMap().value("id").toInt() == 4
        && result.subtitles.first().toMap().value("title").toString() == "External"
        && result.subtitles.first().toMap().value("selected").toBool();
}

bool thumbnailStore()
{
    QTemporaryDir temporary;
    if (!temporary.isValid())
        return false;
    HistoryThumbStore store(temporary.filePath("private/thumbs"));
    const auto one = store.fileName({"a|b", "c", "item", "line", "episode", "checkpoint"});
    const auto two = store.fileName({"a", "b|c", "item", "line", "episode", "checkpoint"});
    const QString traversal = "../" + one;
    const QString absolute = temporary.filePath(one);
    if (one == two || !store.pathFor(traversal).isEmpty() || !store.pathFor(absolute).isEmpty()
        || !store.pathFor("..\\" + one).isEmpty() || !store.pathFor(one + ":stream").isEmpty()
        || store.write(traversal, "no") || store.remove(traversal) || QFile::exists(absolute))
        return false;
    if (!store.write(one, "first") || !store.write(two, "second") || !store.write(one, "replacement"))
        return false;
    QFile stored(store.pathFor(one));
    if (!stored.open(QIODevice::ReadOnly) || stored.readAll() != "replacement")
        return false;
    stored.close();
    return store.cleanupOrphans({one}, 0) == 1 && !QFile::exists(store.pathFor(two))
        && QFile::exists(store.pathFor(one)) && store.remove(one) && !QFile::exists(store.pathFor(one));
}

bool firstFrameGate()
{
    FirstFrameGate gate;
    gate.reset(11);
    gate.rendered(10);
    if (gate.confirm(11, true, true, false))
        return false;
    gate.rendered(11);
    if (gate.confirm(10, true, true, false) || gate.confirm(11, false, true, false)
        || gate.confirm(11, true, false, false) || !gate.confirm(11, true, true, false)
        || gate.confirm(11, true, true, false))
        return false;
    gate.reset(12);
    gate.rendered(11);
    return !gate.confirm(12, true, true, false) && !gate.confirm(12, false, false, true)
        && gate.confirm(12, true, false, true) && gate.confirmed() && !gate.hasRendered()
        && !gate.confirm(12, true, false, true);
}

bool automaticAudioOnlyLoad()
{
    QTemporaryDir temporary;
    if (!temporary.isValid())
        return false;

    const auto graphicsApi = QQuickWindow::graphicsApi();
    QQuickWindow::setGraphicsApi(QSGRendererInterface::Software);
    MpvVideoItem player;
    player.loadMedia(21, temporary.filePath("missing.FLAC"), "local_file", "auto", {}, 0, false, {});
    const bool detectedLocalPath = player.phase() == "connecting" && player.isLocalFile();
    const auto fileUrl = QUrl::fromLocalFile(temporary.filePath("missing audio.wav"));
    player.loadMedia(22, fileUrl.toString(QUrl::FullyEncoded), "local_file", {}, {}, 0, false, {});
    const bool detectedFileUrl = player.phase() == "connecting" && player.isLocalFile();
    player.stop();
    QQuickWindow::setGraphicsApi(graphicsApi);
    return detectedLocalPath && detectedFileUrl;
}

bool playerControlProperties()
{
    MpvVideoItem player;
    if (player.property("volume") != 100 || player.property("muted") != false
        || player.property("speed") != 1.0 || player.property("aspectRatio").toString() != "-1")
        return false;

    int volumeChanges = 0, muteChanges = 0, speedChanges = 0, aspectChanges = 0;
    QObject::connect(&player, &MpvVideoItem::volumeChanged, [&] { ++volumeChanges; });
    QObject::connect(&player, &MpvVideoItem::mutedChanged, [&] { ++muteChanges; });
    QObject::connect(&player, &MpvVideoItem::speedChanged, [&] { ++speedChanges; });
    QObject::connect(&player, &MpvVideoItem::aspectRatioChanged, [&] { ++aspectChanges; });

    player.setVolume(125);
    player.setVolume(55);
    player.setVolume(55);
    player.setMuted(true);
    player.setMuted(true);
    player.setSpeed(0);
    player.setSpeed(1.25);
    player.setSpeed(1.25);
    if (player.property("volume") != 55 || player.property("muted") != true || player.property("speed") != 1.25
        || volumeChanges != 1 || muteChanges != 1 || speedChanges != 1)
        return false;

    for (const auto* aspect : {"16:9", "4:3", "2.39:1", "fill", "-1"}) {
        player.setAspectRatio(aspect);
        player.setAspectRatio(aspect);
        if (player.property("aspectRatio").toString() != aspect)
            return false;
    }
    player.setAspectRatio("auto");
    return player.property("aspectRatio").toString() == "-1" && aspectChanges == 5;
}

bool externalPlaybackError()
{
    QTemporaryDir temporary;
    if (!temporary.isValid())
        return false;

    MpvVideoItem player;
    player.loadMedia(17, temporary.filePath("missing.wav"), "local_file", "audio", {}, 0, false, {});
    if (player.phase() != "connecting" || !player.isLocalFile())
        return false;

    int failures = 0;
    qulonglong failedId = 0;
    QString code;
    QString message;
    QString reportedPhase;
    QString reportedError;
    QObject::connect(&player, &MpvVideoItem::phaseChanged, [&] { reportedPhase = player.phase(); });
    QObject::connect(&player, &MpvVideoItem::errorMessageChanged, [&] { reportedError = player.errorMessage(); });
    QObject::connect(&player, &MpvVideoItem::playbackFailed,
                     [&](qulonglong id, const QString& errorCode, const QString& errorMessage) {
        ++failures;
        failedId = id;
        code = errorCode;
        message = errorMessage;
    });

    const bool invoked = QMetaObject::invokeMethod(&player, "reportExternalError",
        QStringLiteral("missing_uri"), QStringLiteral("Media address unavailable"));
    QCoreApplication::processEvents();
    if (!invoked || player.phase() != "failed" || player.errorMessage() != "Media address unavailable"
        || reportedPhase != "failed" || reportedError != player.errorMessage() || player.isLocalFile()
        || player.hasConfirmedFirstFrame() || failures != 1 || player.requestId() != 17 || failedId != 17
        || code != "missing_uri" || message != reportedError)
        return false;

    player.reportExternalError("resolve_failed", "Resolution failed");
    return player.phase() == "failed" && player.errorMessage() == "Resolution failed"
        && failures == 2 && failedId == 17 && code == "resolve_failed" && message == reportedError;
}

bool sanitizedMpvLogs()
{
    return sanitizeMpvLog("  demuxer could not read audio\n") == "demuxer could not read audio"
        && sanitizeMpvLog("failed HTTP://user:pass@host/a?sig=123 after https://host/other\n")
            == "failed [url] after [url]"
        && sanitizeMpvLog("headers: Set-Cookie: session=private; Secure\n") == "[redacted]"
        && sanitizeMpvLog("refresh TOKEN = \"private value\"\n") == "[redacted]"
        && sanitizeMpvLog("Authorization: Bearer\n continuation-value\n") == "[redacted]";
}

bool loadLibmpv(const QString& path)
{
    QTextStream log(stdout);
    QLibrary library(path);
    if (!library.load()) {
        log << "  QLibrary: " << library.errorString() << Qt::endl;
        return false;
    }
    const auto create = reinterpret_cast<decltype(&mpv_create)>(library.resolve("mpv_create"));
    const auto initialize = reinterpret_cast<decltype(&mpv_initialize)>(library.resolve("mpv_initialize"));
    const auto terminate = reinterpret_cast<decltype(&mpv_terminate_destroy)>(library.resolve("mpv_terminate_destroy"));
    if (!create || !initialize || !terminate)
        return false;
    auto* handle = create();
    if (!handle)
        return false;
    const int status = initialize(handle);
    terminate(handle);
    log << "  " << library.fileName() << ": mpv_create succeeded, mpv_initialize returned " << status
        << ", mpv_terminate_destroy completed" << Qt::endl;
    return status == 0;
}

} // namespace

int main(int argc, char** argv)
{
    const QGuiApplication app(argc, argv);
    const auto args = app.arguments();
    const QString library = args.size() > 1 ? args.at(1) : QStringLiteral("libmpv-2.dll");
    const std::pair<const char*, std::function<bool()>> cases[] = {
        {"Track list JSON", jsonTracks}, {"Track list mpv_node", nativeTracks},
        {"Thumbnail key isolation, path rejection, atomic write and orphan cleanup", thumbnailStore},
        {"First-frame request identity, playback readiness and deduplication", firstFrameGate},
        {"Audio-only load inferred from local paths and file URLs", automaticAudioOnlyLoad},
        {"Player control properties and change notifications", playerControlProperties},
        {"External playback errors retire the active request and publish failure", externalPlaybackError},
        {"libmpv warnings omit URLs and credentials", sanitizedMpvLogs},
        {"Dynamic libmpv initialization", [&] { return loadLibmpv(library); }},
    };
    QTextStream log(stdout);
    int passed = 0;
    for (const auto& [name, test] : cases) {
        const bool ok = test();
        log << (ok ? "PASS " : "FAIL ") << name << Qt::endl;
        passed += ok;
    }
    log << passed << '/' << std::size(cases) << " tests passed" << Qt::endl;
    return passed == std::size(cases) ? 0 : 1;
}
