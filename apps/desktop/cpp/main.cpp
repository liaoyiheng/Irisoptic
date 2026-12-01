#include "CoreBridge.h"
#include "MpvVideoItem.h"
#include "NativeHdrPlayer.h"
#include "PosterImageProvider.h"
#include "WebSniffer.h"

#include <QCommandLineOption>
#include <QCommandLineParser>
#include <QDir>
#include <QGuiApplication>
#include <QIcon>
#include <QQmlApplicationEngine>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QSGRendererInterface>
#include <QStandardPaths>
#include <QTimer>

#include <clocale>
#include <iostream>

int main(int argc, char *argv[])
{
    QQuickWindow::setGraphicsApi(QSGRendererInterface::OpenGL);
    QQuickStyle::setStyle(QStringLiteral("Basic"));

    QGuiApplication app(argc, argv);
    app.setApplicationName(QStringLiteral("Irisoptic"));
    app.setApplicationVersion(QStringLiteral("0.1.0"));
    app.setWindowIcon(QIcon(QStringLiteral(":/icons/app_icon_dark.ico")));

    // libmpv requires LC_NUMERIC to be "C" after Qt initializes locale.
    std::setlocale(LC_NUMERIC, "C");

    QCommandLineParser parser;
    parser.addHelpOption();
    QCommandLineOption smokeTestOpt(
        QStringLiteral("smoke-test"),
        QStringLiteral("Verify Qt QML, libmpv, Native HDR, SMTC, and Rust iris-core bridge initialization, then exit.")
    );
    parser.addOption(smokeTestOpt);
    parser.process(app);
    const bool smokeTest = parser.isSet(smokeTestOpt);

    QString dbPath;
    if (!smokeTest) {
        const QString dataDir = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
        if (!dataDir.isEmpty()) {
            QDir().mkpath(dataDir);
            dbPath = QDir(dataDir).filePath(QStringLiteral("irisoptic.db"));
        }
    }

    CoreBridge coreBridge(dbPath);
    if (!coreBridge.isReady()) {
        std::cerr << "Failed to initialize Rust CoreBridge: "
                  << coreBridge.lastError().toStdString() << std::endl;
        return 1;
    }

    NativeHdrPlayer hdrPlayer;

    qmlRegisterSingletonInstance("Irisoptic.Core", 1, 0, "CoreBridge", &coreBridge);
    qmlRegisterSingletonInstance("Irisoptic.Player", 1, 0, "HdrPlayerController", &hdrPlayer);
    qmlRegisterType<MpvVideoItem>("Irisoptic.Player", 1, 0, "MpvVideoItem");

    QQmlApplicationEngine engine;
    engine.addImageProvider(QStringLiteral("poster"), new PosterImageProvider());
    QObject::connect(
        &engine,
        &QQmlApplicationEngine::objectCreationFailed,
        &app,
        []() { QCoreApplication::exit(1); },
        Qt::QueuedConnection
    );

    engine.loadFromModule("Irisoptic.Desktop", "Main");
    if (engine.rootObjects().isEmpty()) {
        std::cerr << "Failed to load QML module Irisoptic.Desktop / Main" << std::endl;
        return 1;
    }

    if (smokeTest) {
        if (coreBridge.coreVersion().isEmpty()) {
            std::cerr << "SMOKE_TEST_FAIL: Rust core version is empty" << std::endl;
            return 1;
        }
        std::cout << "rust core version: " << coreBridge.coreVersion().toStdString() << std::endl;

        const QString minimalTvboxJson = QStringLiteral(
            R"({"sites":[{"key":"smoke_cms","name":"Smoke CMS","type":1,"api":"https://api.example.invalid/vod/","searchable":1}]})"
        );
        if (!coreBridge.importConfigText(QStringLiteral("local://smoke.json"), minimalTvboxJson)
            || coreBridge.activeSites().isEmpty()) {
            std::cerr << "SMOKE_TEST_FAIL: importConfigText failed: "
                      << coreBridge.lastError().toStdString() << std::endl;
            return 1;
        }
        std::cout << "smoke sites loaded: " << coreBridge.activeSites().size() << std::endl;

        QObject *root = engine.rootObjects().constFirst();
        auto *mpvItem = root->findChild<MpvVideoItem *>(QStringLiteral("mpvVideo"));
        if (!mpvItem) {
            mpvItem = root->findChild<MpvVideoItem *>();
        }
        if (!mpvItem || !mpvItem->isMpvReady()) {
            std::cerr << "SMOKE_TEST_FAIL: MpvVideoItem not instantiated or libmpv init failed" << std::endl;
            return 1;
        }
        std::cout << "libmpv version: " << mpvItem->mpvVersion().toStdString() << std::endl;

        QString hdrDetail;
        if (!hdrPlayer.verifySmokeInit(&hdrDetail)) {
            std::cerr << "SMOKE_TEST_FAIL: Native HDR init failed: " << hdrDetail.toStdString() << std::endl;
            return 1;
        }
        std::cout << "HDR_NATIVE_INIT_OK (" << hdrDetail.toStdString() << ")" << std::endl;

        // Verify SMTC safely handles null window and real main window HWND without crashing.
        const bool nullSmtcOk = coreBridge.initSmtc(nullptr);
        if (nullSmtcOk) {
            std::cerr << "SMOKE_TEST_FAIL: SMTC null handle should return false" << std::endl;
            return 1;
        }
        const bool realSmtcOk = coreBridge.initSmtc(root);
        coreBridge.updateSmtcMetadata(QStringLiteral("Smoke Media"), QStringLiteral("Irisoptic"), 120.0);
        coreBridge.setSmtcPlayback(false, 0.0);
        const int polledAction = coreBridge.pollSmtcAction();
        std::cout << "smtc init (real hwnd): " << (realSmtcOk ? "ok" : "unavailable")
                  << ", poll: " << polledAction << std::endl;

        const auto wv2 = iris::WebSniffer::detectWebView2Runtime();
        if (!iris::WebSniffer::isMediaUrl("https://cdn.example.invalid/live/stream.m3u8")
            || iris::WebSniffer::isMediaUrl("https://cdn.example.invalid/app.js")) {
            std::cerr << "SMOKE_TEST_FAIL: WebSniffer URL classification mismatch" << std::endl;
            return 1;
        }
        std::cout << "webview2 runtime: "
                  << (wv2.available ? wv2.version : "not-installed") << std::endl;
        std::cout.flush();

        QTimer::singleShot(1500, &app, [&app]() {
            std::cout << "SMOKE_TEST_OK" << std::endl;
            std::cout.flush();
            app.exit(0);
        });
    }

    return app.exec();
}
