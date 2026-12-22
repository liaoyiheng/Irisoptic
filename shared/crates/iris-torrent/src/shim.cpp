#include "shim_internal.hpp"
#include <cstring>

using namespace iris::torrent;
using namespace std::chrono_literals;

int32_t iris::torrent::caught() noexcept {
    try { throw; }
    catch (Failure const& e) { return e.code; }
    catch (std::system_error const& e) {
        if (e.code() == std::errc::operation_canceled) return IRIS_LT_CANCELLED;
        if (e.code() == std::errc::no_space_on_device) return IRIS_LT_FULL;
        return IRIS_LT_IO;
    } catch (...) { return IRIS_LT_ENGINE; }
}

namespace {
template<class Fn> int32_t guarded(Fn fn) noexcept {
    try { fn(); return IRIS_LT_OK; }
    catch (...) { return caught(); }
}

Shared& get(iris_lt_session* session) {
    require(session && session->state);
    return *session->state;
}

lt::file_storage const& files(Shared& s, int32_t index) {
    s.alive();
    require(bool(s.info), IRIS_LT_AGAIN);
    require(index >= 0 && index < s.info->num_files());
    return s.info->files();
}

void check_reader(iris_lt_reader& reader) {
    auto& s = *reader.state;
    s.alive();
    require(!reader.cancelled && (reader.probe || s.primary == reader.id), IRIS_LT_CANCELLED);
}

void read_at(iris_lt_reader& reader, uint64_t offset, uint8_t* dst, uint32_t cap,
             uint32_t timeout, uint32_t* written) {
    require(!reader.busy.test_and_set(), IRIS_LT_BUSY);
    struct Reset {
        std::atomic_flag& flag;
        ~Reset() { flag.clear(); }
    } reset{reader.busy};
    auto& s = *reader.state;
    auto const deadline = Clock::now() + std::chrono::milliseconds(timeout);
    std::unique_lock lock(s.mutex);
    check_reader(reader);
    auto const file = s.file;
    auto const size = uint64_t(s.info->files().file_size(file));
    require(offset <= size);
    require(offset < size, IRIS_LT_EOF);
    if (reader.probe) s.probes[reader.id] = Bytes(offset);
    else s.cursor = Bytes(offset);
    s.signal();
    for (;;) {
        auto const rev = s.revision;
        lock.unlock();
        int n = 0;
        try {
            n = s.cache.read(file, Bytes(offset),
                {reinterpret_cast<char*>(dst), int(std::min(cap, 65536u))});
        } catch (std::system_error const& e) {
            if (e.code() == std::errc::no_such_file_or_directory) {
                if (reader.probe) throw Failure{IRIS_LT_GONE};
            } else if (e.code() != std::errc::resource_unavailable_try_again) {
                s.fail(caught());
                throw;
            }
        }
        lock.lock();
        check_reader(reader);
        if (n > 0) {
            if (reader.probe) s.probes[reader.id] = -1;
            else s.cursor = Bytes(offset) + n;
            *written = uint32_t(n);
            s.signal();
            return;
        }
        require(Clock::now() < deadline, IRIS_LT_AGAIN);
        s.event.wait_until(lock, deadline, [&] {
            return s.revision != rev || reader.cancelled || s.stop;
        });
        check_reader(reader);
    }
}
}

static int32_t open_impl(iris_lt_options const* options, iris_lt_session** out, bool local) {
    bool const resume = options && (options->kind == IRIS_LT_RESUME_MAGNET
        || options->kind == IRIS_LT_RESUME_TORRENT);
    if (options && options->kind == IRIS_LT_PARK) {
        return guarded([&] {
            require(out && *out);
            (*out)->park();
        });
    }
    if (out && !resume) *out = nullptr;
    return guarded([&] {
        require(options && out);
        auto root = fs::u8path(utf8(options->cache_root, 32768));
        require(root.is_absolute());
        auto const limit = gib(options->limit);
        std::vector<std::string> pool;
        auto input = *options;
        if (resume) input.kind -= IRIS_LT_PARK;
        auto params = parse(input, local, pool);
        fs::create_directories(root);
        params.save_path = root.u8string();
        auto state = std::make_shared<Shared>(root, limit);
        state->local = local;
#ifdef IRIS_LT_QA
        state->qa_context = options->qa_context;
        state->qa_observe = options->qa_observe;
#endif
        state->pool = std::move(pool);
        if (resume) {
            require(*out);
            auto& owner = **out;
            std::lock_guard lock(owner.mutex);
            require(owner.idle && !owner.state && !owner.failed
                && owner.root == root && owner.local == local);
            owner.pending.emplace(std::move(params));
            owner.state = std::move(state);
            owner.idle = false;
            owner.changed.notify_one();
            return;
        }
        auto session = std::make_unique<iris_lt_session>();
        session->root = root;
        session->local = local;
        session->state = std::move(state);
        session->pending.emplace(std::move(params));
        session->worker = std::thread(run, std::ref(*session));
        *out = session.release();
    });
}

