use std::{collections::HashMap, fs::File, io::Read, sync::Arc};

use iris_model::{HttpFetcher, HttpRequest, HttpResponse, IrisError};
use parking_lot::Mutex;

pub(super) const LOCAL_PLAYLIST_PREFIX: &str = "https://local-iptv.invalid/import/";
pub(super) const MAX_PLAYLIST_BYTES: usize = 8 * 1024 * 1024;

pub(super) struct IptvHttp {
    pub(super) upstream: Arc<dyn HttpFetcher>,
    pub(super) imports: Mutex<HashMap<String, String>>,
}

#[async_trait::async_trait]
impl HttpFetcher for IptvHttp {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        if request.url.starts_with(LOCAL_PLAYLIST_PREFIX) {
            let content = self.imports.lock().remove(&request.url);
            return Ok(match content {
                Some(content) => HttpResponse::new(200, content),
                None => HttpResponse::new(404, Vec::new()),
            });
        }
        self.upstream.send(request).await
    }
}

pub(super) struct PendingImport<'a> {
    pub(super) http: &'a IptvHttp,
    pub(super) url: &'a str,
}

impl Drop for PendingImport<'_> {
    fn drop(&mut self) {
        self.http.imports.lock().remove(self.url);
    }
}

pub(super) fn read_playlist(path: String) -> Result<String, IrisError> {
    let file = File::open(path)
        .map_err(|_| IrisError::invalid_input("Cannot read local IPTV playlist"))?;
    let metadata = file.metadata()
        .map_err(|_| IrisError::invalid_input("Cannot read local IPTV playlist"))?;
    if !metadata.is_file() || metadata.len() > MAX_PLAYLIST_BYTES as u64 {
        return Err(IrisError::invalid_input("Invalid local IPTV playlist file"));
    }
    let mut content = String::new();
    file.take(MAX_PLAYLIST_BYTES as u64 + 1)
        .read_to_string(&mut content)
        .map_err(|_| IrisError::invalid_input("Cannot read UTF-8 local IPTV playlist"))?;
    Ok(content)
}
