#include "CoreBridge.h"
#include "PreviewCore.h"

#include <QCoreApplication>
#include <QDir>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QPointer>
#include <algorithm>

namespace iris::desktop {
struct CoreBridge::Callback : std::enable_shared_from_this<Callback> {
    CoreBridge* bridge;
    QPointer<QObject> context;
    Reply reply;
    std::atomic_uint64_t request = 0;
    std::atomic_bool cancelled = false;
    std::atomic_bool finished = false;
};

CoreBridge::CoreBridge(QString database, QString cache, bool preview, bool smoke)
    : preview_(preview) {
    playback_.setMaxThreadCount(1);
    control_.setMaxThreadCount(2);
    streams_.setMaxThreadCount(1);
    if (loadLibrary()) {
        handle_ = preview && !smoke ? api_.createPreview(cache.toUtf8().constData())
                                    : api_.create(database.toUtf8().constData(), cache.toUtf8().constData());
        if (!handle_) {
            error_ = tr("应用核心初始化失败，请重启应用重试。");
            return;
        }
        auto token = std::make_shared<Callback>();
        token->bridge = this;
        subscription_ = api_.subscribe(handle_, &receiveEvent, token.get());
        callbacks_.push_back(std::move(token));
        if (!subscription_)
            error_ = tr("核心事件订阅初始化失败。");
    } else if (preview_ && error_.isEmpty()) {
        fixtures_ = std::make_unique<PreviewCore>(cache);
    } else if (error_.isEmpty()) {
        error_ = tr("缺少核心运行组件，请重新解压完整程序包后启动。");
    }
}

CoreBridge::~CoreBridge() {
    draining_ = true;
    cancelSearch();
    control_.waitForDone(2000);
    stopping_ = true;
    playback_.waitForDone();
    streams_.waitForDone();
    if (subscription_)
        api_.unsubscribe(handle_, subscription_);
    general_.waitForDone();
    // A control call already in flight still owns access to the Rust handle.
    control_.waitForDone();
    if (handle_)
        api_.destroy(handle_);
}

bool CoreBridge::loadLibrary() {
    const QString dll = QStringLiteral("iris_desktop_bridge.dll");
    const QString root = QStringLiteral(IRIS_WORKSPACE);
    const QStringList paths{QDir(QCoreApplication::applicationDirPath()).filePath(dll),
                            qEnvironmentVariable("IRIS_BRIDGE_DLL"),
                            root + "/target/release/" + dll, root + "/target/debug/" + dll};
    for (const auto& path : paths) {
        if (path.isEmpty() || !QFileInfo(path).isFile())
            continue;
        library_.setFileName(QFileInfo(path).absoluteFilePath());
        if (!library_.load()) {
            error_ = tr("核心运行组件加载失败，请确认程序文件完整。");
            return false;
        }
        const auto resolve = [this](auto& function, const char* name) {
            function = reinterpret_cast<std::decay_t<decltype(function)>>(library_.resolve(name));
            return function != nullptr;
        };
        if (resolve(api_.create, "iris_bridge_create") &&
            resolve(api_.createPreview, "iris_bridge_create_preview") &&
            resolve(api_.destroy, "iris_bridge_destroy") &&
            resolve(api_.freeString, "iris_bridge_free_string") &&
            resolve(api_.call, "iris_bridge_call_json") &&
            resolve(api_.search, "iris_bridge_search_stream") &&
            resolve(api_.cancel, "iris_bridge_cancel_request") &&
            resolve(api_.subscribe, "iris_bridge_subscribe_events") &&
            resolve(api_.unsubscribe, "iris_bridge_unsubscribe_events"))
            return true;
        error_ = tr("核心运行组件版本不兼容，请重新解压完整程序包。");
        return false;
    }
    return false;
}

QString CoreBridge::takeRustString(char* raw) const {
    const std::unique_ptr<char, decltype(api_.freeString)> owned(raw, api_.freeString);
    return owned ? QString::fromUtf8(owned.get()) : QString();
}

void CoreBridge::call(const QString& method, const QVariantMap& params, QObject* context, Reply reply,
                      Lane lane) {
    // Keep playback mutations ordered, including the progress flush before stop and rapid channel changes.
    const bool ordered = method == "playback.engine_event" || method == "playback.stop" ||
                         method == "iptv.select_channel" || method == "iptv.confirm_first_frame";
    if (ordered || method == "live.stop_room")
        lane = Lane::Control;
    auto job = [this, method, params, lane, guard = QPointer<QObject>(context), reply = std::move(reply)] {
        if (stopping_ || (lane != Lane::Control && draining_))
            return;
        QVariant data;
        QString error;
        if (fixtures_) {
            data = fixtures_->call(method, params, error);
        } else if (handle_) {
            const auto json = QJsonDocument::fromVariant(params).toJson(QJsonDocument::Compact);
            const auto envelope = QJsonDocument::fromJson(
                takeRustString(api_.call(handle_, method.toUtf8().constData(), json.constData())).toUtf8()).object();
            if (envelope.value("ok").toBool())
                data = envelope.value("data").toVariant();
            else
                error = envelope.value("error").toObject().value("message").toString(tr("核心返回无效响应。"));
        } else {
            error = error_;
        }
        QMetaObject::invokeMethod(this, [guard, reply, data, error] {
            if (guard && reply)
                reply(data, error);
        }, Qt::QueuedConnection);
    };
    if (ordered) {
        queuePlaybackControl(std::move(job));
        return;
    }
    auto& pool = lane == Lane::Control ? control_ : lane == Lane::Playback ? playback_ : general_;
    pool.start(std::move(job));
}

void CoreBridge::queuePlaybackControl(std::function<void()> job) {
    QMutexLocker lock(&playbackControlMutex_);
    playbackControlJobs_.push_back(std::move(job));
    if (drainingPlaybackControl_)
        return;
    drainingPlaybackControl_ = true;
    control_.start([this] { drainPlaybackControl(); });
}

void CoreBridge::drainPlaybackControl() {
    for (;;) {
        std::function<void()> job;
        {
            QMutexLocker lock(&playbackControlMutex_);
            if (playbackControlJobs_.empty()) {
                drainingPlaybackControl_ = false;
                return;
            }
            job = std::move(playbackControlJobs_.front());
            playbackControlJobs_.pop_front();
        }
        job();
    }
}

void CoreBridge::receiveEvent(const char* json, void* opaque) {
    auto token = static_cast<Callback*>(opaque)->shared_from_this();
    auto* bridge = token->bridge;
    if (!json || bridge->stopping_)
        return;
    const auto event = QJsonDocument::fromJson(QByteArray(json)).object().toVariantMap();
    QMetaObject::invokeMethod(bridge, [bridge, token, event] {
        bridge->routeEvent(token, event);
    }, Qt::QueuedConnection);
}

void CoreBridge::retireSearch(const std::shared_ptr<Callback>& token) {
    token->finished = true;
    if (activeSearch_ == token)
        activeSearch_.reset();
    callbacks_.erase(std::remove(callbacks_.begin(), callbacks_.end(), token), callbacks_.end());
}

void CoreBridge::routeEvent(const std::shared_ptr<Callback>& token, const QVariantMap& event) {
    if (!token->reply) {
        emit eventReceived(event);
        return;
    }
    const bool current = !token->cancelled && token->context && activeSearch_ == token;
    if (event.value("kind") == "search_finished")
        retireSearch(token);
    if (current)
        token->reply(event, {});
}

void CoreBridge::search(const QVariantMap& params, QObject* context, Reply receive) {
    cancelSearch();
    auto active = std::make_shared<Callback>();
    active->bridge = this;
    active->context = context;
    active->reply = std::move(receive);
    callbacks_.push_back(active);
    activeSearch_ = active;
    streams_.start([this, active, params] {
        if (stopping_ || draining_ || active->cancelled) {
            QMetaObject::invokeMethod(this, [this, active] { retireSearch(active); }, Qt::QueuedConnection);
            return;
        }
        if (fixtures_) {
            for (const auto& event : fixtures_->search()) {
                QMetaObject::invokeMethod(this, [this, active, event] { routeEvent(active, event); },
                                          Qt::QueuedConnection);
            }
            return;
        }
        if (handle_) {
            const auto json = QJsonDocument::fromVariant(params).toJson(QJsonDocument::Compact);
            active->request = api_.search(handle_, json.constData(), &receiveEvent, active.get());
            if (active->request && active->cancelled) {
                cancelSearch(*active);
                return;
            }
        }
        if (!active->request) {
            QMetaObject::invokeMethod(this, [this, active] {
                const bool current = activeSearch_ == active && active->context;
                retireSearch(active);
                if (current)
                    active->reply({}, error_.isEmpty() ? tr("无法启动搜索。") : error_);
            }, Qt::QueuedConnection);
        }
    });
}

void CoreBridge::cancelSearch(Callback& token) {
    const auto id = token.request.exchange(0);
    if (id && !token.finished)
        api_.cancel(handle_, id);
}

void CoreBridge::cancelSearch() {
    if (!activeSearch_)
        return;
    auto token = std::exchange(activeSearch_, {});
    token->cancelled = true;
    streams_.start([this, token] { cancelSearch(*token); });
}
}