int32_t iris_lt_open(iris_lt_options const* options, iris_lt_session** out) {
#ifdef IRIS_LT_LOOPBACK
    return open_impl(options, out, true);
#else
    return open_impl(options, out, false);
#endif
}

int32_t iris_lt_open_local(iris_lt_options const* options, iris_lt_session** out) {
    return open_impl(options, out, true);
}

int32_t iris_lt_get_metadata(iris_lt_session* session, iris_lt_metadata* out) {
    return guarded([&] {
        require(out);
        auto& s = get(session);
        std::lock_guard lock(s.mutex);
        s.alive();
        require(bool(s.info), IRIS_LT_AGAIN);
        out->total_size = s.info->total_size();
        out->file_count = s.info->num_files();
        out->piece_length = s.info->piece_length();
        std::memcpy(out->best_hash, s.info->info_hashes().get_best().data(), 20);
    });
}

int32_t iris_lt_get_file(iris_lt_session* session, int32_t index, iris_lt_file* info,
                         uint8_t* path, uint32_t capacity) {
    return guarded([&] {
        require(info);
        auto& s = get(session);
        std::lock_guard lock(s.mutex);
        auto const& layout = files(s, index);
        File f{index};
        auto text = layout.file_path(f);
        info->offset = layout.file_offset(f);
        info->size = layout.file_size(f);
        info->flags = layout.pad_file_at(f) ? IRIS_LT_PAD : 0;
        if (layout.file_flags(f) & lt::file_storage::flag_symlink) info->flags |= IRIS_LT_SYMLINK;
        info->path_len = uint32_t(text.size());
        require(path && capacity >= text.size(), IRIS_LT_SMALL);
        std::memcpy(path, text.data(), text.size());
    });
}

int32_t iris_lt_select(iris_lt_session* session, int32_t index) {
    return guarded([&] {
        auto& s = get(session);
        std::lock_guard lock(s.mutex);
        auto const& layout = files(s, index);
        File f{index};
        require(!layout.pad_file_at(f) && layout.file_size(f) > 0
            && !(layout.file_flags(f) & lt::file_storage::flag_symlink));
        require(s.file == File{-1} || s.file == f, IRIS_LT_BUSY);
        s.file = f;
        s.stats.file_size = layout.file_size(f);
        s.signal();
    });
}

int32_t iris_lt_set_limit(iris_lt_session* session, uint64_t bytes) {
    return guarded([&] {
        auto& s = get(session);
        s.cache.capacity(gib(bytes));
        std::lock_guard lock(s.mutex);
        s.stats.cache_limit_bytes = bytes;
        s.signal();
    });
}

int32_t iris_lt_get_stats(iris_lt_session* session, iris_lt_stats* out) {
    return guarded([&] {
        require(out);
        auto& s = get(session);
        std::lock_guard lock(s.mutex);
        *out = s.stats;
        s.alive();
    });
}

int32_t iris_lt_reader_open(iris_lt_session* session, int32_t role, iris_lt_reader** out) {
    if (out) *out = nullptr;
    return guarded([&] {
        require(out && (role == IRIS_LT_MAIN || role == IRIS_LT_PROBE));
        auto& s = get(session);
        std::lock_guard lock(s.mutex);
        s.alive();
        require(s.file != File{-1});
        auto reader = std::unique_ptr<iris_lt_reader>(
            new iris_lt_reader{session->state, ++s.serial, role == IRIS_LT_PROBE});
        if (reader->probe) {
            require(s.probes.size() < 8, IRIS_LT_BUSY);
            s.probes.emplace(reader->id, -1);
        } else s.primary = reader->id;
        *out = reader.release();
        s.signal();
    });
}

int32_t iris_lt_read(iris_lt_reader* reader, uint64_t offset, uint8_t* buffer,
                     uint32_t capacity, uint32_t timeout_ms, uint32_t* written) {
    if (written) *written = 0;
    return guarded([&] {
        require(reader && buffer && capacity && written);
        read_at(*reader, offset, buffer, capacity, timeout_ms, written);
    });
}

void iris_lt_cancel_read(iris_lt_reader* reader) {
    if (!reader) return;
    reader->cancelled = true;
    guarded([&] {
        auto& s = *reader->state;
        std::lock_guard lock(s.mutex);
        if (reader->probe) s.probes.erase(reader->id);
        s.signal();
    });
}

void iris_lt_reader_free(iris_lt_reader* reader) {
    iris_lt_cancel_read(reader);
    delete reader;
}

void iris_lt_cancel(iris_lt_session* session) {
    if (session) guarded([&] { get(session).cancel(); });
}

int32_t iris_lt_close(iris_lt_session* session) {
    return guarded([&] {
        require(session);
        std::unique_ptr<iris_lt_session> owner(session);
        owner->shutdown();
        if (auto const& state = owner->state) require(!state->cleanup, state->cleanup);
        require(!owner->shutdown_error, owner->shutdown_error);
    });
}
