// Standalone MSVC diagnostic, compile all objects with IRIS_LT_COLD_TEST.
// One fresh process per case. Never log raw alerts, endpoints or input.
#ifndef IRIS_LT_COLD_TEST
#error Requires IRIS_LT_COLD_TEST
#endif
#ifdef IRIS_LT_LOOPBACK
#error Exercise the production ABI
#endif
#include "shim_internal.hpp"
#include <libtorrent/alert_types.hpp>
#include <libtorrent/load_torrent.hpp>
#include <libtorrent/torrent_status.hpp>
#include <libtorrent/session_params.hpp>
#include <libtorrent/version.hpp>
#include <algorithm>
#include <fstream>
#include <iostream>
#include <set>

namespace iris::torrent {
using S = lt::settings_pack;
using namespace std::chrono_literals;
namespace {
std::map<std::string, int> counts;
Clock::time_point started, sample_at;
bool official = false;
bool disabled = false;
lt::sha1_hash target;
int bootstrap = 0;
std::string const loop = lt::address_v4::loopback().to_string();

int elapsed() {
    return int(std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - started).count());
}
void hit(std::string const& key, int n = 1) {
    if (!counts.count(key)) counts[key + "_ms"] = elapsed();
    counts[key] += n;
}

void isolate(lt::session_params& config, bool sender) {
    auto& s = config.settings;
    for (int key : {S::enable_upnp, S::enable_natpmp, S::enable_lsd})
        s.set_bool(key, false);
    if (official) return;
    s.set_str(S::listen_interfaces, loop + ":0");
    s.set_str(S::outgoing_interfaces, loop);
    s.set_str(S::dht_bootstrap_nodes, bootstrap ? loop + ":" + std::to_string(bootstrap) : "");
    if (sender) s.set_bool(S::enable_dht, false);
    config.ip_filter.add_rule(lt::address_v4::any(), lt::address_v4::broadcast(), 1);
    config.ip_filter.add_rule(lt::address_v6::any(), lt::make_address("ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff"), 1);
    config.ip_filter.add_rule(lt::address_v4::loopback(), lt::address_v4::loopback(), 0);
}

void observe_log(lt::peer_log_alert const& a) {
    std::string event(a.event_type ? a.event_type : "");
    if (event == "ASYNC_CONNECT") hit("connect_attempt");
    if (event == "HANDSHAKE" && std::string(a.log_message()) == "connection ready") hit("ready");
    if (event == "HANDSHAKE" || event == "EXTENSION_HANDSHAKE" || event == "EXTENDED_HANDSHAKE")
        hit(event + (a.direction == lt::peer_log_alert::incoming_message ? "_in" : "_other"));
    if (event == "UT_METADATA") {
        std::string const msg(a.log_message());
        if (a.direction == lt::peer_log_alert::outgoing_message && msg.find("type: 0") == 0)
            hit("meta_request");
        if (a.direction == lt::peer_log_alert::incoming_message && msg.find("type: 1") == 0)
            hit("meta_data");
    }
}

int seed(fs::path const& root) {
    // Sender owns two deterministic files. Read only the fixture's bencoded info.
    std::string info;
    std::getline(std::cin, info);
    std::string data = "d4:info" + info + "e";
    auto item = lt::load_torrent_buffer({data.data(), int(data.size())});
    fs::create_directory(root / "media");
    for (auto name : {"a.mkv", "b.mkv"}) {
        std::ofstream file(root / "media" / name, std::ios::binary);
        file << std::string(8192, 'x');
        if (!file) return 7;
    }
    lt::session_params cfg;
    isolate(cfg, true);
    lt::session session(std::move(cfg));
    item.save_path = root.u8string();
    item.flags &= ~(lt::torrent_flags::paused | lt::torrent_flags::auto_managed);
    item.flags |= lt::torrent_flags::disable_pex;
    auto h = session.add_torrent(item);
    for (int i = 0; i < 1000 && !h.status().is_seeding; ++i)
        std::this_thread::sleep_for(10ms);
    if (!h.status().is_seeding || !session.listen_port()) return 8;
    std::cout << session.listen_port() << std::endl; // private control pipe
    std::cin.get();
    return 0;
}

iris_lt_slice bytes(std::string const& s) {
    return {reinterpret_cast<uint8_t const*>(s.data()), uint32_t(s.size())};
}

std::map<std::string, int> verify_files(iris_lt_session* session, iris_lt_metadata const& meta) {
    std::map<std::string, int> totals;
    for (int i = 0; i < meta.file_count; ++i) {
        iris_lt_file info{};
        uint8_t path[4096];
        if (iris_lt_get_file(session, i, &info, path, sizeof(path)) != IRIS_LT_OK) continue;
        ++totals["files"];
        auto ext = fs::u8path(std::string(reinterpret_cast<char*>(path), info.path_len)).extension();
        if (ext == ".mkv") ++totals["mkv"];
        if (ext == ".iso") ++totals["iso"];
    }
    return totals;
}

int run(fs::path const& root, int wait, bool cancel) {
    std::string uri, pool;
    std::getline(std::cin, uri);
    std::getline(std::cin, pool);
    auto dir = root.u8string();
    auto extra = bytes(pool);
    iris_lt_options in{bytes(dir), bytes(uri), &extra, uint32_t(!pool.empty()), IRIS_LT_MAGNET, 2ull << 30};
    iris_lt_session* session = nullptr;
    started = Clock::now();
    int rc = iris_lt_open(&in, &session);
    if (rc) return 10;
    iris_lt_metadata meta{};
    do {
        rc = iris_lt_get_metadata(session, &meta);
        if (rc != IRIS_LT_AGAIN) break;
        std::this_thread::sleep_for(10ms);
    } while (elapsed() < wait);
    int const time = elapsed();
    std::map<std::string, int> totals;
    if (rc == IRIS_LT_OK) totals = verify_files(session, meta);
    if (rc == IRIS_LT_OK && !official) std::this_thread::sleep_for(1500ms);
    int const stopping = elapsed();
    iris_lt_cancel(session);
    int const cancelled = iris_lt_get_metadata(session, &meta);
    int const close = iris_lt_close(session);
    counts.insert(totals.begin(), totals.end());
    counts["rc"] = rc;
    counts["wait_ms"] = time;
    counts["close_ms"] = elapsed() - stopping;
    counts["cancel_rc"] = cancelled;
    counts["close_rc"] = close;
    counts["timeout"] = int(!cancel && rc == IRIS_LT_AGAIN);
    counts["task_left"] = int(fs::exists(root / "torrent") && !fs::is_empty(root / "torrent"));
    auto file = root / "torrent_dht_state.bin";
    if (fs::exists(file)) counts["state_bytes"] = int(fs::file_size(file));
    std::cout << "version=" << lt::version();
    for (auto const& [key, n] : counts) std::cout << ' ' << key << '=' << n;
    std::cout << std::endl;
    return close || counts["task_left"] || cancelled != IRIS_LT_CANCELLED || rc < 0 ? 11 : 0;
}
}

