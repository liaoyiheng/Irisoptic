#include "ring_disk_state.hpp"
#include <libtorrent/add_torrent_params.hpp>
#include <libtorrent/disk_observer.hpp>
#include <libtorrent/hasher.hpp>
#include <libtorrent/session_handle.hpp>
#include <boost/asio/post.hpp>
#include <boost/asio/thread_pool.hpp>

namespace iris::torrent {
namespace {
using Storage = lt::storage_index_t;
using Error = lt::storage_error;
using Op = lt::operation_t;
using Status = lt::status_t;
using Flags = lt::disk_job_flags_t;
using Priorities = lt::aux::vector<lt::download_priority_t, File>;
using Completion = std::function<void(Error const&)>;
constexpr int block = lt::default_block_size;

struct Buffers final : lt::buffer_allocator_interface {
    void free_disk_buffer(char* data) override { delete[] data; }
};

// Hold through the posted callback. A player seek or a queued write cannot
// evict the source while a disk job is waiting on either thread.
struct Pin {
    std::shared_ptr<RingState> state;
    Piece piece;
    Pin(std::shared_ptr<RingState> s, Piece p) : state(std::move(s)), piece(p) {
        std::lock_guard lock(state->pin_mutex);
        state->pins.insert(piece);
    }
    ~Pin() {
        std::lock_guard lock(state->pin_mutex);
        state->pins.erase(state->pins.find(piece));
    }
};

Error failure(std::errc code, Op op) {
    if (code == std::errc::operation_canceled)
        return Error(boost::asio::error::operation_aborted, op);
    return Error({static_cast<int>(code), lt::generic_category()}, op);
}

template<class Job>
Error attempt(Op op, Job& job, RingState& state) {
    try {
        std::lock_guard lock(state.mutex);
        job(state);
        return {};
    } catch (std::system_error const& ex) {
        auto const ec = ex.code().default_error_condition();
        if (ec.category() == std::generic_category())
            return failure(static_cast<std::errc>(ec.value()), op);
        return Error({ex.code().value(), boost::system::system_category()}, op);
    } catch (std::bad_alloc const&) {
        return failure(std::errc::not_enough_memory, op);
    } catch (std::exception const&) {
        return failure(std::errc::io_error, op);
    }
}

class RingDiskIo final : public lt::disk_interface {
    lt::io_context& io;
    std::shared_ptr<RingBinding> binding;
    std::shared_ptr<RingState> state;
    boost::asio::thread_pool worker{1};
    std::atomic<bool> stopping{false};
    std::shared_ptr<std::atomic<int>> queued = std::make_shared<std::atomic<int>>(0);
    std::uint32_t sequence = 0;
    Storage active{0};
    Error mount_error; // FIFO disk thread only

    template<class Job, class Done>
    void submit(Storage id, Piece p, Op op, Job job, Done done) {
        if (id == Storage{0} || id != active || stopping) {
            auto e = failure(stopping ? std::errc::operation_canceled
                                      : std::errc::device_or_resource_busy, op);
            boost::asio::post(io, [done = std::move(done), e]() mutable { done(e); });
            return;
        }
        auto pin = p < Piece{0} ? nullptr : std::make_shared<Pin>(state, p);
        boost::asio::post(worker, [this, state = state, op, pin, guard = boost::asio::make_work_guard(io),
            job = std::move(job), done = std::move(done)]() mutable {
            auto error = mount_error;
            if (!error && op == Op::file_read && (stopping || state->cancelled))
                error = failure(std::errc::operation_canceled, op);
            if (!error) error = attempt(op, job, *state);
            // The upload alert has no piece index. Tag *only* absent evicted
            // parts so the host never suppresses ENOENT on a retained file.
            if (error.ec == boost::system::errc::no_such_file_or_directory && pin
                && op == Op::file_read) {
                std::lock_guard lock(state->mutex);
                if (pin->piece < state->evicted.end_index() && state->evicted[pin->piece]
                    && state->parts.count(pin->piece) == 0)
                    error.operation = Op::partfile_read;
            }
            // on_piece_hashed uses this index to skip the rest of a missing
            // file during a full check. Never pass the default -1 for ENOENT.
            if (error && pin && state->files.is_valid() && pin->piece < state->files.end_piece())
                error.file(state->files.file_index_at_piece(pin->piece));
            boost::asio::post(io, [done = std::move(done), error, pin]() mutable {
                done(error);
            });
        });
    }

public:
    RingDiskIo(lt::io_context& io, std::shared_ptr<RingBinding> s)
        : io(io), binding(std::move(s)) {}
    ~RingDiskIo() override { abort(true); }

