#pragma once
#include "shim.h"
#include "ring_disk.hpp"
#include <libtorrent/add_torrent_params.hpp>
#include <libtorrent/session.hpp>
#include <libtorrent/torrent_info.hpp>
#include <atomic>
#include <condition_variable>
#include <map>
#include <mutex>
#include <thread>
#include <optional>

namespace iris::torrent {
using Clock = std::chrono::steady_clock;
using Piece = lt::piece_index_t;
using File = lt::file_index_t;
using Bytes = std::int64_t;
namespace fs = std::filesystem;
constexpr Bytes MiB = 1024 * 1024;
inline constexpr char wildcard_listeners[] = "0.0.0.0:0,[::]:0";
struct Failure { int32_t code; };
inline void require(bool valid, int32_t error = IRIS_LT_INVALID) {
    if (!valid) throw Failure{error};
}
int32_t caught() noexcept;
int gib(uint64_t);
std::string utf8(iris_lt_slice, uint32_t max_len);
lt::add_torrent_params parse(iris_lt_options const&, bool local, std::vector<std::string>& pool);
lt::session_params configure(RingCache&, fs::path const&, uint32_t& warnings, bool local = false);
void persist(lt::session&, fs::path const&, uint32_t& warnings);

struct Window {
    Bytes base = 0, size = 0, cursor = 0;
    int length = 0;
    Piece at(Bytes offset) const { return Piece{int((base + offset) / length)}; }
    Bytes end() const { return base + size; }
};
using Plan = std::map<Piece, int>;
Plan schedule(Window w, std::vector<Bytes> const& probes, RingSnapshot const&);
Bytes buffered(Window w, RingSnapshot const&, std::vector<lt::partial_piece_info> const&);

struct Shared {
    fs::path root;
    bool local = false;
    std::vector<std::string> pool;
    RingCache cache;
    std::mutex mutex;
    std::condition_variable event;
    std::atomic<bool> stop{false};
    int32_t error = IRIS_LT_OK;
    int32_t cleanup = IRIS_LT_OK;
    std::shared_ptr<lt::torrent_info const> info;
    File file{-1};
    Bytes cursor = 0;
    uint64_t serial = 0, primary = 0, revision = 0;
    std::map<uint64_t, Bytes> probes;
    iris_lt_stats stats{};
#ifdef IRIS_LT_QA
    const void* qa_context = nullptr;
    decltype(iris_lt_options::qa_observe) qa_observe = nullptr;
#endif
#ifdef IRIS_LT_LOOPBACK
    lt::torrent_handle test_handle;
    uint16_t port = 0;
    uint32_t disk_disconnects = 0;
    uint32_t disconnects = 0, pauses = 0;
    std::string last_drop;
#endif

    Shared(fs::path path, int limit) : root(std::move(path)), cache(root, limit) {
        stats.cache_limit_bytes = limit * 1024 * MiB;
    }
    void alive() const {
        require(!stop, IRIS_LT_CANCELLED);
        require(!error, error);
    }
    void signal() { ++revision; event.notify_all(); }
    void cancel() {
        // Pair predicate change with the reader's condition-variable lock.
        // Otherwise a cancellation can be missed just before wait_until().
        std::lock_guard lock(mutex);
        stop = true;
        cache.cancel();
        event.notify_all();
    }
    void fail(int32_t code) {
        std::lock_guard lock(mutex);
        if (!error) error = code;
        signal();
    }
};

void run(iris_lt_session&) noexcept;
}

struct iris_lt_session {
    std::shared_ptr<iris::torrent::Shared> state;
    iris::torrent::fs::path root;
    bool local = false;
    int32_t shutdown_error = IRIS_LT_OK;
    std::thread worker;
    std::mutex mutex;
    std::condition_variable changed;
    std::optional<iris::torrent::lt::add_torrent_params> pending;
    bool idle = false, quitting = false, failed = false;

    void park() {
        iris::torrent::require(bool(state));
        state->cancel();
        std::unique_lock lock(mutex);
        changed.wait(lock, [&] { return idle || failed; });
        iris::torrent::require(!state->cleanup, state->cleanup);
        iris::torrent::require(!failed, IRIS_LT_ENGINE);
        state.reset();
    }
    void shutdown() {
        if (!worker.joinable()) return;
        if (state) state->cancel();
        {
            std::lock_guard lock(mutex);
            quitting = true;
            changed.notify_one();
        }
        worker.join();
    }
    ~iris_lt_session() { shutdown(); }
};

struct iris_lt_reader {
    std::shared_ptr<iris::torrent::Shared> state;
    uint64_t id;
    bool probe;
    std::atomic<bool> cancelled{false};
    std::atomic_flag busy = ATOMIC_FLAG_INIT;
};
