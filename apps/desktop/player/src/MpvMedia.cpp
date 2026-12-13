#include "MpvCore.h"

#include <QSaveFile>
#include <QThreadPool>
#include <QUrl>

#include <cmath>
#include <limits>
#include <vector>

namespace iris::player {
namespace {

QThreadPool& mpvDestroyPool()
{
    static const auto pool = [] {
        auto pool = std::make_unique<QThreadPool>();
        pool->setMaxThreadCount(2);
        return pool;
    }();
    return *pool;
}

int setHeaders(mpv_handle* handle, const QVariantMap& headers)
{
    std::vector<QByteArray> fields;
    for (auto entry = headers.cbegin(); entry != headers.cend(); ++entry) {
        const QByteArray name = entry.key().toUtf8();
        const QByteArray value = entry.value().toString().toUtf8();
        if (name.isEmpty() || name.contains(':') || name.contains('\n') || name.contains('\r')
            || name.contains('\0') || value.contains('\n') || value.contains('\r') || value.contains('\0'))
            return MPV_ERROR_INVALID_PARAMETER;
        if (name.compare("User-Agent", Qt::CaseInsensitive) == 0) {
            const int result = mpv_set_property_string(handle, "user-agent", value.constData());
            if (result < 0)
                return result;
        } else {
            // Referer is joined to the other fields because mpv's HTTP field list overrides it.
            fields.emplace_back(name + ": " + value);
        }
    }

    std::vector<mpv_node> values(fields.size());
    for (size_t index = 0; index < fields.size(); ++index) {
        values[index].format = MPV_FORMAT_STRING;
        values[index].u.string = fields[index].data();
    }
    mpv_node_list list{static_cast<int>(values.size()), values.data(), nullptr};
    mpv_node node{};
    node.format = MPV_FORMAT_NODE_ARRAY;
    node.u.list = &list;
    return mpv_set_property(handle, "http-header-fields", MPV_FORMAT_NODE, &node);
}

const mpv_node* field(const mpv_node& map, const QByteArray& name, mpv_format format)
{
    if (map.format != MPV_FORMAT_NODE_MAP)
        return nullptr;
    for (int index = 0; index < map.u.list->num; ++index) {
        const auto& value = map.u.list->values[index];
        if (value.format == format && name == map.u.list->keys[index])
            return &value;
    }
    return nullptr;
}

} // namespace

MpvCore::MpvCore(qulonglong generation, qulonglong requestId, MpvLoad load, std::shared_ptr<MpvMailbox> mailbox)
    : generation(generation), requestId(requestId), load(std::move(load)), mailbox(std::move(mailbox))
{
    firstFrame.reset(requestId);
}

MpvCore::~MpvCore()
{
    if (auto* raw = std::exchange(handle, nullptr))
        mpvDestroyPool().start([raw] { mpv_terminate_destroy(raw); });
}

int MpvCore::initialize()
{
    mpvDestroyPool();
    handle = mpv_create();
    if (!handle)
        return MPV_ERROR_NOMEM;

    const std::pair<const char*, QByteArray> options[] = {
        {"vo", load.audioOnly ? "null" : "libmpv"},
        {"vid", load.audioOnly ? "no" : "auto"},
        {"hwdec", "auto-safe"},
        {"idle", "yes"},
        {"keep-open", "no"},
        {"ytdl", "no"},
    };
    for (const auto& [name, value] : options) {
        const int result = mpv_set_option_string(handle, name, value.constData());
        if (result < 0)
            return result;
    }
    if (load.startMs > 0)
        mpv_set_option_string(handle, "start", QByteArray::number(load.startMs / 1000.0, 'f', 3).constData());
    if (load.format == QStringLiteral("hls") || load.format == QStringLiteral("application/vnd.apple.mpegurl")
        || load.format == QStringLiteral("application/x-mpegurl"))
        mpv_set_option_string(handle, "demuxer-lavf-format", "hls");
    if (load.format == QStringLiteral("dash") || load.format == QStringLiteral("application/dash+xml"))
        mpv_set_option_string(handle, "demuxer-lavf-format", "dash");

    const int result = mpv_initialize(handle);
    if (result < 0)
        return result;
    mpv_request_log_messages(handle, "warn");
    return setHeaders(handle, load.headers);
}

void MpvCore::detach()
{
    mpv_set_wakeup_callback(handle, nullptr, nullptr);
    int yes = 1;
    mpv_set_property(handle, "mute", MPV_FORMAT_FLAG, &yes);
    mpv_set_property(handle, "pause", MPV_FORMAT_FLAG, &yes);
    if (loadSubmitted) {
        const char* stopArgs[] = {"stop", nullptr};
        if (mpv_command_async(handle, 0, stopArgs) < 0)
            mpv_command(handle, stopArgs);
    }
}

void MpvCore::stopAsync() const
{
    const char* args[] = {"stop", nullptr};
    mpv_command_async(handle, 0, args);
}

int MpvCore::command(std::initializer_list<QByteArray> arguments, uint64_t reply) const
{
    std::vector<const char*> args;
    args.reserve(arguments.size() + 1);
    for (const QByteArray& argument : arguments) {
        if (argument.contains('\0'))
            return MPV_ERROR_INVALID_PARAMETER;
        args.push_back(argument.constData());
    }
    args.push_back(nullptr);
    return reply ? mpv_command_async(handle, reply, args.data()) : mpv_command(handle, args.data());
}

int MpvCore::setString(const char* property, const QByteArray& value) const
{
    if (value.contains('\0'))
        return MPV_ERROR_INVALID_PARAMETER;
    return mpv_set_property_string(handle, property, value.constData());
}

int MpvCore::setFlag(const char* property, bool value) const
{
    int flag = value;
    return mpv_set_property(handle, property, MPV_FORMAT_FLAG, &flag);
}

void MpvCore::observe()
{
    const std::pair<const char*, mpv_format> properties[] = {
        {"pause", MPV_FORMAT_FLAG}, {"core-idle", MPV_FORMAT_FLAG},
        {"idle-active", MPV_FORMAT_FLAG}, {"paused-for-cache", MPV_FORMAT_FLAG},
        {"seekable", MPV_FORMAT_FLAG}, {"time-pos", MPV_FORMAT_DOUBLE},
        {"duration", MPV_FORMAT_DOUBLE}, {"video-out-params/w", MPV_FORMAT_INT64},
        {"video-out-params/h", MPV_FORMAT_INT64}, {"video-format", MPV_FORMAT_STRING},
        {"audio-codec-name", MPV_FORMAT_STRING}, {"container-fps", MPV_FORMAT_DOUBLE},
        {"hwdec-current", MPV_FORMAT_STRING}, {"demuxer-cache-duration", MPV_FORMAT_DOUBLE},
        {"cache-buffering-state", MPV_FORMAT_DOUBLE}, {"cache-speed", MPV_FORMAT_INT64},
        {"video-bitrate", MPV_FORMAT_DOUBLE}, {"audio-bitrate", MPV_FORMAT_DOUBLE},
        {"demuxer-cache-state", MPV_FORMAT_NODE}, {"track-list", MPV_FORMAT_NODE},
    };
    for (const auto& [name, format] : properties)
        mpv_observe_property(handle, 0, name, format);
    mpv_set_wakeup_callback(handle, &MpvCore::wake, this);
}

void MpvCore::wake(void* userdata)
{
    auto& core = *static_cast<MpvCore*>(userdata);
    if (!core.wakePosted.exchange(true)) {
        core.mailbox->post([generation = core.generation](MpvVideoItem& item) {
            item.drainEvents(generation);
        });
    }
}

qint64 milliseconds(double seconds)
{
    if (!std::isfinite(seconds) || seconds < 0 || seconds >= std::numeric_limits<qint64>::max() / 1000.0)
        return -1;
    return qRound64(seconds * 1000.0);
}

QString playerUri(const QString& input)
{
    const QUrl url(input);
    return url.isLocalFile() ? url.toLocalFile() : input;
}

QString engineError(int status)
{
    switch (status) {
    case MPV_ERROR_NOMEM:
        return QStringLiteral("内存不足，无法启动播放器");
    case MPV_ERROR_LOADING_FAILED:
        return QStringLiteral("视频加载失败，请检查网络或切换线路");
    case MPV_ERROR_UNKNOWN_FORMAT:
        return QStringLiteral("暂不支持当前视频格式，请切换线路");
    case MPV_ERROR_NOTHING_TO_PLAY:
        return QStringLiteral("当前地址无可播放内容，请切换线路");
    case MPV_ERROR_AO_INIT_FAILED:
        return QStringLiteral("音频输出初始化失败，请检查播放设备");
    case MPV_ERROR_VO_INIT_FAILED:
        return QStringLiteral("视频画面初始化失败，请重试");
    case MPV_ERROR_INVALID_PARAMETER:
        return QStringLiteral("播放参数无效，请切换线路重试");
    case MPV_ERROR_UNSUPPORTED:
        return QStringLiteral("当前播放器不支持该内容，请切换线路");
    default:
        return QStringLiteral("播放加载失败，请重试或切换线路");
    }
}

QImage extractScreenshotImage(const mpv_node& node)
{
    const auto* width = field(node, "w", MPV_FORMAT_INT64);
    const auto* height = field(node, "h", MPV_FORMAT_INT64);
    const auto* stride = field(node, "stride", MPV_FORMAT_INT64);
    const auto* format = field(node, "format", MPV_FORMAT_STRING);
    const auto* data = field(node, "data", MPV_FORMAT_BYTE_ARRAY);
    if (!width || !height || !stride || !format || !data)
        return {};
    const QByteArray pixelFormat(format->u.string);
    const auto* pixels = data->u.ba;
    const qint64 w = width->u.int64;
    const qint64 h = height->u.int64;
    const qint64 row = stride->u.int64;
    if ((pixelFormat != "bgr0" && pixelFormat != "bgra") || w <= 0 || w > 16384 || h <= 0 || h > 16384
        || row < w * 4 || row > std::numeric_limits<int>::max() || quint64(row) * quint64(h) > pixels->size)
        return {};

    const QImage image(static_cast<const uchar*>(pixels->data), int(w), int(h), qsizetype(row),
                       pixelFormat == "bgra" ? QImage::Format_ARGB32 : QImage::Format_RGB32);
    // mpv owns the buffer and may reuse it on the next mpv_wait_event call.
    return image.copy();
}

bool writeScreenshotPng(const QImage& image, const QString& path)
{
    QSaveFile file(path);
    return file.open(QIODevice::WriteOnly) && image.save(&file, "PNG") && file.commit();
}

} // namespace iris::player
