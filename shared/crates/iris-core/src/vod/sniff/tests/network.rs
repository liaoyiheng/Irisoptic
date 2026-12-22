use super::*;
use axum::{Router, http::HeaderMap, response::Redirect, routing::get};
use tokio::net::TcpListener;

#[tokio::test]
async fn h1_loopback_hls_child_and_redirect_drop_sensitive_headers() {
    let f = Fixture::new().await;
    let pending = f.select(0).await;
    assert!(pending["headers"]["Authorization"].is_string());
    let local = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
    let cross = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
    let local_origin = format!("http://{}", local.local_addr().unwrap());
    let other_origin = format!("http://{}", cross.local_addr().unwrap());
    let (tx, mut rx) = mpsc::unbounded_channel();
    let segment = other_origin.clone();
    let upstream = Router::new()
        .route(
            "/manifest",
            get({
                let tx = tx.clone();
                move |h: HeaderMap| async move {
                    tx.send((h.contains_key("cookie"), h.contains_key("authorization")))
                        .unwrap();
                    format!(
                        "#EXTM3U\n#EXTINF:1,\n{segment}/part\n#EXTINF:1,\n/next\n#EXT-X-ENDLIST\n"
                    )
                }
            }),
        )
        .route(
            "/next",
            get({
                let tx = tx.clone();
                move |h: HeaderMap| async move {
                    tx.send((h.contains_key("cookie"), h.contains_key("authorization")))
                        .unwrap();
                    Redirect::temporary(&format!("{other_origin}/part"))
                }
            }),
        );
    let other = Router::new().route(
        "/part",
        get(move |h: HeaderMap| async move {
            tx.send((h.contains_key("cookie"), h.contains_key("authorization")))
                .unwrap();
            vec![0_u8; 128]
        }),
    );
    let a = tokio::spawn(async move { axum::serve(local, upstream).await.unwrap() });
    let b = tokio::spawn(async move { axum::serve(cross, other).await.unwrap() });
    let mut input = params("H1", &pending);
    input["url"] = json!(format!("{local_origin}/manifest"));
    let result = check(&f.core, "H1", input).await;
    let uri = result["data"]["playRequest"]["engineUri"].as_str().unwrap();
    let client = iris_net::build_http_client().unwrap();
    let response = client.get(uri).send().await.ok().unwrap();
    assert!(response.status().is_success());
    let manifest = response.text().await.ok().unwrap();
    let children: Vec<_> = manifest
        .lines()
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
        .collect();
    assert_eq!(children.len(), 2);
    let origin = url::Url::parse(uri).unwrap().origin();
    for child in children {
        assert!(url::Url::parse(child).unwrap().origin() == origin);
        let part = client.get(child).send().await.ok().unwrap();
        assert!(part.status().is_success());
        assert_eq!(part.bytes().await.ok().unwrap().len(), 128);
    }
    for expected in [(true, false), (false, false), (true, false), (false, false)] {
        assert_eq!(rx.try_recv().unwrap(), expected);
    }
    assert!(rx.try_recv().is_err());
    f.stop(&pending).await;
    assert_eq!(
        client.get(uri).send().await.ok().unwrap().status().as_u16(),
        404
    );
    f.no_history();
    a.abort();
    b.abort();
    let _ = tokio::join!(a, b);
}
