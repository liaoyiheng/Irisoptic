#pragma once

#include "IrisBridgeApi.h"
#include <QLibrary>
#include <QMutex>
#include <QObject>
#include <QThreadPool>
#include <QVariant>
#include <atomic>
#include <deque>
#include <functional>
#include <memory>
#include <vector>

namespace iris::desktop {
class PreviewCore;

class CoreBridge final : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool coreReady READ coreReady CONSTANT)
    Q_PROPERTY(bool preview READ preview CONSTANT)
    Q_PROPERTY(QString error READ error CONSTANT)
public:
    using Reply = std::function<void(const QVariant& data, const QString& error)>;
    enum class Lane { General, Playback, Control };

    CoreBridge(QString database, QString cache, bool preview, bool smoke);
    ~CoreBridge() override;
    bool coreReady() const { return (handle_ && subscription_) || fixtures_; }
    bool preview() const { return preview_; }
    bool usesPreviewFixtures() const { return bool(fixtures_); }
    QString error() const { return error_; }
    void call(const QString& method, const QVariantMap& params, QObject* context, Reply reply,
              Lane lane = Lane::General);
    void search(const QVariantMap& params, QObject* context, Reply receive);
    void cancelSearch();

signals:
    void eventReceived(const QVariantMap& event);

private:
    struct Callback;
    static void receiveEvent(const char* json, void* token);
    void routeEvent(const std::shared_ptr<Callback>& token, const QVariantMap& event);
    void retireSearch(const std::shared_ptr<Callback>& token);
    bool loadLibrary();
    void cancelSearch(Callback& token);
    QString takeRustString(char* string) const;
    void queuePlaybackControl(std::function<void()> job);
    void drainPlaybackControl();

    QLibrary library_;
    IrisBridgeApi api_;
    BridgeHandle* handle_ = nullptr;
    std::unique_ptr<PreviewCore> fixtures_;
    QThreadPool general_;
    QThreadPool playback_;
    QThreadPool control_;
    QMutex playbackControlMutex_;
    std::deque<std::function<void()>> playbackControlJobs_;
    bool drainingPlaybackControl_ = false;
    QThreadPool streams_;
    std::vector<std::shared_ptr<Callback>> callbacks_;
    std::shared_ptr<Callback> activeSearch_;
    std::uint64_t subscription_ = 0;
    std::atomic_bool draining_{false};
    std::atomic_bool stopping_ = false;
    bool preview_;
    QString error_;
};
}
