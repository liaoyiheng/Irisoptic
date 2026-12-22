#include "ring_disk_state.hpp"

#include <algorithm>
#include <fstream>
#include <sstream>

namespace iris::torrent {
namespace {
Bytes budget(int gib) {
    if (gib != 1 && gib != 2 && gib != 4) fail(std::errc::invalid_argument);
    return gib * 1024 * mib;
}

void check_live(RingState const& state) {
    if (state.cancelled) fail(std::errc::operation_canceled);
}

[[noreturn]] void io_failure() {
    throw std::system_error(errno ? errno : EIO, std::generic_category());
}
}

void Part::include(int begin, int end) {
    auto it = ranges.lower_bound(begin);
    if (it != ranges.begin() && std::prev(it)->second >= begin) --it;
    while (it != ranges.end() && it->first <= end) {
        begin = std::min(begin, it->first);
        end = std::max(end, it->second);
        it = ranges.erase(it);
    }
    ranges.emplace_hint(it, begin, end);
}

bool Part::contains(int begin, int end) const {
    auto it = ranges.upper_bound(begin);
    return it != ranges.begin() && std::prev(it)->second >= end;
}

void RingState::attach(lt::file_storage const& layout, lt::sha1_hash key) {
    check_live(*this);
    if (!layout.is_valid() || layout.num_pieces() <= 0) fail(std::errc::invalid_argument);
    if (!dir.empty()) {
        if (key != hash || layout.total_size() != files.total_size()
            || layout.piece_length() != files.piece_length()
            || layout.num_pieces() != files.num_pieces()) fail(std::errc::device_or_resource_busy);
        return;
    }
    files = layout;
    hash = key;
    evicted.resize(files.num_pieces(), false);
    std::ostringstream name;
    name << hash;
    dir = root / "torrent" / name.str();
}

fs::path RingState::path(Piece p) const {
    std::ostringstream name;
    name << std::hex << static_cast<int>(p) << ".part";
    return dir / name.str();
}

Bytes RingState::absolute(File f, Bytes offset) const {
    check_live(*this);
    if (f < File{0} || f >= files.end_file() || files.pad_file_at(f)
        || offset < 0 || offset > files.file_size(f)) fail(std::errc::invalid_argument);
    return files.file_offset(f) + offset;
}

void RingState::validate(lt::peer_request const& r) const {
    if (!files.is_valid() || r.piece < Piece{0} || r.piece >= files.end_piece()
        || r.start < 0 || r.length <= 0 || r.start > files.piece_size(r.piece) - r.length)
        fail(std::errc::invalid_argument);
}

void RingState::trim(Bytes target, Bytes growth, Piece writing) {
    if ((used + growth) * 10 < target * 9) return;
    if (!cold_scan_needed && used + growth <= target) return;
    auto const begin = selected == File{-1} ? 0 : files.file_offset(selected);
    auto const end = selected == File{-1} ? files.total_size() : begin + files.file_size(selected);
    auto const cursor = begin + position;
    std::vector<Piece> behind, ahead;
    for (auto const& [p, part] : parts) {
        if (!part.verified || p == writing) continue;
        Bytes const start = Bytes(static_cast<int>(p)) * files.piece_length();
        Bytes const stop = start + files.piece_size(p);
        if (start < begin + 8 * mib && stop > begin) continue;
        if (stop > end - 4 * mib && start < end) continue;
        if (stop <= cursor - 64 * mib) behind.push_back(p);
        if (used + growth > target && start > cursor + 32 * mib) ahead.push_back(p);
    }
    bool blocked = false;
    auto drop = [&](Piece p) {
        {
            std::lock_guard lock(pin_mutex);
            if (pins.count(p)) {
                blocked = true;
                return;
            }
        }
        fs::remove(path(p));
#ifdef IRIS_LT_LOOPBACK
        if (!first_pressure) first_pressure = used + growth;
#endif
        used -= parts.at(p).length;
        parts.erase(p);
        evicted.set_bit(p);
    };
    // Stop as soon as the next write fits below the watermark. Draining
    // hundreds of files in one critical section stalls the player on NTFS.
    for (auto p : behind) {
        drop(p);
        if ((used + growth) * 10 < target * 9) {
            cold_scan_needed = true;
            return;
        }
    }
    // After a backward seek, reclaim distant future pieces only under pressure.
    for (auto it = ahead.rbegin(); it != ahead.rend() && used + growth > target; ++it)
        drop(*it);
    if (used + growth > target) fail(std::errc::no_space_on_device);
    cold_scan_needed = blocked;
}

void RingState::invalidate(Piece p) {
    auto it = parts.find(p);
    if (it == parts.end()) return;
    it->second.verified = it->second.hashed = false;
    it->second.version = ++revision;
}

void RingState::release(Piece p) {
    auto node = writers.extract(p);
    if (node.empty()) return;
    errno = 0;
    node.mapped().close();
    if (!node.mapped()) io_failure();
}

void RingState::release_all() {
    while (!writers.empty()) release(writers.begin()->first);
}

void RingState::write(lt::peer_request r, char const* data) {
    if (erased) fail(std::errc::operation_canceled);
    validate(r);
    if (!owns_dir) {
        fs::create_directories(dir.parent_path());
        // Never adopt unverified files or follow a pre-existing leaf symlink.
        if (!fs::create_directory(dir)) fail(std::errc::file_exists);
        owns_dir = true;
    }
    auto& part = parts[r.piece];
    int const end = r.start + r.length;
    int const growth = std::max(0, end - part.length);
    trim(limit, growth, r.piece);
    invalidate(r.piece);
    errno = 0;
    auto it = writers.find(r.piece);
    if (it == writers.end()) {
        if (writers.size() >= 16) release(writers.begin()->first);
        auto mode = std::ios::binary | std::ios::in | std::ios::out;
        if (!part.length) mode |= std::ios::trunc;
        std::fstream stream(path(r.piece), mode);
        if (!stream) io_failure();
        it = writers.emplace(r.piece, std::move(stream)).first;
    }
    auto& stream = it->second;
    if (!stream.seekp(r.start)) io_failure();
    // Reserve before write. Even a partial disk failure cannot undercount.
    used += growth;
#ifdef IRIS_LT_LOOPBACK
    peak = std::max(peak, used);
#endif
    part.length += growth;
    stream.write(data, r.length);
    stream.flush();
    if (!stream) {
        auto const error = errno;
        writers.erase(r.piece);
        auto const size = static_cast<int>(fs::file_size(path(r.piece)));
        used += size - part.length;
        part.length = size;
        part.ranges.clear();
        errno = error;
        io_failure();
    }
    part.include(r.start, end);
}

void RingState::load(lt::peer_request r, char* out) {
    std::ifstream stream;
    load(r, out, stream);
}

void RingState::load(lt::peer_request r, char* out, std::ifstream& stream) {
    validate(r);
    auto const it = parts.find(r.piece);
    for (auto const& slice : files.map_block(r.piece, r.start, r.length)) {
        int const n = static_cast<int>(slice.size);
        if (files.pad_file_at(slice.file_index)) {
            std::fill_n(out, n, 0);
        } else {
            if (it == parts.end() || !it->second.contains(r.start, r.start + n))
                fail(std::errc::no_such_file_or_directory);
            errno = 0;
            if (!stream.is_open()) stream.open(path(r.piece), std::ios::binary);
            if (!stream.seekg(r.start).read(out, n)) {
                evicted.set_bit(r.piece);
                invalidate(r.piece);
                if (errno == ENOENT) {
                    used -= it->second.length;
                    parts.erase(it);
                    // The cache owned this file. External removal is a real
                    // fault, unlike an intentional eviction before lookup.
                    fail(std::errc::io_error);
                }
                io_failure();
            }
        }
        r.start += n;
        out += n;
    }
}

RingSnapshot RingState::snapshot() const {
    RingSnapshot result{used, limit, {}, evicted};
#ifdef IRIS_LT_LOOPBACK
    result.peak = peak;
    result.first_pressure = first_pressure;
#endif
    result.retained.resize(evicted.size(), false);
    for (auto const& [p, part] : parts)
        if (part.verified) result.retained.set_bit(p);
    return result;
}

void RingState::erase() {
    cancelled = true;
    erased = true;
    if (!owns_dir) return;
    release_all();
    while (!parts.empty()) {
        auto it = parts.begin();
        fs::remove(path(it->first));
        used -= it->second.length;
        parts.erase(it);
    }
    fs::remove(dir);
    owns_dir = false;
}

RingState::~RingState() {
    // Explicit erase / async_delete_files reports failures. Last-owner cleanup
    // cannot throw and leaves any locked files to the host's stale-cache sweep.
    try { erase(); } catch (std::system_error const&) {}
}

RingCache::RingCache(fs::path root, int gib)
    : state(std::make_shared<RingState>(std::move(root), budget(gib))) {}

void RingCache::cursor(File file, Bytes offset) {
    std::lock_guard lock(state->mutex);
    state->absolute(file, offset);
    state->selected = file;
    state->position = offset;
    state->cold_scan_needed = true;
    state->trim(state->limit, 0, Piece{-1});
}

void RingCache::capacity(int gib) {
    std::lock_guard lock(state->mutex);
    check_live(*state);
    auto const target = budget(gib);
    state->trim(target, 0, Piece{-1});
    state->limit = target;
}

RingSnapshot RingCache::snapshot() const {
    std::shared_lock lock(state->mutex);
    return state->snapshot();
}

bool RingCache::confirm(lt::torrent_handle const& handle, Piece p) {
    std::unique_lock lock(state->mutex);
    auto const it = state->parts.find(p);
    if (state->cancelled || it == state->parts.end() || !it->second.hashed) return false;
    auto const version = it->second.version;
    auto const key = state->hash;
    lock.unlock();
    if (!handle.in_session() || handle.info_hashes().get_best() != key
        || !handle.have_piece(p)) return false;
    lock.lock();
    auto current = state->parts.find(p);
    if (state->cancelled || current == state->parts.end()
        || current->second.version != version) return false;
    current->second.verified = true;
    state->cold_scan_needed = true;
    state->evicted.clear_bit(p);
    return true;
}

int RingCache::read(File f, Bytes offset, lt::span<char> out) {
    // Multiple file readers can make progress independently. This shared
    // lease excludes eviction, overwrites and cleanup until their I/O ends.
    std::shared_lock lock(state->mutex);
    auto const pos = state->absolute(f, offset);
    if (offset == state->files.file_size(f) || out.empty()) return 0;
    auto const length = state->files.piece_length();
    Piece const p{static_cast<int>(pos / length)};
    auto const it = state->parts.find(p);
    if (state->evicted[p]) fail(std::errc::no_such_file_or_directory);
    if (it == state->parts.end() || !it->second.verified)
        fail(std::errc::resource_unavailable_try_again);
    int const n = static_cast<int>(std::min<Bytes>({out.size(), 65536,
        length - pos % length, state->files.file_size(f) - offset}));
    // A file-relative request cannot include a pad slice or a second file.
    auto const start = static_cast<int>(pos % length);
    if (!it->second.contains(start, start + n)) fail(std::errc::io_error);
    std::ifstream stream(state->path(p), std::ios::binary);
    if (!stream.seekg(start).read(out.data(), n)) {
        auto const version = it->second.version;
        lock.unlock();
        std::unique_lock exclusive(state->mutex);
        auto current = state->parts.find(p);
        if (current != state->parts.end() && current->second.version == version)
            state->invalidate(p);
        fail(std::errc::io_error);
    }
    check_live(*state);
    return n;
}

void RingCache::cancel() { state->cancelled = true; }

void RingCache::erase() {
    std::lock_guard lock(state->mutex);
    state->erase();
}
}
