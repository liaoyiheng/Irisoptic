use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::IrisError;
use iris_net::HttpFetcher;
use sha2::{Digest, Sha256};
use tokio_util::sync::CancellationToken;

const ZIP_LOCAL_FILE_HEADER: &[u8; 4] = b"PK\x03\x04";
const STEGANOGRAPHY_SCAN_LIMIT: usize = 64 * 1024;

/// Returns the default temporary cache directory for downloaded remote spider plugins.
pub(crate) fn default_plugin_cache_dir() -> PathBuf {
    std::env::temp_dir().join("irisoptic-plugin-cache")
}

/// Computes the deterministic local cache path for `url` keyed by its SHA-256 hex digest.
pub(crate) fn cache_file_path(cache_dir: &Path, url: &str, extension: &str) -> PathBuf {
    let mut hasher = Sha256::new();
    hasher.update(url.as_bytes());
    let digest = hasher.finalize();
    let hex = format_lower_hex(&digest);
    let ext = extension.trim().trim_start_matches('.');
    if ext.is_empty() {
        cache_dir.join(hex)
    } else {
        cache_dir.join(format!("{hex}.{ext}"))
    }
}

/// Strips any non-ZIP steganography prefix (such as a prepended image header) if a standard
/// `PK\x03\x04` ZIP local file header appears within the first 64 KiB of `raw`.
pub(crate) fn strip_zip_steganography_prefix(raw: &[u8]) -> &[u8] {
    let scan_end = raw.len().min(STEGANOGRAPHY_SCAN_LIMIT);
    if scan_end < ZIP_LOCAL_FILE_HEADER.len() {
        return raw;
    }
    let window = &raw[..scan_end];
    if let Some(offset) = window
        .windows(ZIP_LOCAL_FILE_HEADER.len())
        .position(|w| w == ZIP_LOCAL_FILE_HEADER)
    {
        if offset > 0 {
            return &raw[offset..];
        }
    }
    raw
}

/// Resolves a plugin path for external hosts (`jar-host` / `py-host`).
///
/// - Remote `http://` / `https://` URLs are downloaded via `fetcher`, optionally unpacked from
///   `img+` steganography / stripped of image prefixes before `PK\x03\x04`, and cached locally by
///   cache key SHA-256 (incorporating optional `;md5;` tag so upstream updates bust cache).
/// - `file://` URIs are converted to local paths.
/// - Local paths are returned unchanged.
pub(crate) async fn resolve_remote_plugin_path(
    fetcher: &dyn HttpFetcher,
    cache_dir: Option<&Path>,
    raw_path: &str,
    strip_zip_prefix: bool,
    default_ext: &str,
    cancel: CancellationToken,
) -> Result<String, IrisError> {
    resolve_remote_plugin_path_with_key(
        fetcher,
        cache_dir,
        raw_path,
        None,
        strip_zip_prefix,
        default_ext,
        cancel,
    )
    .await
}

pub(crate) async fn resolve_remote_plugin_path_with_key(
    fetcher: &dyn HttpFetcher,
    cache_dir: Option<&Path>,
    raw_path: &str,
    cache_key_override: Option<&str>,
    strip_zip_prefix: bool,
    default_ext: &str,
    cancel: CancellationToken,
) -> Result<String, IrisError> {
    let trimmed = raw_path.trim();
    if trimmed.is_empty() {
        return Ok(String::new());
    }

    if !is_http_url(trimmed) {
        if let Some(local) = strip_file_scheme(trimmed) {
            return Ok(local.to_string());
        }
        return Ok(trimmed.to_string());
    }

    let dir = cache_dir
        .map(Path::to_path_buf)
        .unwrap_or_else(default_plugin_cache_dir);
    let cache_key = cache_key_override
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(trimmed);
    let target = cache_file_path(&dir, cache_key, default_ext);

    if is_non_empty_file(&target) {
        return Ok(target.to_string_lossy().into_owned());
    }

    let downloaded = fetcher.get_bytes(trimmed, &[], cancel).await?;
    if downloaded.is_empty() {
        return Err(IrisError::Network(format!(
            "downloaded remote spider plugin is empty: {trimmed}"
        )));
    }

    let extracted_buf;
    let payload: &[u8] = if strip_zip_prefix {
        if let Some(unpacked) = iris_parse::extract_img_stego_jar_bytes(&downloaded) {
            extracted_buf = unpacked;
            &extracted_buf
        } else {
            strip_zip_steganography_prefix(&downloaded)
        }
    } else {
        downloaded.as_slice()
    };

    write_cache_file_atomically(&dir, &target, payload)?;
    Ok(target.to_string_lossy().into_owned())
}

fn is_non_empty_file(path: &Path) -> bool {
    std::fs::metadata(path)
        .map(|meta| meta.is_file() && meta.len() > 0)
        .unwrap_or(false)
}

