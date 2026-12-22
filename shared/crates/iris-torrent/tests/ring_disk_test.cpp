#include "ring_disk.hpp"
#include <libtorrent/alert_types.hpp>
#include <libtorrent/create_torrent.hpp>
#include <libtorrent/hasher.hpp>
#include <libtorrent/performance_counters.hpp>
#include <libtorrent/session.hpp>
#include <libtorrent/version.hpp>
#include <iostream>
#include <thread>

using namespace iris::torrent;
namespace fs = std::filesystem;
using P = lt::piece_index_t;
using F = lt::file_index_t;
using Error = lt::storage_error;
using namespace std::chrono_literals;
constexpr int block = lt::default_block_size;
constexpr int mib = 1024 * 1024;
#define CHECK(cond) do { if (!(cond)) throw std::runtime_error(std::string(#cond) + " at line " + std::to_string(__LINE__)); } while (false)

template<class Fn> void expect(std::errc code, Fn fn) {
    try { fn(); } catch (std::system_error const& e) {
        CHECK(e.code() == code);
        return;
    }
    throw std::runtime_error("expected error");
}

struct Fixture {
    lt::io_context io;
    lt::settings_pack settings;
    lt::counters stats;
    std::unique_ptr<lt::disk_interface> disk;
    lt::storage_holder id;

    Fixture(RingCache& cache, lt::file_storage const& layout, lt::sha1_hash key = {})
        : disk(cache.factory()(io, settings, stats)) {
        lt::add_torrent_params params;
        id = disk->new_torrent({layout, nullptr, params.save_path,
            lt::storage_mode_sparse, {}, key}, {});
    }

    void drain() {
        io.restart();
        CHECK(io.run() > 0);
    }
};

void hashes(fs::path const& root) {
    RingCache cache(root, 2);
    cache.capacity(4);
    CHECK(cache.snapshot().limit == 4096LL * mib);
    expect(std::errc::invalid_argument, [&] { cache.capacity(3); });
    lt::file_storage files;
    files.add_file("root/a", block + 13);
    files.add_file("root/pad", block * 2 - 13, lt::file_storage::flag_pad_file);
    files.add_file("root/b", block);
    files.set_piece_length(block * 4);
    files.set_num_pieces(1);
    Fixture f(cache, files);
    P const p{0};
    std::vector<char> payload(4 * block, 0);
    std::fill_n(payload.begin(), block + 13, 'A');
    std::fill_n(payload.begin() + 3 * block, block, 'B');
    int calls = 0;
    auto write = [&](int offset, int n) {
        f.disk->async_write(f.id, {p, offset, n}, payload.data() + offset, {},
            [&](Error const& e) { CHECK(!e); ++calls; });
    };
    write(block, 13);
    f.disk->async_read(f.id, {p, 0, 1}, [&](auto, Error const& e) {
        CHECK(e.ec == boost::system::errc::no_such_file_or_directory);
        ++calls;
    });
    f.drain();
    CHECK(cache.snapshot().bytes == block + 13);
    write(0, block);
    write(block * 3, block);
    lt::sha256_hash hashes[2];
    f.disk->async_hash(f.id, p, hashes, lt::disk_interface::v1_hash,
        [&](P, auto digest, Error const& e) {
            CHECK(!e && digest == lt::hasher(payload).final());
            CHECK(hashes[0] == lt::hasher256(payload.data(), block).final());
            CHECK(hashes[1] == lt::hasher256(payload.data() + block, 13).final());
            ++calls;
        });
    f.disk->async_hash2(f.id, p, block, {}, [&](P, auto digest, Error const& e) {
        CHECK(!e && digest == hashes[1]);
        ++calls;
    });
    f.disk->async_read(f.id, {p, block - 3, 32}, [&](auto data, Error const& e) {
        CHECK(!e && std::equal(data.data(), data.data() + 32, payload.data() + block - 3));
        ++calls;
    });
    CHECK(calls == 2);
    f.drain();
    CHECK(calls == 7);
    CHECK(!cache.snapshot().retained[p]);
    expect(std::errc::resource_unavailable_try_again, [&] { cache.read(F{0}, 0, payload); });
    cache.cancel();
    f.disk->async_hash2(f.id, p, 0, {}, [&](P, auto, Error const& e) {
        CHECK(e.ec == boost::asio::error::operation_aborted);
        ++calls;
    });
    write(0, block);
    f.disk->abort(false);
    f.disk->abort(true);
    f.drain();
    CHECK(calls == 9);
    expect(std::errc::operation_canceled, [&] { cache.read(F{0}, 0, payload); });
    cache.erase();
    CHECK(cache.snapshot().bytes == 0);
    std::cout << "PASS sparse ranges, v1 + v2, pad, cross-block, abort/drain\n";
}

