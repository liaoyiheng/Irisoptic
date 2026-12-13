#include "DesktopVerifyRunner.h"
#include "BrowsePresenters.h"
#include "DesktopLogger.h"
#include "DevicePresenters.h"
#include "LoginQr.h"
#include "PlaybackPresenter.h"

#include <QDir>
#include <QElapsedTimer>
#include <QGuiApplication>
#include <QImage>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QMouseEvent>
#include <QQmlContext>
#include <QQuickItem>
#include <QQuickWindow>
#include <QSaveFile>
#include <QTimer>
#include <algorithm>
#include <cmath>
#include <cstdio>
#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#endif

namespace iris::desktop {
namespace {
const QByteArray pngPrefix = "data:image/png;base64,";

bool decodesPng(const QString& source) {
    const auto uri = source.toLatin1();
    return uri.startsWith(pngPrefix) &&
           !QImage::fromData(QByteArray::fromBase64(uri.mid(pngPrefix.size())), "PNG").isNull();
}

QObject* qmlId(QObject& scope, const QString& name) {
    const auto lookup = [&name](QObject* object) {
        const auto* context = qmlContext(object);
        return context ? context->objectForName(name) : nullptr;
    };
    if (auto* result = lookup(&scope))
        return result;
    for (auto* child : scope.findChildren<QObject*>()) {
        if (auto* result = lookup(child))
            return result;
    }
    return nullptr;
}

class Runner final : public QObject {
public:
    Runner(QGuiApplication& app, QQuickWindow& window, QString outDir, bool preview, bool verifyLiveStream)
        : QObject(&app), app_(app), window_(window), out_(outDir), preview_(preview),
          verifyLiveStream_(verifyLiveStream),
          sources_(*window.property("sources").value<SourceSearchPresenter*>()),
          live_(*window.property("live").value<LivePresenter*>()),
          playback_(*window.property("playback").value<PlaybackPresenter*>()) {}
    void start();

private:
    using Check = std::function<bool()>;
    struct Step {
        QString file;
        int timeoutMs;
        Check begin;
        Check ready;
        std::function<void()> cleanup = {};
    };
    void prepareSteps();
    void next();
    void poll();
    void finishStep(const QString& error = {});
    void finish();
    bool idle(const char* presenter) const;
    bool go(const char* method, const QVariant& argument);
    bool clickItem(const QString& id);
    QVariantList rooms() const { return live_.property("rooms").toList(); }
    QVariantMap auth() const { return sources_.property("auth").toMap(); }
    bool authReady(bool quark);
    void closeAuth();
    bool startPlayer();
    void stopPlayer();

