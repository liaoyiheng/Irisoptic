#include "BrowsePresenters.h"
#include "DevicePresenters.h"
#include "DesktopLogger.h"
#include "DesktopVerifyRunner.h"
#include "PlaybackPresenter.h"
#include "SettingsPresenter.h"

#include <QCommandLineParser>
#include <QDir>
#include <QGuiApplication>
#include <QIcon>
#include <QQmlApplicationEngine>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QSettings>
#include <QStandardPaths>
#include <QTemporaryDir>
#include <QTimer>
#include <mpv/client.h>
#include <cstdio>

using namespace iris::desktop;

namespace {
void output(const QString& message) {
    const auto bytes = message.toUtf8();
    std::fprintf(stdout, "%s\n", bytes.constData());
    std::fflush(stdout);
}

int fail(const QString& reason) {
    output("SMOKE_TEST_FAIL: " + reason);
    return 1;
}

bool initializeMpv() {
    std::unique_ptr<mpv_handle, decltype(&mpv_terminate_destroy)> mpv(mpv_create(), mpv_terminate_destroy);
    return mpv && mpv_set_option_string(mpv.get(), "config", "no") >= 0 && mpv_initialize(mpv.get()) >= 0;
}

void finishSmoke(QGuiApplication& app, SettingsPresenter& settings, const QString& themeFile) {
    output(QString("theme restored: %1").arg(settings.dark() ? "dark" : "light"));
    const bool expected = !settings.dark();
    settings.setDark(expected);
    QSettings reloaded(themeFile, QSettings::IniFormat);
    if (settings.themeStatus() != QSettings::NoError || !reloaded.contains("appearance/dark") ||
        reloaded.value("appearance/dark").toBool() != expected) {
        app.exit(fail("theme round-trip failed"));
        return;
    }
    output(QString("theme saved: %1").arg(expected ? "dark" : "light"));
    output("SMOKE_TEST_OK");
    app.exit(0);
}

void runSmoke(QGuiApplication& app, QQuickWindow& window, CoreBridge& bridge, SettingsPresenter& settings,
              PlaybackPresenter& playback, const QString& themeFile) {
    if (!playback.initialized() || !initializeMpv()) {
        app.exit(fail("mpv initialization failed"));
        return;
    }
    if (!bridge.coreReady()) {
        app.exit(fail(bridge.error()));
        return;
    }
    bridge.call("core.status", {}, &app, [&](const QVariant& status, const QString& error) {
        const auto state = status.toMap();
        if (!error.isEmpty() || !state.value("coreReady").toBool() || state.value("dbMode") != "memory") {
            app.exit(fail(error.isEmpty() ? QStringLiteral("core.status did not confirm memory mode") : error));
            return;
        }
        if (!bridge.usesPreviewFixtures()) {
            finishSmoke(app, settings, themeFile);
            return;
        }
        QObject::connect(&playback, &PlaybackPresenter::firstFrame, &app, [&](const auto&, const auto&) {
            output("mpv rendered preview first frame");
            finishSmoke(app, settings, themeFile);
        });
        auto* video = window.findChild<iris::player::MpvVideoItem*>("irisMpvVideo");
        QObject::connect(video, &iris::player::MpvVideoItem::playbackFailed, &app,
                         [&](qulonglong, const QString&, const QString& message) { app.exit(fail(message)); });
        QObject::connect(&window, &QQuickWindow::sceneGraphError, &app,
                         [&](auto, const QString& message) { app.exit(fail(message)); });
        window.show();
        bridge.call("source_pack.resolve_episode", {}, &app, [&](const QVariant& result, const QString& error) {
            if (!error.isEmpty()) {
                app.exit(fail(error));
                return;
            }
            auto request = result.toMap().value("playRequest").toMap();
            request["requestId"] = 0;
            playback.load(request, {{"title", "Irisoptic Preview"}});
        });
    });
}
}

