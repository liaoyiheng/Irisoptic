#include "shim_test.hpp"
#include <boost/asio.hpp>

using namespace test;
using Tcp = boost::asio::ip::tcp;
namespace {
std::string word(int n) {
    return {char(n >> 24), char(n >> 16), char(n >> 8), char(n)};
}

struct Observer {
    boost::asio::io_context io;
    Tcp::socket socket{io};
    int rejects = 0, dont_have = 0, sent = 0;
    bool closed = false;
    void send(std::string const& msg) {
        boost::asio::write(socket, boost::asio::buffer(msg));
    }
    void frame(std::string const& msg) { send(word(int(msg.size())) + msg); }
    std::string receive(int size) {
        std::string msg(size, 0);
        auto until = Clock::now() + 12s;
        for (int pos = 0; pos < size;) {
            boost::system::error_code ec;
            auto n = socket.read_some(boost::asio::buffer(&msg[pos], size - pos), ec);
            if (ec == boost::asio::error::would_block || ec == boost::asio::error::try_again) {
                CHECK(Clock::now() < until);
                std::this_thread::sleep_for(1ms);
                continue;
            }
            if (ec) {
                closed = true;
                std::cout << "wire closed " << ec.message() << std::endl;
                return {};
            }
            pos += int(n);
        }
        return msg;
    }
    std::string next() {
        for (;;) {
            auto header = receive(4);
            if (closed) return {};
            unsigned n = 0;
            for (unsigned char c : header) n = 256 * n + c;
            CHECK(n <= 65536);
            if (n) return receive(int(n));
        }
    }
    Observer(Client& client) {
        auto& state = *client.session->state;
        uint16_t port;
        {
            std::lock_guard lock(state.mutex);
            port = state.port;
        }
        CHECK(port);
        socket.connect({boost::asio::ip::address_v4::loopback(), port});
        socket.non_blocking(true);
        std::string greeting = "\x13" "BitTorrent protocol";
        greeting.append(8, 0);
        greeting[25] = 16;
        greeting[27] = 4;
        greeting.append(reinterpret_cast<char*>(client.metadata.best_hash), 20);
        greeting += "-IR2000-123456789012";
        send(greeting);
        auto reply = receive(68);
        CHECK(reply.size() == 68 && (reply[25] & 16) && (reply[27] & 4));
        frame(std::string("\x14\x00", 2) + "d1:md11:lt_donthavei7eee");
        frame(std::string(1, 15));
        frame(std::string(1, 2));
        bool unchoked = false, ext = false;
        while (!unchoked || !ext) {
            auto m = next();
            CHECK(!m.empty());
            if (m[0] == 1) unchoked = true;
            if (m[0] == 20 && m[1] == 0 && m.find("lt_donthave") != std::string::npos) ext = true;
        }
        std::cout << "wire Fast=1 lt_donthave=1 unchoked=1" << std::endl;
    }
    void miss(int piece) {
        ++sent;
        frame(std::string(1, 6) + word(piece) + word(0) + word(16384));
        while (!closed && rejects < sent) {
            auto m = next();
            if (closed) break;
            if (m[0] == 16 && m.substr(1, 4) == word(piece)) ++rejects;
            if (m[0] == 20 && m[1] == 7 && m.substr(2) == word(piece)) ++dont_have;
        }
    }
};

Bytes ms(Clock::time_point before) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - before).count();
}

