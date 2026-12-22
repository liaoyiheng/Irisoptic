use super::{ErrorCode, IrisError, Result, cancelled, failure, storage};
use std::{ffi::c_void, path::Path, ptr};

#[repr(C)]
struct Slice {
    data: *const u8,
    len: u32,
}

impl Slice {
    fn new(value: &[u8]) -> Self {
        Self {
            data: value.as_ptr(),
            len: value.len().try_into().expect("bounded input"),
        }
    }
}

#[repr(C)]
struct Options {
    cache_root: Slice,
    source: Slice,
    trackers: *const Slice,
    tracker_count: u32,
    kind: i32,
    limit: u64,
    #[cfg(feature = "qa-observe")]
    context: *const c_void,
    #[cfg(feature = "qa-observe")]
    observe: Option<unsafe extern "C" fn(*const c_void, *const u32, u32)>,
}

#[derive(Default)]
#[repr(C)]
struct Metadata {
    total_size: u64,
    file_count: i32,
    piece_length: i32,
    best_hash: [u8; 20],
}

#[derive(Default)]
#[repr(C)]
struct File {
    size: u64,
    offset: u64,
    flags: u32,
    path_len: u32,
}

#[derive(Default)]
#[repr(C)]
pub(super) struct Stats {
    pub cursor: u64,
    pub buffered_bytes: u64,
    pub cache_bytes: u64,
    pub cache_limit_bytes: u64,
    pub file_size: u64,
    pub file_downloaded: u64,
    pub download_bps: u64,
    pub upload_bps: u64,
    pub num_peers: i32,
    pub list_peers: i32,
    paused: i32,
    remounting: i32,
    remounts: u32,
    evicted_pieces: u32,
    upload_misses: u32,
    dht_io_errors: u32,
}

type Handle = *mut c_void;
unsafe extern "C" {
    fn iris_lt_open(options: *const Options, out: *mut Handle) -> i32;
    fn iris_lt_open_local(options: *const Options, out: *mut Handle) -> i32;
    fn iris_lt_get_metadata(session: Handle, out: *mut Metadata) -> i32;
    fn iris_lt_get_file(
        session: Handle,
        index: i32,
        out: *mut File,
        path: *mut u8,
        cap: u32,
    ) -> i32;
    fn iris_lt_select(session: Handle, index: i32) -> i32;
    fn iris_lt_set_limit(session: Handle, limit: u64) -> i32;
    fn iris_lt_get_stats(session: Handle, out: *mut Stats) -> i32;
    fn iris_lt_reader_open(session: Handle, role: i32, out: *mut Handle) -> i32;
    fn iris_lt_read(
        reader: Handle,
        offset: u64,
        buf: *mut u8,
        cap: u32,
        timeout: u32,
        n: *mut u32,
    ) -> i32;
    fn iris_lt_cancel_read(reader: Handle);
    fn iris_lt_reader_free(reader: Handle);
    fn iris_lt_cancel(session: Handle);
    fn iris_lt_close(session: Handle) -> i32;
}

const AGAIN: i32 = 1;
const EOF: i32 = 2;
const SMALL: i32 = 3;
const GONE: i32 = 4;

fn check(code: i32) -> Result<()> {
    Err(match code {
        0 => return Ok(()),
        GONE => IrisError::new(ErrorCode::UpstreamOffline, "Torrent probe evicted"),
        -1 => IrisError::invalid_input("Invalid torrent file"),
        -2 => cancelled(),
        -3 => storage(),
        -6 => IrisError::new(ErrorCode::Storage, "Torrent cache full"),
        -7 => IrisError::new(
            ErrorCode::PlaybackUnsupported,
            "Cannot resolve torrent metadata",
        ),
        _ => failure(),
    })
}

// Only parked owners cross threads. PARK drains all task callbacks, including
// QA, before ownership can pass to the next request under the directory lease.
pub(super) struct Parked(Handle);
// SAFETY: unique owner, no concurrent FFI calls, native driver waits for resume.
unsafe impl Send for Parked {}

impl Parked {
    pub fn close(mut self) -> Result<()> {
        let raw = std::mem::replace(&mut self.0, ptr::null_mut());
        // SAFETY: close consumes the parked owner and joins the native driver.
        check(unsafe { iris_lt_close(raw) })
    }
}

impl Drop for Parked {
    fn drop(&mut self) {
        if !self.0.is_null() {
            // SAFETY: still uniquely owned after a failed resume or engine drop.
            unsafe { iris_lt_close(self.0) };
        }
    }
}

const PARK: i32 = 0x100;

pub(super) struct Session(
    Handle,
    #[cfg(feature = "qa-observe")] Option<Box<super::qa::Trace>>,
);

impl Session {
    pub fn open(
        parked: &mut Option<Parked>,
        root: &Path,
        input: &super::source::Input,
        limit: u64,
        local: bool,
        #[cfg(feature = "qa-observe")] trace: super::qa::Trace,
    ) -> Result<Self> {
        let root = root.to_str().ok_or_else(storage)?;
        let trackers: Vec<_> = input
            .trackers
            .iter()
            .map(|s| Slice::new(s.as_bytes()))
            .collect();
        #[cfg(feature = "qa-observe")]
        let trace = trace.enabled().then(|| Box::new(trace));
        let kind = if input.magnet { 1 } else { 2 };
        let options = Options {
            cache_root: Slice::new(root.as_bytes()),
            source: Slice::new(&input.data),
            trackers: trackers.as_ptr(),
            tracker_count: trackers.len() as u32,
            kind: kind + if parked.is_some() { PARK } else { 0 },
            limit,
            #[cfg(feature = "qa-observe")]
            context: trace.as_deref().map_or(ptr::null(), |t| ptr::from_ref(t).cast()),
            #[cfg(feature = "qa-observe")]
            observe: trace.as_ref().map(|_| super::qa::observe as _),
        };
        let mut raw = parked.as_ref().map_or(ptr::null_mut(), |p| p.0);
        // SAFETY: the shim copies these slices before returning and initializes
        // raw on success. The borrowed input and pointer array live through open.
        let open = if local {
            iris_lt_open_local
        } else {
            iris_lt_open
        };
        check(unsafe { open(&options, &mut raw) })?;
        if let Some(owner) = parked {
            // The successfully resumed task now owns raw.
            owner.0 = ptr::null_mut();
        }
        Ok(Self(
            raw,
            #[cfg(feature = "qa-observe")]
            trace,
        ))
    }