template<class Alert> void wait_for(lt::session& session, std::chrono::seconds timeout = 10s) {
    auto const deadline = std::chrono::steady_clock::now() + timeout;
    while (std::chrono::steady_clock::now() < deadline) {
        session.wait_for_alert(100ms);
        std::vector<lt::alert*> alerts;
        session.pop_alerts(&alerts);
        for (auto* a : alerts) {
            if (lt::alert_cast<Alert>(a)) return;
            if (lt::alert_cast<lt::torrent_error_alert>(a)
                || lt::alert_cast<lt::file_error_alert>(a)
                || lt::alert_cast<lt::torrent_delete_failed_alert>(a))
                throw std::runtime_error(a->message());
        }
    }
    throw std::runtime_error(std::string("alert timeout ") + typeid(Alert).name());
}

lt::session_params offline(RingCache& cache) {
    lt::session_params params;
    using S = lt::settings_pack;
    for (int option : {S::enable_dht, S::enable_lsd, S::enable_upnp, S::enable_natpmp})
        params.settings.set_bool(option, false);
    params.settings.set_str(S::listen_interfaces, "");
    params.settings.set_str(S::dht_bootstrap_nodes, "");
    params.settings.set_int(S::alert_mask, int(lt::alert_category::status
        | lt::alert_category::error | lt::alert_category::storage | lt::alert_category::piece_progress));
    params.disk_io_constructor = cache.factory();
    return params;
}

void pressure(RingCache& cache, lt::torrent_info const& ti) {
    Fixture f(cache, ti.files(), ti.info_hashes().get_best());
    // Grow real file extents without synthesizing a single verified bit.
    std::vector<char> block_data(block, 'Z');
    int writes = 0;
    auto fill = [&](int first, int last) {
        for (int i = first; i <= last; ++i) {
            f.disk->async_write(f.id, {P{i}, mib - block, block}, block_data.data(), {},
                [&](Error const& e) { CHECK(!e); ++writes; });
        }
        f.drain();
    };
    fill(200, 1115);
    CHECK(writes == 916 && cache.snapshot().bytes == 921LL * mib);
    int reads = 0;
    f.disk->async_read(f.id, {P{9}, 0, block}, [&](auto data, Error const& e) {
        CHECK(!e && data.data()[0] == 'a');
        ++reads;
    });
    // Wait for disk write without consuming the posted read completion.
    f.disk->async_write(f.id, {P{1116}, mib - block, block}, block_data.data(), {},
        [&](Error const& e) { CHECK(!e); ++writes; });
    auto const deadline = std::chrono::steady_clock::now() + 10s;
    while (cache.snapshot().bytes != 922LL * mib) {
        CHECK(std::chrono::steady_clock::now() < deadline);
        std::this_thread::sleep_for(1ms);
    }
    CHECK(cache.snapshot().retained[P{9}]);
    f.drain();
    CHECK(reads == 1 && writes == 917);
    cache.cursor(F{1}, 100 * mib - 37);
    auto bits = cache.snapshot();
    CHECK(bits.bytes == 921LL * mib && bits.evicted[P{9}] && !bits.retained[P{9}]);
    CHECK(bits.retained[P{0}] && bits.retained[P{8}] && bits.retained[P{36}]
        && bits.retained[P{1199}]);
    expect(std::errc::no_such_file_or_directory, [&] {
        cache.read(F{1}, 9 * mib - 37, block_data);
    });
    std::cout << "PASS 1 GiB pressure, pinned read, eviction, file-relative head/window\n";
}

void hard_limit(RingCache& cache, lt::torrent_info const& ti) {
    Fixture f(cache, ti.files(), ti.info_hashes().get_best());
    std::vector<char> data(block, 'x');
    int completed = 0;
    for (int i = 0; i <= 103; ++i) {
        f.disk->async_write(f.id, {P{80 + i}, mib - block, block}, data.data(), {},
            [&, i](Error const& e) {
                if (i < 103) CHECK(!e);
                else CHECK(e.ec == boost::system::errc::no_space_on_device);
                ++completed;
            });
    }
    f.drain();
    CHECK(completed == 104 && cache.snapshot().bytes == 1024LL * mib);
    CHECK(cache.snapshot().retained[P{1199}]);
    cache.capacity(2);
    std::cout << "PASS protected tail, ENOSPC at hard cap, live capacity change\n";
}

