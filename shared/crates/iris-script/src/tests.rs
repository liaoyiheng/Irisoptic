use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use iris_model::{
    EpisodeItem, HeaderEntry, IrisError, MediaKey, ResolveOutcome, SiteDescriptor, SourceProtocol,
};
use iris_net::{BoxFuture, HttpFetcher};
use iris_source::SourceAdapter;
use tokio_util::sync::CancellationToken;

use crate::{JsRuntimeConfig, JsSpiderAdapter, JsSpiderEngine};

const SAMPLE_SPIDER_JS: &str = include_str!("../../../fixtures/sample_drpy_spider.js");

const MOCK_HOME_HTML: &str = r#"<!doctype html>
<html>
<body>
  <nav class="cats">
    <a data-tid="1">电影</a>
    <a data-tid="2">剧集</a>
  </nav>
  <div class="vod-list">
    <div class="vod-card">
      <a data-id="v201" href="/detail/v201">
        <img src="/img/v201.jpg" />
        <span class="title">深空回响</span>
        <span class="badge">HD</span>
      </a>
    </div>
    <div class="vod-card">
      <a data-id="v202" href="/detail/v202">
        <img src="https://cdn.irisoptic.invalid/img/v202.jpg" />
        <span class="title">微光纪元</span>
        <span class="badge">更新至12集</span>
      </a>
    </div>
  </div>
</body>
</html>"#;

const MOCK_CAT_HTML: &str = r#"<div class="vod-list">
  <div class="vod-card">
    <a data-id="v301">
      <img src="/img/v301.jpg" />
      <span class="title">极光航线</span>
      <span class="badge">4K</span>
    </a>
  </div>
</div>"#;

const MOCK_SEARCH_HTML: &str = r#"<div class="vod-list">
  <div class="vod-card">
    <a data-id="v201">
      <img src="/img/v201.jpg" />
      <span class="title">深空回响</span>
      <span class="badge">HD</span>
    </a>
  </div>
</div>"#;

const MOCK_DETAIL_HTML: &str = r#"<!doctype html>
<html>
<body>
  <h1 class="vod-title">深空回响</h1>
  <img class="poster" src="/img/v201_large.jpg" />
  <div class="vod-meta">
    <span class="remarks">全2集</span>
    <span class="year">2026</span>
  </div>
  <p class="vod-desc">测试用脱敏剧情简介</p>
  <div class="episodes">
    <a href="ep_01">第1集</a>
    <a href="ep_02">第2集</a>
  </div>
</body>
</html>"#;

struct MockHtmlFetcher {
    requests: Mutex<Vec<(String, Vec<HeaderEntry>)>>,
}

impl MockHtmlFetcher {
    fn new() -> Arc<Self> {
        Arc::new(Self {
            requests: Mutex::new(Vec::new()),
        })
    }

    fn recorded(&self) -> Vec<(String, Vec<HeaderEntry>)> {
        self.requests.lock().expect("lock requests").clone()
    }
}




impl HttpFetcher for MockHtmlFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let url_owned = url.to_string();
        let headers_owned = headers.to_vec();
        Box::pin(async move {
            if cancel.is_cancelled() {
                return Err(IrisError::Cancelled);
            }
            self.requests
                .lock()
                .expect("lock requests")
                .push((url_owned.clone(), headers_owned));

            if url_owned == "https://mock.irisoptic.invalid/drpy/tpl.js" || url_owned.contains("/rules/") {
                Ok(MOCK_TPL_MODULE_JS.to_string())
            } else if url_owned == "https://mock.irisoptic.invalid/home" || url_owned.ends_with("/home") || url_owned == "https://mock.irisoptic.invalid/index.php/vod/type/id/1.html" {
                Ok(MOCK_HOME_HTML.to_string())
            } else if url_owned.contains("/cat/") || url_owned.contains("/vod/show/") {
                Ok(MOCK_CAT_HTML.to_string())
            } else if url_owned.contains("/search?") || url_owned.contains("/vod/search/") {
                Ok(MOCK_SEARCH_HTML.to_string())
            } else if url_owned.contains("/detail/") || url_owned.contains("/vod/detail/") {
                Ok(MOCK_DETAIL_HTML.to_string())
            } else {
                Ok(MOCK_HOME_HTML.to_string())
            }
        })
    }
}




