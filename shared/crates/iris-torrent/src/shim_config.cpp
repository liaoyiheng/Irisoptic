#include "shim_internal.hpp"
#include <libtorrent/load_torrent.hpp>
#include <libtorrent/magnet_uri.hpp>
#include <libtorrent/alert_types.hpp>
#include <boost/locale/utf.hpp>
#include <fstream>
#if defined(__ANDROID__) && __ANDROID_API__ < 24
#include "android_ifaddrs.hpp"
#include "shim_listen.hpp"
#include <netinet/in.h>
#endif

namespace iris::torrent {
using S = lt::settings_pack;
using T = lt::session_handle;

#if defined(__ANDROID__) && __ANDROID_API__ < 24
bool system_listeners(ListenAddresses& out) {
    ifaddrs* first = nullptr;
    if (getifaddrs(&first) != 0) return false;
    std::unique_ptr<ifaddrs, decltype(&freeifaddrs)> guard(first, freeifaddrs);
    for (auto* item = first; item; item = item->ifa_next) {
        auto const* addr = item->ifa_addr;
        if (!addr || !(item->ifa_flags & IFF_UP) || (item->ifa_flags & IFF_LOOPBACK)) continue;
        if (item->ifa_name && std::strncmp(item->ifa_name, "dummy", 5) == 0) continue;
        lt::address ip;
        if (addr->sa_family == AF_INET) {
            auto const* v4 = reinterpret_cast<sockaddr_in const*>(addr);
            lt::address_v4::bytes_type bytes{};
            std::memcpy(bytes.data(), &v4->sin_addr, bytes.size());
            ip = lt::address_v4(bytes);
        } else if (addr->sa_family == AF_INET6) {
            auto const* v6 = reinterpret_cast<sockaddr_in6 const*>(addr);
            lt::address_v6::bytes_type bytes{};
            std::memcpy(bytes.data(), &v6->sin6_addr, bytes.size());
            ip = lt::address_v6(bytes, v6->sin6_scope_id);
        }
        if (usable_listener(ip)) out.push_back(ip);
    }
    return true;
}
#endif

int gib(uint64_t bytes) {
    constexpr uint64_t unit = MiB * 1024;
    require(bytes == unit || bytes == 2 * unit || bytes == 4 * unit);
    return int(bytes / unit);
}

std::string utf8(iris_lt_slice input, uint32_t max_len) {
    require(input.data && input.len && input.len <= max_len);
    std::string text(reinterpret_cast<char const*>(input.data), input.len);
    auto it = text.begin();
    while (it != text.end()) {
        auto c = boost::locale::utf::utf_traits<char>::decode(it, text.end());
        require(c && c <= 0x10ffff);
    }
    return text;
}

lt::add_torrent_params parse(iris_lt_options const& in, bool local,
                             std::vector<std::string>& pool) {
    require(in.tracker_count <= 256 && (!in.tracker_count || in.trackers));
    lt::add_torrent_params p;
    if (in.kind == IRIS_LT_MAGNET) {
        auto uri = utf8(in.source, 65536);
        lt::error_code ec;
        p = lt::parse_magnet_uri(uri, ec);
        require(!ec && (p.info_hashes.has_v1() || p.info_hashes.has_v2()), IRIS_LT_METADATA);
    } else {
        require(in.kind == IRIS_LT_TORRENT && in.source.data && in.source.len
            && in.source.len <= 8 * MiB);
        try {
            p = lt::load_torrent_buffer({reinterpret_cast<char const*>(in.source.data),
                static_cast<int>(in.source.len)});
        } catch (lt::system_error const&) { throw Failure{IRIS_LT_METADATA}; }
    }
    for (uint32_t i = 0; i < in.tracker_count; ++i) {
        auto url = utf8(in.trackers[i], 4096);
        require((url.find("udp://") == 0 || url.find("https://") == 0 || url.find("http://") == 0
            || url.find("wss://") == 0)
            && url.find_first_of(" \r\n\t") == std::string::npos
            && url.size() > url.find("://") + 3);
        if (!local && std::find(p.trackers.begin(), p.trackers.end(), url) == p.trackers.end()
            && std::find(pool.begin(), pool.end(), url) == pool.end()) pool.push_back(std::move(url));
    }
    p.file_priorities.clear();
    p.piece_priorities.clear();
    p.flags &= ~(lt::torrent_flags::auto_managed | lt::torrent_flags::paused
        | lt::torrent_flags::sequential_download | lt::torrent_flags::seed_mode);
    p.flags |= lt::torrent_flags::default_dont_download;
    if (local) {
        p.flags |= lt::torrent_flags::override_trackers | lt::torrent_flags::override_web_seeds
            | lt::torrent_flags::disable_pex;
        p.trackers.erase(std::remove_if(p.trackers.begin(), p.trackers.end(), [](auto const& url) {
            std::string const prefix = "http://127.0.0.1:";
            auto slash = url.find('/', prefix.size());
            return url.find(prefix) != 0 || slash == std::string::npos
                || url.find_first_not_of("0123456789", prefix.size()) != slash
                || url.substr(slash) != "/announce";
        }), p.trackers.end());
        p.tracker_tiers.clear();
        p.http_seeds.clear();
        p.url_seeds.clear();
        p.peers.clear();
        p.dht_nodes.clear();
    }
    return p;
}

static void tune(S& settings) {
    settings.set_str(S::user_agent, "Irisoptic/2.0 libtorrent/2.0.11");
    settings.set_str(S::listen_interfaces, wildcard_listeners);
    settings.set_str(S::dht_bootstrap_nodes,
        "dht.transmissionbt.com:6881,router.bittorrent.com:6881");
    settings.set_int(S::dht_announce_interval, 60);
    settings.set_int(S::connection_speed, 100);
    settings.set_bool(S::prefer_rc4, false);
    for (int k : {S::enable_upnp, S::enable_natpmp, S::enable_outgoing_utp,
        S::enable_incoming_utp, S::enable_outgoing_tcp, S::enable_incoming_tcp, S::enable_dht,
        S::enable_lsd, S::strict_end_game_mode, S::allow_multiple_connections_per_ip,
        S::announce_to_all_trackers, S::announce_to_all_tiers, S::prioritize_partial_pieces})
        settings.set_bool(k, true);
    settings.set_int(S::out_enc_policy, S::pe_enabled);
    settings.set_int(S::in_enc_policy, S::pe_enabled);
    settings.set_int(S::allowed_enc_level, S::pe_both);
    settings.set_int(S::connections_limit, 180);
    settings.set_int(S::unchoke_slots_limit, 4);
    settings.set_int(S::upload_rate_limit, 128 * 1024);
    settings.set_int(S::download_rate_limit, 0);
    settings.set_int(S::peer_timeout, 60);
    settings.set_int(S::request_timeout, 10);
    settings.set_int(S::piece_timeout, 20);
    // Finishing a moving window must not discard the seed for the next one.
    settings.set_bool(S::close_redundant_connections, false);
    settings.set_int(S::aio_threads, 4);
    settings.set_int(S::max_metadata_size, 8 * MiB);
    settings.set_int(S::alert_mask, int(lt::alert_category::status | lt::alert_category::storage
        | lt::alert_category::error | lt::alert_category::piece_progress
        | lt::alert_category::connect));
}

lt::session_params configure(RingCache& cache, fs::path const& path, uint32_t& warnings, bool local) {
    lt::session_params params; // default ut_pex, ut_metadata, smart_ban
    tune(params.settings);
    params.disk_io_constructor = cache.factory();
#ifdef IRIS_LT_LOOPBACK
    local = true;
#endif
    if (local) {
        auto& s = params.settings;
        // The deterministic BEP 3 fixture does not speak MSE.
        s.set_int(S::out_enc_policy, S::pe_disabled);
        for (int k : {S::enable_upnp, S::enable_natpmp, S::enable_dht, S::enable_lsd,
            S::enable_outgoing_utp, S::enable_incoming_utp}) s.set_bool(k, false);
        s.set_str(S::listen_interfaces, "127.0.0.1:0");
        s.set_str(S::outgoing_interfaces, "127.0.0.1");
        s.set_str(S::dht_bootstrap_nodes, "");
        params.ip_filter.add_rule(lt::make_address("0.0.0.0"), lt::make_address("255.255.255.255"), 1);
        params.ip_filter.add_rule(lt::make_address("::"), lt::make_address("ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff"), 1);
        params.ip_filter.add_rule(lt::make_address("127.0.0.1"), lt::make_address("127.0.0.1"), 0);
        return params;
    }
    try {
        if (!fs::exists(path)) return params;
        auto const size = fs::file_size(path);
        require(size && size <= 4 * MiB);
        std::vector<char> data(static_cast<size_t>(size));
        std::ifstream file(path, std::ios::binary);
        require(bool(file.read(data.data(), data.size())));
        params.dht_state = lt::read_session_params(data, T::save_dht_state).dht_state;
    } catch (...) { ++warnings; }
    return params;
}

void persist(lt::session& session, fs::path const& path, uint32_t& warnings) {
    auto tmp = path;
    tmp += ".tmp";
    try {
        auto data = lt::write_session_params_buf(session.session_state(T::save_dht_state),
            T::save_dht_state);
        require(!data.empty() && data.size() <= 4 * MiB);
        std::ofstream file(tmp, std::ios::binary | std::ios::trunc);
        file.write(data.data(), data.size());
        file.close();
        require(bool(file));
        fs::rename(tmp, path);
    } catch (...) {
        ++warnings;
        std::error_code ignored;
        fs::remove(tmp, ignored);
    }
}
}