int main(int argc, char** argv) {
    QGuiApplication app(argc, argv);
    QCoreApplication::setOrganizationName("Irisoptic");
    QCoreApplication::setApplicationName("Irisoptic");
    QCoreApplication::setApplicationVersion("0.1.0");
    QQuickStyle::setStyle("Fusion");
    iris::player::MpvVideoItem::registerQmlTypes();
    QCommandLineParser cli;
    cli.addHelpOption();
    cli.addVersionOption();
    cli.addOption({"preview", "Load offline preview data."});
    cli.addOption({"smoke-test", "Verify QML, mpv, the in-memory core and theme persistence."});
    cli.addOption({"smoke-theme-file", "Use a specific INI file for the smoke theme round trip.", "path"});
    cli.addOption({"verify-ui", "Capture desktop UI screenshots and write a verification report.", "out_dir"});
    cli.addOption({"verify-live-stream", "Verify the first live video frame during a UI verification run."});
    cli.process(app);
    const bool smoke = cli.isSet("smoke-test");
    const bool preview = cli.isSet("preview");
    const bool verifyUi = cli.isSet("verify-ui");
    const bool isolated = smoke || preview || verifyUi;
    const auto startupFailure = verifyUi && !smoke ? desktopVerifyFailure : fail;
    std::unique_ptr<QTemporaryDir> scratch;
    if (isolated)
        scratch = std::make_unique<QTemporaryDir>(QDir::temp().filePath("irisoptic-desktop-XXXXXX"));
    const auto root = scratch ? scratch->path() : QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    if (root.isEmpty() || !QDir().mkpath(root))
        return startupFailure("could not create application data directory");
    installDesktopLogger(QDir(root).filePath("logs"));
    const auto cache = QDir(root).filePath("cache");
    const auto thumbs = QDir(root).filePath("history-thumbs");
    if (!QDir().mkpath(cache) || !QDir().mkpath(thumbs))
        return startupFailure("could not create application cache directories");
    const auto themeFile = smoke && cli.isSet("smoke-theme-file") ? cli.value("smoke-theme-file") :
                           QDir(root).filePath("appearance.ini");
    CoreBridge bridge(smoke || preview ? QString() : QDir(root).filePath("irisoptic.db"), cache, preview, smoke);
    CatalogPresenter drama(bridge, false), anime(bridge, true);
    SourceSearchPresenter sources(bridge);
    LibraryPresenter library(bridge, thumbs);
    LivePresenter live(bridge);
    IptvPresenter iptv(bridge);
    SettingsPresenter settings(bridge, themeFile);
    PlaybackPresenter playback(bridge, thumbs, settings);
    CastPresenter cast(bridge, playback);
    QObject::connect(&sources, &SourceSearchPresenter::playRequested, &playback, &PlaybackPresenter::load);
    QObject::connect(&live, &LivePresenter::playRequested, &playback, &PlaybackPresenter::load);
    QObject::connect(&live, &LivePresenter::stopRequested, &playback, [&playback] {
        if (playback.scene() == "platformLive") playback.stop();
    });
    QObject::connect(&iptv, &IptvPresenter::playRequested, &playback, &PlaybackPresenter::load);
    QObject::connect(&playback, &PlaybackPresenter::firstFrame, &iptv, &IptvPresenter::confirm);
    QObject::connect(&playback, &PlaybackPresenter::lineSelected, &sources, &SourceSearchPresenter::acceptLine);
    QObject::connect(&sources, &SourceSearchPresenter::resolvingEpisode, &playback, &PlaybackPresenter::flushProgress);
    app.setWindowIcon(QIcon(":/qt/qml/Irisoptic/Desktop/resources/brand/brand_icon_dark_512.png"));
    QQmlApplicationEngine engine;
    engine.setInitialProperties({{"bridge", QVariant::fromValue(&bridge)}, {"drama", QVariant::fromValue(&drama)},
        {"anime", QVariant::fromValue(&anime)}, {"sources", QVariant::fromValue(&sources)},
        {"records", QVariant::fromValue(&library)}, {"live", QVariant::fromValue(&live)},
        {"television", QVariant::fromValue(&iptv)}, {"playback", QVariant::fromValue(&playback)},
        {"cast", QVariant::fromValue(&cast)}, {"preferences", QVariant::fromValue(&settings)}, {"smoke", smoke}});
    engine.loadFromModule("Irisoptic.Desktop", "Main");
    auto* window = engine.rootObjects().isEmpty() ? nullptr : qobject_cast<QQuickWindow*>(engine.rootObjects().constFirst());
    if (!window)
        return startupFailure("QML root window could not be loaded");
    if (smoke) {
        QTimer::singleShot(0, &app, [&] { runSmoke(app, *window, bridge, settings, playback, themeFile); });
        QTimer::singleShot(12000, &app, [&app] { app.exit(fail("timed out")); });
    } else {
        if (bridge.coreReady()) {
            live.refreshAccounts();
            if (!preview && !verifyUi)
                sources.startupRefreshAndCheck();
        }
        if (verifyUi) {
            QTimer::singleShot(0, &app, [&] {
                runDesktopVerification(app, *window, cli.value("verify-ui"), preview, cli.isSet("verify-live-stream"));
            });
        }
    }
    return app.exec();
}
