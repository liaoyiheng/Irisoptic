use std::{ffi::c_void, ptr, slice};

use iris_model::{ErrorCode, IrisError, SecureStore};
use windows_sys::Win32::{
    Foundation::{ERROR_NOT_FOUND, GetLastError},
    Security::Credentials::{
        CRED_MAX_CREDENTIAL_BLOB_SIZE, CRED_PERSIST_LOCAL_MACHINE, CRED_TYPE_GENERIC, CREDENTIALW,
        CredDeleteW, CredEnumerateW, CredFree, CredReadW, CredWriteW,
    },
};

const CHUNK_SIZE: usize = 2048;
const MAX_CHUNKS: usize = 512;
const CHUNK_MARKER_PREFIX: &str = "__IRIS_CHUNKED_";
const CHUNK_MARKER_V1: &str = "__IRIS_CHUNKED_V1__:";
const CHUNK_MARKER_V2: &str = "__IRIS_CHUNKED_V2__:";
const CHUNK_SUFFIX: &str = "#chunk:";
static STORE_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

pub(crate) struct WindowsSecureStore;

trait BlobStore {
    fn read(&self, target: &str) -> Result<Option<Vec<u8>>, IrisError>;
    fn write(&self, target: &str, value: &[u8]) -> Result<(), IrisError>;
    fn remove(&self, target: &str) -> Result<(), IrisError>;
    fn enumerate(&self, prefix: &str) -> Result<Vec<String>, IrisError>;
}

// Generation zero identifies the legacy, unversioned chunk keys.
fn chunk_manifest(blob: &[u8]) -> Option<(u64, usize)> {
    if let Some(manifest) = blob.strip_prefix(CHUNK_MARKER_V2.as_bytes()) {
        let (generation, count) = std::str::from_utf8(manifest).ok()?.split_once(':')?;
        let generation = generation.parse().ok()?;
        return (generation != 0).then_some((generation, count.parse().ok()?));
    }
    let count = std::str::from_utf8(blob.strip_prefix(CHUNK_MARKER_V1.as_bytes())?)
        .ok()?
        .parse()
        .ok()?;
    (count >= 2).then_some((0, count))
}

fn chunk_prefix(target: &str, generation: u64) -> String {
    if generation == 0 {
        format!("{target}{CHUNK_SUFFIX}")
    } else {
        format!("{target}#v{generation}{CHUNK_SUFFIX}")
    }
}

fn read_value(store: &impl BlobStore, target: &str) -> Result<Option<String>, IrisError> {
    let Some(mut blob) = store.read(target)? else {
        return Ok(None);
    };
    if let Some((generation, count)) = chunk_manifest(&blob) {
        if !(1..=MAX_CHUNKS).contains(&count) {
            return Err(IrisError::new(
                ErrorCode::Storage,
                "Invalid credential chunk count",
            ));
        }
        let prefix = chunk_prefix(target, generation);
        blob.clear();
        for index in 0..count {
            let chunk = store.read(&format!("{prefix}{index}"))?.ok_or_else(|| {
                IrisError::new(ErrorCode::Storage, "Stored credential chunk is missing")
            })?;
            blob.extend(chunk);
        }
    }
    String::from_utf8(blob)
        .map(Some)
        .map_err(|_| IrisError::new(ErrorCode::Storage, "Stored credential is not UTF-8"))
}

fn remove_chunks(store: &impl BlobStore, target: &str, keep: Option<u64>) {
    let Ok(names) = store.enumerate(&format!("{target}#")) else {
        return;
    };
    let keep_prefix = keep.map(|generation| chunk_prefix("", generation));
    for name in names {
        let Some((owner, suffix)) = name.split_at_checked(target.len()) else {
            continue;
        };
        if !owner.eq_ignore_ascii_case(target) {
            continue;
        }
        let suffix = suffix.to_ascii_lowercase();
        let Some((version, index)) = suffix.split_once(CHUNK_SUFFIX) else {
            continue;
        };
        let is_digits =
            |value: &str| !value.is_empty() && value.bytes().all(|b| b.is_ascii_digit());
        let is_chunk = is_digits(index)
            && (version.is_empty() || version.strip_prefix("#v").is_some_and(is_digits));
        if is_chunk
            && !keep_prefix
                .as_deref()
                .is_some_and(|prefix| suffix.starts_with(prefix))
        {
            let _ = store.remove(&name);
        }
    }
}

