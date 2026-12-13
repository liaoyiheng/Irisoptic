use std::net::Ipv4Addr;

use serde_json::json;
use url::Url;

use super::*;

#[tokio::test]
async fn validates_and_consumes_token_once_and_closes_replaced_route() {
    let server = SearchInputServer::new(Ipv4Addr::LOCALHOST.into(), |_| true).unwrap();
    let mut events = server.subscribe_events();
    let session = server
        .start_search_input(4, SearchMode::Sources)
        .await
        .unwrap();
    let url = Url::parse(&session.url).unwrap();
    let origin = url.origin().ascii_serialization();
    let api = url.join("/api/search-input").unwrap();
    let token = url.fragment().unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    let submit = |submission, text: &str| {
        client
            .post(api.clone())
            .header("origin", origin.clone())
            .json(&json!({"token": token, "submissionId": submission, "text": text}))
    };
    let unrelated = client
        .get(url.join("/dlna/device.xml").unwrap())
        .send()
        .await
        .unwrap();
    assert_eq!(unrelated.status(), StatusCode::NOT_FOUND);
    let wrong = client
        .post(api.clone())
        .header("origin", "https://example.test")
        .send()
        .await
        .unwrap();
    assert_eq!(wrong.status(), StatusCode::FORBIDDEN);
    let oversized = submit("id", &"x".repeat(4096)).send().await.unwrap();
    assert_eq!(oversized.status(), StatusCode::PAYLOAD_TOO_LARGE);
    let malformed = submit("id", "\0").send().await.unwrap();
    assert_eq!(malformed.status(), StatusCode::BAD_REQUEST);
    for _ in 0..2 {
        assert_eq!(
            submit("id", "雨季").send().await.unwrap().status(),
            StatusCode::OK
        );
    }
    let LanEvent::SearchInputAccepted(accepted) = events.recv().await.unwrap() else {
        panic!("expected input")
    };
    assert_eq!(accepted.text, "雨季");
    assert!(events.try_recv().is_err());
    assert_eq!(
        submit("new", "雨季").send().await.unwrap().status(),
        StatusCode::GONE
    );
    server
        .start_search_input(5, SearchMode::Tmdb)
        .await
        .unwrap();
    assert_eq!(
        events.recv().await.unwrap(),
        LanEvent::SearchInputClosed { route_id: 4 }
    );
    server.stop_search_input(5).await;
}
