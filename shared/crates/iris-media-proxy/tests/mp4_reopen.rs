use std::{
    net::Ipv4Addr,
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering::SeqCst},
    },
    time::Duration,
};

use axum::{
    Router,
    body::Body,
    extract::State,
    http::{HeaderMap, Method, Response, header},
    routing::get,
};
use bytes::Bytes;
use iris_media_proxy::StreamProxyServer;
use iris_model::{HttpHeaders, MediaFormatHint, ProxyStreamKind, ProxyStreamSpec};
use tokio::{net::TcpListener, sync::Notify, time::timeout};

const MIB: usize = 1024 * 1024;

fn sample() -> Bytes {
    // The optional local fixture exercises the same byte checks with a decodable recording.
    if let Some(path) = std::env::var_os("IRIS_PROXY_TEST_MP4") {
        let data = std::fs::read(path).expect("fixture read");
        assert_eq!(&data[4..8], b"ftyp");
        assert!((4 * MIB + 1..5 * MIB).contains(&data.len()));
        return data.into();
    }
    (0..4 * MIB + 113).map(|n| (n % 251) as u8).collect()
}

#[derive(Clone, Copy, Debug, PartialEq)]
enum Mode {
    Plain,
    Ranged,
    Missing,
    Html,
}

struct Origin {
    alias: String,
    data: Bytes,
    mode: Mode,
    attempt: AtomicUsize,
    calls: AtomicUsize,
    resume: Notify,
}

fn bounds(headers: &HeaderMap, total: usize) -> Option<(usize, usize)> {
    let value = headers.get(header::RANGE)?.to_str().unwrap();
    let (first, last) = value
        .strip_prefix("bytes=")
        .unwrap()
        .split_once('-')
        .unwrap();
    if first.is_empty() {
        return Some((total - last.parse::<usize>().unwrap(), total - 1));
    }
    Some((first.parse().unwrap(), last.parse().unwrap_or(total - 1)))
}

async fn media(State(o): State<Arc<Origin>>, method: Method, headers: HeaderMap) -> Response<Body> {
    let attempt = o.attempt.load(SeqCst);
    let total = o.data.len();
    let range = bounds(&headers, total);
    let (start, end) = range.unwrap_or((0, total - 1));
    let mut response = Response::builder();
    let mut cr = String::from("-");
    if o.mode == Mode::Ranged {
        response = response.header(header::ACCEPT_RANGES, "bytes");
        if range.is_some() {
            cr = format!("bytes {start}-{end}/{total}");
            response = response.header(header::CONTENT_RANGE, &cr);
        }
    }
    let status = match o.mode {
        Mode::Missing => 404,
        Mode::Ranged if range.is_some() => 206,
        _ => 200,
    };
    let mime = match o.mode {
        Mode::Missing => "text/plain",
        Mode::Html => "text/html",
        _ => "video/mp4",
    };
    let len = end + 1 - start;
    let sent = if method == Method::HEAD { 0 } else { len };
    let seq = o.calls.fetch_add(1, SeqCst) + 1;
    eprintln!(
        "{}#{attempt} origin[{seq}] {method} bounds={range:?} status={status} type={mime} cr={cr} body={sent}",
        o.alias
    );
    if attempt == 1 && start == MIB && o.mode == Mode::Ranged {
        o.resume.notified().await;
        eprintln!("{}#{attempt} origin[{seq}] released", o.alias);
    }
    response
        .status(status)
        .header(header::CONTENT_TYPE, mime)
        .header(header::CONTENT_LENGTH, len)
        .body(Body::from(o.data.slice(start..start + sent)))
        .unwrap()
}

struct Fixture {
    o: Arc<Origin>,
    proxy: StreamProxyServer,
    spec: ProxyStreamSpec,
    client: reqwest::Client,
    server: tokio::task::JoinHandle<()>,
}

impl Drop for Fixture {
    fn drop(&mut self) {
        self.server.abort();
    }
}

impl Fixture {
    async fn new(mode: Mode) -> Self {
        let data = match mode {
            Mode::Html => Bytes::from_static(b"<!doctype html><title>test</title>"),
            Mode::Missing => Bytes::from_static(b"missing"),
            _ => sample(),
        };
        let o = Arc::new(Origin {
            alias: format!("{mode:?}-{:08x}", uuid::Uuid::new_v4().as_u128() as u32),
            data,
            mode,
            attempt: AtomicUsize::new(0),
            calls: AtomicUsize::new(0),
            resume: Notify::new(),
        });
        let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
        let spec = ProxyStreamSpec {
            upstream_url: format!("http://{}/sample.mp4", listener.local_addr().unwrap()),
            headers: HttpHeaders::new(),
            allowed_domains: vec![],
            kind: ProxyStreamKind::Direct,
            format_hint: MediaFormatHint::Auto,
            ttl_ms: 0,
            request_id: 7,
        };
        let router = Router::new()
            .route("/sample.mp4", get(media))
            .with_state(o.clone());
        let server = tokio::spawn(async move { axum::serve(listener, router).await.unwrap() });
        let proxy = StreamProxyServer::with_lan(Some(Ipv4Addr::LOCALHOST.into())).unwrap();
        let client = reqwest::Client::builder()
            .no_proxy()
            .pool_max_idle_per_host(0)
            .timeout(Duration::from_secs(10))
            .build()
            .unwrap();
        Self {
            o,
            proxy,
            spec,
            client,
            server,
        }
    }

