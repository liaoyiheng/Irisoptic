use super::*;
use iris_model::SearchOutcome;
use serde_json::{Value, json};
use tokio::sync::Notify;

#[test]
fn weak_matches_need_order_coverage_and_proximity() {
    for (query, title, tier) in [
        ("超级倒霉日", "超级倒霉日（2025）", 0),
        ("超级倒霉日", "超级倒霉日特辑", 1),
        ("超级倒霉日", "电影超级倒霉日", 2),
        ("超级倒霉日", "超级大倒霉日", 3),
        ("超级倒霉日", "超级倒霉", 3),
        ("超级倒霉日", "超级英雄 倒数第一 霉运终结 日常", 4),
        ("超级倒霉日", "超级英雄日记", 4),
        ("超级倒霉日", "日霉倒级超", 4),
        ("超级", "超高级", 4),
        ("明明天", "明天", 4),
    ] {
        assert_eq!(title_tier(query, title), tier, "{query} / {title}");
    }
}

#[derive(Default)]
struct RetryFixture {
    attempted: Mutex<HashSet<String>>,
    release_slow: Notify,
}

#[async_trait::async_trait]
impl SearchAdapter for RetryFixture {
    async fn search_site(
        &self,
        site: &SourceSite,
        _: &str,
        page: u32,
        _: bool,
        _: CancellationToken,
    ) -> Result<PageResult<SearchCard>, IrisError> {
        if site.key == "slow" {
            self.release_slow.notified().await;
        } else if self.attempted.lock().insert(site.key.clone()) {
            let code = if site.key == "timeout" {
                ErrorCode::Timeout
            } else {
                ErrorCode::Network
            };
            return Err(IrisError::new(code, "站点不可用"));
        }
        let items = ["雨夜日记", "星空旅行番外", "星空旅行", "星空旅行第二季"]
            .into_iter()
            .map(|title| SearchCard {
                media_key: MediaKey {
                    config_id: "pack:test".into(),
                    site_key: site.key.clone(),
                    item_id: title.into(),
                },
                title: title.into(),
                vod_pic_landscape: None,
                vod_pic_hd: None,
                poster_url: None,
                remarks: None,
                year: None,
                site_name: None,
                pack_name: None,
            })
            .collect();
        Ok(PageResult {
            items,
            page,
            page_count: Some(1),
            next_cursor: None,
        })
    }
}

fn assert_ranked_event(event: SiteSearchEvent) {
    let mut payload = serde_json::to_value(event).unwrap();
    assert_eq!(payload["siteGroup"], "4k-pan");
    assert_eq!(payload["bestTier"], 0);
    let items = payload["items"].as_array().unwrap();
    let tiers: Vec<_> = items
        .iter()
        .map(|item| item["titleTier"].as_u64().unwrap())
        .collect();
    assert_eq!(tiers, [0, 1, 1, 4]);
    assert_eq!(items[0]["title"], "星空旅行");
    assert_eq!(items[1]["title"], "星空旅行番外");
    assert_eq!(items[2]["title"], "星空旅行第二季");
    payload.as_object_mut().unwrap().remove("siteGroup");
    payload.as_object_mut().unwrap().remove("bestTier");
    for item in payload["items"].as_array_mut().unwrap() {
        item.as_object_mut().unwrap().remove("titleTier");
    }
    let legacy: SiteSearchEvent = serde_json::from_value(payload).unwrap();
    let SiteSearchEvent::SiteFinished {
        items,
        site_group,
        best_tier,
        ..
    } = legacy
    else {
        panic!()
    };
    assert_eq!(best_tier, 4);
    assert!(site_group.is_empty());
    assert!(items.iter().all(|item| item.title_tier == 4));
}

async fn receive(search: &mut SearchHandle) -> SiteSearchEvent {
    tokio::time::timeout(Duration::from_secs(1), search.recv())
        .await
        .unwrap()
        .unwrap()
}

#[tokio::test]
async fn retry_failed_and_timed_out_sites_while_another_site_is_pending() {
    let sites: Vec<SourceSite> = ["failed", "timeout", "slow"]
        .into_iter()
        .map(|key| {
            serde_json::from_value(json!({
                "key": key, "name": key, "searchable": true, "irisMeta": {"group":"4k-pan"}
            }))
            .unwrap()
        })
        .collect();
    let adapter = Arc::new(RetryFixture::default());
    let coordinator = SearchCoordinator::new(3, Duration::from_secs(10));
    let identity = VodPackIdentity {
        config_id: "pack:test".into(),
        pack_id: "test".into(),
        subscription_fingerprint: Vec::new(),
        pack_name: "test".into(),
    };
    let mut search = coordinator.submit_with_adapter(
        identity,
        &sites,
        adapter.clone(),
        "星空旅行".into(),
        false,
    );
    let id = search.request_id();
    for _ in 0..2 {
        let event = receive(&mut search).await;
        let payload: Value = serde_json::to_value(event).unwrap();
        assert_eq!(payload["bestTier"], 4);
        assert!(payload["items"].as_array().unwrap().is_empty());
    }
    assert!(!coordinator.retry_site(id + 1, "failed"));
    assert!(!coordinator.retry_site(id, "slow"));
    assert!(coordinator.retry_site(id, "failed"));
    assert!(!search.retry_site("failed"));
    assert!(search.retry_site("timeout"));
    for _ in 0..2 {
        let event = receive(&mut search).await;
        assert!(matches!(&event, SiteSearchEvent::SiteFinished {
            request_id, site_key, status: SiteSearchStatus::Ready, ..
        } if *request_id == id && site_key != "slow"));
        assert_ranked_event(event);
    }
    assert_eq!(search.hits().len(), 8);
    assert!(!coordinator.retry_site(id, "failed"));
    adapter.release_slow.notify_one();
    assert_ranked_event(receive(&mut search).await);
    assert!(matches!(
        receive(&mut search).await,
        SiteSearchEvent::SearchFinished {
            outcome: SearchOutcome::Ready,
            ..
        }
    ));
}