void session_test(fs::path const& root) {
    RingCache cache(root, 1);
    lt::file_storage layout;
    layout.add_file("root/a", 37);
    layout.add_file("root/b", 1200LL * mib - 37);
    lt::create_torrent builder(layout, mib, lt::create_torrent::v1_only);
    std::vector<char> data(mib, 'a');
    for (int i = 0; i < mib; ++i) data[i] = char('a' + i % 23);
    auto const hash = lt::hasher(data).final();
    for (int i = 0; i < 1200; ++i) builder.set_hash(P{i}, hash);
    lt::add_torrent_params params;
    params.ti = std::make_shared<lt::torrent_info>(builder.generate_buf(), lt::from_span);
    params.save_path = root.u8string();
    params.flags &= ~(lt::torrent_flags::paused | lt::torrent_flags::auto_managed);
    lt::session session(offline(cache));
    auto handle = session.add_torrent(params);
    wait_for<lt::torrent_checked_alert>(session);
    cache.cursor(F{1}, 100 * mib - 37);
    for (int i : {0, 8, 9, 36, 1199}) {
        handle.add_piece(P{i}, data);
        wait_for<lt::piece_finished_alert>(session);
        CHECK(cache.confirm(handle, P{i}));
    }
    std::vector<char> out(100000);
    CHECK(cache.read(F{0}, 31, out) == 6 && out[5] == data[36]);
    CHECK(cache.read(F{1}, 0, out) == 65536 && std::equal(out.begin(), out.begin()+65536, data.begin()+37));
    CHECK(cache.read(F{1}, mib - 39, out) == 2);
    CHECK(cache.read(F{1}, 1200LL * mib - 37, out) == 0);
    session.remove_torrent(handle);
    wait_for<lt::torrent_removed_alert>(session);
    pressure(cache, *params.ti);
    hard_limit(cache, *params.ti);
    {
        Fixture f(cache, params.ti->files(), params.ti->info_hashes().get_best());
        bool missing = false;
        f.disk->async_read(f.id, {P{9}, 0, block}, [&](auto data, Error const& e) {
            missing = !data.data() && e.ec == boost::system::errc::no_such_file_or_directory
                && e.file() == F{1};
        });
        f.drain();
        CHECK(missing);
    }
    cache.cursor(F{1}, 9 * mib - 37);
    params.have_pieces = cache.snapshot().retained;
    handle = session.add_torrent(params);
    wait_for<lt::torrent_checked_alert>(session);
    CHECK(handle.have_piece(P{8}) && !handle.have_piece(P{9}));
    handle.add_piece(P{9}, std::vector<char>(mib, 'x'));
    wait_for<lt::hash_failed_alert>(session);
    CHECK(!cache.confirm(handle, P{9}) && !cache.snapshot().retained[P{9}]);
    expect(std::errc::no_such_file_or_directory, [&] { cache.read(F{1}, 9 * mib - 37, out); });
    handle.flush_cache();
    wait_for<lt::cache_flushed_alert>(session);
    handle.add_piece(P{9}, data);
    wait_for<lt::piece_finished_alert>(session);
    CHECK(cache.confirm(handle, P{9}) && !cache.snapshot().evicted[P{9}]);
    session.remove_torrent(handle, lt::session_handle::delete_files);
    // This fixture removes over 1000 files. Check the alert and empty
    // directory independently of the volume's directory update latency.
    wait_for<lt::torrent_deleted_alert>(session, 60s);
    CHECK(cache.snapshot().bytes == 0 && fs::is_empty(root / "torrent"));
    std::cout << "PASS session, validated read, ENOENT, retained remount, bad hash, redownload, delete\n";
}

void v2_session(fs::path const& root) {
    RingCache cache(root, 1);
    std::vector<char> data(block - 7, 'v');
    lt::file_storage layout;
    layout.add_file("short.bin", data.size());
    lt::create_torrent builder(layout, block, lt::create_torrent::v2_only);
    builder.set_hash2(F{0}, P::diff_type{0}, lt::hasher256(data).final());
    lt::add_torrent_params params;
    params.ti = std::make_shared<lt::torrent_info>(builder.generate_buf(), lt::from_span);
    params.save_path = root.u8string();
    params.flags &= ~(lt::torrent_flags::paused | lt::torrent_flags::auto_managed);
    {
        lt::session session(offline(cache));
        auto handle = session.add_torrent(params);
        wait_for<lt::torrent_checked_alert>(session);
        auto piece = data;
        piece.resize(params.ti->piece_size(P{0}), 0);
        CHECK(piece.size() == block);
        handle.add_piece(P{0}, piece);
        wait_for<lt::piece_finished_alert>(session);
        CHECK(cache.confirm(handle, P{0}));
        std::vector<char> out(data.size());
        CHECK(cache.read(F{0}, 0, out) == block - 7 && out == data);
    }
    CHECK(cache.snapshot().bytes == params.ti->piece_size(P{0}));
    cache.erase();
    CHECK(fs::is_empty(root / "torrent"));
    std::cout << "PASS pure v2 session, short final block, explicit exit cleanup\n";
}

int main() try {
    std::cout << "libtorrent " << lt::version() << std::endl;
    auto root = fs::temp_directory_path() / ("iris-ring-" +
        std::to_string(std::chrono::steady_clock::now().time_since_epoch().count()));
    CHECK(fs::create_directory(root));
    hashes(root);
    v2_session(root);
    session_test(root);
    CHECK(fs::remove(root / "torrent") && fs::remove(root));
    return 0;
} catch (std::exception const& e) {
    std::cerr << e.what() << '\n';
    return 1;
}
