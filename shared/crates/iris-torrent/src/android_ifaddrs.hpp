#pragma once

// Included only by shim_config.cpp. The final JNI library also contains
// iris-core's if-addrs dependency. Bionic exports this pair starting at API 24.
#include <cerrno>
#include <cstring>
#include <dlfcn.h>
#include <ifaddrs.h>
#include <memory>
#include <net/if.h>
#include <new>
#include <sys/ioctl.h>
#include <unistd.h>

namespace {
struct InterfaceApi {
    using Get = int (*)(ifaddrs**);
    using Free = void (*)(ifaddrs*);
    Get get = reinterpret_cast<Get>(dlsym(RTLD_DEFAULT, "getifaddrs"));
    Free release = reinterpret_cast<Free>(dlsym(RTLD_DEFAULT, "freeifaddrs"));
    explicit operator bool() const { return get && release; }
};

InterfaceApi const& interface_api() {
    static InterfaceApi const api;
    return api;
}

struct InterfaceSocket {
    int fd = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    ~InterfaceSocket() {
        int const saved = errno;
        if (fd >= 0) close(fd);
        errno = saved;
    }
};

struct LocalAddress {
    ifaddrs entry{};
    char name[IFNAMSIZ]{};
    sockaddr address{}, mask{}, broadcast{};

    void fill(int fd, ifreq req) {
        std::memcpy(name, req.ifr_name, sizeof(name) - 1);
        entry.ifa_name = name;
        address = req.ifr_addr;
        entry.ifa_addr = &address;
        if (ioctl(fd, SIOCGIFFLAGS, &req) == 0)
            entry.ifa_flags = static_cast<unsigned short>(req.ifr_flags);
        if (ioctl(fd, SIOCGIFNETMASK, &req) == 0) {
            mask = req.ifr_netmask;
            entry.ifa_netmask = &mask;
        }
        if ((entry.ifa_flags & IFF_BROADCAST) && ioctl(fd, SIOCGIFBRDADDR, &req) == 0) {
            broadcast = req.ifr_broadaddr;
            entry.ifa_broadaddr = &broadcast;
        }
    }
};

int interface_error(int code) {
    errno = code;
    return -1;
}
}

// The API 23 consumer lan_ip() selects IPv4 only. SIOCGIFCONF lists locally
// configured IPv4 addresses without contacting any remote endpoint.
extern "C" __attribute__((visibility("hidden"))) int getifaddrs(ifaddrs** result) {
    auto const& api = interface_api();
    if (api) return api.get(result);
    *result = nullptr;
    InterfaceSocket sock;
    if (sock.fd < 0) return -1;
    for (int capacity = 16; capacity <= 4096; capacity *= 2) {
        std::unique_ptr<ifreq[]> records(new (std::nothrow) ifreq[capacity]{});
        if (!records) return interface_error(ENOMEM);
        ifconf list{};
        list.ifc_len = capacity * int(sizeof(ifreq));
        list.ifc_req = records.get();
        if (ioctl(sock.fd, SIOCGIFCONF, &list) < 0) return -1;
        int const count = list.ifc_len / int(sizeof(ifreq));
        if (count >= capacity) continue;
        if (!count) return 0;
        auto* entries = new (std::nothrow) LocalAddress[count];
        if (!entries) return interface_error(ENOMEM);
        for (int i = 0; i < count; ++i) {
            entries[i].fill(sock.fd, records[i]);
            if (i) entries[i - 1].entry.ifa_next = &entries[i].entry;
        }
        *result = &entries[0].entry;
        return 0;
    }
    return interface_error(EOVERFLOW);
}

extern "C" __attribute__((visibility("hidden"))) void freeifaddrs(ifaddrs* list) {
    auto const& api = interface_api();
    if (api) api.release(list);
    else delete[] reinterpret_cast<LocalAddress*>(list);
}