void cold_config(lt::session_params& config, lt::add_torrent_params const& p, uint32_t errors) {
    require(!p.ti && p.peers.empty() && p.dht_nodes.empty() && p.url_seeds.empty()
        && p.http_seeds.empty() && config.settings.get_bool(S::enable_dht));
    counts["original"] = int(p.trackers.size());
    target = p.info_hashes.v1;
    counts["unique"] = int(std::set<std::string>(p.trackers.begin(), p.trackers.end()).size());
    counts["state_errors"] = errors;
    auto const& state = config.dht_state;
    counts["loaded_nodes"] = int(state.nodes.size() + state.nodes6.size());
    counts["loaded_ids"] = int(state.nids.size());
    isolate(config, false);
    if (disabled) config.settings.set_bool(S::enable_dht, false);
    auto mask = lt::alert_category::peer_log | lt::alert_category::tracker
        | lt::alert_category::dht | lt::alert_category::dht_log | lt::alert_category::peer
        | lt::alert_category::session_log | lt::alert_category::torrent_log;
    auto& s = config.settings;
    s.set_int(S::alert_mask, s.get_int(S::alert_mask) | int(mask));
}

void cold_retry() { hit("retry"); }

void cold_sample(lt::session& session, lt::torrent_handle const& handle) {
    if (Clock::now() < sample_at || !handle.is_valid()) return;
    sample_at = Clock::now() + 250ms;
    auto const status = handle.status(lt::status_flags_t{});
    // Replay real route observations only after the production decision.
    // These must not retrigger discovery after success or an empty peer reply.
    if (!official && (status.has_metadata || counts.count("retry")))
        session.post_dht_stats();
    counts["candidates"] = (std::max)(counts["candidates"], status.list_peers);
    counts["payload"] = int(status.total_payload_download);
}