    lt::storage_holder new_torrent(lt::storage_params const& params,
        std::shared_ptr<void> const&) override {
        Storage const id{++sequence};
        if (active != Storage{0} || stopping) return {id, *this};
        active = id;
        {
            std::lock_guard lock(binding->mutex);
            state = binding->next;
            ++binding->mounts;
        }
        boost::asio::post(worker, [this, state = state, layout = params.files, key = params.info_hash] {
            auto attach = [&](RingState& s) { s.attach(layout, key); };
            mount_error = attempt(Op::file_open, attach, *state);
        });
        return {id, *this};
    }

    void remove_torrent(Storage id) override {
        if (active != id) return;
        active = Storage{0};
        state.reset();
        boost::asio::post(worker, [slot = binding] {
            std::lock_guard lock(slot->mutex);
            --slot->mounts;
            slot->drained.notify_all();
        });
    }

    void async_read(Storage id, lt::peer_request const& r,
        std::function<void(lt::disk_buffer_holder, Error const&)> handler, Flags) override {
        // A holder can outlive the session. Its allocator must outlive it too.
        static Buffers allocator;
        auto data = std::make_shared<std::unique_ptr<char[]>>();
        submit(id, r.piece, Op::file_read, [r, data](RingState& s) {
            s.validate(r);
            if (r.length > block) fail(std::errc::invalid_argument);
            *data = std::make_unique<char[]>(r.length);
            s.load(r, data->get());
        }, [data, r, h = std::move(handler)](Error const& e) {
            if (e) h({}, e);
            else h(lt::disk_buffer_holder(allocator, data->release(), r.length), e);
        });
    }

    bool async_write(Storage id, lt::peer_request const& r, char const* buf,
        std::shared_ptr<lt::disk_observer> observer, Completion handler, Flags) override {
        std::vector<char> copy;
        if (buf && r.length > 0 && r.length <= block) copy.assign(buf, buf + r.length);
        bool const throttle = ++*queued >= 256 && observer;
        submit(id, r.piece, Op::file_write, [r, bytes = std::move(copy)](RingState& s) {
            if (bytes.empty()) fail(std::errc::invalid_argument);
            s.write(r, bytes.data());
        }, [count = queued, throttle, observer, h = std::move(handler)](Error const& e) {
            --*count;
            h(e);
            if (throttle) observer->on_disk();
        });
        return throttle;
    }

    void async_hash(Storage id, Piece p, lt::span<lt::sha256_hash> v2, Flags flags,
        std::function<void(Piece, lt::sha1_hash const&, Error const&)> handler) override {
        auto result = std::make_shared<lt::sha1_hash>();
        submit(id, p, Op::file_read, [this, p, v2, flags, result](RingState& s) {
            s.validate({p, 0, 1});
            s.release(p);
            bool const v1 = bool(flags & v1_hash);
            int const size1 = v1 ? s.files.piece_size(p) : 0;
            int const size2 = v2.empty() ? 0 : s.files.piece_size2(p);
            if ((!v1 && v2.empty()) || (!v2.empty() && v2.size() < s.files.blocks_in_piece2(p)))
                fail(std::errc::invalid_argument);
            lt::hasher sha;
            char buf[block];
            std::ifstream stream;
            for (int pos = 0; pos < std::max(size1, size2); pos += block) {
                if (stopping || s.cancelled) fail(std::errc::operation_canceled);
                int const n = std::min(block, std::max(size1, size2) - pos);
                s.load({p, pos, n}, buf, stream);
                if (pos < size1) sha.update(buf, std::min(block, size1 - pos));
                if (pos < size2)
                    v2[pos / block] = lt::hasher256(buf, std::min(block, size2 - pos)).final();
            }
            if (v1) *result = sha.final();
            auto it = s.parts.find(p);
            if (it != s.parts.end()) it->second.hashed = true;
        }, [result, p, h = std::move(handler)](Error const& e) { h(p, *result, e); });
    }

    void async_hash2(Storage id, Piece p, int offset, Flags,
        std::function<void(Piece, lt::sha256_hash const&, Error const&)> handler) override {
        auto result = std::make_shared<lt::sha256_hash>();
        submit(id, p, Op::file_read, [p, offset, result](RingState& s) {
            s.validate({p, offset, 1});
            int const len = std::min(block, s.files.piece_size2(p) - offset);
            if (offset % block || len <= 0) fail(std::errc::invalid_argument);
            char buf[block];
            s.load({p, offset, len}, buf);
            *result = lt::hasher256(buf, len).final();
        }, [result, p, h = std::move(handler)](Error const& e) { h(p, *result, e); });
    }