fn write_value(store: &impl BlobStore, target: &str, value: &str) -> Result<(), IrisError> {
    if value.len() <= CHUNK_SIZE && !value.starts_with(CHUNK_MARKER_PREFIX) {
        store.write(target, value.as_bytes())?;
        remove_chunks(store, target, None);
        return Ok(());
    }
    let chunks = value.as_bytes().chunks(CHUNK_SIZE);
    let count = chunks.len();
    if count > MAX_CHUNKS {
        return Err(IrisError::invalid_input(
            "Credential exceeds the chunk limit",
        ));
    }
    let prev_gen = store
        .read(target)?
        .as_deref()
        .and_then(chunk_manifest)
        .map_or(0, |(generation, _)| generation);
    let next_gen = prev_gen.wrapping_add(1).max(1);
    let prefix = chunk_prefix(target, next_gen);
    for (index, chunk) in chunks.enumerate() {
        store.write(&format!("{prefix}{index}"), chunk)?;
    }
    store.write(
        target,
        format!("{CHUNK_MARKER_V2}{next_gen}:{count}").as_bytes(),
    )?;
    remove_chunks(store, target, Some(next_gen));
    Ok(())
}

fn delete_value(store: &impl BlobStore, target: &str) -> Result<(), IrisError> {
    store.remove(target)?;
    remove_chunks(store, target, None);
    Ok(())
}

fn logical_keys(store: &impl BlobStore, prefix: &str) -> Result<Vec<String>, IrisError> {
    let mut keys: Vec<_> = store
        .enumerate(prefix)?
        .into_iter()
        .filter_map(|name| {
            let key = name.strip_prefix(prefix)?;
            (!key.to_ascii_lowercase().contains(CHUNK_SUFFIX)).then(|| key.to_owned())
        })
        .collect();
    keys.sort_unstable();
    Ok(keys)
}

impl SecureStore for WindowsSecureStore {
    fn get(&self, scope: &str, key: &str) -> Result<Option<String>, IrisError> {
        let _guard = store_guard()?;
        read_value(self, &target(scope, key)?)
    }

    fn set(&self, scope: &str, key: &str, value: &str) -> Result<(), IrisError> {
        let _guard = store_guard()?;
        write_value(self, &target(scope, key)?, value)
    }

    fn delete(&self, scope: &str, key: &str) -> Result<(), IrisError> {
        let _guard = store_guard()?;
        delete_value(self, &target(scope, key)?)
    }

    fn list_keys(&self, scope: &str) -> Result<Vec<String>, IrisError> {
        let _guard = store_guard()?;
        validate_segment(scope)?;
        logical_keys(self, &format!("Irisoptic/{scope}/"))
    }
}

fn store_guard() -> Result<std::sync::MutexGuard<'static, ()>, IrisError> {
    STORE_LOCK
        .lock()
        .map_err(|_| IrisError::new(ErrorCode::Storage, "Credential store lock is poisoned"))
}

struct CredentialBuffer(*const c_void);

impl Drop for CredentialBuffer {
    fn drop(&mut self) {
        unsafe { CredFree(self.0) };
    }
}

impl BlobStore for WindowsSecureStore {
    fn read(&self, target: &str) -> Result<Option<Vec<u8>>, IrisError> {
        let target = wide(target);
        let mut raw = ptr::null_mut();
        if unsafe { CredReadW(target.as_ptr(), CRED_TYPE_GENERIC, 0, &mut raw) } == 0 {
            return missing_or_error(None);
        }
        let _buffer = CredentialBuffer(raw.cast());
        let credential = unsafe { &*raw };
        let bytes = if credential.CredentialBlobSize == 0 {
            &[]
        } else {
            unsafe {
                slice::from_raw_parts(
                    credential.CredentialBlob,
                    credential.CredentialBlobSize as usize,
                )
            }
        };
        Ok(Some(bytes.to_vec()))
    }

    fn write(&self, target: &str, value: &[u8]) -> Result<(), IrisError> {
        let mut target = wide(target);
        let mut blob = value.to_vec();
        debug_assert!(blob.len() <= CRED_MAX_CREDENTIAL_BLOB_SIZE as usize);
        let mut username = wide("Irisoptic");
        let credential = CREDENTIALW {
            Type: CRED_TYPE_GENERIC,
            TargetName: target.as_mut_ptr(),
            CredentialBlobSize: blob.len() as u32,
            CredentialBlob: blob.as_mut_ptr(),
            Persist: CRED_PERSIST_LOCAL_MACHINE,
            UserName: username.as_mut_ptr(),
            ..Default::default()
        };
        if unsafe { CredWriteW(&credential, 0) } == 0 {
            Err(windows_error(unsafe { GetLastError() }))
        } else {
            Ok(())
        }
    }

    fn remove(&self, target: &str) -> Result<(), IrisError> {
        let target = wide(target);
        if unsafe { CredDeleteW(target.as_ptr(), CRED_TYPE_GENERIC, 0) } == 0 {
            return missing_or_error(());
        }
        Ok(())
    }

