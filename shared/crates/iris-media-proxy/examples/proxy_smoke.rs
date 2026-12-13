use iris_media_proxy::StreamProxyServer;
use iris_model::{HttpHeaders, MediaFormatHint, ProxyStreamKind, ProxyStreamSpec};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<_> = std::env::args().skip(1).collect();
    let [video, hls, optional_headers @ ..] = args.as_slice() else {
        return Err("usage: proxy_smoke VIDEO_URL HLS_URL [HEADER_NAME=VALUE ...]".into());
    };
    let mut headers = HttpHeaders::new();
    for header in optional_headers {
        let (name, value) = header.split_once('=').ok_or("expected HEADER_NAME=VALUE")?;
        headers.insert(name.into(), value.into());
    }
    let server = StreamProxyServer::new()?;
    let spec = |url: &String, kind| ProxyStreamSpec {
        upstream_url: url.clone(),
        headers: headers.clone(),
        allowed_domains: Vec::new(),
        kind,
        format_hint: MediaFormatHint::Auto,
        ttl_ms: 0,
        request_id: 1,
    };
    let video = server
        .register_stream(spec(video, ProxyStreamKind::Direct))
        .await?;
    let hls = server
        .register_stream(spec(hls, ProxyStreamKind::Hls))
        .await?;
    println!("video {}\nhls {}", video.engine_uri, hls.engine_uri);
    tokio::signal::ctrl_c().await?;
    Ok(())
}