    void async_check_files(Storage id, lt::add_torrent_params const* resume,
        lt::aux::vector<std::string, File> links,
        std::function<void(Status, Error const&)> handler) override {
        auto status = std::make_shared<Status>(Status::no_error);
        bool const recheck = !resume || !resume->unfinished_pieces.empty()
            || bool(resume->flags & lt::torrent_flags::seed_mode);
        auto bits = resume ? resume->have_pieces : lt::typed_bitfield<Piece>{};
        submit(id, Piece{-1}, Op::file_stat,
            [recheck, bits = std::move(bits), status, linked = !links.empty()](RingState& s) {
                if (linked) fail(std::errc::operation_not_supported);
                bool invalid = recheck || bits.size() > s.files.num_pieces();
                for (auto p : bits.range()) {
                    if (!bits[p]) continue;
                    auto it = s.parts.find(p);
                    if (it == s.parts.end() || !it->second.verified
                        || fs::file_size(s.path(p)) != it->second.length) {
                        invalid = true;
                        break;
                    }
                }
                if (invalid) {
                    for (auto const& item : s.parts) s.invalidate(item.first);
                    *status = Status::need_full_check;
                }
            }, [status, h = std::move(handler)](Error const& e) {
                h(e ? Status::fatal_disk_error : *status, e);
            });
    }

    void async_release_files(Storage id, std::function<void()> handler) override {
        submit(id, Piece{-1}, Op::file_open, [](RingState& s) { s.release_all(); },
            [h = std::move(handler)](Error const&) { if (h) h(); });
    }

    void async_stop_torrent(Storage id, std::function<void()> handler) override {
        async_release_files(id, std::move(handler));
    }

    void async_clear_piece(Storage id, Piece p, std::function<void(Piece)> handler) override {
        // A v2 retry may overwrite only the bad blocks, preserve the rest.
        submit(id, p, Op::file_write, [p](RingState& s) { s.invalidate(p); },
            [p, h = std::move(handler)](Error const&) { h(p); });
    }

    void async_delete_files(Storage id, lt::remove_flags_t options, Completion handler) override {
        submit(id, Piece{-1}, Op::file_remove, [options](RingState& s) {
            // No separate libtorrent spill file for priority-zero files.
            if (options & lt::session_handle::delete_files) s.erase();
        }, std::move(handler));
    }

    void async_set_file_priority(Storage id, Priorities priorities,
        std::function<void(Error const&, Priorities)> handler) override {
        // Piece files have no per-file placement. The picker owns priorities.
        submit(id, Piece{-1}, Op::file_open, [](RingState&) {},
            [p = std::move(priorities), h = std::move(handler)](Error const& e) mutable {
                h(e, std::move(p));
            });
    }

    void async_move_storage(Storage id, std::string path, lt::move_flags_t,
        std::function<void(Status, std::string const&, Error const&)> handler) override {
        submit(id, Piece{-1}, Op::file_rename, [](RingState&) {
            fail(std::errc::operation_not_supported);
        }, [path = std::move(path), h = std::move(handler)](Error const& e) {
            h(Status::fatal_disk_error, path, e);
        });
    }

    void async_rename_file(Storage id, File file, std::string name,
        std::function<void(std::string const&, File, Error const&)> handler) override {
        submit(id, Piece{-1}, Op::file_rename, [](RingState&) {
            fail(std::errc::operation_not_supported);
        }, [file, name = std::move(name), h = std::move(handler)](Error const& e) {
            h(name, file, e);
        });
    }

    void abort(bool wait) override {
        stopping = true;
        if (wait) worker.join();
    }

    void update_stats_counters(lt::counters&) const override {}
    std::vector<lt::open_file_state> get_status(Storage) const override { return {}; }
    void submit_jobs() override {}
    void settings_updated() override {}
};
}

void RingCache::bind(std::shared_ptr<RingBinding> const& slot) const {
    std::lock_guard lock(slot->mutex);
    slot->next = state;
}

lt::disk_io_constructor_type RingCache::factory() const {
    bind(binding);
    return [s = binding](lt::io_context& io, lt::settings_interface const&, lt::counters&) {
        return std::make_unique<RingDiskIo>(io, s);
    };
}
}