    pub fn park(mut self) -> Result<Parked> {
        // SAFETY: a zeroed Options consists only of integers, raw pointers and
        // a nullable function pointer. PARK reads only kind and the owner.
        let mut options: Options = unsafe { std::mem::zeroed() };
        options.kind = PARK;
        // SAFETY: caller has exclusive ownership until the driver is idle.
        check(unsafe { iris_lt_open(&options, &mut self.0) })?;
        Ok(Parked(std::mem::replace(&mut self.0, ptr::null_mut())))
    }

    pub fn metadata(&self) -> Result<Option<super::source::Metadata>> {
        let mut meta = Metadata::default();
        // SAFETY: all out parameters refer to initialized repr(C) storage.
        let rc = unsafe { iris_lt_get_metadata(self.0, &mut meta) };
        if rc == AGAIN {
            return Ok(None);
        }
        check(rc)?;
        let mut list = vec![];
        for i in 0..meta.file_count {
            let mut file = File::default();
            // SAFETY: a null path with zero capacity is the documented size query.
            let rc = unsafe { iris_lt_get_file(self.0, i, &mut file, ptr::null_mut(), 0) };
            if rc != SMALL {
                check(rc)?;
                return Err(failure());
            }
            if file.flags != 0 {
                continue;
            }
            let mut path = vec![0; file.path_len as usize];
            // SAFETY: path owns exactly the capacity supplied; no NUL is appended.
            let cap = file.path_len;
            check(unsafe { iris_lt_get_file(self.0, i, &mut file, path.as_mut_ptr(), cap) })?;
            let name = String::from_utf8(path)
                .map_err(|_| failure())?
                .replace('\\', "/");
            // libtorrent includes the multi-file torrent's root directory.
            // Existing file choices are relative to that root.
            let relative = name.split_once('/').map_or(name.as_str(), |(_, path)| path);
            list.push((i as usize, relative.to_owned(), file.size));
        }
        let hash = meta.best_hash.iter().map(|v| format!("{v:02x}")).collect();
        super::source::Metadata::new(hash, list).map(Some)
    }

    pub fn select(&self, index: usize) -> Result<()> {
        let index = i32::try_from(index).map_err(|_| failure())?;
        // SAFETY: all session methods run serially before close.
        check(unsafe { iris_lt_select(self.0, index) })
    }

    pub fn set_limit(&self, limit: u64) -> Result<()> {
        // SAFETY: the owner thread serializes limit changes with teardown.
        check(unsafe { iris_lt_set_limit(self.0, limit) })
    }

    pub fn stats(&self) -> Result<Stats> {
        let mut stats = Stats::default();
        // SAFETY: the live session only writes the caller's repr(C) struct.
        check(unsafe { iris_lt_get_stats(self.0, &mut stats) })?;
        Ok(stats)
    }

    pub fn reader(&self, probe: bool) -> Result<Reader> {
        let mut raw = ptr::null_mut();
        // SAFETY: the shim returns a separately owned handle retaining shared state.
        check(unsafe { iris_lt_reader_open(self.0, probe.into(), &mut raw) })?;
        Ok(Reader(raw))
    }

    pub fn close(&mut self) -> Result<()> {
        let raw = std::mem::replace(&mut self.0, ptr::null_mut());
        if raw.is_null() {
            return Ok(());
        }
        // SAFETY: the owner consumes this pointer exactly once, even on failure.
        unsafe { iris_lt_cancel(raw) };
        let result = check(unsafe { iris_lt_close(raw) });
        #[cfg(feature = "qa-observe")]
        drop(self.1.take());
        result
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        let _ = self.close();
    }
}

pub(super) struct Reader(Handle);
// SAFETY: shim.h permits moving an owned reader and concurrent cancellation.
// Its atomic busy flag rejects overlapping reads. Arc keeps it alive until the
// last blocking read and cancellation call have both returned.
unsafe impl Send for Reader {}
unsafe impl Sync for Reader {}

impl Reader {
    pub fn cancel(&self) {
        // SAFETY: the borrowed reader cannot be freed during cancellation.
        unsafe { iris_lt_cancel_read(self.0) }
    }

    pub fn read(&self, offset: u64, max: usize) -> Result<Option<Vec<u8>>> {
        let mut data = vec![0; max.min(65536)];
        let mut n = 0;
        // SAFETY: the buffer is owned by this blocking job and cannot outlive it.
        let rc = unsafe {
            iris_lt_read(
                self.0,
                offset,
                data.as_mut_ptr(),
                data.len() as u32,
                500,
                &mut n,
            )
        };
        match rc {
            AGAIN => Ok(None),
            EOF => Ok(Some(Vec::new())),
            _ => {
                check(rc)?;
                if n == 0 || n as usize > data.len() {
                    return Err(failure());
                }
                data.truncate(n as usize);
                Ok(Some(data))
            }
        }
    }
}

impl Drop for Reader {
    fn drop(&mut self) {
        // SAFETY: no other calls remain and session close does not own this pointer.
        unsafe { iris_lt_reader_free(self.0) }
    }
}
