#pragma once

#include <libtorrent/session_params.hpp>
#include <libtorrent/bitfield.hpp>
#include <libtorrent/torrent_handle.hpp>
#include <filesystem>
#include <memory>
#include <condition_variable>
#include <mutex>

namespace iris::torrent {
namespace lt = libtorrent;

struct RingSnapshot {
    std::int64_t bytes = 0; // sum of file lengths, including holes
    std::int64_t limit = 0;
    lt::typed_bitfield<lt::piece_index_t> retained;
    lt::typed_bitfield<lt::piece_index_t> evicted;
#ifdef IRIS_LT_LOOPBACK
    std::int64_t peak = 0, first_pressure = 0;
#endif
};

struct RingState;

// Shared only by one session's driver and its disk backend. Each storage
// snapshots its own RingState. A FIFO fence retires outstanding disk jobs.
struct RingBinding {
    std::mutex mutex;
    std::condition_variable drained;
    std::shared_ptr<RingState> next;
    unsigned mounts = 0;
};

// One active torrent per playback session. Reserve cache_root/torrent/<get_best()>
// exclusively. Reuse this instance across remove/add of the same torrent.
// No seed_mode, no_verify_files, disabled hash checks or external resume data.
// Public I/O may throw std::system_error. Translate at the shim boundary.
class RingCache {
public:
    RingCache(std::filesystem::path cache_root, int gib);
    lt::disk_io_constructor_type factory() const;
    void bind(std::shared_ptr<RingBinding> const&) const;
    std::shared_ptr<RingBinding> binding = std::make_shared<RingBinding>();

    // Pass file-relative bytes. Call on selection, seeks and playback progress.
    void cursor(lt::file_index_t file, std::int64_t offset);
    void capacity(int gib);
    RingSnapshot snapshot() const;

    // Only pass the current handle. piece_finished_alert is a wakeup, not
    // proof of retention. Reconcile dropped alerts via the same method.
    // Calls synchronous libtorrent APIs outside cache locks, on the shim thread.
    bool confirm(lt::torrent_handle const&, lt::piece_index_t);

    // Returns a short read at EOF, a piece boundary or 64 KiB. EAGAIN means
    // pending verification, ENOENT means evicted/missing. Never waits for peers.
    int read(lt::file_index_t file, std::int64_t offset, lt::span<char> out);

    // Terminal cancellation. Pending disk writes drain, player reads fail.
    void cancel();
    // After session teardown. Also supported via session_handle::delete_files.
    void erase();

private:
    std::shared_ptr<RingState> state;
};
}
