#include "shim_internal.hpp"
#include <libtorrent/alert_types.hpp>
#include <libtorrent/announce_entry.hpp>
#include <libtorrent/peer_info.hpp>
#include <libtorrent/torrent_status.hpp>
#include <algorithm>
#if (defined(__ANDROID__) && __ANDROID_API__ < 24) || defined(IRIS_LT_LISTEN_TEST)
#include "shim_listen.hpp"
#define IRIS_LT_LISTEN_RECOVERY
#endif
#ifdef IRIS_LT_QA
#include "qa_observer.hpp"
#endif

namespace iris::torrent {
#ifdef IRIS_LT_COLD_TEST
// Private, link-time observer for the isolated cold-start test executable.
void cold_config(lt::session_params&, lt::add_torrent_params const&, uint32_t);
void cold_alert(lt::alert const&);
void cold_sample(lt::session&, lt::torrent_handle const&);
void cold_retry();
#endif
namespace {
using namespace std::chrono_literals;
using Status = lt::torrent_status;

struct Playback {
    Shared& s;
    lt::session& session;
    lt::add_torrent_params params;
#ifdef IRIS_LT_LISTEN_RECOVERY
    ListenRecovery& listeners;
#endif
#ifdef IRIS_LT_QA
    QaObserver& observer;
#endif
    lt::torrent_handle handle;
    Plan active;
    bool removing = false, checked = false;
    Clock::time_point removal_deadline{}, next_stats{}, reconcile{};
    Bytes last_position = -1;
    uint32_t misses = 0, mounts = 0;
    std::vector<lt::tcp::endpoint> peers;
    Clock::time_point next_route_check = Clock::now() + 500ms;
    bool routing_ready = false, privacy_checked = false;
    unsigned retries = 0;
    Clock::time_point retry_after{};

    // Router DNS may finish after start_announcing(). A bootstrap event by
    // itself can mean zero live nodes. Poll actual buckets while waiting for
    // metadata, including when the session restored a node list at startup.
    void discover(Status const& status) {
        if (retries >= 8 || Clock::now() < retry_after || mounts != 1 || params.ti
            || s.local || status.has_metadata
            || status.state != Status::downloading_metadata || !status.announcing_to_dht
            || (status.flags & (lt::torrent_flags::paused | lt::torrent_flags::disable_dht)))
            return;
        if (status.num_peers) {
            routing_ready = false;
            return;
        }
        if (!routing_ready) {
            auto const now = Clock::now();
            if (now >= next_route_check && !s.stop) {
                next_route_check = now + 1s;
                session.post_dht_stats();
            }
            return;
        }
        routing_ready = false;
        if (!session.is_dht_running() || !handle.is_valid()) return;
        // Serialize only the asynchronous enqueue with cancellation. Libtorrent
        // rechecks the private flag, session state and DHT policy on dispatch.
        std::lock_guard lock(s.mutex);
        if (s.stop || s.info || s.error) return;
        handle.force_dht_announce();
        ++retries;
        retry_after = Clock::now() + 8s;
#ifdef IRIS_LT_QA
        observer.hit(QaObserver::retries);
#endif
#ifdef IRIS_LT_COLD_TEST
        cold_retry();
#endif
    }

    void attach() {
        if (mounts) {
            params.have_pieces = s.cache.snapshot().retained;
            params.peers.assign(peers.begin(), peers.end());
        }
        // Keep params pristine for QA attribution, private cleanup and remount.
        auto request = params;
        if (!s.local && (!params.ti || !params.ti->priv()) && !s.pool.empty()) {
            auto& tiers = request.tracker_tiers;
            tiers.resize(request.trackers.size(), 0);
            int tier = tiers.empty() ? 0 : std::min(255, *std::max_element(tiers.begin(), tiers.end()) + 1);
            request.trackers.insert(request.trackers.end(), s.pool.begin(), s.pool.end());
            tiers.resize(request.trackers.size(), tier);
        }
        if (params.ti && params.ti->priv()) request.flags |= private_flags();
        handle = session.add_torrent(request);
        privacy_checked = false;
#ifdef IRIS_LT_LOOPBACK
        {
            auto const port = session.listen_port();
            std::lock_guard lock(s.mutex);
            s.test_handle = handle;
            s.port = port;
        }
#endif
        ++mounts;
        removing = checked = false;
        active.clear();
        last_position = -1;
        next_stats = {};
        reconcile = {};
    }

