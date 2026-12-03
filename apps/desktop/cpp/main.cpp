#include "CoreBridge.h"
#include "DesktopWindowController.h"
#include "MpvVideoItem.h"
#include "NativeHdrPlayer.h"
#include "PosterImageProvider.h"
#include "WebSniffer.h"

#include <QCommandLineOption>
#include <QCommandLineParser>
#include <QDir>
#include <QFileInfo>
#include <QFont>
#include <QFontDatabase>
#include <QGuiApplication>
#include <QIcon>
#include <QImage>
#include <QMetaMethod>
#include <QMetaObject>
#include <QPointer>
#include <QQmlApplicationEngine>
#include <QDateTime>
#include <QFile>
#include <QMutex>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QSGRendererInterface>
#include <QSettings>
#include <QStandardPaths>
#include <QStringList>
#include <QTemporaryDir>
#include <QTimer>
#include <QUrl>
#include <QVariant>

#include <clocale>
#include <iostream>
#include <memory>
#include <optional>

namespace {

static QFile s_logFile;
static QMutex s_logMutex;

static void desktopMessageOutput(QtMsgType type, const QMessageLogContext &, const QString &msg)
{
    QMutexLocker locker(&s_logMutex);
    
    QString levelStr;
    switch (type) {
    case QtDebugMsg:    levelStr = QStringLiteral("DBG"); break;
    case QtInfoMsg:     levelStr = QStringLiteral("INF"); break;
    case QtWarningMsg:  levelStr = QStringLiteral("WRN"); break;
    case QtCriticalMsg: levelStr = QStringLiteral("CRT"); break;
    case QtFatalMsg:    levelStr = QStringLiteral("FTL"); break;
    }

    const QString timeStr = QDateTime::currentDateTime().toString(QStringLiteral("yyyy-MM-dd HH:mm:ss.zzz"));
    const QString formatted = QStringLiteral("[%1] [%2] %3\n").arg(timeStr, levelStr, msg);

    if (s_logFile.isOpen()) {
        s_logFile.write(formatted.toUtf8());
        s_logFile.flush();
    }

    QByteArray localMsg = msg.toLocal8Bit();
    switch (type) {
    case QtDebugMsg:
        std::fprintf(stderr, "Debug: %s\n", localMsg.constData());
        break;
    case QtInfoMsg:
        std::fprintf(stderr, "Info: %s\n", localMsg.constData());
        break;
    case QtWarningMsg:
        std::fprintf(stderr, "Warning: %s\n", localMsg.constData());
        break;
    case QtCriticalMsg:
        std::fprintf(stderr, "Critical: %s\n", localMsg.constData());
        break;
    case QtFatalMsg:
        std::fprintf(stderr, "Fatal: %s\n", localMsg.constData());
        abort();
    }
    std::fflush(stderr);
}

QMetaMethod findQmlMethod(const QMetaObject *mo, const char *name, int paramCount)
{
    if (!mo) {
        return {};
    }
    for (int i = mo->methodCount() - 1; i >= 0; --i) {
        const QMetaMethod method = mo->method(i);
        if (method.name() == name && method.parameterCount() == paramCount) {
            return method;
        }
    }
    return {};
}

const char *graphicsApiName(QSGRendererInterface::GraphicsApi api)
{
    switch (api) {
    case QSGRendererInterface::Direct3D11: return "Direct3D11";
    case QSGRendererInterface::OpenGL: return "OpenGL";
    case QSGRendererInterface::Direct3D12: return "Direct3D12";
    case QSGRendererInterface::Vulkan: return "Vulkan";
    case QSGRendererInterface::Metal: return "Metal";
    case QSGRendererInterface::Software: return "Software";
    case QSGRendererInterface::Null: return "Null";
    default: return "Unknown";
    }
}

void invokeCaptureScene(QObject *root, QQmlApplicationEngine &engine, const QString &sceneName)
{
    if (!root) {
        return;
    }
    const QMetaObject *mo = root->metaObject();
    const QMetaMethod prepareMethod = findQmlMethod(mo, "prepareCaptureScene", 1);
    if (prepareMethod.isValid()) {
        if (prepareMethod.parameterType(0) == QMetaType::QString) {
            QMetaObject::invokeMethod(root, "prepareCaptureScene", Qt::DirectConnection,
                                      Q_ARG(QString, sceneName));
        } else {
            QMetaObject::invokeMethod(root, "prepareCaptureScene", Qt::DirectConnection,
                                      Q_ARG(QVariant, QVariant(sceneName)));
        }
        return;
    }

    // Fallback when Main.qml has not defined prepareCaptureScene yet.
    const bool darkMode = !sceneName.endsWith(QStringLiteral("-light"));
    if (QObject *theme = engine.singletonInstance<QObject *>(
            QStringLiteral("Irisoptic.Desktop"), QStringLiteral("Theme"))) {
        theme->setProperty("darkMode", darkMode);
    }

    QString pageId = sceneName;
    if (sceneName == QLatin1String("home-dark") || sceneName == QLatin1String("home-light")
        || sceneName == QLatin1String("detail") || sceneName == QLatin1String("detail-light")) {
        pageId = QStringLiteral("home");
    } else if (sceneName == QLatin1String("settings-accounts")) {
        pageId = QStringLiteral("settings");
    } else if (sceneName.startsWith(QLatin1String("player"))) {
        pageId = QStringLiteral("player");
    }

    const QMetaMethod navMethod = findQmlMethod(mo, "navigateTo", 2);
    if (navMethod.isValid()) {
        QMetaObject::invokeMethod(root, "navigateTo", Qt::DirectConnection,
                                  Q_ARG(QVariant, QVariant(pageId)),
                                  Q_ARG(QVariant, QVariant(false)));
    } else {
        root->setProperty("currentPage", pageId);
    }
}

struct CaptureState {
    QGuiApplication *app = nullptr;
    QQmlApplicationEngine *engine = nullptr;
    QPointer<QQuickWindow> window;
    QDir outDir;
    QStringList pages;
    int index = 0;
};

void scheduleCaptureStep(const std::shared_ptr<CaptureState> &state)
{
    if (!state->window) {
        std::cerr << "CAPTURE_SCREENS_FAIL: main window destroyed before capture finished" << std::endl;
        state->app->exit(1);
        return;
    }
    if (state->index >= state->pages.size()) {
        std::cout << "CAPTURE_SCREENS_OK" << std::endl;
        std::cout.flush();
        state->app->exit(0);
        return;
    }

    const QString sceneName = state->pages.at(state->index);
    invokeCaptureScene(state->window.data(), *state->engine, sceneName);
    state->window->requestUpdate();

    QTimer::singleShot(650, state->app, [state]() {
        if (!state->window) {
            std::cerr << "CAPTURE_SCREENS_FAIL: main window destroyed during capture wait" << std::endl;
            state->app->exit(1);
            return;
        }
        const QString currentScene = state->pages.at(state->index);
        const QString outPath = state->outDir.absoluteFilePath(currentScene + QStringLiteral(".png"));
        const QImage image = state->window->grabWindow();
        if (image.isNull() || !image.save(outPath)) {
            std::cerr << "CAPTURE_SCREENS_FAIL: failed to save screenshot to "
                      << outPath.toStdString() << std::endl;
            state->app->exit(1);
            return;
        }
        std::cout << "CAPTURED: " << currentScene.toStdString()
                  << " -> " << outPath.toStdString() << std::endl;
        std::cout.flush();
        state->index += 1;
        scheduleCaptureStep(state);
    });
}

void runCaptureScreens(QGuiApplication &app,
                       QQmlApplicationEngine &engine,
                       QQuickWindow *window,
                       const QString &outputDir,
                       const QStringList &pages)
{
    auto state = std::make_shared<CaptureState>();
    state->app = &app;
    state->engine = &engine;
    state->window = window;
    state->outDir = QDir(outputDir);
    state->pages = pages;

    QTimer::singleShot(0, &app, [state]() { scheduleCaptureStep(state); });
}

} // namespace

