#pragma once
#include "shim_internal.hpp"
#include <algorithm>
#include <libtorrent/alert_types.hpp>

namespace iris::torrent {
using ListenAddresses = std::vector<lt::address>;

// A failed inventory is distinct from a successful inventory with no usable links.
bool system_listeners(ListenAddresses& out);

inline bool usable_listener(lt::address const& ip) {
    if (ip.is_unspecified() || ip.is_loopback() || ip.is_multicast()) return false;
    if (ip.is_v6()) {
        auto const v6 = ip.to_v6();
        auto const b = v6.to_bytes();
        // Only global unicast (2000::/3), excluding documentation, benchmark,
        // deprecated 6to4, 6bone and ORCHID prefixes.
        if (v6.scope_id() || (b[0] & 0xe0) != 0x20) return false;
        if (b[0] == 0x20 && b[1] == 1)
            return !(b[2] == 0x0d && b[3] == 0xb8)
                && !(b[2] == 0 && (b[3] == 2 || (b[3] >> 4) == 1 || (b[3] >> 4) == 2));
        return !(b[0] == 0x20 && b[1] == 2) && !(b[0] == 0x3f && b[1] == 0xfe)
            && !(b[0] == 0x3f && b[1] == 0xff && !(b[2] & 0xf0));
    }
    auto const n = ip.to_v4().to_uint();
    return (n >> 24) != 0 && (n >> 28) < 14 && (n >> 16) != 0xa9fe
        && (n >> 17) != (0xc612 >> 1) && (n >> 8) != 0xc00002
        && (n >> 8) != 0xc63364 && (n >> 8) != 0xcb0071;
}

inline std::string listen_setting(ListenAddresses addresses) {
    std::sort(addresses.begin(), addresses.end());
    addresses.erase(std::unique(addresses.begin(), addresses.end()), addresses.end());
    std::string result;
    for (auto const& ip : addresses) {
        if (!result.empty()) result += ',';
        result += ip.is_v6() ? "[" + ip.to_string() + "]:0" : ip.to_string() + ":0";
    }
    return result;
}

// API 23 builds expand wildcard listeners with NETLINK, even on newer Android.
// Leave normal listeners, explicit policy and all outgoing routing untouched.
class ListenRecovery {
    using S = lt::settings_pack;
    std::string const original;
    std::string applied;
    bool const enabled;
    bool healthy = false, attempted = false;
    Clock::time_point next = Clock::now() + std::chrono::milliseconds(750);
    lt::dht::dht_state bootstrap;

    static bool unrestricted(S const& settings) {
        return settings.get_str(S::outgoing_interfaces).empty()
            && settings.get_int(S::proxy_type) == S::none;
    }

    template<class Session>
    void resume_dht(Session& session) {
        // start() consumes the initial node list even with no sockets. A socket
        // added later gets neither that list nor the original router nodes.
        if (!session.is_listening() || !session.is_dht_running()) return;
        S off, on;
        off.set_bool(S::enable_dht, false);
        on.set_bool(S::enable_dht, true);
        session.apply_settings(std::move(off));
        session.set_dht_state(std::move(bootstrap));
        session.apply_settings(std::move(on));
    }

public:
    ListenRecovery(lt::session_params const& config, bool local)
        : original(config.settings.get_str(S::listen_interfaces)), applied(original)
        , enabled(!local && original == wildcard_listeners
            && config.settings.get_bool(S::enable_dht) && unrestricted(config.settings)) {
        if (enabled) bootstrap = config.dht_state;
    }

    static bool relevant(lt::operation_t op) {
        using Op = lt::operation_t;
        return op == Op::enum_if || op == Op::enum_route || op == Op::sock_bind;
    }

    void failed(lt::operation_t op) {
        if (relevant(op) && !healthy && applied == original && !attempted)
            next = Clock::now();
    }

    void succeeded(lt::address const& address, int port) {
        healthy |= port > 0 && usable_listener(address);
    }

    void observe(lt::alert const& a) {
        if (auto* ok = lt::alert_cast<lt::listen_succeeded_alert>(&a))
            succeeded(ok->address, ok->port);
        if (auto* fail = lt::alert_cast<lt::listen_failed_alert>(&a)) failed(fail->op);
    }

    template<class Session>
    void update(Session& session, Clock::time_point now = Clock::now()) {
        if (!enabled || now < next) return;
        attempted = true;
        next = now + std::chrono::seconds(5);
        bool const listening = session.is_listening();
        healthy &= listening;
        if (healthy && applied == original) return;
        ListenAddresses current;
        if (!system_listeners(current)) return;
        auto desired = current.empty() ? original : listen_setting(std::move(current));
        if (desired == applied && (healthy || desired == original)) return;
        auto const settings = session.get_settings();
        if (!settings.get_bool(S::enable_dht) || settings.get_str(S::listen_interfaces) != applied
            || !unrestricted(settings)) return;
        if (listening && session.is_dht_running())
            bootstrap = session.session_state(lt::session_handle::save_dht_state).dht_state;
        healthy = false;
        if (desired == applied) {
            // A previous bind may have raced a link transition.
            session.reopen_network_sockets({});
        } else {
            S delta;
            delta.set_str(S::listen_interfaces, desired);
            session.apply_settings(std::move(delta));
            applied = std::move(desired);
        }
        if (applied != original) resume_dht(session);
    }
};
}
