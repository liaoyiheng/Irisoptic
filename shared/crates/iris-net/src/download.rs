use std::fs::{self, File};
use std::io::Write;
use std::path::Path;
use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::{HeaderEntry, IrisError};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::{HttpFetcher, NetConfig, apply_proxy, build_header_map};

const CHUNK_TIMEOUT: Duration = Duration::from_secs(30);
const PROGRESS_BYTE_INTERVAL: u64 = 64 * 1024;
const PROGRESS_TIME_INTERVAL: Duration = Duration::from_millis(100);

/// Incremental byte progress emitted during file download.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DownloadProgress {
    pub downloaded_bytes: u64,
    pub total_bytes: Option<u64>,
}

pub(crate) fn build_download_client(config: &NetConfig) -> Result<reqwest::Client, IrisError> {
    let connect_timeout_ms = config.timeout_ms.max(1).min(15_000);
    let builder = reqwest::Client::builder()
        .connect_timeout(Duration::from_millis(connect_timeout_ms))
        .pool_idle_timeout(Duration::from_secs(60))
        .pool_max_idle_per_host(8)
        .user_agent(&config.user_agent);

    apply_proxy(builder, config.proxy_url.as_deref())?
        .build()
        .map_err(|e| IrisError::Network(format!("failed to build download HTTP client: {e}")))
}

pub(crate) async fn default_download_to_file<F: HttpFetcher + ?Sized>(
    fetcher: &F,
    url: &str,
    headers: &[HeaderEntry],
    dest_path: &Path,
    on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
    cancel: CancellationToken,
) -> Result<u64, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    let _ = validate_http_url(url)?;

    let bytes = fetcher.get_bytes(url, headers, cancel.clone()).await?;
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let mut file = create_dest_file(dest_path)?;
    if let Err(err) = file.write_all(&bytes).and_then(|_| file.flush()) {
        drop(file);
        let _ = fs::remove_file(dest_path);
        return Err(IrisError::Storage(format!(
            "failed writing download file {}: {err}",
            dest_path.display()
        )));
    }

    let total = bytes.len() as u64;
    on_progress(DownloadProgress {
        downloaded_bytes: total,
        total_bytes: Some(total),
    });
    Ok(total)
}

pub(crate) async fn stream_download_to_file(
    client: &reqwest::Client,
    url: &str,
    headers: &[HeaderEntry],
    dest_path: &Path,
    on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
    cancel: CancellationToken,
) -> Result<u64, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let parsed_url = validate_http_url(url)?;
    let header_map = build_header_map(headers)?;
    let request = client.get(parsed_url).headers(header_map);

    let response = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Err(IrisError::Cancelled),
        res = tokio::time::timeout(CHUNK_TIMEOUT, request.send()) => match res {
            Ok(Ok(resp)) => resp,
            Ok(Err(err)) => return Err(IrisError::Network(format!("download request failed for {url}: {err}"))),
            Err(_) => return Err(IrisError::Network(format!("download request timeout for {url}"))),
        }
    };

    let status = response.status();
    if !status.is_success() {
        let _ = fs::remove_file(dest_path);
        return Err(IrisError::Network(format!(
            "HTTP {} for {url}",
            status.as_u16()
        )));
    }

    write_response_chunks(response, dest_path, url, on_progress, cancel).await
}