    fn enumerate(&self, prefix: &str) -> Result<Vec<String>, IrisError> {
        let filter = wide(&format!("{prefix}*"));
        let mut count = 0;
        let mut raw = ptr::null_mut();
        if unsafe { CredEnumerateW(filter.as_ptr(), 0, &mut count, &mut raw) } == 0 {
            return missing_or_error(Vec::new());
        }
        let _buffer = CredentialBuffer(raw.cast());
        if count == 0 {
            return Ok(Vec::new());
        }
        let records = unsafe { slice::from_raw_parts(raw, count as usize) };
        let mut keys = Vec::new();
        for &record in records {
            let credential = unsafe { &*record };
            if credential.Type != CRED_TYPE_GENERIC {
                continue;
            }
            keys.push(unsafe { wide_string(credential.TargetName) }?);
        }
        Ok(keys)
    }
}

unsafe fn wide_string(value: *const u16) -> Result<String, IrisError> {
    let mut len = 0;
    while unsafe { *value.add(len) } != 0 {
        len += 1;
    }
    String::from_utf16(unsafe { slice::from_raw_parts(value, len) })
        .map_err(|_| IrisError::new(ErrorCode::Storage, "Stored credential target is not UTF-16"))
}

fn validate_segment(value: &str) -> Result<(), IrisError> {
    if value.is_empty() || value.contains(['/', '\0', '*']) {
        return Err(IrisError::invalid_input(
            "Invalid Windows credential scope or key",
        ));
    }
    Ok(())
}

fn target(scope: &str, key: &str) -> Result<String, IrisError> {
    validate_segment(scope)?;
    validate_segment(key)?;
    if key.to_ascii_lowercase().contains(CHUNK_SUFFIX) {
        return Err(IrisError::invalid_input("Reserved credential key suffix"));
    }
    Ok(format!("Irisoptic/{scope}/{key}"))
}

fn wide(value: &str) -> Vec<u16> {
    value.encode_utf16().chain([0]).collect()
}

fn missing_or_error<T>(missing: T) -> Result<T, IrisError> {
    let code = unsafe { GetLastError() };
    if code == ERROR_NOT_FOUND {
        Ok(missing)
    } else {
        Err(windows_error(code))
    }
}