    void remount() {
        std::vector<lt::peer_info> nodes;
        handle.get_peer_info(nodes);
        peers.clear();
        for (auto const& n : nodes) {
            if (!(n.flags & (lt::peer_info::connecting | lt::peer_info::handshake))
                && n.ip.port() && !n.ip.address().is_unspecified()) peers.push_back(n.ip);
        }
        if (!params.ti) params.ti = handle.torrent_file_with_hashes();
        require(bool(params.ti), IRIS_LT_METADATA);
        removing = true;
        removal_deadline = Clock::now() + 15s;
        {
            std::lock_guard lock(s.mutex);
            s.stats.remounting = 1;
            s.stats.buffered_bytes = 0;
        }
        session.remove_torrent(handle);
    }

    static auto private_flags() -> lt::torrent_flags_t {
        return lt::torrent_flags::disable_dht | lt::torrent_flags::disable_pex
            | lt::torrent_flags::disable_lsd;
    }

    void enforce_privacy(lt::torrent_info const& info) {
        if (privacy_checked) return;
        // Known private .torrent inputs already had restrictions set before
        // add, and never received the pool (even when an embedded URL matches).
        if (info.priv() && !params.ti) {
            handle.set_flags(private_flags());
            auto trackers = handle.trackers();
            trackers.erase(std::remove_if(trackers.begin(), trackers.end(), [&](auto const& tr) {
                return std::find(s.pool.begin(), s.pool.end(), tr.url) != s.pool.end();
            }), trackers.end());
            handle.replace_trackers(trackers);
            // Fence asynchronous updates before publishing metadata.
            require((handle.flags() & private_flags()) == private_flags(), IRIS_LT_ENGINE);
        }
        privacy_checked = true;
    }

    void ready() {
#ifdef IRIS_LT_QA
        observer.ready(session);
#endif
        auto info = handle.torrent_file();
        require(info && info->num_pieces() > 0, IRIS_LT_METADATA);
        enforce_privacy(*info);
        std::lock_guard lock(s.mutex);
        if (!s.info) s.info = std::move(info);
        s.stats.remounts = mounts - 1;
        s.stats.remounting = 0;
        checked = true;
        s.signal();
    }

    void confirm(Piece p) {
        if (!s.cache.confirm(handle, p)) return;
        std::lock_guard lock(s.mutex);
        s.signal();
    }

    void alerts() {
        std::vector<lt::alert*> batch;
        session.pop_alerts(&batch);
        for (auto* alert : batch) {
            auto* ta = dynamic_cast<lt::torrent_alert*>(alert);
            if (ta && ta->handle != handle) continue;
#ifdef IRIS_LT_LISTEN_RECOVERY
            listeners.observe(*alert);
#endif
#ifdef IRIS_LT_QA
            observer.alert(*alert, params, handle);
#endif
#ifdef IRIS_LT_COLD_TEST
            cold_alert(*alert);
#endif
            if (auto* d = lt::alert_cast<lt::dht_stats_alert>(alert)) {
                // Each listening socket has its own routing table.
                routing_ready |= std::any_of(d->routing_table.begin(), d->routing_table.end(),
                    [](auto const& bucket) { return bucket.num_nodes > 0; });
                continue;
            }
            if (!ta) continue;
            if (auto* e = lt::alert_cast<lt::file_error_alert>(alert)) {
                if (e->op == lt::operation_t::partfile_read
                    && e->error == boost::system::errc::no_such_file_or_directory) ++misses;
                else if (e->error != boost::asio::error::operation_aborted)
                    throw Failure{e->error == boost::system::errc::no_space_on_device
                        ? IRIS_LT_FULL : IRIS_LT_IO};
            }
            if (removing) { // A remount keeps the same RingState.
                if (lt::alert_cast<lt::torrent_removed_alert>(alert)) attach();
                continue;
            }
            if (lt::alert_cast<lt::torrent_error_alert>(alert)) throw Failure{IRIS_LT_ENGINE};
            if (lt::alert_cast<lt::metadata_received_alert>(alert)) {
                if (auto info = handle.torrent_file()) enforce_privacy(*info);
            }
            if (lt::alert_cast<lt::torrent_checked_alert>(alert)) ready();
            if (auto* a = lt::alert_cast<lt::piece_finished_alert>(alert)) confirm(a->piece_index);
#ifdef IRIS_LT_LOOPBACK
            if (lt::alert_cast<lt::torrent_paused_alert>(alert)) {
                std::lock_guard lock(s.mutex);
                ++s.pauses;
            }
            if (auto* a = lt::alert_cast<lt::peer_disconnected_alert>(alert)) {
                std::lock_guard lock(s.mutex);
                ++s.disconnects;
                s.last_drop = a->message();
                if (a->op == lt::operation_t::file_read) ++s.disk_disconnects;
            }
#endif
        }
    }

