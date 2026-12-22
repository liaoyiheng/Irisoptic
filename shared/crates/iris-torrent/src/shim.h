#ifndef IRIS_LT_SHIM_H
#define IRIS_LT_SHIM_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

/* All pointers are borrowed for the call unless marked owned. Strings are
   UTF-8 bytes without NUL. Lengths/offsets are bytes, all times milliseconds.
   No C++ exceptions cross this boundary. Never free returned handles with free().
   Use one session per playback and one exclusive absolute cache root. */
typedef struct iris_lt_session iris_lt_session;
typedef struct iris_lt_reader iris_lt_reader;
typedef struct iris_lt_slice { const uint8_t* data; uint32_t len; } iris_lt_slice;

enum {
    IRIS_LT_OK = 0, IRIS_LT_AGAIN = 1, IRIS_LT_EOF = 2, IRIS_LT_SMALL = 3,
    IRIS_LT_GONE = 4, /* evicted probe, only a primary may initiate remount */
    IRIS_LT_INVALID = -1, IRIS_LT_CANCELLED = -2, IRIS_LT_IO = -3,
    IRIS_LT_ENGINE = -4, IRIS_LT_BUSY = -5, IRIS_LT_FULL = -6,
    IRIS_LT_METADATA = -7
};
enum { IRIS_LT_MAGNET = 1, IRIS_LT_TORRENT = 2 };
/* Internal owner protocol. PARK waits for removal and disk drain. RESUME
   starts a fresh task on that same parked owner. Only these kinds take an
   initialized in/out session pointer, retained on error. close consumes it. */
enum { IRIS_LT_PARK = 0x100, IRIS_LT_RESUME_MAGNET = 0x101, IRIS_LT_RESUME_TORRENT = 0x102 };
enum { IRIS_LT_MAIN = 0, IRIS_LT_PROBE = 1 };
enum { IRIS_LT_PAD = 1, IRIS_LT_SYMLINK = 2 };

typedef struct iris_lt_options {
    iris_lt_slice cache_root;
    iris_lt_slice source; /* magnet UTF-8 or binary .torrent (<=8 MiB) */
    const iris_lt_slice* trackers;
    uint32_t tracker_count;
    int32_t kind;
    uint64_t limit; /* 1, 2 or 4 GiB in bytes */
#ifdef IRIS_LT_QA
    /* Private matched build only. Owner retains context through close/join.
       Callback borrows a fixed numeric snapshot only during the call. */
    const void* qa_context;
    void (*qa_observe)(const void*, const uint32_t*, uint32_t);
#endif
} iris_lt_options;

typedef struct iris_lt_metadata {
    uint64_t total_size;
    int32_t file_count; /* includes pad files, indices are stable */
    int32_t piece_length;
    uint8_t best_hash[20]; /* v2 truncated to 20 bytes if present */
} iris_lt_metadata;

typedef struct iris_lt_file {
    uint64_t size;
    uint64_t offset;
    uint32_t flags;
    uint32_t path_len;
} iris_lt_file;

typedef struct iris_lt_stats {
    uint64_t cursor, buffered_bytes, cache_bytes, cache_limit_bytes;
    uint64_t file_size, file_downloaded, download_bps, upload_bps;
    int32_t num_peers, list_peers, paused, remounting;
    uint32_t remounts, evicted_pieces, upload_misses, dht_io_errors;
} iris_lt_stats;

/* open copies all inputs and returns an owned session. Poll metadata until OK.
   No background calls into Rust. Paths are display data, not disk destinations.
   get_file fills info even on SMALL. Retry with path_len bytes, no trailing NUL. */
int32_t iris_lt_open(const iris_lt_options* options, iris_lt_session** out);
/* Isolated integration harness. No discovery, web seeds or persistence.
   Only numeric 127.0.0.1 HTTP announce endpoints in fixture input are allowed. */
int32_t iris_lt_open_local(const iris_lt_options* options, iris_lt_session** out);
int32_t iris_lt_get_metadata(iris_lt_session*, iris_lt_metadata* out);
int32_t iris_lt_get_file(iris_lt_session*, int32_t index, iris_lt_file* info,
    uint8_t* path, uint32_t capacity);
int32_t iris_lt_select(iris_lt_session*, int32_t index);
int32_t iris_lt_set_limit(iris_lt_session*, uint64_t bytes);
int32_t iris_lt_get_stats(iris_lt_session*, iris_lt_stats* out);

/* New MAIN supersedes the previous MAIN. Up to 8 PROBE readers can coexist.
   PROBE never changes the main cursor. Free it when the Range is abandoned.
   One owned reader per Range. One concurrent read per reader. Different readers
   may read concurrently. Offset is relative to selected file. Timeout 0 polls.
   OK returns 1..min(capacity,65536) bytes. AGAIN means retry at same offset.
   cancel_read is permanent for this reader only, safe during a blocked read. */
int32_t iris_lt_reader_open(iris_lt_session*, int32_t role, iris_lt_reader** out);
int32_t iris_lt_read(iris_lt_reader*, uint64_t offset, uint8_t* buffer,
    uint32_t capacity, uint32_t timeout_ms, uint32_t* written);
void iris_lt_cancel_read(iris_lt_reader*);
void iris_lt_reader_free(iris_lt_reader*);

/* cancel is session-wide and thread safe. close consumes the session, waits
   for disk jobs, deletes only its own files and reports cleanup errors.
   Readers may outlive close and must still be freed. No other calls on a
   pointer during/after its own close/free. Never reuse an old session handle.
   On abnormal host exit the next launch must sweep stale directories under the
   host's exclusive cache root before opening a new session. */
void iris_lt_cancel(iris_lt_session*);
int32_t iris_lt_close(iris_lt_session*);
#ifdef __cplusplus
}
#endif
#endif