fn windows_error(code: u32) -> IrisError {
    IrisError::new(
        ErrorCode::Storage,
        format!("Windows Credential Manager operation failed ({code})"),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{cell::RefCell, collections::BTreeMap};

    #[derive(Default)]
    struct Memory {
        entries: RefCell<BTreeMap<String, Vec<u8>>>,
        fail_write: Option<String>,
        fail_remove: Option<String>,
    }

    impl BlobStore for Memory {
        fn read(&self, target: &str) -> Result<Option<Vec<u8>>, IrisError> {
            Ok(self.entries.borrow().get(target).cloned())
        }

        fn write(&self, target: &str, value: &[u8]) -> Result<(), IrisError> {
            if self.fail_write.as_deref() == Some(target) {
                return Err(IrisError::new(ErrorCode::Storage, "Injected write failure"));
            }
            self.entries
                .borrow_mut()
                .insert(target.into(), value.into());
            Ok(())
        }

        fn remove(&self, target: &str) -> Result<(), IrisError> {
            if self.fail_remove.as_deref() == Some(target) {
                return Err(IrisError::new(
                    ErrorCode::Storage,
                    "Injected remove failure",
                ));
            }
            self.entries.borrow_mut().remove(target);
            Ok(())
        }

        fn enumerate(&self, prefix: &str) -> Result<Vec<String>, IrisError> {
            Ok(self
                .entries
                .borrow()
                .keys()
                .filter(|key| key.starts_with(prefix))
                .cloned()
                .collect())
        }
    }

    #[test]
    fn legacy_and_chunked_credentials_round_trip() {
        let store = Memory::default();
        let target = "Irisoptic/pan/account";
        let legacy = "l".repeat(2560);
        store.write(target, legacy.as_bytes()).unwrap();
        assert_eq!(read_value(&store, target).unwrap(), Some(legacy));
        for value in [
            "cookie".into(),
            "a".repeat(2048),
            "__IRIS_CHUNKED_V1__:2".into(),
            "__IRIS_CHUNKED_V2__:1:1".into(),
            "a".repeat(4096),
            "界".repeat(3414),
            "b".repeat(65536),
        ] {
            write_value(&store, target, &value).unwrap();
            let parts = value.len().div_ceil(CHUNK_SIZE);
            let root = store.read(target).unwrap().unwrap();
            if parts <= 1 && !value.starts_with(CHUNK_MARKER_PREFIX) {
                assert_eq!(root, value.as_bytes());
            } else {
                assert!(root.starts_with(CHUNK_MARKER_V2.as_bytes()));
                assert_eq!(chunk_manifest(&root).unwrap().1, parts);
            }
            assert_eq!(read_value(&store, target).unwrap(), Some(value));
        }
    }

    #[test]
    fn overwrite_delete_and_list_hide_chunks() {
        let store = Memory::default();
        let scope = "Irisoptic/pan/";
        let target = "Irisoptic/pan/account";
        let neighbor = "Irisoptic/pan/account2";
        write_value(&store, neighbor, "other").unwrap();
        write_value(&store, target, &"a".repeat(10240)).unwrap();
        assert_eq!(
            logical_keys(&store, scope).unwrap(),
            ["account", "account2"]
        );
        let shorter = "b".repeat(4096);
        write_value(&store, target, &shorter).unwrap();
        assert_eq!(read_value(&store, target).unwrap(), Some(shorter));
        assert_eq!(store.enumerate(&format!("{target}#")).unwrap().len(), 2);
        write_value(&store, target, "small").unwrap();
        assert_eq!(
            read_value(&store, target).unwrap().as_deref(),
            Some("small")
        );
        assert!(store.enumerate(&format!("{target}#")).unwrap().is_empty());
        write_value(&store, target, &"c".repeat(4096)).unwrap();
        delete_value(&store, target).unwrap();
        delete_value(&store, target).unwrap();
        assert_eq!(read_value(&store, target).unwrap(), None);
        assert_eq!(store.enumerate(scope).unwrap(), [neighbor]);
    }

    #[test]
    fn failed_second_chunk_preserves_previous_value() {
        let target = "Irisoptic/pan/account";
        let mut store = Memory::default();
        let original = "a".repeat(CHUNK_SIZE * 2);
        write_value(&store, target, &original).unwrap();
        store.fail_write = Some(format!("{target}#v2#chunk:1"));

        assert!(write_value(&store, target, &"b".repeat(CHUNK_SIZE * 2)).is_err());
        assert_eq!(read_value(&store, target).unwrap(), Some(original));
    }

    #[test]
    fn published_values_survive_chunk_cleanup_failure() {
        let target = "Irisoptic/pan/account";
        let mut store = Memory::default();
        let long = "a".repeat(CHUNK_SIZE * 2);
        write_value(&store, target, &long).unwrap();
        let v1_chunk = format!("{target}#chunk:0");
        let first_chunk = format!("{target}#v1#chunk:0");
        for (value, stale_chunk) in [
            ("b".repeat(CHUNK_SIZE * 2), &first_chunk),
            ("short".into(), &first_chunk),
            (long, &v1_chunk),
        ] {
            store.write(&v1_chunk, b"stale").unwrap();
            store.fail_remove = Some(stale_chunk.clone());
            write_value(&store, target, &value).unwrap();
            assert_eq!(read_value(&store, target).unwrap(), Some(value));
            assert!(store.read(stale_chunk).unwrap().is_some());
        }
    }

    #[test]
    fn delete_removes_root_before_cleaning_chunks() {
        let scope = "Irisoptic/pan/";
        let target = "Irisoptic/pan/account";
        let mut store = Memory::default();
        let value = "a".repeat(CHUNK_SIZE * 2);
        write_value(&store, target, &value).unwrap();
        store.fail_remove = Some(target.into());
        assert!(delete_value(&store, target).is_err());
        assert_eq!(read_value(&store, target).unwrap(), Some(value));

        let chunk = format!("{target}#v1#chunk:0");
        store.fail_remove = Some(chunk.clone());
        delete_value(&store, target).unwrap();
        assert!(store.read(&chunk).unwrap().is_some());
        assert_eq!(read_value(&store, target).unwrap(), None);
        assert!(logical_keys(&store, scope).unwrap().is_empty());
    }

    #[test]
    fn v1_chunks_are_read_and_upgraded_to_v2() {
        let target = "Irisoptic/pan/account";
        let store = Memory::default();
        let value = "界".repeat(CHUNK_SIZE);
        store.write(target, b"__IRIS_CHUNKED_V1__:3").unwrap();
        for (index, chunk) in value.as_bytes().chunks(CHUNK_SIZE).enumerate() {
            store
                .write(&format!("{target}#chunk:{index}"), chunk)
                .unwrap();
        }
        assert_eq!(logical_keys(&store, "Irisoptic/pan/").unwrap(), ["account"]);
        assert_eq!(
            read_value(&store, target).unwrap().as_deref(),
            Some(value.as_str())
        );

        write_value(&store, target, &value).unwrap();
        assert_eq!(
            store.read(target).unwrap().unwrap(),
            b"__IRIS_CHUNKED_V2__:1:3"
        );
        let legacy_chunks = store.enumerate(&format!("{target}#chunk:")).unwrap();
        assert!(legacy_chunks.is_empty());
        assert_eq!(read_value(&store, target).unwrap(), Some(value));
    }
}