int main(int argc, char *argv[])
{
    const QString requestedApi = qEnvironmentVariable("IRISOPTIC_GRAPHICS_API").trimmed().toLower();
    const bool useOpenGl = (requestedApi == QLatin1String("opengl") || requestedApi == QLatin1String("gl"));
    const QSGRendererInterface::GraphicsApi selectedApi = useOpenGl
        ? QSGRendererInterface::OpenGL
        : QSGRendererInterface::Direct3D11;
    QQuickWindow::setGraphicsApi(selectedApi);
    QQuickStyle::setStyle(QStringLiteral("Basic"));

    QGuiApplication app(argc, argv);
    app.setOrganizationName(QStringLiteral("Irisoptic"));
    app.setApplicationName(QStringLiteral("Irisoptic"));
    app.setApplicationVersion(QStringLiteral("0.1.0"));
    app.setWindowIcon(DesktopWindowController::iconForTheme(true));

    const QString logDir = QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation);
    if (!logDir.isEmpty()) {
        QDir().mkpath(logDir);
        const QString logPath = QDir(logDir).filePath(QStringLiteral("irisoptic.log"));
        const QString oldLogPath = QDir(logDir).filePath(QStringLiteral("irisoptic.log.old"));
        QFileInfo logFileInfo(logPath);
        if (logFileInfo.exists() && logFileInfo.size() > 2 * 1024 * 1024) {
            QFile::remove(oldLogPath);
            QFile::rename(logPath, oldLogPath);
        }
        s_logFile.setFileName(logPath);
        s_logFile.open(QIODevice::WriteOnly | QIODevice::Append | QIODevice::Text);
    }
    qInstallMessageHandler(desktopMessageOutput);
    qInfo() << "[Irisoptic] Desktop application started. Version:" << app.applicationVersion()
            << "Graphics API:" << graphicsApiName(selectedApi)
            << "(env:" << (requestedApi.isEmpty() ? QStringLiteral("default") : requestedApi) << ")"
            << "Log path:" << s_logFile.fileName();

    // libmpv requires LC_NUMERIC to be "C" after Qt initializes locale.
    std::setlocale(LC_NUMERIC, "C");

    // Prototype --font-sans: Plus Jakarta Sans for Latin/digits, Microsoft YaHei for CJK.
    for (const char *weight : {"Regular", "Medium", "SemiBold", "Bold", "ExtraBold"}) {
        QFontDatabase::addApplicationFont(
            QStringLiteral(":/fonts/PlusJakartaSans-%1.ttf").arg(QLatin1String(weight)));
    }
    QFont::insertSubstitution(QStringLiteral("Plus Jakarta Sans"), QStringLiteral("Microsoft YaHei UI"));
    QFont appFont(QStringLiteral("Plus Jakarta Sans"));
    appFont.setFamilies({QStringLiteral("Plus Jakarta Sans"), QStringLiteral("Microsoft YaHei UI"),
                         QStringLiteral("Microsoft YaHei")});
    app.setFont(appFont);

    QCommandLineParser parser;
    parser.addHelpOption();
    QCommandLineOption smokeTestOpt(
        QStringLiteral("smoke-test"),
        QStringLiteral("Verify Qt QML, libmpv, Native HDR, SMTC, and Rust iris-core bridge initialization, then exit.")
    );
    const QCommandLineOption smokeThemeFileOpt(
        QStringLiteral("smoke-theme-file"),
        QStringLiteral("With --smoke-test, verify loading and saving the theme in this test INI file."),
        QStringLiteral("path"));
    const QCommandLineOption captureScreensOpt(
        QStringLiteral("capture-screens"),
        QStringLiteral("Render desktop UI scenes at 1440x900 and save PNG screenshots into <dir>, then exit."),
        QStringLiteral("dir"));
    const QCommandLineOption capturePagesOpt(
        QStringLiteral("capture-pages"),
        QStringLiteral("Comma-separated list of scenes to capture with --capture-screens."),
        QStringLiteral("comma-list"),
        QStringLiteral("home-dark,home-light,catalog,search,live,library,records,connect,settings,settings-accounts,source,detail,detail-light,player-lines,player-cinema"));
    parser.addOption(smokeTestOpt);
    parser.addOption(smokeThemeFileOpt);
    parser.addOption(captureScreensOpt);
    parser.addOption(capturePagesOpt);
    parser.process(app);
    const bool captureScreens = parser.isSet(captureScreensOpt);
    const bool smokeTest = !captureScreens && parser.isSet(smokeTestOpt);
    const bool verifyTheme = !captureScreens && parser.isSet(smokeThemeFileOpt);
    if (verifyTheme && !smokeTest) {
        std::cerr << "--smoke-theme-file requires --smoke-test" << std::endl;
        return 1;
    }

    QString captureDirPath;
    QStringList capturePages;
    if (captureScreens) {
        captureDirPath = parser.value(captureScreensOpt).trimmed();
        if (captureDirPath.isEmpty()) {
            std::cerr << "CAPTURE_SCREENS_FAIL: --capture-screens directory is empty" << std::endl;
            return 1;
        }
        const QString rawPages = parser.value(capturePagesOpt);
        for (const QString &part : rawPages.split(QLatin1Char(','), Qt::SkipEmptyParts)) {
            const QString trimmed = part.trimmed();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.contains(QLatin1Char('/')) || trimmed.contains(QLatin1Char('\\'))
                || trimmed == QLatin1String("..") || trimmed == QLatin1String(".")) {
                std::cerr << "CAPTURE_SCREENS_FAIL: invalid scene name: "
                          << trimmed.toStdString() << std::endl;
                return 1;
            }
            capturePages.append(trimmed);
        }
        if (capturePages.isEmpty()) {
            std::cerr << "CAPTURE_SCREENS_FAIL: no scenes specified in --capture-pages" << std::endl;
            return 1;
        }
        if (!QDir().mkpath(captureDirPath)) {
            std::cerr << "CAPTURE_SCREENS_FAIL: cannot create output directory: "
                      << captureDirPath.toStdString() << std::endl;
            return 1;
        }
    }

    std::optional<QTemporaryDir> smokeSettingsDir;
    QString smokeSettingsPath;
    if (captureScreens) {
        smokeSettingsDir.emplace();
        if (!smokeSettingsDir->isValid()) {
            std::cerr << "CAPTURE_SCREENS_FAIL: cannot create temporary settings directory" << std::endl;
            return 1;
        }
        smokeSettingsPath = smokeSettingsDir->filePath(QStringLiteral("appearance.ini"));
    } else if (smokeTest) {
        if (verifyTheme) {
            smokeSettingsPath = QFileInfo(parser.value(smokeThemeFileOpt)).absoluteFilePath();
        } else {
            smokeSettingsDir.emplace();
            if (!smokeSettingsDir->isValid()) {
                std::cerr << "SMOKE_TEST_FAIL: cannot create temporary settings directory" << std::endl;
                return 1;
            }
            smokeSettingsPath = smokeSettingsDir->filePath(QStringLiteral("appearance.ini"));
        }
    }

    QString dbPath;
    if (!smokeTest && !captureScreens) {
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

    if (captureScreens || smokeTest) {
        if (smokeTest && verifyTheme) {
            const QSettings initSettings(smokeSettingsPath, QSettings::IniFormat);
            const bool initDark = initSettings.value(QStringLiteral("appearance/darkMode"), false).toBool();
            coreBridge.setSetting(QStringLiteral("desktop_dark_mode"),
                                  initDark ? QStringLiteral("true") : QStringLiteral("false"));
        }
        engine.setInitialProperties({{QStringLiteral("appearanceSettingsLocation"), QUrl::fromLocalFile(smokeSettingsPath)}});
    }
    engine.loadFromModule("Irisoptic.Desktop", "Main");
    if (engine.rootObjects().isEmpty()) {
        std::cerr << "Failed to load QML module Irisoptic.Desktop / Main" << std::endl;
        return 1;
    }

    if (auto *mainWindow = qobject_cast<QQuickWindow *>(engine.rootObjects().constFirst())) {
        QObject *themeObj = engine.singletonInstance<QObject *>(
            QStringLiteral("Irisoptic.Desktop"), QStringLiteral("Theme"));
        new DesktopWindowController(mainWindow, themeObj, mainWindow);
    }

    if (captureScreens) {
        const QString captureSampleJson = QStringLiteral(
            R"({"sites":[)"
            R"({"key":"capture_main","name":"极光影视","type":1,"api":"https://api.example.invalid/vod/main/","searchable":1,"quickSearch":1},)"
            R"({"key":"capture_4k","name":"臻彩 4K","type":1,"api":"https://api.example.invalid/vod/4k/","searchable":1,"quickSearch":1},)"
            R"({"key":"capture_anime","name":"星域动漫","type":3,"api":"csp_CaptureAnime","searchable":1,"quickSearch":1},)"
            R"({"key":"capture_doc","name":"纪实视界","type":4,"api":"https://t4.example.invalid/vod/doc","searchable":1,"quickSearch":0})"
            R"(],"lives":[{"name":"示例直播源","type":0,"url":"https://cdn.example.invalid/live/sample.m3u"}]})"
        );
        if (!coreBridge.importConfigText(QStringLiteral("local://capture-sample.json"), captureSampleJson)
            || coreBridge.activeSites().isEmpty()) {
            std::cerr << "CAPTURE_SCREENS_FAIL: importConfigText failed: "
                      << coreBridge.lastError().toStdString() << std::endl;
            return 1;
        }

        QObject *root = engine.rootObjects().constFirst();
        auto *window = qobject_cast<QQuickWindow *>(root);
        if (!window) {
            std::cerr << "CAPTURE_SCREENS_FAIL: root object is not a QQuickWindow" << std::endl;
            return 1;
        }
        window->setProperty("width", 1440);
        window->setProperty("height", 900);
        window->resize(1440, 900);

        runCaptureScreens(app, engine, window, captureDirPath, capturePages);
        return app.exec();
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
        if (!mpvItem) {
            const QMetaMethod ensureMethod = findQmlMethod(root->metaObject(), "ensurePlayerLoaded", 0);
            if (ensureMethod.isValid()) {
                QMetaObject::invokeMethod(root, "ensurePlayerLoaded", Qt::DirectConnection);
                mpvItem = root->findChild<MpvVideoItem *>(QStringLiteral("mpvVideo"));
                if (!mpvItem) {
                    mpvItem = root->findChild<MpvVideoItem *>();
                }
            }
        }
        if (!mpvItem || !mpvItem->isMpvReady()) {
            std::cerr << "SMOKE_TEST_FAIL: MpvVideoItem not instantiated or libmpv init failed" << std::endl;
            return 1;
        }
        std::cout << "graphics api (configured): " << graphicsApiName(QQuickWindow::graphicsApi()) << std::endl;
        std::cout << "libmpv version: " << mpvItem->mpvVersion().toStdString()
                  << ", hwdec: " << mpvItem->hwdecMode().toStdString() << std::endl;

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

        bool expectedTheme = false;
        if (verifyTheme) {
            const QSettings settings(smokeSettingsPath, QSettings::IniFormat);
            const bool savedTheme = settings.value(QStringLiteral("appearance/darkMode"), false).toBool();
            QObject *theme = engine.singletonInstance<QObject *>(QStringLiteral("Irisoptic.Desktop"), QStringLiteral("Theme"));
            if (!theme || theme->property("darkMode").toBool() != savedTheme || !theme->setProperty("darkMode", !savedTheme)) {
                std::cerr << "SMOKE_TEST_FAIL: theme could not be restored or changed" << std::endl;
                return 1;
            }
            const bool persisted = coreBridge.getSetting(QStringLiteral("desktop_dark_mode"), QString())
                                       == (!savedTheme ? QStringLiteral("true") : QStringLiteral("false"));
            if (persisted) {
                QSettings outSettings(smokeSettingsPath, QSettings::IniFormat);
                outSettings.setValue(QStringLiteral("appearance/darkMode"), !savedTheme);
                outSettings.sync();
            }
            expectedTheme = !savedTheme;
            std::cout << "theme restored: " << (savedTheme ? "dark" : "light") << std::endl;
        }
        QPointer<QQuickWindow> smokeWindow = qobject_cast<QQuickWindow *>(root);
        QPointer<MpvVideoItem> smokeMpvItem(mpvItem);
        QTimer::singleShot(1500, &app, [&app, verifyTheme, smokeSettingsPath, expectedTheme, smokeWindow, smokeMpvItem]() {
            if (verifyTheme) {
                const QSettings settings(smokeSettingsPath, QSettings::IniFormat);
                if (settings.value(QStringLiteral("appearance/darkMode"), !expectedTheme).toBool() != expectedTheme) {
                    std::cerr << "SMOKE_TEST_FAIL: theme change was not saved" << std::endl;
                    app.exit(1);
                    return;
                }
                std::cout << "theme saved: " << (expectedTheme ? "dark" : "light") << std::endl;
            }
            if (smokeWindow && smokeWindow->rendererInterface()) {
                QSGRendererInterface *rif = smokeWindow->rendererInterface();
                const auto activeApi = rif->graphicsApi();
                void *rhiRes = rif->getResource(smokeWindow.data(), QSGRendererInterface::RhiResource);
                void *devRes = rif->getResource(smokeWindow.data(), QSGRendererInterface::DeviceResource);
                std::cout << "graphics api (active): " << graphicsApiName(activeApi)
                          << ", rhi: " << (rhiRes ? "ok" : "null")
                          << ", native device: " << (devRes ? "ok" : "null")
                          << ", mpv renderer: "
                          << (smokeMpvItem ? smokeMpvItem->activeRenderBackend().toStdString() : "none")
                          << " (ready=" << (smokeMpvItem && smokeMpvItem->isRhiRenderActive() ? "true" : "false") << ")"
                          << std::endl;
            }
            std::cout << "SMOKE_TEST_OK" << std::endl;
            std::cout.flush();
            app.exit(0);
        });
    }

    return app.exec();
}
