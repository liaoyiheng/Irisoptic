#include "shim_internal.hpp"
#include <algorithm>

namespace iris::torrent {
Plan schedule(Window w, std::vector<Bytes> const& probes, RingSnapshot const& snapshot) {
    Plan plan;
    auto range = [&](Bytes first, Bytes end, int ms, int slots) {
        if (first >= end) return;
        for (auto p = w.at(first); p <= w.at(end - 1) && slots; ++p) {
            if (snapshot.retained[p]) continue;
            auto [it, added] = plan.emplace(p, ms);
            if (!added) it->second = std::min(ms, it->second);
            else --slots;
            ms += 25;
        }
    };
    // Limit outstanding deadlines even for torrents with 16 KiB pieces.
    // As pieces verify, slide each batch within the same byte window.
    auto length = std::max<Bytes>(64 * MiB, 4LL * w.length);
    range(w.cursor, std::min<Bytes>(w.size, w.cursor + length), 50, 32);
    if (w.cursor <= 16 * MiB) {
        range(0, std::min(w.size, 8 * MiB), 50, 4);
        range(std::max<Bytes>(0, w.size - 4 * MiB), w.size, 120, 4);
    }
    for (auto offset : probes) {
        if (offset >= 0 && offset < w.size && !snapshot.evicted[w.at(offset)])
            range(offset, offset + 1, 150, 1);
    }
    return plan;
}

Bytes buffered(Window w, RingSnapshot const& snapshot,
               std::vector<lt::partial_piece_info> const& queue) {
    Bytes const begin = w.base + w.cursor;
    Bytes pos = begin;
    while (pos < w.end() && snapshot.retained[Piece{int(pos / w.length)}])
        pos = std::min(w.end(), (pos / w.length + 1) * w.length);
    if (pos >= w.end()) return pos - begin;

    Piece const frontier{int(pos / w.length)};
    Bytes const base = pos / w.length * w.length;
    Bytes const limit = std::min(w.end(), base + w.length);
    // Each block belongs to one queue entry. Never count a later piece or
    // requested-only bytes, and never expose this estimate as readable data.
    int constexpr unit = lt::default_block_size;
    Bytes result = pos - begin;
    for (auto const& piece : queue) {
        if (piece.piece_index != frontier) continue;
        for (int i = 0; i < piece.blocks_in_piece; ++i) {
            auto const& block = piece.blocks[i];
            if (block.state != lt::block_info::writing && block.state != lt::block_info::finished)
                continue;
            Bytes const start = base + Bytes(i) * unit;
            Bytes const end = start + std::min<int>(unit, block.block_size);
            result += std::max<Bytes>(0, std::min(end, limit) - std::max(pos, start));
        }
        break;
    }
    return result;
}
}
