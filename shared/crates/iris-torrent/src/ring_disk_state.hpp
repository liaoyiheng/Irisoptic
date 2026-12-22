#pragma once

#include "ring_disk.hpp"
#include <libtorrent/file_storage.hpp>
#include <libtorrent/peer_request.hpp>
#include <atomic>
#include <fstream>
#include <map>
#include <mutex>
#include <set>
#include <shared_mutex>

namespace iris::torrent {
namespace fs = std::filesystem;
using Piece = lt::piece_index_t;
using File = lt::file_index_t;
using Bytes = std::int64_t;
constexpr Bytes mib = 1024 * 1024;

[[noreturn]] inline void fail(std::errc code) {
    throw std::system_error(std::make_error_code(code));
}

struct Part {
    std::uint64_t version = 0;
    int length = 0;
    // Half-open written ranges. A seek past EOF must not turn holes into data.
    std::map<int, int> ranges;
    bool hashed = false;
    bool verified = false;
    void include(int begin, int end);
    bool contains(int begin, int end) const;
};

struct RingState {
    RingState(fs::path root, Bytes limit) : root(std::move(root)), limit(limit) {}
    ~RingState();

    // All metadata and file access under mutex. Pins also cover time in both
    // queues. Network submission only takes pin_mutex, never waits on file I/O.
    std::shared_mutex mutex;
    std::mutex pin_mutex;
    std::multiset<Piece> pins;
    std::atomic<bool> cancelled{false};
    fs::path root;
    fs::path dir;
    bool owns_dir = false;
    bool erased = false;
    bool cold_scan_needed = true;
    lt::sha1_hash hash;
    lt::file_storage files;
    File selected{-1};
    Bytes position = 0;
    Bytes used = 0;
#ifdef IRIS_LT_LOOPBACK
    Bytes peak = 0, first_pressure = 0;
#endif
    Bytes limit;
    std::uint64_t revision = 0;
    std::map<Piece, Part> parts;
    std::map<Piece, std::fstream> writers;
    void release(Piece);
    void release_all();
    lt::typed_bitfield<Piece> evicted;

    void attach(lt::file_storage const&, lt::sha1_hash);
    fs::path path(Piece) const;
    Bytes absolute(File, Bytes) const;
    void validate(lt::peer_request const&) const;
    void trim(Bytes target, Bytes growth, Piece writing);
    void write(lt::peer_request, char const*);
    void load(lt::peer_request, char*);
    void load(lt::peer_request, char*, std::ifstream&);
    void invalidate(Piece);
    RingSnapshot snapshot() const;
    void erase();
};
}