fn sample_site() -> SiteDescriptor {
    SiteDescriptor {
        key: "demo_drpy".to_string(),
        name: "Demo DRPY".to_string(),
        raw_type: 3,
        protocol: SourceProtocol::SpiderJs,
        api: "https://mock.irisoptic.invalid/spider.js".to_string(),
        play_url: None,
        ext: Some("ext-token-01".to_string()),
        searchable: true,
        quick_search: true,
        filterable: true,
        changeable: true,
        enabled: true,
        support_reason: None,
        jar: None,
        player_type: None,
        timeout_sec: None,
        click: None,
    }
}




#[tokio::test]
async fn sample_drpy_spider_runs_all_five_source_adapter_actions() {
    let fetcher = MockHtmlFetcher::new();
    let adapter = JsSpiderAdapter::new(
        "cfg-js",
        sample_site(),
        SAMPLE_SPIDER_JS,
        fetcher.clone(),
        JsRuntimeConfig::default(),
    );

    // 1. home
    let home = adapter.home(CancellationToken::new()).await.expect("home ok");
    assert_eq!(home.categories.len(), 2);
    assert_eq!(home.categories[0].id, "1");
    assert_eq!(home.categories[0].name, "电影");
    assert_eq!(home.categories[1].id, "2");
    assert_eq!(home.recommendations.len(), 2);
    assert_eq!(home.recommendations[0].media_key.config_id, "cfg-js");
    assert_eq!(home.recommendations[0].media_key.item_id, "v201");
    assert_eq!(
        home.recommendations[0].poster_url.as_deref(),
        Some("https://mock.irisoptic.invalid/img/v201.jpg")
    );
    assert_eq!(
        home.recommendations[1].poster_url.as_deref(),
        Some("https://cdn.irisoptic.invalid/img/v202.jpg")
    );

    let recorded = fetcher.recorded();
    assert_eq!(recorded[0].0, "https://mock.irisoptic.invalid/home");
    assert!(
        recorded[0]
            .1
            .iter()
            .any(|h| h.name == "X-Spider-Ext" && h.value == "ext-token-01")
    );

    // 2. list
    let page = adapter
        .list("1", &BTreeMap::new(), 2, CancellationToken::new())
        .await
        .expect("list ok");
    assert_eq!(page.page, 2);
    assert_eq!(page.page_count, Some(3));
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].media_key.item_id, "v301");
    assert_eq!(page.items[0].title, "极光航线");

    // 3. search
    let search_page = adapter
        .search("深空", 1, CancellationToken::new())
        .await
        .expect("search ok");
    assert_eq!(search_page.page, 1);
    assert_eq!(search_page.items.len(), 1);
    assert_eq!(search_page.items[0].title, "深空回响");

    // 4. detail
    let detail = adapter
        .detail("v201", CancellationToken::new())
        .await
        .expect("detail ok");
    assert_eq!(detail.media_key.item_id, "v201");
    assert_eq!(detail.title, "深空回响");
    assert_eq!(
        detail.poster_url.as_deref(),
        Some("https://mock.irisoptic.invalid/img/v201_large.jpg")
    );
    assert_eq!(detail.remarks.as_deref(), Some("全2集"));
    assert_eq!(detail.year.as_deref(), Some("2026"));
    assert_eq!(detail.description.as_deref(), Some("测试用脱敏剧情简介"));
    assert_eq!(detail.lines.len(), 1);
    assert_eq!(detail.lines[0].key, "LineA");
    assert_eq!(detail.lines[0].episodes.len(), 2);
    assert_eq!(detail.lines[0].episodes[0].token, "ep_01");

    // 5. resolve (verifies md5 + base64Encode + base64Decode)
    let ep = detail.lines[0].episodes[0].clone();
    let expected_sig = crate::host::md5_hex("LineA:ep_01");
    let expected_b64 = crate::host::base64_encode("LineA|ep_01");
    let outcome = adapter
        .resolve(
            detail.media_key.clone(),
            "LineA",
            &ep,
            9,
            CancellationToken::new(),
        )
        .await
        .expect("resolve ok");

    match outcome {
        ResolveOutcome::Direct(req) => {
            assert!(req.url.contains(&format!("sig={expected_sig}")));
            assert!(req.url.contains(&expected_b64) || req.url.contains("%3D"));
            assert_eq!(req.format_hint.as_deref(), Some("hls"));
            assert_eq!(req.request_generation, 9);
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "X-Iris-Sig" && h.value == expected_sig)
            );
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "X-Iris-Echo" && h.value == "LineA|ep_01")
            );
        }
        other => panic!("expected Direct resolve outcome, got {other:?}"),
    }
}




