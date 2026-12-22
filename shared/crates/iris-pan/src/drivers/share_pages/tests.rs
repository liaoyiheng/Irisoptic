use std::{
    collections::BTreeMap,
    sync::atomic::{AtomicUsize, Ordering},
};

use iris_model::{HttpFetcher, HttpRequest, HttpResponse, IrisError};
use serde_json::{Value, json};

use crate::driver::{PanContext, PanShareRef};
use crate::drivers::all_drivers;

struct Fixture {
    pan: &'static str,
    requests: AtomicUsize,
    repeated: bool,
}

#[async_trait::async_trait]
impl HttpFetcher for Fixture {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url().unwrap();
        if url.path().ends_with("/getShareInfoByCodeV2.action") {
            assert_eq!(self.pan, "p189");
            return Ok(HttpResponse::new(
                200,
                r#"{"shareId":"share-id","fileId":"parent","isFolder":true,"shareMode":"0"}"#,
            ));
        }
        let page = self.requests.fetch_add(1, Ordering::SeqCst);
        let query: BTreeMap<_, _> = url.query_pairs().collect();
        let param =
            |key: &str, expected: String| assert_eq!(query[key], expected, "{} {key}", self.pan);
        let payload = match self.pan {
            "p115" => {
                assert_eq!(url.path(), "/share/snap");
                param("cid", "parent".into());
                param("offset", (page * 200).to_string());
                param("limit", "200".into());
                let start = if self.repeated { 0 } else { page * 200 };
                let files = entries(
                    start,
                    if page == 0 || self.repeated { 200 } else { 3 },
                    |id, name| json!({"fid":id,"n":name,"s":5}),
                );
                json!({"state":true, "data":{"count":if self.repeated {600} else {203},"list":files}})
            }
            "p189" => {
                assert!(url.path().ends_with("/listShareDir.action"));
                param("shareDirFileId", "parent".into());
                param("pageNum", (page + 1).to_string());
                param("pageSize", "100".into());
                let files = entries(
                    page * 100,
                    if page == 0 { 100 } else { 3 },
                    |id, name| json!({"id":id,"name":name,"size":5}),
                );
                json!({"res_code":0,"fileListAO":{"recordCount":103,"fileList":files}})
            }
            "p123" => {
                assert!(url.path().ends_with("/share/get"));
                param("ParentFileId", "parent".into());
                param("Page", (page + 1).to_string());
                param("next", "0".into());
                param("limit", "100".into());
                let files = entries(
                    page * 100,
                    if page == 0 { 100 } else { 3 },
                    |id, name| json!({"FileId":id,"FileName":name,"Size":5,"Etag":"sample"}),
                );
                json!({"code":0,"data":{"Next":if page == 0 {"100"} else {"-1"},"InfoList":files}})
            }
            "p139" => {
                assert!(url.path().ends_with("/getOutLinkInfoV6"));
                let body: Value = serde_json::from_slice(&request.body.unwrap()).unwrap();
                let req = &body["getOutLinkInfoReq"];
                assert_eq!(req["pCaID"], "parent");
                assert_eq!(req["bNum"], page * 200 + 1);
                assert_eq!(req["eNum"], (page + 1) * 200);
                let files = entries(
                    page * 200,
                    if page == 0 { 200 } else { 3 },
                    |id, name| json!({"coID":id,"coName":name,"coSize":5}),
                );
                json!({"data":{"coLst":files,"caLst":[]}})
            }
            _ => unreachable!(),
        };
        Ok(HttpResponse::new(200, payload.to_string()))
    }
}

fn entries(start: usize, count: usize, make: impl Fn(usize, String) -> Value) -> Vec<Value> {
    (start..start + count)
        .map(|id| make(id + 1, format!("video-{id}.mp4")))
        .collect()
}

async fn expand(
    fixture: &Fixture,
) -> Result<crate::driver::PanShareListOutcome, crate::driver::PanError> {
    let driver = all_drivers()
        .into_iter()
        .find(|driver| driver.id() == fixture.pan)
        .unwrap();
    let creds = if fixture.pan == "p115" {
        BTreeMap::from([("cookie".into(), "UID=a; CID=b; SEID=c; KID=d".into())])
    } else {
        BTreeMap::new()
    };
    let ctx = PanContext {
        fetcher: fixture,
        creds: &creds,
        cancel: Default::default(),
        transfer: None,
    };
    let share = PanShareRef {
        pan: fixture.pan.into(),
        share_id: "fixture".into(),
        pwd: None,
        raw_url: String::new(),
    };
    driver.expand_share(&ctx, &share, Some("parent")).await
}

#[tokio::test]
async fn large_share_directories_include_entries_after_the_first_page() {
    for (pan, expected) in [("p115", 203), ("p189", 103), ("p123", 103), ("p139", 203)] {
        let fixture = Fixture {
            pan,
            requests: AtomicUsize::new(0),
            repeated: false,
        };
        let outcome = expand(&fixture).await.unwrap();
        assert_eq!(outcome.next_cursor, None);
        assert_eq!(fixture.requests.load(Ordering::SeqCst), 2);
        assert_eq!(outcome.files.len(), expected);
        for (i, item) in outcome.files.iter().enumerate() {
            assert_eq!(item.name, format!("video-{i}.mp4"));
            assert_eq!(item.pdir_fid.as_deref(), Some("parent"));
        }
    }
}

#[tokio::test]
async fn repeated_share_page_fails_without_paging_forever() {
    let fixture = Fixture {
        pan: "p115",
        requests: AtomicUsize::new(0),
        repeated: true,
    };
    let result = expand(&fixture).await;
    assert!(matches!(
        result,
        Err(crate::driver::PanError::Network { .. })
    ));
    assert_eq!(fixture.requests.load(Ordering::SeqCst), 2);
}
