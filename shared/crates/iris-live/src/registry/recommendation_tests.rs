use super::*;
use iris_model::{FakeClock, HttpRequest, HttpResponse, MemorySecureStore};

struct SecondPage;

#[async_trait]
impl HttpFetcher for SecondPage {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let query_has_page = || {
            url.query_pairs()
                .any(|(key, value)| key == "page" && value == "2")
        };
        let body = match (url.host_str(), url.path()) {
            (Some("api.bilibili.com"), "/x/frontend/finger/spi") => {
                return Ok(HttpResponse::new(404, ""));
            }
            (Some("api.live.bilibili.com"), "/room/v3/area/getRoomList") => {
                assert!(query_has_page());
                return Ok(HttpResponse::new(404, ""));
            }
            (Some("api.live.bilibili.com"), "/xlive/web-interface/v1/second/getListByArea") => {
                assert!(query_has_page());
                r#"{"code":0,"data":{"has_more":true,"list":[{"roomid":21,"title":"Bilibili 2"}]}}"#
            }
            (Some("www.huya.com"), "/cache.php") => {
                assert!(query_has_page());
                r#"{"data":{"totalPage":3,"datas":[{"profileRoom":"22","introduction":"Huya 2"}]}}"#
            }
            (Some("www.douyu.com"), "/japi/weblist/apinc/allpage/6/2") => {
                r#"{"error":0,"data":{"pgcnt":3,"rl":[{"rid":23,"rn":"Douyu 2"}]}}"#
            }
            _ => panic!("Unexpected directory request: {url}"),
        };
        Ok(HttpResponse::new(200, body))
    }
}

#[tokio::test]
async fn recommended_page_routes_page_two_and_parses_each_platform() {
    let host = PLATFORMS
        .into_iter()
        .map(|platform| {
            (
                platform,
                HostCapabilities {
                    can_discover: true,
                    ..Default::default()
                },
            )
        })
        .collect();
    let service = LiveService::new(
        Arc::new(SecondPage),
        Arc::new(MemorySecureStore::default()),
        Arc::new(FakeClock::default()),
        host,
    );
    let results = service
        .recommended_page(None, 2, &CancellationToken::new())
        .await;
    assert_eq!(results.len(), 3);
    for (platform, id, title) in [
        (LivePlatform::Bilibili, "21", "Bilibili 2"),
        (LivePlatform::Huya, "22", "Huya 2"),
        (LivePlatform::Douyu, "23", "Douyu 2"),
    ] {
        let page = results[&platform].as_ref().unwrap();
        assert_eq!(page.next_page, Some(3));
        assert_eq!(page.rooms.len(), 1);
        assert_eq!(page.rooms[0].room.key.platform, platform);
        assert_eq!(page.rooms[0].room.key.room_id, id);
        assert_eq!(page.rooms[0].room.title, title);
    }
}