#[tokio::test]
async fn infinite_loop_script_is_interrupted_within_timeout() {
    let fetcher = MockHtmlFetcher::new();
    let engine = JsSpiderEngine::new(
        fetcher,
        JsRuntimeConfig {
            timeout_ms: 150,
            memory_limit_bytes: 16 * 1024 * 1024,
        },
    );

    let start = Instant::now();
    let err = engine
        .eval_script("while (true) {}", CancellationToken::new())
        .await
        .expect_err("infinite loop should be interrupted");
    let elapsed = start.elapsed();

    assert!(
        elapsed < Duration::from_secs(2),
        "expected prompt interruption, took {elapsed:?}"
    );
    assert!(
        matches!(&err, IrisError::Internal(msg) if msg.contains("timed out")),
        "expected timeout error, got {err:?}"
    );
}

#[tokio::test]
async fn supports_global_functions_and_needs_parser_outcome() {
    let script = r#"
        function play(flag, id, flagsJson) {
            return {
                parse: 1,
                url: "https://vip.irisoptic.invalid/watch/" + id,
                header: { "Referer": "https://ref.irisoptic.invalid/" }
            };
        }
    "#;
    let adapter = JsSpiderAdapter::new(
        "cfg-js",
        sample_site(),
        script,
        MockHtmlFetcher::new(),
        JsRuntimeConfig::default(),
    );
    let media_key = MediaKey {
        config_id: "cfg-js".to_string(),
        site_key: "demo_drpy".to_string(),
        item_id: "v1".to_string(),
    };
    let ep = EpisodeItem {
        key: "L1#1".to_string(),
        name: "第1集".to_string(),
        token: "tok99".to_string(),
    };

    let outcome = adapter
        .resolve(media_key, "L1", &ep, 3, CancellationToken::new())
        .await
        .expect("resolve ok");

    match outcome {
        ResolveOutcome::NeedsParser { raw_url, headers } => {
            assert_eq!(raw_url, "https://vip.irisoptic.invalid/watch/tok99");
            assert_eq!(headers.len(), 1);
            assert_eq!(headers[0].name, "Referer");
        }
        other => panic!("expected NeedsParser, got {other:?}"),
    }
}




#[tokio::test]
async fn cancelled_token_returns_cancelled_error() {
    let engine = JsSpiderEngine::new(MockHtmlFetcher::new(), JsRuntimeConfig::default());
    let cancel = CancellationToken::new();
    cancel.cancel();

    let err = engine
        .eval_script("1 + 1", cancel)
        .await
        .expect_err("expected cancelled error");
    assert_eq!(err, IrisError::Cancelled);
}

const MOCK_TPL_MODULE_JS: &str = r#"
export default {
  prefix: "TPL",
  formatTitle(title) {
    return this.prefix + ":" + title;
  }
};
"#;

const MOCK_ESM_SPIDER_JS: &str = r#"
import cheerio from "assets://js/lib/cheerio.min.js";
import "assets://js/lib/crypto-js.js";
import { gbkTool } from "assets://js/lib/gbk.js";
import tpl from "./tpl.js";

let initializedExt = "";

async function init(ext) {
  initializedExt = String(ext || "");
  local.set("esm", "ext", initializedExt);
  local.set("esm", "tmp", "to-delete");
  local.delete("esm", "tmp");
  console.log("esm init", initializedExt);
}

function home() {
  const res = req("https://mock.irisoptic.invalid/home", {
    method: "GET",
    headers: { "X-Init-Ext": local.get("esm", "ext") }
  });
  if (res.code !== 200 || typeof res.headers !== "object") {
    throw new Error("unexpected req response shape");
  }
  const $ = cheerio.load(res.content);
  const classes = [];
  $("nav.cats").find("a").each((i, el) => {
    classes.push({
      type_id: $(el).attr("data-tid"),
      type_name: $(el).text()
    });
  });

  const cards = $(".vod-list").find(".vod-card");
  if (cards.length !== 2) {
    throw new Error("expected 2 cards, got " + cards.length);
  }
  const firstTitle = cards.first().find(".title").text();
  const lastTitle = cards.last().find(".title").text();
  const eq1Id = cards.eq(1).find("a").attr("data-id");
  const innerHtml = cards.first().find("a").html();
  if (!innerHtml || !innerHtml.includes("深空回响") || firstTitle !== "深空回响" || lastTitle !== "微光纪元" || eq1Id !== "v202") {
    throw new Error("cheerio traversal mismatch");
  }

  const sig = CryptoJS.MD5(initializedExt).toString();
  const b64 = CryptoJS.enc.Base64.stringify(CryptoJS.enc.Utf8.parse("ok"));
  const gbkEncoded = gbkTool().encode("a");
  if (!sig || b64 !== "b2s=" || gbkEncoded !== "a" || local.get("esm", "tmp") !== "") {
    throw new Error("builtin module check failed");
  }

  const list = cards.map((_, el) => ({
    vod_id: $(el).find("a").attr("data-id"),
    vod_name: tpl.formatTitle($(el).find(".title").text()),
    vod_pic: $(el).find("img").attr("src"),
    vod_remarks: $(el).find(".badge").text()
  })).get();

  return JSON.stringify({ class: classes, list });
}