    void apply(Plan plan) {
        for (auto const& [p, delay] : plan) {
            auto it = active.find(p);
            if (it == active.end() || it->second != delay) handle.set_piece_deadline(p, delay);
        }
        std::vector<std::pair<Piece, lt::download_priority_t>> removed;
        for (auto const& [p, delay] : active) {
            if (plan.count(p)) continue;
            handle.reset_piece_deadline(p);
            removed.emplace_back(p, lt::dont_download);
        }
        if (!removed.empty()) handle.prioritize_pieces(removed);
        active = std::move(plan);
    }

    void stats(File f, Window w, RingSnapshot const& snap, Status const& status) {
        auto progress = handle.file_progress(lt::torrent_handle::piece_granularity);
        auto ahead = buffered(w, snap, handle.get_download_queue());
        std::lock_guard lock(s.mutex);
        auto& out = s.stats;
        out.cursor = w.cursor;
        out.buffered_bytes = ahead;
        out.cache_bytes = snap.bytes;
        out.cache_limit_bytes = snap.limit;
        out.evicted_pieces = snap.evicted.count();
        out.file_downloaded = progress.at(int(f));
        out.num_peers = status.num_peers;
        out.list_peers = status.list_peers;
        out.download_bps = status.download_payload_rate;
        out.upload_bps = status.upload_payload_rate;
        out.paused = bool(status.flags & lt::torrent_flags::paused);
        out.upload_misses = misses;
        next_stats = Clock::now() + 200ms;
    }