fn write_cache_file_atomically(dir: &Path, target: &Path, data: &[u8]) -> Result<(), IrisError> {
    std::fs::create_dir_all(dir)
        .map_err(|err| IrisError::Storage(format!("create plugin cache dir failed: {err}")))?;

    let nonce = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let file_name = target
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("plugin");
    let temp_path = dir.join(format!("{file_name}.{nonce}.tmp"));

    std::fs::write(&temp_path, data)
        .map_err(|err| IrisError::Storage(format!("write temp plugin cache file failed: {err}")))?;

    if let Err(rename_err) = std::fs::rename(&temp_path, target) {
        if is_non_empty_file(target) {
            let _ = std::fs::remove_file(&temp_path);
            return Ok(());
        }
        let _ = std::fs::remove_file(target);
        if let Err(retry_err) = std::fs::rename(&temp_path, target) {
            let _ = std::fs::remove_file(&temp_path);
            return Err(IrisError::Storage(format!(
                "commit plugin cache file failed: {rename_err}; retry: {retry_err}"
            )));
        }
    }
    Ok(())
}

fn format_lower_hex(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write as _;
        let _ = write!(&mut out, "{b:02x}");
    }
    out
}

fn is_http_url(raw: &str) -> bool {
    (raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("http://"))
        || (raw.len() >= 8 && raw[..8].eq_ignore_ascii_case("https://"))
}

fn strip_file_scheme(raw: &str) -> Option<&str> {
    if raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("file://") {
        Some(&raw[7..])
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::{AtomicUsize, Ordering};

    use iris_model::HeaderEntry;
    use iris_net::BoxFuture;

    use super::*;

    struct CountingBytesFetcher {
        payload: Vec<u8>,
        calls: AtomicUsize,
    }

    impl CountingBytesFetcher {
        fn new(payload: Vec<u8>) -> Self {
            Self {
                payload,
                calls: AtomicUsize::new(0),
            }
        }

        fn call_count(&self) -> usize {
            self.calls.load(Ordering::SeqCst)
        }
    }

    impl HttpFetcher for CountingBytesFetcher {
        fn get_text<'a>(
            &'a self,
            _url: &'a str,
            _headers: &'a [HeaderEntry],
            _cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Err(IrisError::NotSupported("binary fetcher only".to_string())) })
        }

        fn get_bytes<'a>(
            &'a self,
            _url: &'a str,
            _headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<Vec<u8>, IrisError>> {
            let bytes = self.payload.clone();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.calls.fetch_add(1, Ordering::SeqCst);
                Ok(bytes)
            })
        }
    }

    #[test]
    fn strip_zip_steganography_prefix_removes_leading_bytes_before_pk_header() {
        let mut disguised = vec![0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0xFF];
        disguised.extend_from_slice(b"PK\x03\x04classes.dex-payload");

        let stripped = strip_zip_steganography_prefix(&disguised);
        assert_eq!(stripped, b"PK\x03\x04classes.dex-payload");

        let clean_zip = b"PK\x03\x04already-clean";
        assert_eq!(strip_zip_steganography_prefix(clean_zip), clean_zip);

        let non_zip = b"plain-python-script";
        assert_eq!(strip_zip_steganography_prefix(non_zip), non_zip);
    }

    #[tokio::test]
    async fn resolve_remote_plugin_downloads_strips_prefix_and_reuses_sha256_cache() {
        let mut disguised_jar = vec![0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, b'J', b'F', b'I', b'F'];
        let zip_body = b"PK\x03\x04fake-dex-jar-content";
        disguised_jar.extend_from_slice(zip_body);

        let fetcher = CountingBytesFetcher::new(disguised_jar);
        let nonce = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .expect("clock")
            .as_nanos();
        let cache_dir = std::env::temp_dir().join(format!("iris-plugin-cache-test-{nonce}"));
        let url = "https://raw.githubusercontent.com/qist/tvbox/master/jar/fan.txt";

        let first_path = resolve_remote_plugin_path(
            &fetcher,
            Some(&cache_dir),
            url,
            true,
            "jar",
            CancellationToken::new(),
        )
        .await
        .expect("first download should succeed");

        assert_eq!(fetcher.call_count(), 1);
        let persisted = std::fs::read(&first_path).expect("read cached jar");
        assert_eq!(persisted.as_slice(), zip_body);

        let second_path = resolve_remote_plugin_path(
            &fetcher,
            Some(&cache_dir),
            url,
            true,
            "jar",
            CancellationToken::new(),
        )
        .await
        .expect("second call should reuse cache");

        assert_eq!(second_path, first_path);
        assert_eq!(fetcher.call_count(), 1, "cached plugin must not re-download");

        let _ = std::fs::remove_dir_all(&cache_dir);
    }
}