async fn write_response_chunks(
    mut response: reqwest::Response,
    dest_path: &Path,
    url: &str,
    on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
    cancel: CancellationToken,
) -> Result<u64, IrisError> {
    let total_bytes = response.content_length();
    let mut file = create_dest_file(dest_path)?;
    let mut downloaded_bytes: u64 = 0;
    let mut last_reported_bytes: u64 = 0;
    let mut last_reported_at = Instant::now();

    on_progress(DownloadProgress {
        downloaded_bytes: 0,
        total_bytes,
    });

    loop {
        let chunk_res = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                cleanup_partial(file, dest_path);
                return Err(IrisError::Cancelled);
            }
            res = tokio::time::timeout(CHUNK_TIMEOUT, response.chunk()) => res,
        };

        let chunk = match chunk_res {
            Ok(Ok(Some(bytes))) => bytes,
            Ok(Ok(None)) => break,
            Ok(Err(err)) => {
                cleanup_partial(file, dest_path);
                return Err(IrisError::Network(format!(
                    "failed reading download stream for {url}: {err}"
                )));
            }
            Err(_) => {
                cleanup_partial(file, dest_path);
                return Err(IrisError::Network(format!(
                    "download stream chunk timeout for {url}"
                )));
            }
        };

        if let Err(err) = file.write_all(&chunk) {
            cleanup_partial(file, dest_path);
            return Err(IrisError::Storage(format!(
                "failed writing download file {}: {err}",
                dest_path.display()
            )));
        }

        downloaded_bytes = downloaded_bytes.saturating_add(chunk.len() as u64);
        if should_emit_progress(downloaded_bytes, last_reported_bytes, last_reported_at) {
            on_progress(DownloadProgress {
                downloaded_bytes,
                total_bytes,
            });
            last_reported_bytes = downloaded_bytes;
            last_reported_at = Instant::now();
        }
    }

    if let Err(err) = file.flush() {
        cleanup_partial(file, dest_path);
        return Err(IrisError::Storage(format!(
            "failed flushing download file {}: {err}",
            dest_path.display()
        )));
    }

    if downloaded_bytes != last_reported_bytes || downloaded_bytes == 0 {
        on_progress(DownloadProgress {
            downloaded_bytes,
            total_bytes,
        });
    }

    Ok(downloaded_bytes)
}

fn validate_http_url(raw: &str) -> Result<Url, IrisError> {
    let parsed = Url::parse(raw.trim())
        .map_err(|e| IrisError::InvalidInput(format!("invalid download url '{raw}': {e}")))?;
    let scheme = parsed.scheme();
    if (scheme != "http" && scheme != "https") || !parsed.has_host() {
        return Err(IrisError::InvalidInput(format!(
            "download url must use http or https scheme: '{raw}'"
        )));
    }
    Ok(parsed)
}

fn create_dest_file(dest_path: &Path) -> Result<File, IrisError> {
    if let Some(parent) = dest_path.parent().filter(|p| !p.as_os_str().is_empty()) {
        fs::create_dir_all(parent).map_err(|err| {
            IrisError::Storage(format!(
                "failed creating download directory {}: {err}",
                parent.display()
            ))
        })?;
    }
    File::create(dest_path).map_err(|err| {
        IrisError::Storage(format!(
            "failed creating download file {}: {err}",
            dest_path.display()
        ))
    })
}

fn should_emit_progress(
    downloaded_bytes: u64,
    last_reported_bytes: u64,
    last_reported_at: Instant,
) -> bool {
    downloaded_bytes.saturating_sub(last_reported_bytes) >= PROGRESS_BYTE_INTERVAL
        || last_reported_at.elapsed() >= PROGRESS_TIME_INTERVAL
}

fn cleanup_partial(file: File, dest_path: &Path) {
    drop(file);
    let _ = fs::remove_file(dest_path);
}

#[cfg(test)]
mod tests {
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::sync::Mutex;
    use std::time::{SystemTime, UNIX_EPOCH};

    use super::*;
    use crate::IrisHttpClient;

    fn unique_temp_file(name: &str) -> std::path::PathBuf {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .expect("time")
            .as_nanos();
        std::env::temp_dir()
            .join(format!("iris_net_dl_test_{nanos}"))
            .join(name)
    }