    async fn open(
        &self,
        url: &str,
        phase: &str,
        range: Option<&str>,
        status: u16,
    ) -> reqwest::Response {
        let a = self.o.attempt.fetch_add(1, SeqCst) + 1;
        let before = self.o.calls.load(SeqCst);
        eprintln!(
            "{}#{a} {phase} range={}",
            self.o.alias,
            range.unwrap_or("-")
        );
        let mut request = self.client.get(url).header(header::CONNECTION, "close");
        if let Some(value) = range {
            request = request.header(header::RANGE, value);
        }
        let r = request.send().await.ok().expect("local proxy response");
        let h = |name| {
            r.headers()
                .get(name)
                .and_then(|v| v.to_str().ok())
                .unwrap_or("-")
        };
        let mime = h(header::CONTENT_TYPE);
        let cr = h(header::CONTENT_RANGE);
        let count = self.o.calls.load(SeqCst) - before;
        eprintln!(
            "{}#{a} proxy status={} type={mime} cr={cr} origin_at_headers={count}",
            self.o.alias,
            r.status().as_u16()
        );
        assert_eq!(r.status(), status);
        if status == 404 {
            assert_eq!(count, 0);
        } else {
            assert!(count > 0);
        }
        if status < 400 {
            assert_eq!(mime, "video/mp4");
        }
        if status == 502 {
            assert_eq!(r.headers()["x-iris-proxy-diagnostic"], "upstream_non_media");
        }
        if status == 206 {
            let mut req = HeaderMap::new();
            req.insert(header::RANGE, range.unwrap().parse().unwrap());
            let total = self.o.data.len();
            let (first, last) = bounds(&req, total).unwrap();
            assert_eq!(cr, format!("bytes {first}-{last}/{total}"));
        } else {
            assert_eq!(cr, "-");
        }
        r
    }

    async fn check(&self, r: reqwest::Response, expected: &[u8]) {
        let data = r.bytes().await.ok().expect("complete body");
        assert!(data.as_ref() == expected);
        eprintln!(
            "{}#{} read={} exact=true closed",
            self.o.alias,
            self.o.attempt.load(SeqCst),
            data.len()
        );
    }
}

#[tokio::test]
async fn retained_and_revoked_reopen() {
    for mode in [Mode::Plain, Mode::Missing, Mode::Html] {
        let f = Fixture::new(mode).await;
        let handle = f.proxy.register_stream(f.spec.clone()).await.unwrap();
        let url = &handle.engine_uri;
        eprintln!("{} registered", f.o.alias);
        let (code, expected) = match mode {
            Mode::Missing => (424, &[][..]),
            Mode::Html => (502, &[][..]),
            _ => (200, &f.o.data[..]),
        };
        let mut r = f.open(url, "initial", None, code).await;
        if mode == Mode::Plain {
            let first = r.chunk().await.ok().flatten().expect("initial bytes");
            assert!(first.len() < expected.len() && first == expected[..first.len()]);
            drop(r);
            eprintln!(
                "{}#1 read={} exact=true partial-close",
                f.o.alias,
                first.len()
            );
        } else {
            f.check(r, expected).await;
        }
        let r = f.open(url, "retained-reopen", None, code).await;
        f.check(r, expected).await;
        f.proxy.release_stream(&handle.task_id).await.unwrap();
        eprintln!("{} revoked", f.o.alias);
        let r = f.open(url, "revoked-reopen", None, 404).await;
        f.check(r, &[]).await;
        if mode == Mode::Plain {
            let next = f.proxy.register_stream(f.spec.clone()).await.unwrap();
            f.proxy.release_stream(&handle.task_id).await.unwrap();
            eprintln!("{} registered-new then duplicate-old-release", f.o.alias);
            let r = f
                .open(&next.engine_uri, "new-registration", None, 200)
                .await;
            f.check(r, expected).await;
            f.proxy.release_stream(&next.task_id).await.unwrap();
        }
    }
}

#[tokio::test]
async fn mp4_probes_preserve_main() {
    let f = Fixture::new(Mode::Ranged).await;
    let h = f.proxy.register_stream(f.spec.clone()).await.unwrap();
    let url = &h.engine_uri;
    let data = &f.o.data;
    let alias = &f.o.alias;
    eprintln!("{alias} registered");
    let mut main = f.open(url, "main", Some("bytes=0-"), 206).await;
    let mut read = Vec::new();
    while read.len() < MIB {
        let part = main.chunk().await.ok().flatten().expect("first slice");
        read.extend_from_slice(&part);
    }
    assert!(read == data[..MIB]);
    // All five main slices plus HEAD have reached the origin. The second slice remains gated.
    timeout(Duration::from_secs(4), async {
        while f.o.calls.load(SeqCst) < 6 {
            tokio::task::yield_now().await;
        }
    })
    .await
    .expect("main origin calls");
    eprintln!("{alias}#1 read={} exact=true gated", read.len());
    let head = f.open(url, "head-probe", Some("bytes=0-127"), 206).await;
    f.check(head, &data[..128]).await;
    let tail = f.open(url, "tail-probe", Some("bytes=-256"), 206).await;
    f.check(tail, &data[data.len() - 256..]).await;
    f.o.resume.notify_one();
    loop {
        match main.chunk().await {
            Ok(Some(part)) => read.extend_from_slice(&part),
            Ok(None) => break,
            Err(_) => panic!("{alias}#1 main interrupted after {} bytes", read.len()),
        }
    }
    eprintln!(
        "{alias}#1 read={} exact={} closed",
        read.len(),
        read == data[..]
    );
    assert!(read == data[..], "main interrupted by probe");
    let r = f.open(url, "retained-reopen", Some("bytes=0-"), 206).await;
    f.check(r, data).await;
    let r = f.open(url, "seek", Some("bytes=2097163-"), 206).await;
    f.check(r, &data[2097163..]).await;
    f.proxy.release_stream(&h.task_id).await.unwrap();
    eprintln!("{alias} revoked");
    let r = f.open(url, "revoked-reopen", None, 404).await;
    f.check(r, &[]).await;
}
