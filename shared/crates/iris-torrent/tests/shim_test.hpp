#pragma once
#ifndef IRIS_LT_LOOPBACK
#error Compile every translation unit of these tests with IRIS_LT_LOOPBACK
#endif
#include "shim_internal.hpp"
#include <libtorrent/create_torrent.hpp>
#include <libtorrent/hasher.hpp>
#include <libtorrent/magnet_uri.hpp>
#include <libtorrent/torrent_status.hpp>
#include <fstream>
#include <iostream>
#include <sstream>

namespace test {
using namespace iris::torrent;
using namespace std::chrono_literals;
inline void check(bool valid, std::string const& what, int line) {
    if (!valid) throw std::runtime_error(what + " at line " + std::to_string(line));
}
#define CHECK(x) test::check(bool(x), #x, __LINE__)
inline void ok(int result) {
    if (result) throw std::runtime_error("unexpected ABI result " + std::to_string(result));
}

template<class F> void until(F predicate, int seconds = 15) {
    auto const end = Clock::now() + std::chrono::seconds(seconds);
    while (!predicate()) {
        if (Clock::now() > end) throw std::runtime_error("timeout");
        std::this_thread::sleep_for(10ms);
    }
}

template<class T> iris_lt_slice bytes(T const& input) {
    return {reinterpret_cast<uint8_t const*>(input.data()), uint32_t(input.size())};
}

struct Root {
    fs::path path;
    Root() {
        auto const temp = fs::temp_directory_path();
#ifdef _WIN32
        CHECK(temp.root_name() == "D:" || temp.root_name() == "d:");
#endif
        auto free = fs::space(temp).available;
        std::cout << "temp=" << temp.u8string() << " available=" << free << std::endl;
        CHECK(free > 10 * 1024 * MiB);
        path = temp / ("iris-abi-" + std::to_string(Clock::now().time_since_epoch().count()));
        CHECK(fs::create_directory(path));
    }
    ~Root() {
        std::error_code ec;
        fs::remove_all(path, ec);
        if (ec) std::cerr << "cleanup " << ec.message() << std::endl;
    }
};

constexpr int length = 4 * int(MiB);
inline char pattern(Bytes offset) {
    return char(((offset / length) * 79 + (offset % length) * 23 + (offset >> 12)) % 251);
}

struct Seed {
    std::vector<char> torrent;
    std::shared_ptr<lt::torrent_info> info;
    std::unique_ptr<lt::session> session;
    lt::torrent_handle handle;
    uint16_t port = 0;

    Seed(fs::path const& root, int pieces, int prefix = 0) {
        auto const base = root / "source";
        fs::create_directories(base / "media");
        lt::file_storage files;
        if (prefix) files.add_file("media/prefix.txt", prefix);
        files.add_file("media/movie.mkv", Bytes(length) * pieces - prefix);
        lt::create_torrent builder(files, length, lt::create_torrent::v1_only);
        std::ofstream movie(base / "media/movie.mkv", std::ios::binary);
        std::vector<char> buf(length);
        for (int p = 0; p < pieces; ++p) {
            for (int j = 0; j < length; ++j) buf[j] = pattern(Bytes(p) * length + j);
            builder.set_hash(Piece{p}, lt::hasher(buf).final());
            auto const n = p == 0 ? prefix : 0;
            if (n) std::ofstream(base / "media/prefix.txt", std::ios::binary).write(buf.data(), n);
            movie.write(buf.data() + n, length - n);
        }
        movie.close();
        CHECK(movie);
        torrent = builder.generate_buf();
        info = std::make_shared<lt::torrent_info>(torrent, lt::from_span);
        uint32_t warnings = 0;
        RingCache unused(base, 1);
        auto params = configure(unused, {}, warnings);
        params.disk_io_constructor = lt::default_disk_io_constructor;
        params.settings.set_int(lt::settings_pack::upload_rate_limit, 0);
        session = std::make_unique<lt::session>(std::move(params));
        lt::add_torrent_params item;
        item.ti = info;
        item.save_path = base.u8string();
        item.flags &= ~(lt::torrent_flags::paused | lt::torrent_flags::auto_managed);
        item.flags |= lt::torrent_flags::seed_mode | lt::torrent_flags::disable_pex;
        handle = session->add_torrent(item);
        until([&] { port = session->listen_port(); return port && handle.status().is_seeding; });
        std::cout << "loopback seed " << port << " size=" << info->total_size() << std::endl;
    }
};

struct Client {
    iris_lt_session* session = nullptr;
    iris_lt_reader* main = nullptr;
    iris_lt_metadata metadata{};
    fs::path root;
    Client(fs::path const& dir, Seed const& seed, bool magnet, bool connect) : root(dir / "cache") {
        auto path = root.u8string();
        auto uri = lt::make_magnet_uri(*seed.info);
        std::string local = "http://127.0.0.1:1/announce";
        auto tracker = bytes(local);
        iris_lt_options options{bytes(path), magnet ? bytes(uri) : bytes(seed.torrent),
            &tracker, 1, magnet ? IRIS_LT_MAGNET : IRIS_LT_TORRENT, 2048 * MiB};
        ok(iris_lt_open(&options, &session));
        try {
            if (connect) link(seed);
            until([&] {
                auto e = iris_lt_get_metadata(session, &metadata);
                if (e == IRIS_LT_AGAIN) return false;
                ok(e);
                return true;
            });
        } catch (...) {
            iris_lt_close(session);
            throw;
        }
    }
    void link(Seed const& seed) {
        lt::torrent_handle h;
        until([&] {
            std::lock_guard lock(session->state->mutex);
            h = session->state->test_handle;
            return h.is_valid();
        });
        h.connect_peer({lt::make_address("127.0.0.1"), seed.port});
    }
    void select(int index) {
        ok(iris_lt_select(session, index));
        ok(iris_lt_reader_open(session, IRIS_LT_MAIN, &main));
    }
    iris_lt_stats stats() const {
        iris_lt_stats stats{};
        ok(iris_lt_get_stats(session, &stats));
        return stats;
    }
    fs::path part(int index) {
        std::ostringstream hash, name;
        hash << lt::sha1_hash(reinterpret_cast<char const*>(metadata.best_hash));
        name << std::hex << index << ".part";
        return root / "torrent" / hash.str() / name.str();
    }
    void close() {
        iris_lt_reader_free(main);
        main = nullptr;
        ok(iris_lt_close(std::exchange(session, nullptr)));
        CHECK(!fs::exists(root / "torrent") || fs::is_empty(root / "torrent"));
    }
    ~Client() {
        iris_lt_reader_free(main);
        if (session) iris_lt_close(session);
    }
};

inline uint32_t read(iris_lt_reader* reader, Bytes at, Bytes prefix = 0) {
    uint8_t buf[65536];
    uint32_t n = 0;
    int e = iris_lt_read(reader, at, buf, sizeof buf, 30000, &n);
    if (e) std::cerr << "at " << at << " rc=" << e << std::endl;
    ok(e);
    CHECK(n && n <= sizeof buf);
    for (uint32_t j = 0; j < n; ++j)
        if (buf[j] != uint8_t(pattern(prefix + at + j))) throw std::runtime_error("data mismatch");
    return n;
}
}
