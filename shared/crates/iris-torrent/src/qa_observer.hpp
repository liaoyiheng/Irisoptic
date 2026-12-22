#pragma once
#ifndef IRIS_LT_QA
#error Private QA build required
#endif
#include "shim_internal.hpp"
#include <libtorrent/alert_types.hpp>
#include <libtorrent/torrent_status.hpp>
#include <algorithm>
#include <array>
#include <string_view>

namespace iris::torrent {
// Confined to drive(). No address, identifier, alert text or packet is retained.
struct QaObserver {
    enum Field {
#define FIELD(name) name,
#include "qa_fields.inc"
#undef FIELD
        size
    };
    using Settings = lt::settings_pack;
    Shared& owner;
    std::array<uint32_t, size> values{};
    Clock::time_point next{};
    int mask = 0;
    bool dirty = false, finished = false;

    void put(Field f, uint32_t n) {
        dirty |= values[f] != n;
        values[f] = n;
    }
    void hit(Field f, int n = 1) {
        if (n > 0 && values[f] < UINT32_MAX - uint32_t(n))
            put(f, values[f] + uint32_t(n));
    }
    void peak(Field f, int n) {
        if (n >= 0 && (values[f] == UINT32_MAX || uint32_t(n) > values[f])) put(f, uint32_t(n));
    }
    void flush(bool now = false) {
        if (!owner.qa_observe || !dirty || (!now && Clock::now() < next)) return;
        owner.qa_observe(owner.qa_context, values.data(), uint32_t(size));
        dirty = false;
        next = Clock::now() + std::chrono::milliseconds(1000);
    }
    void start(lt::session_params& cfg, lt::add_torrent_params const& p, uint32_t errors,
               fs::path const& path) {
        if (!owner.qa_observe) return;
        std::error_code ec;
        bool const present = fs::exists(path, ec);
        put(statePresent, ec || owner.local ? UINT32_MAX : uint32_t(present));
        put(stateErrors, errors);
        auto const& d = cfg.dht_state;
        put(restoredNodes, uint32_t(d.nodes.size() + d.nodes6.size()));
        put(restoredIds, uint32_t(d.nids.size()));
        put(trackerOriginal, uint32_t(p.trackers.size()));
        for (auto f : {routePeak,peerListPeak,candidatePeak,connectionPeak,savedErrors})
            put(f, UINT32_MAX);
#ifdef TORRENT_DISABLE_LOGGING
        for (auto f : {dnsPending,dhtStarted,connectAttempts,handshakes,metadataRequests,metadataReplies})
            put(f, UINT32_MAX);
#endif
        auto const extra = lt::alert_category::peer_log | lt::alert_category::tracker
            | lt::alert_category::dht | lt::alert_category::dht_log | lt::alert_category::peer
            | lt::alert_category::session_log;
        mask = cfg.settings.get_int(Settings::alert_mask);
        cfg.settings.set_int(Settings::alert_mask, mask | int(extra));
        dirty = true;
        flush(true);
    }
    void sample(lt::torrent_status const& st) {
        if (finished || !owner.qa_observe) return;
        peak(peerListPeak, st.list_peers);
        peak(candidatePeak, st.connect_candidates);
        peak(connectionPeak, st.num_connections);
        flush();
    }
    void ready(lt::session& ses) {
        if (finished || !owner.qa_observe) return;
        finished = true;
        hit(metadataReady);
        flush(true);
        Settings reset;
        reset.set_int(Settings::alert_mask, mask);
        ses.apply_settings(std::move(reset));
    }
    void listen_failure(lt::listen_failed_alert const& e) {
        using Op = lt::operation_t;
        if (e.op == Op::enum_if) hit(enumInterfaceFailed);
        else if (e.op == Op::enum_route) hit(enumRouteFailed);
        else if (e.op == Op::sock_bind) hit(bindFailed);
        else hit(listenOtherFailed);
        if (e.error == boost::system::errc::permission_denied
            || e.error == boost::system::errc::operation_not_permitted) hit(permissionDenied);
    }
#ifndef TORRENT_DISABLE_LOGGING
    void protocol(lt::peer_log_alert const& a) {
        using Log = lt::peer_log_alert;
        std::string_view const event(a.event_type ? a.event_type : "");
        if (event == "ASYNC_CONNECT") hit(connectAttempts);
        if (event == "HANDSHAKE" && std::string_view(a.log_message()) == "connection ready")
            hit(handshakes);
        if (event != "UT_METADATA") return;
        std::string_view const msg(a.log_message());
        if (a.direction == Log::outgoing_message && msg.find("type: 0") == 0) hit(metadataRequests);
        if (a.direction == Log::incoming_message && msg.find("type: 1") == 0) hit(metadataReplies);
    }
#endif
    void alert(lt::alert const& a, lt::add_torrent_params const& p, lt::torrent_handle const& h) {
        if (finished || !owner.qa_observe) return;
        if (auto const* ta = dynamic_cast<lt::torrent_alert const*>(&a); ta && ta->handle != h) return;
        if (auto const* e = lt::alert_cast<lt::listen_failed_alert>(&a)) listen_failure(*e);
        if (auto const* e = lt::alert_cast<lt::listen_succeeded_alert>(&a))
            hit(e->socket_type == lt::socket_type_t::tcp ? listenTcp :
                e->socket_type == lt::socket_type_t::utp ? listenUdp : listenOther);
        if (lt::alert_cast<lt::alerts_dropped_alert>(&a)) hit(alertDrops);
        if (auto const* e = lt::alert_cast<lt::dht_error_alert>(&a))
            if (e->op == lt::operation_t::hostname_lookup) hit(dnsError);
        if (lt::alert_cast<lt::dht_bootstrap_alert>(&a)) hit(dhtBootstrap);
        if (auto const* e = lt::alert_cast<lt::dht_stats_alert>(&a)) {
            int n = 0;
            for (auto const& bucket : e->routing_table) n += bucket.num_nodes;
            hit(routeSamples);
            peak(routePeak, n);
        }
        if (auto const* e = lt::alert_cast<lt::dht_pkt_alert>(&a))
            hit(e->direction == lt::dht_pkt_alert::incoming ? dhtIn : dhtOut);
        if (auto const* e = lt::alert_cast<lt::dht_outgoing_get_peers_alert>(&a)) {
            auto const& hashes = p.info_hashes;
            if (e->info_hash == hashes.get_best() || (hashes.has_v1() && hashes.v1 == e->info_hash))
                hit(targetQueries);
        }
        if (auto const* e = lt::alert_cast<lt::dht_reply_alert>(&a)) hit(dhtPeers, e->num_peers);
        if (auto const* tr = dynamic_cast<lt::tracker_alert const*>(&a))
            original_tracker(a, *tr, p);
        if (lt::alert_cast<lt::peer_connect_alert>(&a)) hit(connected);
        if (lt::alert_cast<lt::peer_disconnected_alert>(&a)) hit(disconnected);
        if (lt::alert_cast<lt::metadata_received_alert>(&a)) hit(metadataVerified);
        if (lt::alert_cast<lt::metadata_failed_alert>(&a)) hit(metadataRejected);
#ifndef TORRENT_DISABLE_LOGGING
        if (auto const* e = lt::alert_cast<lt::peer_log_alert>(&a)) protocol(*e);
        if (auto const* e = lt::alert_cast<lt::log_alert>(&a)) {
            std::string_view const msg(e->log_message());
            if (msg.find("not starting DHT, outstanding") == 0) hit(dnsPending);
            if (msg.find("starting DHT, running") == 0) hit(dhtStarted);
        }
#endif
    }
    void original_tracker(lt::alert const& a, lt::tracker_alert const& tr,
                          lt::add_torrent_params const& p) {
        auto const* url = tr.tracker_url();
        if (!url || std::find(p.trackers.begin(),p.trackers.end(),url) == p.trackers.end()) return;
        if (lt::alert_cast<lt::tracker_announce_alert>(&a)) hit(trackerAttempts);
        if (lt::alert_cast<lt::tracker_error_alert>(&a)) hit(trackerErrors);
        if (auto const* e = lt::alert_cast<lt::tracker_reply_alert>(&a)) {
            hit(trackerReplies);
            hit(trackerPeers, e->num_peers);
        }
    }
};
}