export default { init, home };
"#;

#[tokio::test]
async fn esm_drpy2_spider_loads_builtins_relative_modules_init_and_cheerio() {
    let fetcher = MockHtmlFetcher::new();
    let mut site = sample_site();
    site.api = "https://mock.irisoptic.invalid/drpy/drpy2.min.js".to_string();
    site.ext = Some("./rules/demo.js".to_string());

    let adapter = JsSpiderAdapter::new(
        "cfg-esm",
        site,
        MOCK_ESM_SPIDER_JS,
        fetcher.clone(),
        JsRuntimeConfig::default(),
    );

    let home = adapter.home(CancellationToken::new()).await.expect("esm home ok");
    assert_eq!(home.categories.len(), 2);
    assert_eq!(home.categories[0].id, "1");
    assert_eq!(home.categories[0].name, "电影");
    assert_eq!(home.recommendations.len(), 2);
    assert_eq!(home.recommendations[0].title, "TPL:深空回响");
    assert_eq!(home.recommendations[1].title, "TPL:微光纪元");

    let recorded = fetcher.recorded();
    assert_eq!(recorded[0].0, "https://mock.irisoptic.invalid/drpy/tpl.js");
    assert_eq!(recorded[1].0, "https://mock.irisoptic.invalid/home");
    assert!(
        recorded[1].1.iter().any(|h| {
            h.name == "X-Init-Ext"
                && h.value == "https://mock.irisoptic.invalid/drpy/rules/demo.js"
        })
    );
}

#[tokio::test]
async fn test_runtime_crypto_and_helpers() {
    let engine = JsSpiderEngine::new(
        Arc::new(iris_net::IrisHttpClient::new(iris_net::NetConfig::default()).unwrap()),
        crate::engine::JsRuntimeConfig::default(),
    );

    let script = r#"
    var md5Hex = __iris_crypto_hash("md5", "74657374"); // "test" in hex
    var sha256Hex = __iris_crypto_hash("sha256", "74657374");
    var hmacHex = __iris_crypto_hmac("sha256", "74657374", "6b6579"); // "key" in hex
    var gbkEnc = __iris_gbk_encode("中文");
    var gbkDec = __iris_gbk_decode(gbkEnc);
    __iris_local_set("test_key", "hello_local");
    var localVal = __iris_local_get("test_key");

    var html = '<div class="container"><ul class="list"><li><a href="/1" class="item active">One</a></li><li><input value="myval" class="inp" /></li></ul></div>';
    var firstText = JSON.parse(__iris_html_select(html, ".item", "text"))[0];
    var hasActive = JSON.parse(__iris_html_traverse(html, "has_class", "active"))[0] === "true";
    var val = JSON.parse(__iris_html_select(html, ".inp", "value"))[0] || JSON.parse(__iris_html_traverse(__iris_html_select(html, ".inp", "html")[0] || "", "val", ""))[0];

    JSON.stringify({
        md5Hex: md5Hex,
        sha256Hex: sha256Hex,
        hmacHex: hmacHex,
        gbkEnc: gbkEnc,
        gbkDec: gbkDec,
        localVal: localVal,
        firstText: firstText,
        hasActive: hasActive,
        val: val
    });
    "#;

    let res = engine
        .eval_script(script, CancellationToken::new())
        .await
        .unwrap();

    println!("TEST_RES = {res}");

    let json: serde_json::Value = serde_json::from_str(&res).unwrap();
    assert_eq!(json["md5Hex"], "098f6bcd4621d373cade4e832627b4f6");
    assert_eq!(json["gbkEnc"], "%D6%D0%CE%C4");
    assert_eq!(json["gbkDec"], "中文");
    assert_eq!(json["localVal"], "hello_local");
    assert_eq!(json["firstText"], "One");
    assert_eq!(json["hasActive"], false);
    assert_eq!(json["val"], "myval");
}