Bytes pressure(Client& c) {
    auto& state = *c.session->state;
    auto start = Clock::now();
    Bytes pos = 0, longest = 0, after = 0, before_pressure = 0;
    bool evicted = false;
    while (pos < 2100 * MiB) {
        auto before = Clock::now();
        pos += read(c.main, pos);
        if (ms(before) >= 500) {
            auto snap = state.cache.snapshot();
            std::cout << "long wait at=" << pos << " ms=" << ms(before)
                      << " used=" << snap.bytes << " evicted=" << snap.evicted.count() << std::endl;
        }
        longest = std::max(longest, ms(before));
        if (pos > 1750 * MiB) after = std::max(after, ms(before));
        else if (pos > 64 * MiB) before_pressure = std::max(before_pressure, ms(before));
        if (pos % MiB) continue;
        auto snap = state.cache.snapshot();
        CHECK(snap.peak <= 2048 * MiB);
        if (!evicted && snap.first_pressure) {
            evicted = true;
            std::cout << "first reclaim projected=" << snap.first_pressure << " read=" << pos
                      << " remaining=" << snap.bytes << " part2=" << fs::exists(c.part(2)) << std::endl;
        }
        if (pos % (256 * MiB) == 0)
            std::cout << "verified=" << pos << " cache=" << snap.bytes << std::endl;
    }
    auto snap = state.cache.snapshot();
    CHECK(evicted && !fs::exists(c.part(20)) && snap.evicted[Piece{20}]);
    CHECK(snap.retained[Piece{0}] && snap.first_pressure * 10 >= snap.limit * 9);
    auto stats = c.stats();
    std::cout << "normal bytes=" << pos << " elapsed_ms=" << ms(start) << " peak=" << snap.peak
              << " evicted=" << snap.evicted.count() << " longest_ms=" << longest
              << " before_max_ms=" << before_pressure << " after1750MiB_max_ms=" << after
              << " part20=" << fs::exists(c.part(20)) << " upload_misses=" << stats.upload_misses
              << " remounts=" << stats.remounts << " peers=" << stats.num_peers << std::endl;
    std::lock_guard lock(state.mutex);
    std::cout << "normal pauses=" << state.pauses << " drops=" << state.disconnects
              << " last=" << state.last_drop << std::endl;
    CHECK(!state.pauses && !stats.remounts && !stats.paused && !state.disconnects);
    return pos;
}

void misses(Client& c, Bytes pos) {
    auto& state = *c.session->state;
    Observer observer(c);
    Bytes max_wait = 0;
    for (int n = 0; n < 103 && !observer.closed; ++n) {
        observer.miss(20);
        auto before = Clock::now();
        pos += read(c.main, pos);
        max_wait = std::max(max_wait, ms(before));
        if (n == 0) std::cout << "single miss reject=" << observer.rejects
            << " dont_have=" << observer.dont_have << " closed=" << observer.closed << std::endl;
    }
    std::this_thread::sleep_for(400ms);
    auto stats = c.stats();
    std::lock_guard lock(state.mutex);
    std::cout << "forced sent=" << observer.sent << " reject=" << observer.rejects
              << " dont_have=" << observer.dont_have << " closed=" << observer.closed
              << " upload_misses=" << stats.upload_misses << " disk_disconnects=" << state.disk_disconnects
              << " pauses=" << state.pauses << " main_progress=" << pos - 2100 * MiB
              << " max_wait_ms=" << max_wait << " reason=" << state.last_drop << std::endl;
    CHECK(!state.pauses && !stats.paused && !stats.remounts);
    CHECK(observer.closed && observer.rejects >= 100 && observer.dont_have >= 100
        && state.disk_disconnects == 1 && stats.upload_misses == 101);
}

void rewind_test(Client& c) {
    iris_lt_reader* probe;
    ok(iris_lt_reader_open(c.session, IRIS_LT_PROBE, &probe));
    uint8_t buf[32];
    uint32_t n;
    auto result = iris_lt_read(probe, 20 * length, buf, 32, 200, &n);
    iris_lt_reader_free(probe);
    CHECK(result == IRIS_LT_GONE);
    auto start = Clock::now();
    for (Bytes at = 20 * length; at < 21 * length;) at += read(c.main, at);
    auto snap = c.session->state->cache.snapshot();
    auto stats = c.stats();
    CHECK(stats.remounts == 1 && !stats.remounting && snap.retained[Piece{20}]);
    CHECK(fs::file_size(c.part(20)) == length && snap.retained[Piece{0}]);
    std::cout << "rewind verified=" << length << " remounts=" << stats.remounts
              << " elapsed_ms=" << ms(start) << std::endl;
}
}

int main() try {
    Root root;
    Seed seed(root.path, 560);
    Client c(root.path, seed, false, false);
    c.select(0);
    c.link(seed);
    auto pos = pressure(c);
    misses(c, pos);
    rewind_test(c);
    c.close();
    std::cout << "PASS pressure and cleanup" << std::endl;
    return 0;
} catch (std::exception const& e) {
    std::cerr << e.what() << std::endl;
    return 1;
}
