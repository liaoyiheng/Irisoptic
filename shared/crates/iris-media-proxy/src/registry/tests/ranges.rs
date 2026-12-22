use std::{
    convert::Infallible,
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
use futures_util::{StreamExt, stream};
use parking_lot::Mutex;
use tokio::{
    task::JoinHandle,
    time::{sleep, timeout},
};

use super::{StreamProxyServer, listen, spec};

const MIB: usize = 1024 * 1024;
const TOTAL: usize = 5 * MIB + 17;

#[derive(Default)]
struct Stats {
    heads: AtomicUsize,
    gets: Mutex<Vec<String>>,
    active: AtomicUsize,
    peak: AtomicUsize,
}

struct Active(Arc<Stats>);

impl Drop for Active {
    fn drop(&mut self) {
        self.0.active.fetch_sub(1, SeqCst);
    }
}

#[derive(Clone)]
struct Origin {
    stats: Arc<Stats>,
    size: usize,
    head_status: u16,
    ignore_range: bool,
    stall_before: usize,
}

impl Default for Origin {
    fn default() -> Self {
        Self {
            stats: Arc::default(),
            size: TOTAL,
            head_status: 200,
            ignore_range: false,
            stall_before: 0,
        }
    }
}

fn data(start: usize, end: usize) -> Bytes {
    Bytes::from((start..=end).map(|i| (i % 251) as u8).collect::<Vec<_>>())
}

async fn media(State(origin): State<Origin>, method: Method, headers: HeaderMap) -> Response<Body> {
    let stats = origin.stats;
    let builder = Response::builder()
        .header(header::ACCEPT_RANGES, "bytes")
        .header(header::CONTENT_TYPE, "video/x-matroska")
        .header(header::ETAG, "\"v1\"");
    if method == Method::HEAD {
        stats.heads.fetch_add(1, SeqCst);
        return builder
            .status(origin.head_status)
            .header(header::CONTENT_LENGTH, origin.size)
            .body(Body::empty())
            .unwrap();
    }
    let range = headers
        .get(header::RANGE)
        .map(|s| s.to_str().unwrap())
        .unwrap_or_default();
    stats.gets.lock().push(range.to_owned());
    if range.is_empty() || origin.ignore_range {
        return builder.body(Body::from(data(0, origin.size - 1))).unwrap();
    }
    let (start, end) = range
        .strip_prefix("bytes=")
        .unwrap()
        .split_once('-')
        .unwrap();
    let start = start.parse::<usize>().unwrap();
    let end = end.parse::<usize>().unwrap_or(origin.size - 1);
    let active = stats.active.fetch_add(1, SeqCst) + 1;
    stats.peak.fetch_max(active, SeqCst);
    let guard = Active(stats);
    let body = if start < origin.stall_before {
        // Let the proxy inspect the prefix, then hold the slice open until cancellation.
        let prefix = stream::iter([Ok::<_, Infallible>(data(start, end.min(start + 511)))]);
        let stalled = stream::once(async move {
            let _active = guard;
            std::future::pending::<Result<Bytes, Infallible>>().await
        });
        Body::from_stream(prefix.chain(stalled))
    } else {
        Body::from_stream(stream::once(async move {
            let _active = guard;
            sleep(Duration::from_millis(25)).await;
            Ok::<_, Infallible>(data(start, end))
        }))
    };
    builder
        .status(206)
        .header(header::CONTENT_LENGTH, end - start + 1)
        .header(
            header::CONTENT_RANGE,
            format!("bytes {start}-{end}/{}", origin.size),
        )
        .body(body)
        .unwrap()
}

struct Fixture {
    proxy: StreamProxyServer,
    id: String,
    url: String,
    client: reqwest::Client,
    stats: Arc<Stats>,
    server: JoinHandle<()>,
}

impl Drop for Fixture {
    fn drop(&mut self) {
        self.server.abort();
    }
}

impl Fixture {
    async fn new(origin: Origin) -> Self {
        let listener = listen().await;
        let addr = listener.local_addr().unwrap();
        let stats = origin.stats.clone();
        let app = Router::new()
            .route(
                "/entry",
                get(|| async {
                    (
                        axum::http::StatusCode::FOUND,
                        [(header::LOCATION, "/video.mkv")],
                    )
                }),
            )
            .route("/video.mkv", get(media))
            .with_state(origin);
        let server = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
        let proxy =
            StreamProxyServer::with_lan(Some(std::net::Ipv4Addr::LOCALHOST.into())).unwrap();
        let handle = proxy
            .register_stream(spec(format!("http://{addr}/entry")))
            .await
            .unwrap();
        let client = reqwest::Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(10))
            .build()
            .unwrap();
        Self {
            proxy,
            id: handle.task_id,
            url: handle.engine_uri,
            client,
            stats,
            server,
        }
    }

    async fn until(&self, condition: impl Fn(&Stats) -> bool) {
        timeout(Duration::from_secs(4), async {
            while !condition(&self.stats) {
                sleep(Duration::from_millis(5)).await;
            }
        })
        .await
        .expect("upstream activity did not reach expected state");
    }
}

#[tokio::test(flavor = "multi_thread", worker_threads = 4)]
async fn concurrent_ranges_reassemble_every_byte_after_head_or_405() {
    for head_status in [200, 405] {
        let f = Fixture::new(Origin {
            head_status,
            ..Origin::default()
        })
        .await;
        let result = f.client.get(&f.url).send().await.unwrap();
        assert_eq!(result.status(), 200);
        assert_eq!(result.content_length(), Some(TOTAL as u64));
        assert!(!result.headers().contains_key(header::CONTENT_RANGE));
        assert_eq!(result.bytes().await.unwrap(), data(0, TOTAL - 1));
        assert_eq!(f.stats.heads.load(SeqCst), 1);
        assert!((2..=4).contains(&f.stats.peak.load(SeqCst)));
        let gets = f.stats.gets.lock();
        assert_eq!(gets.len(), 6 + usize::from(head_status == 405));
        assert_eq!(gets[0] == "bytes=0-0", head_status == 405);
    }
}