#[tokio::test]
#[ignore]
async fn live_probe_qist_drpy2_sites() {
    use iris_net::{IrisHttpClient, NetConfig};
    let client = Arc::new(
        IrisHttpClient::new(NetConfig {
            timeout_ms: 20_000,
            proxy_url: Some("http://127.0.0.1:58181".to_string()),
            user_agent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36".to_string(),
        })
        .expect("client"),
    );

    let base = "https://raw.githubusercontent.com/fantaiying7/EXT/refs/heads/main";
    let api_url = format!("{base}/drpy2.min.js");
    let local_drpy_path = std::env::temp_dir()
        .join("irisoptic-live-test")
        .join("drpy2.min.js");
    let drpy_js = std::fs::read_to_string(&local_drpy_path).expect("read local drpy2.min.js");
    println!("local drpy2.min.js len = {}", drpy_js.len());

    let targets = [
        ("虎牙直播js", format!("{base}/huya2.js")),
        ("斗鱼js", format!("{base}/%E6%96%97%E9%B1%BC%E7%9B%B4%E6%92%AD.js")),
        ("dr_兔小贝", format!("{base}/%E5%85%94%E5%B0%8F%E8%B4%9D.js")),
    ];

    for (key, ext_resolved) in targets {
        println!("=== PROBE {key} | ext={ext_resolved} ===");
        let site = SiteDescriptor {
            key: key.to_string(),
            name: key.to_string(),
            raw_type: 3,
            protocol: SourceProtocol::SpiderJs,
            api: api_url.clone(),
            play_url: None,
            ext: Some(ext_resolved),
            searchable: true,
            quick_search: false,
            filterable: true,
            changeable: false,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        };
        let adapter = JsSpiderAdapter::new(
            "live",
            site,
            drpy_js.clone(),
            client.clone(),
            JsRuntimeConfig {
                timeout_ms: 20_000,
                memory_limit_bytes: 64 * 1024 * 1024,
            },
        );
        let t0 = Instant::now();
        let home = adapter.home(CancellationToken::new()).await;
        println!("{key} home took {:?}", t0.elapsed());
        match &home {
            Ok(h) => {
                println!(
                    "{key} home OK: cats={} recs={} first_cat={:?} first_rec={:?}",
                    h.categories.len(),
                    h.recommendations.len(),
                    h.categories.first(),
                    h.recommendations.first().map(|r| (&r.media_key.item_id, &r.title))
                );
                if let Some(first_cat) = h.categories.first() {
                    let t1 = Instant::now();
                    let list = adapter
                        .list(&first_cat.id, &BTreeMap::new(), 1, CancellationToken::new())
                        .await;
                    println!("{key} list({}) took {:?}", first_cat.id, t1.elapsed());
                    match &list {
                        Ok(p) => {
                            println!(
                                "{key} list OK: items={} first={:?}",
                                p.items.len(),
                                p.items.first().map(|i| (&i.media_key.item_id, &i.title))
                            );
                            if let Some(item) = p.items.first() {
                                let t2 = Instant::now();
                                let detail = adapter
                                    .detail(&item.media_key.item_id, CancellationToken::new())
                                    .await;
                                println!("{key} detail took {:?}", t2.elapsed());
                                match &detail {
                                    Ok(d) => {
                                        println!(
                                            "{key} detail OK: title={} lines={} first_ep={:?}",
                                            d.title,
                                            d.lines.len(),
                                            d.lines.first().and_then(|l| l.episodes.first())
                                        );
                                        if let Some(line) = d.lines.first() {
                                            if let Some(ep) = line.episodes.first() {
                                                let t3 = Instant::now();
                                                let play = adapter
                                                    .resolve(
                                                        d.media_key.clone(),
                                                        &line.key,
                                                        ep,
                                                        1,
                                                        CancellationToken::new(),
                                                    )
                                                    .await;
                                                println!("{key} resolve took {:?}: {:?}", t3.elapsed(), play);
                                            }
                                        }
                                    }
                                    Err(e) => println!("{key} detail ERR: {e:?}"),
                                }
                            }
                        }
                        Err(e) => println!("{key} list ERR: {e:?}"),
                    }
                }
                if key == "dr_兔小贝" {
                    let t4 = Instant::now();
                    let search = adapter.search("儿歌", 1, CancellationToken::new()).await;
                    println!(
                        "{key} search('儿歌') took {:?}: {:?}",
                        t4.elapsed(),
                        search.as_ref().map(|p| (p.items.len(), p.items.first().map(|i| &i.title)))
                    );
                }
            }
            Err(e) => println!("{key} home ERR: {e:?}"),
        }
    }
}