    void tick() {
        alerts();
#ifdef IRIS_LT_LISTEN_RECOVERY
        if (!s.stop) listeners.update(session);
#endif
#ifdef IRIS_LT_COLD_TEST
        cold_sample(session, handle);
#endif
        if (removing) {
            require(Clock::now() < removal_deadline, IRIS_LT_ENGINE);
            return;
        }
        bool const check = Clock::now() >= reconcile;
        bool const report = Clock::now() >= next_stats;
        Status status;
        if (!checked || check || report) {
            status = handle.status(check ? lt::torrent_handle::query_pieces : lt::status_flags_t{});
#ifdef IRIS_LT_QA
            observer.sample(status);
#endif
            require(!status.errc, IRIS_LT_ENGINE);
            if (status.has_metadata && !privacy_checked) {
                if (auto info = handle.torrent_file()) enforce_privacy(*info);
            }
            if (!checked && status.has_metadata && status.state != Status::checking_files
                && status.state != Status::checking_resume_data
                && status.state != Status::downloading_metadata) ready();
            if (!checked) {
                discover(status);
                return;
            }
        }
        File file;
        Window w;
        std::vector<Bytes> probes;
        {
            std::lock_guard lock(s.mutex);
            file = s.file;
            if (file == File{-1}) return;
            auto const& fs = s.info->files();
            w = {fs.file_offset(file), fs.file_size(file), s.cursor, fs.piece_length()};
            for (auto const& entry : s.probes) probes.push_back(entry.second);
        }
        if (last_position != w.cursor) {
            s.cache.cursor(file, w.cursor);
            last_position = w.cursor;
        }
        auto snap = s.cache.snapshot();
        if (check) {
            // Recover dropped alerts even when the piece has left the window.
            for (auto p : status.pieces.range())
                if (status.pieces[p] && !snap.retained[p] && !snap.evicted[p]) confirm(p);
            reconcile = Clock::now() + 1s;
            snap = s.cache.snapshot();
        }
        if (w.cursor < w.size && snap.evicted[w.at(w.cursor)] && handle.have_piece(w.at(w.cursor))) {
            // A re-downloaded piece can finish just before its alert is popped.
            if (!s.cache.confirm(handle, w.at(w.cursor))) return remount();
            snap = s.cache.snapshot();
        }
        apply(schedule(w, probes, snap));
        if (report) stats(file, w, snap, status);
    }
};

// Remove on the session thread, then wait for the disk FIFO to retire the
// final storage. No cache mutex is held across libtorrent calls or joins.
void detach(Playback& engine, RingBinding& binding) {
    if (!engine.removing && engine.handle.is_valid())
        engine.session.remove_torrent(engine.handle);
    require(engine.session.get_torrents().empty(), IRIS_LT_ENGINE);
    std::unique_lock lock(binding.mutex);
    require(binding.drained.wait_for(lock, 15s, [&] { return binding.mounts == 0; }), IRIS_LT_IO);
    binding.next.reset();
}

void drive(iris_lt_session& owner) {
    auto const path = owner.state->root / "torrent_dht_state.bin";
    uint32_t warnings = 0;
    auto binding = owner.state->cache.binding;
    auto config = configure(owner.state->cache, path, warnings, owner.state->local);
#ifdef IRIS_LT_COLD_TEST
    cold_config(config, *owner.pending, warnings);
#endif
#ifdef IRIS_LT_LISTEN_RECOVERY
    ListenRecovery listeners(config, owner.state->local);
#endif
    std::unique_ptr<lt::session> network;
    auto save_at = Clock::now() + 5min;
    auto play = [&] {
        auto& state = *owner.state;
        auto params = std::move(*owner.pending);
        owner.pending.reset();
        state.cache.bind(binding);
#ifdef IRIS_LT_QA
        QaObserver observer{state};
        auto qa_config = config;
        observer.start(qa_config, params, warnings, path);
        auto const initial_warnings = warnings;
        if (!network) network = std::make_unique<lt::session>(std::move(qa_config));
        else {
            lt::settings_pack delta;
            auto key = lt::settings_pack::alert_mask;
            delta.set_int(key, qa_config.settings.get_int(key));
            network->apply_settings(std::move(delta));
        }
#else
        if (!network) network = std::make_unique<lt::session>(std::move(config));
#endif
        auto& session = *network;
        Playback engine{state, session, std::move(params)
#ifdef IRIS_LT_LISTEN_RECOVERY
            , listeners
#endif
#ifdef IRIS_LT_QA
            , observer
#endif
        };
        try {
            engine.attach();
            while (!state.stop) {
                engine.tick();
                if (!state.local && Clock::now() >= save_at) {
                    persist(session, path, warnings);
                    save_at = Clock::now() + 5min;
                }
                std::unique_lock lock(state.mutex);
                state.stats.dht_io_errors = warnings;
                state.event.wait_for(lock, 30ms, [&] { return state.stop.load(); });
            }
        } catch (...) {
            if (!state.stop) state.fail(caught());
        }
        detach(engine, *binding);
        auto const before = warnings;
        if (!state.local) persist(session, path, warnings);
        if (warnings != before) state.cleanup = IRIS_LT_IO;
#ifdef IRIS_LT_QA
        if (!state.local) observer.put(QaObserver::savedErrors, warnings - initial_warnings);
        observer.flush(true);
#endif
        state.cache.erase();
    };
    for (;;) {
        play(); // Destroy request, observers and window before acknowledging PARK.
        std::unique_lock lock(owner.mutex);
        owner.idle = true;
        owner.changed.notify_all();
        owner.changed.wait(lock, [&] { return owner.quitting || owner.pending; });
        if (!owner.pending) break;
    }
    // A parked session can continue learning routes long after its last job.
    if (!owner.state && !owner.local) {
        auto const before = warnings;
        persist(*network, path, warnings);
        if (warnings != before) owner.shutdown_error = IRIS_LT_IO;
    }
}
}

void run(iris_lt_session& owner) noexcept {
    try { drive(owner); }
    catch (...) {
        if (!owner.state) {
            owner.shutdown_error = caught();
            return;
        }
        auto& state = *owner.state;
        state.cleanup = caught();
        state.fail(state.cleanup);
        try { state.cache.erase(); } catch (...) { state.cleanup = caught(); }
        std::lock_guard lock(owner.mutex);
        owner.failed = true;
        owner.changed.notify_all();
    }
}
}