void cold_alert(lt::alert const& a) {
    if (auto* e = lt::alert_cast<lt::log_alert>(&a)) {
        std::string const msg(e->log_message());
        if (msg.find("not starting DHT, outstanding") == 0) hit("dns_pending");
        if (msg.find("starting DHT, running") == 0) hit("dht_start");
        if (msg.find("prioritizing DHT announce") == 0) hit("prioritized");
    }
    if (auto* e = lt::alert_cast<lt::torrent_log_alert>(&a))
        if (std::string(e->log_message()).find("START DHT announce") == 0) hit("dht_start_lookup");
    if (auto* e = lt::alert_cast<lt::dht_outgoing_get_peers_alert>(&a))
        if (e->info_hash == target) hit("target_query");
    if (auto* e = lt::alert_cast<lt::dht_error_alert>(&a))
        if (e->op == lt::operation_t::hostname_lookup) hit("dns_error");
    if (lt::alert_cast<lt::listen_succeeded_alert>(&a)) hit("listen");
    if (lt::alert_cast<lt::listen_failed_alert>(&a)) hit("listen_fail");
    if (lt::alert_cast<lt::dht_bootstrap_alert>(&a)) hit("bootstrap_done");
    if (auto* d = lt::alert_cast<lt::dht_stats_alert>(&a)) {
        hit("route_updates");
        int n = 0;
        for (auto const& bucket : d->routing_table) n += bucket.num_nodes;
        counts["routing"] = (std::max)(counts["routing"], n);
    }
    if (auto* d = lt::alert_cast<lt::dht_pkt_alert>(&a))
        hit(d->direction == lt::dht_pkt_alert::incoming ? "udp_in" : "udp_out");
    if (auto* d = lt::alert_cast<lt::dht_reply_alert>(&a)) hit("dht_peers", d->num_peers);
    if (lt::alert_cast<lt::tracker_announce_alert>(&a)) hit("announce");
    if (auto* r = lt::alert_cast<lt::tracker_reply_alert>(&a)) {
        hit("reply");
        hit("tracker_peers", r->num_peers);
    }
    if (auto* e = lt::alert_cast<lt::tracker_error_alert>(&a)) {
        hit("tracker_error");
        counts["tracker_code"] = e->error.value();
    }
    if (lt::alert_cast<lt::peer_connect_alert>(&a)) hit("connect");
    if (lt::alert_cast<lt::peer_disconnected_alert>(&a)) hit("disconnect");
    if (lt::alert_cast<lt::metadata_received_alert>(&a)) hit("verified");
    if (lt::alert_cast<lt::metadata_failed_alert>(&a)) hit("hash_fail");
    if (auto* e = lt::alert_cast<lt::peer_log_alert>(&a)) observe_log(*e);
}
}

int main(int argc, char** argv) {
    using namespace iris::torrent;
    if (argc != 5) return 2;
    try {
        auto const root = fs::temp_directory_path() / argv[2];
        if (!fs::equivalent(root.parent_path(), fs::temp_directory_path())
            || !fs::is_directory(root) || fs::is_symlink(root)) return 3;
        std::string mode(argv[1]);
        if (mode == "seed") return seed(root);
        official = mode == "ubuntu";
        disabled = mode == "disabled";
        bootstrap = std::stoi(argv[3]);
        return run(root, std::stoi(argv[4]), mode == "cancel");
    } catch (...) { return 4; }
}