    #[tokio::test]
    async fn download_to_file_streams_bytes_and_reports_progress() {
        let payload = vec![b'A'; 160 * 1024];
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
        let addr = listener.local_addr().expect("addr");
        let expected_len = payload.len();

        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().expect("accept");
            let mut buf = [0u8; 1024];
            let _ = stream.read(&mut buf);
            let header = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {expected_len}\r\nConnection: close\r\n\r\n"
            );
            stream.write_all(header.as_bytes()).expect("write header");
            stream.write_all(&payload).expect("write body");
        });

        let dest = unique_temp_file("pkg.bin");
        let events = Arc::new(Mutex::new(Vec::<DownloadProgress>::new()));
        let events_cb = Arc::clone(&events);
        let client = IrisHttpClient::new(NetConfig::default()).expect("client");

        let written = client
            .download_to_file(
                &format!("http://{addr}/pkg.bin"),
                &[],
                &dest,
                Arc::new(move |p| events_cb.lock().expect("lock").push(p)),
                CancellationToken::new(),
            )
            .await
            .expect("download ok");

        assert_eq!(written, expected_len as u64);
        assert_eq!(fs::read(&dest).expect("read").len(), expected_len);
        let recorded = events.lock().expect("lock");
        assert!(recorded.len() >= 2);
        assert_eq!(
            recorded.last().copied(),
            Some(DownloadProgress {
                downloaded_bytes: expected_len as u64,
                total_bytes: Some(expected_len as u64),
            })
        );

        let _ = fs::remove_dir_all(dest.parent().expect("parent"));
        server.join().expect("server");
    }

    #[tokio::test]
    async fn download_to_file_non_2xx_removes_temp_file() {
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
        let addr = listener.local_addr().expect("addr");

        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().expect("accept");
            let mut buf = [0u8; 1024];
            let _ = stream.read(&mut buf);
            stream
                .write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .expect("write");
        });

        let dest = unique_temp_file("missing.bin.part");
        fs::create_dir_all(dest.parent().expect("parent")).expect("mkdir");
        fs::write(&dest, b"stale").expect("seed stale");

        let client = IrisHttpClient::new(NetConfig::default()).expect("client");
        let err = client
            .download_to_file(
                &format!("http://{addr}/missing"),
                &[],
                &dest,
                Arc::new(|_| {}),
                CancellationToken::new(),
            )
            .await
            .expect_err("404 should fail");

        assert!(matches!(err, IrisError::Network(_)));
        assert!(!dest.exists());

        let _ = fs::remove_dir_all(dest.parent().expect("parent"));
        server.join().expect("server");
    }

    #[tokio::test]
    async fn download_to_file_rejects_file_scheme_and_handles_cancel() {
        let dest = unique_temp_file("cancelled.bin.part");
        let client = IrisHttpClient::new(NetConfig::default()).expect("client");

        let err = client
            .download_to_file(
                "file:///C:/Windows/win.ini",
                &[],
                &dest,
                Arc::new(|_| {}),
                CancellationToken::new(),
            )
            .await
            .expect_err("file:// must fail");
        assert!(matches!(err, IrisError::InvalidInput(_)));

        let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
        let addr = listener.local_addr().expect("addr");
        let _server = std::thread::spawn(move || {
            if let Ok((mut stream, _)) = listener.accept() {
                let mut buf = [0u8; 1024];
                let _ = stream.read(&mut buf);
                let _ = stream.write_all(
                    b"HTTP/1.1 200 OK\r\nContent-Length: 1000000\r\nConnection: close\r\n\r\nhello",
                );
                std::thread::sleep(Duration::from_secs(3));
            }
        });

        let cancel = CancellationToken::new();
        let trigger = cancel.clone();
        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(80)).await;
            trigger.cancel();
        });

        let cancel_err = client
            .download_to_file(
                &format!("http://{addr}/slow.bin"),
                &[],
                &dest,
                Arc::new(|_| {}),
                cancel,
            )
            .await
            .expect_err("should cancel");
        assert_eq!(cancel_err, IrisError::Cancelled);
        assert!(!dest.exists());

        let _ = fs::remove_dir_all(dest.parent().expect("parent"));
    }
}
