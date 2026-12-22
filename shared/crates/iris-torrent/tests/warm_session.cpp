#include "shim_listen.hpp"
#include <libtorrent/announce_entry.hpp>
#include <libtorrent/hasher.hpp>
#include <libtorrent/torrent_status.hpp>
#include <iostream>
#include <sstream>

namespace iris::torrent {
using namespace std::chrono_literals;
using S = lt::settings_pack;
using Op = lt::operation_t;

ListenAddresses inventory;
bool system_listeners(ListenAddresses& out) { out = inventory; return true; }

struct SocketFixture {
    S settings;
    int binds = 0;
    bool is_listening() const { return true; }
    bool is_dht_running() const { return false; }
    S get_settings() const { return settings; }
    lt::session_params session_state(lt::save_state_flags_t) { return {}; }
    void set_dht_state(lt::dht::dht_state) {}
    void reopen_network_sockets(lt::reopen_network_flags_t) { ++binds; }
    void apply_settings(S delta) {
        ++binds;
        settings.set_str(S::listen_interfaces, delta.get_str(S::listen_interfaces));
    }
};

void listen_tests() {
    for (auto ip : {"0.0.0.0","127.0.0.1","169.254.0.1","198.18.0.1","198.19.255.254",
        "203.0.113.9","192.0.2.23","198.51.100.22","::1","::","fe80::1","fc00::1",
        "fdff::2","2001:db8::1","fec0::1","3ffe::1","3fff::1","2002::1","ff02::1"})
        require(!usable_listener(lt::make_address(ip)));
    for (auto ip : {"192.168.1.2","10.1.2.3","100.64.1.2","2606:4700::1"})
        require(usable_listener(lt::make_address(ip)));
    lt::session_params cfg;
    cfg.settings.set_str(S::listen_interfaces, wildcard_listeners);
    cfg.settings.set_bool(S::enable_dht, true);
    inventory = {lt::make_address("10.1.2.3")};
    for (auto op : {Op::enum_if, Op::enum_route, Op::sock_bind, Op::file_read}) {
        SocketFixture session{cfg.settings};
        ListenRecovery recovery(cfg,false);
        if (op != Op::file_read) recovery.failed(op);
        recovery.update(session);
        require(session.binds == (op != Op::file_read));
        recovery.update(session, Clock::now() + 1s);
        require(session.binds == 1);
        recovery.succeeded(inventory.front(), 4567);
        recovery.failed(op);
        recovery.update(session, Clock::now() + 7s);
        require(session.binds == 1);
    }
    for (int i = 0; i < 5; ++i) {
        auto c = cfg;
        if (i == 1) c.settings.set_bool(S::enable_dht, false);
        if (i == 2) c.settings.set_str(S::outgoing_interfaces, "10.1.2.3");
        SocketFixture session{c.settings};
        ListenRecovery recovery(c, i == 3);
        if (i == 0) recovery.succeeded(inventory.front(),4567);
        if (i == 4) inventory.clear();
        recovery.failed(Op::sock_bind);
        recovery.update(session, Clock::now() + 1s);
        require(session.binds == 0);
    }
    std::cout << "listen_boundaries=pass" << std::endl;
}

bool official = false;
std::string info;
int starts = 0, listens = 0, drops = 0, retries = 0, initial = -1, payload = 0;
lt::torrent_handle handle;
unsigned short port = 0;
void cold_config(lt::session_params& cfg, lt::add_torrent_params const&, uint32_t) {
    ++starts;
    auto& s = cfg.settings;
    require(!s.get_bool(S::prefer_rc4) && s.get_int(S::connection_speed) == 100
        && s.get_int(S::dht_announce_interval) == 60);
    if (official) return;
    for (int k : {S::enable_upnp,S::enable_natpmp,S::enable_lsd,S::enable_dht})
        s.set_bool(k,false);
    s.set_str(S::dht_bootstrap_nodes,"");
    s.set_str(S::listen_interfaces,"127.0.0.1:0");
    s.set_str(S::outgoing_interfaces,"127.0.0.1");
}
void cold_alert(lt::alert const& a) {
    if (lt::alert_cast<lt::listen_succeeded_alert>(&a)) ++listens;
    if (lt::alert_cast<lt::peer_disconnected_alert>(&a)) ++drops;
}
void cold_retry() { ++retries; }
void cold_sample(lt::session& net, lt::torrent_handle const& h) {
    require(net.get_torrents().size() == 1);
    if (!port) port = net.listen_port();
    require(port && port == net.listen_port());
    payload = int(h.status().total_payload_download);
    if (initial >= 0) return;
    initial = int(h.trackers().size());
    handle = h;
    if (!official) require(h.set_metadata({info.data(), int(info.size())}));
}
iris_lt_slice bytes(std::string const& s) {
    return {reinterpret_cast<uint8_t const*>(s.data()),uint32_t(s.size())};
}
void exercise(std::string root) {
    iris_lt_session* owner = nullptr;
    for (int round = 0; round < 2; ++round) {
        std::string uri;
        std::vector<std::string> pool;
        if (official) {
            std::getline(std::cin,uri);
            std::string url;
            while (std::getline(std::cin,url) && !url.empty()) pool.push_back(url);
        } else {
            info = "d6:lengthi1e4:name5:a.mp412:piece lengthi16384e6:pieces20:12345678901234567890";
            info += round ? "7:privatei1ee" : "e";
            std::ostringstream hash;
            hash << lt::hasher(info.data(), int(info.size())).final();
            uri = "magnet:?xt=urn:btih:" + hash.str();
            pool = {"http://127.0.0.1:1/pool"};
            if (round) {
                uri += "&tr=http%3A%2F%2F127.0.0.1%3A1%2Foriginal";
                pool.push_back("http://127.0.0.1:1/original");
            }
        }
        std::vector<iris_lt_slice> urls;
        for (auto const& url : pool) urls.push_back(bytes(url));
        iris_lt_options in{bytes(root),bytes(uri),urls.data(),uint32_t(urls.size()),
            round ? IRIS_LT_RESUME_MAGNET : IRIS_LT_MAGNET, 1ull << 30};
        initial = -1;
        drops = retries = payload = 0;
        auto const start = Clock::now();
        require(!iris_lt_open(&in,&owner));
        iris_lt_metadata meta{};
        int rc;
        while ((rc = iris_lt_get_metadata(owner,&meta)) == IRIS_LT_AGAIN && Clock::now()-start < 60s)
            std::this_thread::sleep_for(10ms);
        auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-start).count();
        if (!rc && !official) {
            auto trackers = handle.trackers();
            require(initial == 1 + round && trackers.size() == 1);
            require(trackers.front().url == pool[round]);
            auto mask = lt::torrent_flags::disable_dht | lt::torrent_flags::disable_pex;
            require(handle.torrent_file()->priv() == bool(round));
            require(((handle.flags() & mask) == mask) == bool(round));
        }
        in.kind = IRIS_LT_PARK;
        require(!iris_lt_open(&in,&owner));
        require(!owner->state && owner->idle);
        std::cout << "round=" << round << " rc=" << rc << " ms=" << ms << " starts=" << starts
            << " stable_port=1 listens_total=" << listens << " disconnects=" << drops
            << " retries=" << retries << " initial_trackers=" << initial << " payload=" << payload << std::endl;
        require(starts == 1 && !payload && !rc);
    }
    require(!iris_lt_close(owner));
    require(fs::file_size(fs::u8path(root) / "torrent_dht_state.bin") > 0);
}
}
int main(int argc,char** argv) {
    using namespace iris::torrent;
    try {
        listen_tests();
        official = argc == 2 && std::string(argv[1]) == "official";
        auto root = fs::temp_directory_path() / ("warm-" + std::to_string(Clock::now().time_since_epoch().count()));
        require(fs::create_directory(root));
        exercise(root.u8string());
        require(!fs::exists(root/"torrent") || fs::is_empty(root/"torrent"));
        std::cout << "cleanup=pass" << std::endl;
    } catch (...) { return 1; }
}
