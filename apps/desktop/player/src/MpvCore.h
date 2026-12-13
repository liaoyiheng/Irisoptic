#pragma once

#include "FirstFrameGate.h"
#include <iris/player/MpvVideoItem.h>

#include <mpv/client.h>

#include <QImage>
#include <QMetaObject>
#include <QMutex>

#include <atomic>
#include <utility>

namespace iris::player {

struct MpvLoad {
    QString uri;
    QString format;
    QVariantMap headers;
    qint64 startMs;
    bool isLive;
    bool audioOnly;
    QVariantList subtitles;
};

class MpvMailbox {
public:
    explicit MpvMailbox(MpvVideoItem* item) : item_(item) {}

    template<class Function>
    void post(Function function)
    {
        const QMutexLocker lock(&mutex_);
        if (item_) {
            QMetaObject::invokeMethod(item_, [item = item_, function = std::move(function)] {
                function(*item);
            }, Qt::QueuedConnection);
        }
    }

    void close()
    {
        const QMutexLocker lock(&mutex_);
        item_ = nullptr;
    }

private:
    QMutex mutex_;
    MpvVideoItem* item_;
};

class MpvCore {
public:
    MpvCore(qulonglong generation, qulonglong requestId, MpvLoad load, std::shared_ptr<MpvMailbox> mailbox);
    ~MpvCore();
    int initialize();
    void detach();
    void stopAsync() const;
    int command(std::initializer_list<QByteArray> arguments, uint64_t reply = 0) const;
    int setString(const char* property, const QByteArray& value) const;
    int setFlag(const char* property, bool value) const;
    void observe();

    const qulonglong generation;
    const qulonglong requestId;
    const MpvLoad load;
    const std::shared_ptr<MpvMailbox> mailbox;
    mpv_handle* handle = nullptr;
    FirstFrameGate firstFrame;
    std::atomic_bool wakePosted = false;
    bool loadSubmitted = false;
    bool fileLoaded = false;
    bool playbackRestarted = false;
    double cacheSeekStart = -1;
    double cacheSeekEnd = -1;

private:
    static void wake(void* userdata);
};

qint64 milliseconds(double seconds);
QString playerUri(const QString& input);
QString engineError(int status);
QImage extractScreenshotImage(const mpv_node& node);
bool writeScreenshotPng(const QImage& image, const QString& path);
QString sanitizeMpvLog(QString text);

} // namespace iris::player