#[tokio::test]
async fn seek_cancels_stalled_workers_and_starts_at_the_exact_offset() {
    let f = Fixture::new(Origin {
        stall_before: 4 * MIB,
        ..Origin::default()
    })
    .await;
    let old = f.client.get(&f.url).send().await.unwrap();
    f.until(|s| s.active.load(SeqCst) == 4).await;
    let start = 4 * MIB + 7;
    let end = TOTAL - 3;
    let result = f
        .client
        .get(&f.url)
        .header(header::RANGE, format!("bytes={start}-{end}"))
        .send()
        .await
        .unwrap();
    assert_eq!(result.status(), 206);
    assert_eq!(
        result.headers()[header::CONTENT_RANGE],
        format!("bytes {start}-{end}/{TOTAL}")
    );
    assert_eq!(result.bytes().await.unwrap(), data(start, end));
    f.until(|s| s.active.load(SeqCst) == 0).await;
    assert!(old.bytes().await.is_err());
}

#[tokio::test]
async fn stalled_downstream_caps_preload_and_releases_all_cache_on_seek() {
    let f = Fixture::new(Origin {
        size: 40 * MIB,
        ..Origin::default()
    })
    .await;
    let task = f.proxy.registry.lock().0[&f.id].task.clone();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    // Hold the downstream Body without polling it so kernel send buffers cannot mask the bound.
    let open = |headers| {
        crate::transfer::respond(
            &client,
            task.clone(),
            match &task.source {
                crate::registry::Input::Http(s) => s.clone(),
                _ => panic!(),
            },
            &f.url,
            Method::GET,
            headers,
        )
    };
    let paused = open(HeaderMap::new()).await.unwrap();
    f.until(|s| s.gets.lock().len() >= 16 && s.active.load(SeqCst) == 0)
        .await;
    assert_eq!(f.stats.gets.lock().len(), 16);
    let mut headers = HeaderMap::new();
    headers.insert(header::RANGE, "bytes=-20".parse().unwrap());
    let read_tail = |headers| async {
        let response = open(headers).await.unwrap();
        axum::body::to_bytes(response.into_body(), 20)
            .await
            .unwrap()
    };
    let body = timeout(Duration::from_secs(4), read_tail(headers))
        .await
        .unwrap();
    assert_eq!(body, data(40 * MIB - 20, 40 * MIB - 1));
    assert_eq!(f.stats.gets.lock().len(), 17);
    let mut main = paused.into_body().into_data_stream();
    assert_eq!(main.next().await.unwrap().unwrap(), data(0, MIB - 1));
    f.until(|s| s.gets.lock().len() == 18 && s.active.load(SeqCst) == 0)
        .await;

    // An open-ended seek to the same offset must still discard the entire paused window.
    let mut headers = HeaderMap::new();
    let seek = format!("bytes={}-", 40 * MIB - 20);
    headers.insert(header::RANGE, seek.parse().unwrap());
    let body = timeout(Duration::from_secs(4), read_tail(headers))
        .await
        .unwrap();
    assert_eq!(body, data(40 * MIB - 20, 40 * MIB - 1));
    assert!(main.next().await.unwrap().is_err());
    assert_eq!(f.stats.gets.lock().len(), 19);
}

#[tokio::test]
async fn disconnect_and_release_drop_pending_upstream_bodies() {
    for release in [false, true] {
        let f = Fixture::new(Origin {
            stall_before: TOTAL,
            ..Origin::default()
        })
        .await;
        let response = f.client.get(&f.url).send().await.unwrap();
        f.until(|s| s.active.load(SeqCst) == 4).await;
        if release {
            let relay = f.proxy.register_lan_relay(&f.id).await.unwrap();
            f.proxy.release_stream(&f.id).await.unwrap();
            assert!(response.bytes().await.is_err());
            assert!(f.proxy.get_stream_stats(&relay.task_id).await.is_ok());
        } else {
            drop(response);
        }
        f.until(|s| s.active.load(SeqCst) == 0).await;
        assert_eq!(f.stats.gets.lock().len(), 4);
    }
}

#[tokio::test]
async fn parallel_small_gets_do_not_cancel_each_other() {
    let f = Fixture::new(Origin {
        size: 117,
        ..Origin::default()
    })
    .await;
    let get = || async {
        f.client
            .get(&f.url)
            .send()
            .await
            .unwrap()
            .bytes()
            .await
            .unwrap()
    };
    let (one, two) = tokio::join!(get(), get());
    assert_eq!(one, data(0, 116));
    assert_eq!(two, one);
}

#[tokio::test]
async fn ignored_range_and_small_files_keep_one_streaming_get() {
    for (size, head_status, ignore_range) in
        [(TOTAL, 405, true), (TOTAL, 200, true), (117, 200, false)]
    {
        let f = Fixture::new(Origin {
            size,
            head_status,
            ignore_range,
            ..Origin::default()
        })
        .await;
        let response = f.client.get(&f.url).send().await.unwrap();
        assert_eq!(response.status(), 200);
        assert_eq!(response.bytes().await.unwrap(), data(0, size - 1));
        assert_eq!(f.stats.gets.lock().len(), 1);
    }
}