    QGuiApplication& app_;
    QQuickWindow& window_;
    QDir out_;
    bool preview_, verifyLiveStream_;
    SourceSearchPresenter& sources_;
    LivePresenter& live_;
    PlaybackPresenter& playback_;
    QList<Step> steps_;
    QJsonArray results_;
    QJsonObject qrChecks_, video_;
    QStringList failures_;
    QElapsedTimer clock_;
    int step_ = -1, liveRoomsCount_ = 0;
    qint64 readySince_ = -1;
    bool firstFrame_ = false, quarkQrOffered_ = false;
    bool finished_ = false;
};

bool Runner::idle(const char* presenter) const {
    return !window_.property(presenter).value<QObject*>()->property("busy").toBool();
}

bool Runner::go(const char* method, const QVariant& argument) {
    return QMetaObject::invokeMethod(&window_, method, Q_ARG(QVariant, argument));
}

bool Runner::clickItem(const QString& id) {
    auto* item = qobject_cast<QQuickItem*>(qmlId(window_, id));
    if (!item || !item->isVisible() || !item->isEnabled() || item->width() <= 0 || item->height() <= 0)
        return false;
    const QPointF scenePos = item->mapToScene(QPointF(item->width() * 0.5, item->height() * 0.5));
#ifdef Q_OS_WIN
    auto* hwnd = reinterpret_cast<HWND>(window_.winId());
    if (!hwnd)
        return false;
    const qreal dpr = window_.devicePixelRatio();
    const int x = qRound(scenePos.x() * dpr);
    const int y = qRound(scenePos.y() * dpr);
    const LPARAM pos = MAKELPARAM(x, y);
    PostMessageW(hwnd, WM_MOUSEMOVE, 0, pos);
    PostMessageW(hwnd, WM_LBUTTONDOWN, MK_LBUTTON, pos);
    PostMessageW(hwnd, WM_LBUTTONUP, 0, pos);
    return true;
#else
    const QPointF globalPos = window_.mapToGlobal(scenePos);
    QMouseEvent press(QEvent::MouseButtonPress, scenePos, scenePos, globalPos, Qt::LeftButton, Qt::LeftButton, Qt::NoModifier);
    QMouseEvent release(QEvent::MouseButtonRelease, scenePos, scenePos, globalPos, Qt::LeftButton, Qt::NoButton, Qt::NoModifier);
    QCoreApplication::sendEvent(&window_, &press);
    QCoreApplication::sendEvent(&window_, &release);
    return true;
#endif
}

bool Runner::authReady(bool quark) {
    auto* dialog = qmlId(window_, "panDialog");
    const auto state = auth();
    if (!dialog || !dialog->property("opened").toBool() || sources_.busy() ||
        state.value("requestId").toString().isEmpty())
        return false;
    const auto methods = state.value("methods").toList();
    if (quark) {
        quarkQrOffered_ = std::any_of(methods.cbegin(), methods.cend(), [](const QVariant& method) {
            const auto fields = method.toMap();
            return method.toString() == "provider_qr" || field(fields, "methodId", "id") == "provider_qr";
        });
        // PanAuthDialog starts the preferred method when opened. Its start() also sets the UI selection.
        if (quarkQrOffered_ && dialog->property("method") != "provider_qr") {
            const QVariant method(QStringLiteral("provider_qr"));
            QMetaObject::invokeMethod(dialog, "start", Q_ARG(QVariant, method));
            return false;
        }
        if (quarkQrOffered_) {
            auto qrImage = state.value("qrImage").toString();
            if (qrImage.isEmpty())
                qrImage = state.value("challenge").toMap().value("qrImage").toString();
            return decodesPng(qrImage);
        }
    }
    return state.contains("authAttemptId") || methods.isEmpty();
}

void Runner::closeAuth() {
    if (auto* dialog = qmlId(window_, "panDialog"))
        QMetaObject::invokeMethod(dialog, "close"); // onClosed cancels authorization.
    sources_.cancelAuth();
}

bool Runner::startPlayer() {
    if (!go("visit", 2) || rooms().isEmpty())
        return false;
    const auto firstRoom = rooms().constFirst().toMap();
    live_.enter(firstRoom, {});
    return true;
}

void Runner::stopPlayer() {
    if (auto* item = window_.findChild<iris::player::MpvVideoItem*>("irisMpvVideo"))
        video_ = {{"width", item->videoWidth()}, {"height", item->videoHeight()}, {"codec", item->videoCodec()}};
    live_.leave();
    playback_.stop();
}

void Runner::prepareSteps() {
    const auto noop = [] { return true; };
    steps_ = {
        {"01_drama.png", 8000, noop, [this] { return idle("drama") && idle("playback") && idle("preferences") && idle("sources"); }},
        {"mouse click anime", 4000, [this] { return clickItem("animeBtn"); },
            [this] { return window_.property("activeRoute").toString() == "anime" && window_.property("column").toInt() == 1; }},
        {"mouse click settings", 4000, [this] { return clickItem("settingsBtn"); },
            [this] { return window_.property("activeRoute").toString() == "settings"; }},
        {"cast panel modal cycle", 4000, [this] {
            auto* panel = qmlId(window_, "castPanel");
            return panel && QMetaObject::invokeMethod(panel, "open");
        }, [this] {
            auto* panel = qmlId(window_, "castPanel");
            return panel && panel->property("opened").toBool();
        }, [this] {
            if (auto* panel = qmlId(window_, "castPanel"))
                QMetaObject::invokeMethod(panel, "close");
        }},
        {"mouse click drama after cast", 4000, [this] { return clickItem("dramaBtn"); },
            [this] { return window_.property("activeRoute").toString() == "drama" && window_.property("column").toInt() == 0; }},
        {"02_anime.png", 6000, [this] { return go("visit", 1); }, [this] { return idle("anime"); }},
        {"03_search.png", 6000, [this] {
            const QVariant empty(QStringLiteral("")), scope(QStringLiteral("drama"));
            return QMetaObject::invokeMethod(&window_, "findSources", Q_ARG(QVariant, empty), Q_ARG(QVariant, scope));
        }, [this] { return !sources_.property("searching").toBool() && !sources_.busy(); }},
        {"04_live_plaza.png", 10000, [this] { return go("visit", 2); }, [this] { return !live_.busy() && !rooms().isEmpty(); }},
        {"05_live_bili_qr.png", 8000, [this] {
            auto* dialog = qmlId(window_, "qrDialog");
            if (!dialog || !QMetaObject::invokeMethod(dialog, "open")) return false;
            live_.startQr(); return true;
        }, [this] { return decodesPng(live_.property("qr").toMap().value("qrImage").toString()); }, [this] {
            if (auto* dialog = qmlId(window_, "qrDialog")) QMetaObject::invokeMethod(dialog, "close");
            live_.cancelQr();
        }},
        {"06_iptv.png", 6000, [this] { return go("visit", 3); }, [this] { return idle("television"); }},
        {"07_library.png", 6000, [this] { return QMetaObject::invokeMethod(&window_, "showRecords"); }, [this] { return idle("records"); }},
        {"settings appearance", 6000, [this] { return go("settings", 0); }, [this] { return idle("preferences"); }},
        {"settings source pack", 6000, [this] { return go("settings", 2); }, [this] { return idle("preferences"); }},
        {"08_settings.png", 6000, [this] { return go("settings", 3); }, [this] { return idle("preferences"); }},
        {"09_pan_quark_qr.png", 8000, [this] { sources_.openAuth("quark"); return true; },
            [this] { return authReady(true); }, [this] { closeAuth(); }},
        {"10_pan_123_manual.png", 6000, [this] { sources_.openAuth("123"); return true; },
            [this] { return authReady(false); }, [this] { closeAuth(); }},
        {"11_player_live.png", 15000, [this] { return startPlayer(); },
            [this] { return firstFrame_; }, [this] { stopPlayer(); }},
    };
}

void Runner::start() {
    for (const int bytes : {17, 20, 106, 150, 231, 271, 350, 520, 700, 858}) {
        const bool passed = decodesPng(loginQrImage(QString(bytes, QLatin1Char('a'))));
        qrChecks_.insert(QString::number(bytes), passed);
        if (!passed) failures_.append(QStringLiteral("QR PNG self-test (%1 bytes)").arg(bytes));
    }
    const bool rejectsOverflow = loginQrImage(QString(859, QLatin1Char('a'))).isEmpty();
    qrChecks_.insert("rejectsOverflow", rejectsOverflow);
    if (!rejectsOverflow) failures_.append("QR encoder accepted 859 bytes");
    connect(&playback_, &PlaybackPresenter::firstFrame, this, [this] { firstFrame_ = true; });
    connect(&window_, &QQuickWindow::sceneGraphError, this, [this] { failures_.append("scene graph error"); });
    window_.resize(1360, 860);
    window_.show();
    prepareSteps();
    QTimer::singleShot(90000, this, [this] {
        if (finished_) return;
        finishStep("90 second verification deadline exceeded");
        finish();
    });
    next();
}

void Runner::next() {
    if (finished_) return;
    if (++step_ == steps_.size()) { finish(); return; }
    const auto& step = steps_[step_];
    const bool skip = (step.file == "05_live_bili_qr.png" && preview_) ||
        (step.file == "11_player_live.png" && !preview_ && (!verifyLiveStream_ || liveRoomsCount_ == 0));
    if (skip) {
        results_.append(QJsonObject{{"step", step.file}, {"status", "skipped"}});
        QTimer::singleShot(0, this, [this] { next(); });
        return;
    }
    readySince_ = -1;
    clock_.start();
    if (!step.begin()) { finishStep("could not start step"); return; }
    poll();
}

void Runner::poll() {
    const auto& step = steps_[step_];
    const auto elapsed = clock_.elapsed();
    if (window_.isExposed() && step.ready()) {
        if (readySince_ < 0) readySince_ = elapsed;
        if (elapsed - readySince_ >= 300) { finishStep(); return; }
    } else readySince_ = -1;
    if (elapsed >= step.timeoutMs) { finishStep("timed out waiting for UI"); return; }
    QTimer::singleShot(50, this, [this] { if (!finished_) poll(); });
}

void Runner::finishStep(const QString& error) {
    const auto& step = steps_[step_];
    QString reason = error;
    if (step.file == "04_live_plaza.png") liveRoomsCount_ = int(rooms().size());
    if (reason.isEmpty() && step.file.endsWith(".png") && !window_.grabWindow().save(out_.filePath(step.file)))
        reason = "window screenshot could not be saved";
    if (step.cleanup) step.cleanup();
    QJsonObject result{{"step", step.file}, {"status", reason.isEmpty() ? "passed" : "failed"}};
    if (!reason.isEmpty()) {
        result.insert("error", reason);
        failures_.append(step.file + " " + reason);
    }
    results_.append(result);
    QTimer::singleShot(300, this, [this] { next(); });
}

void Runner::finish() {
    finished_ = true;
    const auto warnings = desktopQmlWarningCount();
    if (warnings) failures_.append(QStringLiteral("%1 Qt/QML/application warnings").arg(warnings));
    QSaveFile report(out_.filePath("report.json"));
    const QJsonObject data{{"ok", failures_.isEmpty()}, {"preview", preview_}, {"steps", results_},
        {"liveRoomsCount", liveRoomsCount_}, {"video", video_}, {"qrChecks", qrChecks_},
        {"quarkQrOffered", quarkQrOffered_}, {"qmlWarningCount", warnings},
        {"warnings", QJsonArray::fromStringList(desktopRecentWarnings())}, {"failures", QJsonArray::fromStringList(failures_)}};
    const auto json = QJsonDocument(data).toJson();
    if (!report.open(QIODevice::WriteOnly) || report.write(json) != json.size() || !report.commit())
        failures_.append("could not write report.json");
    if (!failures_.isEmpty()) { app_.exit(desktopVerifyFailure(failures_.join("; "))); return; }
    std::puts("VERIFY_UI_OK");
    std::fflush(stdout);
    app_.exit(0);
}
}

void runDesktopVerification(QGuiApplication& app, QQuickWindow& window, const QString& outDir,
                            bool preview, bool verifyLiveStream) {
    if (outDir.isEmpty() || !QDir().mkpath(outDir)) { app.exit(desktopVerifyFailure("could not create output directory")); return; }
    (new Runner(app, window, outDir, preview, verifyLiveStream))->start();
}

int desktopVerifyFailure(const QString& reason) {
    std::fprintf(stdout, "VERIFY_UI_FAIL: %s\n", reason.toUtf8().constData());
    std::fflush(stdout);
    return 1;
}
}
