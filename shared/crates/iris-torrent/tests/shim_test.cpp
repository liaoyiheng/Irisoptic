#include "shim_test.hpp"
#include <future>

using namespace test;

static void windows() {
    RingSnapshot bits;
    bits.retained.resize(100, false);
    bits.evicted.resize(100, false);
    Window w{37, 99 * MiB, 0, int(MiB)};
    auto plan = schedule(w, {}, bits);
    CHECK(plan.at(Piece{0}) == 50 && plan.at(Piece{95}) == 120);
    CHECK(!plan.count(Piece{80}));
    w.cursor = 17 * MiB;
    plan = schedule(w, {93 * MiB}, bits);
    CHECK(!plan.count(Piece{0}) && !plan.count(Piece{95}));
    CHECK(plan.count(Piece{17}) && plan.count(Piece{93}) && !plan.count(Piece{81}));
    bits.retained.set_bit(Piece{17});
    CHECK(!schedule(w, {}, bits).count(Piece{17}));
    w = {37, 7 * 16384 - 68, 0, 32768};
    bits.retained.set_bit(Piece{0});
    bits.retained.set_bit(Piece{2});
    std::vector<lt::partial_piece_info> queue(3);
    lt::block_info blocks[2]{};
    blocks[0].block_size = 16384;
    blocks[0].state = lt::block_info::writing;
    blocks[1].block_size = 16384;
    blocks[1].state = lt::block_info::requested;
    for (int i = 0; i < 3; ++i) {
        queue[i].piece_index = Piece{i == 0 ? 3 : 1};
        queue[i].blocks_in_piece = 2;
        queue[i].blocks = blocks;
    }
    CHECK(buffered(w, bits, queue) == 32768 - 37 + 16384);
    w.cursor = 32768;
    blocks[1].state = lt::block_info::finished;
    CHECK(buffered(w, bits, queue) == 32768 - 37);
    bits.retained.set_bit(Piece{1});
    CHECK(buffered(w, bits, queue) == w.size - w.cursor);
    std::cout << "PASS window, unaligned frontier, gap, duplicate and EOF" << std::endl;
}

static void invalid(fs::path const& root) {
    auto path = root.u8string();
    std::string bad = "not a torrent";
    iris_lt_session* h = nullptr;
    iris_lt_options opts{bytes(path), bytes(bad), nullptr, 0, IRIS_LT_TORRENT, 1024 * MiB};
    CHECK(iris_lt_open(&opts, &h) == IRIS_LT_METADATA && !h);
    opts.kind = IRIS_LT_MAGNET;
    CHECK(iris_lt_open(&opts, &h) == IRIS_LT_METADATA && !h);
    opts.limit = 123;
    CHECK(iris_lt_open(&opts, &h) == IRIS_LT_INVALID);
    std::cout << "PASS invalid inputs" << std::endl;
}

static void cancellation(fs::path const& root, Seed const& seed) {
    Client c(root, seed, false, false);
    CHECK(c.metadata.file_count == 2);
    iris_lt_file info;
    CHECK(iris_lt_get_file(c.session, 1, &info, nullptr, 0) == IRIS_LT_SMALL);
    std::vector<uint8_t> name(info.path_len);
    ok(iris_lt_get_file(c.session, 1, &info, name.data(), uint32_t(name.size())));
    CHECK(info.offset == 37 && std::string(name.begin(), name.end()).find("movie.mkv") != std::string::npos);
    CHECK(iris_lt_select(c.session, 2) == IRIS_LT_INVALID);
    c.select(1);
    CHECK(iris_lt_select(c.session, 0) == IRIS_LT_BUSY);
    ok(iris_lt_set_limit(c.session, 1024 * MiB));
    CHECK(iris_lt_set_limit(c.session, 1) == IRIS_LT_INVALID);
    iris_lt_reader* probe;
    ok(iris_lt_reader_open(c.session, IRIS_LT_PROBE, &probe));
    auto wait = [](iris_lt_reader* reader, int offset) {
        uint32_t n;
        uint8_t buf[32];
        return iris_lt_read(reader, offset, buf, sizeof buf, 3000, &n);
    };
    auto main = std::async(std::launch::async, wait, c.main, 150);
    auto small = std::async(std::launch::async, wait, probe, 3000000);
    until([&] { return c.stats().cursor == 150; });
    iris_lt_cancel_read(probe);
    CHECK(small.get() == IRIS_LT_CANCELLED && main.wait_for(1ms) == std::future_status::timeout);
    iris_lt_reader_free(probe);
    iris_lt_cancel(c.session);
    CHECK(main.get() == IRIS_LT_CANCELLED);
    c.close();
    std::cout << "PASS ABI file list, main/probe cancellation and close" << std::endl;
}

static void transfer(fs::path const& root, Seed const& seed) {
    Client c(root, seed, true, true);
    c.select(1);
    CHECK(read(c.main, 0, 37) == 65536);
    CHECK(read(c.main, length - 50, 37) == 13);
    iris_lt_reader* probe;
    ok(iris_lt_reader_open(c.session, IRIS_LT_PROBE, &probe));
    auto short_range = std::async(std::launch::async, [&] {
        return read(probe, c.metadata.total_size - 47, 37);
    });
    CHECK(read(c.main, length - 50, 37) == 13);
    CHECK(short_range.get() == 10);
    iris_lt_reader_free(probe);
    until([&] { return c.stats().cursor == length - 37; });
    uint32_t n;
    uint8_t buf[32];
    CHECK(iris_lt_read(c.main, c.metadata.total_size - 37, buf, 32, 1, &n) == IRIS_LT_EOF);
    CHECK(fs::file_size(c.part(0)) == length);
    // Remove only our own verified file; this is not an intentional eviction.
    CHECK(fs::remove(c.part(0)));
    CHECK(iris_lt_read(c.main, 0, buf, 32, 1000, &n) == IRIS_LT_IO);
    iris_lt_stats stats;
    CHECK(iris_lt_get_stats(c.session, &stats) == IRIS_LT_IO);
    c.close();
    std::cout << "PASS magnet metadata, loopback peer, direct read, external ENOENT -> ABI IO" << std::endl;
}

static void write_failure(fs::path const& root, Seed const& seed) {
    Client c(root, seed, false, false);
    auto dir = c.part(0).parent_path();
    CHECK(fs::create_directories(dir));
    std::ofstream(dir / "owner").put('x');
    c.select(1);
    c.link(seed);
    uint8_t buf[32];
    uint32_t n;
    CHECK(iris_lt_read(c.main, 0, buf, 32, 15000, &n) == IRIS_LT_IO);
    ok(iris_lt_close(std::exchange(c.session, nullptr)));
    CHECK(fs::file_size(dir / "owner") == 1);
    std::cout << "PASS foreign directory preserved, write fault -> ABI IO" << std::endl;
}

int main() try {
    Root root;
    windows();
    invalid(root.path);
    Seed seed(root.path, 6, 37);
    cancellation(root.path, seed);
    transfer(root.path, seed);
    write_failure(root.path, seed);
    return 0;
} catch (std::exception const& e) {
    std::cerr << e.what() << std::endl;
    return 1;
}
