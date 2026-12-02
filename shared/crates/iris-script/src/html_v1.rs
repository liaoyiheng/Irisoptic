use std::collections::{BTreeMap, VecDeque};
use std::hash::{Hash, Hasher};
use std::sync::{Arc, Mutex};

use scraper::Html;

#[path = "html_v1_selector.rs"]
mod selector;

const CACHE_CAPACITY: usize = 2;
const EDGE_BYTES: usize = 32;

#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize)]
pub struct HtmlNodeV1 {
    pub text: String,
    pub html: String,
    pub attrs: BTreeMap<String, String>,
}

struct CachedDoc {
    hash: u64,
    byte_len: usize,
    edges: ([u8; EDGE_BYTES], [u8; EDGE_BYTES]),
    doc: Arc<Html>,
}

/// HTML query engine with a 2-slot LRU parse cache and `:contains(...)` / `:eq(n)` support.
pub struct HtmlQueryEngine {
    cache: Mutex<VecDeque<CachedDoc>>,
}

impl Default for HtmlQueryEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl HtmlQueryEngine {
    pub fn new() -> Self {
        Self {
            cache: Mutex::new(VecDeque::with_capacity(CACHE_CAPACITY)),
        }
    }

    pub fn select(&self, html: &str, selector: &str) -> Vec<HtmlNodeV1> {
        let trimmed = selector.trim();
        if trimmed.is_empty() {
            return Vec::new();
        }
        let doc = self.get_or_parse(html);
        selector::query_parsed_doc(&doc, trimmed)
    }

    pub fn select_one(&self, html: &str, selector: &str) -> Option<HtmlNodeV1> {
        self.select(html, selector).into_iter().next()
    }

    pub fn select_batch(&self, html: &str, selectors: &[String]) -> Vec<Vec<HtmlNodeV1>> {
        let doc = self.get_or_parse(html);
        selectors
            .iter()
            .map(|sel| {
                let trimmed = sel.trim();
                if trimmed.is_empty() {
                    Vec::new()
                } else {
                    selector::query_parsed_doc(&doc, trimmed)
                }
            })
            .collect()
    }

    fn get_or_parse(&self, html: &str) -> Arc<Html> {
        let bytes = html.as_bytes();
        let byte_len = bytes.len();
        let mut hasher = std::collections::hash_map::DefaultHasher::new();
        bytes.hash(&mut hasher);
        let hash = hasher.finish();
        let edges = edge_signature(bytes);

        if let Some(doc) = self.find_cached(hash, byte_len, edges) {
            return doc;
        }
        let doc = Arc::new(Html::parse_document(html));
        if let Ok(mut guard) = self.cache.lock() {
            if let Some(pos) = guard
                .iter()
                .position(|e| e.hash == hash && e.byte_len == byte_len && e.edges == edges)
            {
                if let Some(entry) = guard.remove(pos) {
                    let cached = Arc::clone(&entry.doc);
                    guard.push_back(entry);
                    return cached;
                }
            }
            if guard.len() >= CACHE_CAPACITY {
                guard.pop_front();
            }
            guard.push_back(CachedDoc {
                hash,
                byte_len,
                edges,
                doc: Arc::clone(&doc),
            });
        }
        doc
    }

    fn find_cached(
        &self,
        hash: u64,
        byte_len: usize,
        edges: ([u8; EDGE_BYTES], [u8; EDGE_BYTES]),
    ) -> Option<Arc<Html>> {
        let mut guard = self.cache.lock().ok()?;
        let pos = guard
            .iter()
            .position(|e| e.hash == hash && e.byte_len == byte_len && e.edges == edges)?;
        let entry = guard.remove(pos)?;
        let doc = Arc::clone(&entry.doc);
        guard.push_back(entry);
        Some(doc)
    }
}

fn edge_signature(bytes: &[u8]) -> ([u8; EDGE_BYTES], [u8; EDGE_BYTES]) {
    let mut head = [0u8; EDGE_BYTES];
    let mut tail = [0u8; EDGE_BYTES];
    let head_len = bytes.len().min(EDGE_BYTES);
    head[..head_len].copy_from_slice(&bytes[..head_len]);
    let tail_start = bytes.len().saturating_sub(EDGE_BYTES);
    tail[..bytes.len() - tail_start].copy_from_slice(&bytes[tail_start..]);
    (head, tail)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;

    const SAMPLE_HTML: &str = r##"
    <html><body>
      <div id="main" class="wrapper">
        <div class="info"><p class="summary">这是<b>剧情</b>简介内容</p></div>
        <ul class="meta">
          <li data-role="cast">主演: 张三 / 李四</li>
          <li data-role="actor">演员: 王五</li>
          <li class="tag" data-type="hd-1080">高清资源 1080p</li>
          <li class="tag" data-type="hd-4k">高清资源 4K</li>
        </ul>
        <div class="links">
          <a href="/vod/play/123.html" title="第1集: 序章">第1集</a>
          <a href="../detail/456.html" title="第2集">第2集</a>
        </div>
      </div>
    </body></html>"##;

    #[test]
    fn css_and_attributes_stay_raw() {
        let engine = HtmlQueryEngine::new();
        let links = engine.select(SAMPLE_HTML, r#"div.links > a[href^="/vod"]"#);
        assert_eq!(links.len(), 1);
        assert_eq!(links[0].attrs.get("href").map(String::as_str), Some("/vod/play/123.html"));
        let rel = engine.select_one(SAMPLE_HTML, r#"a[href$="456.html"]"#).unwrap();
        assert_eq!(rel.attrs.get("href").map(String::as_str), Some("../detail/456.html"));
        assert!(!engine.select(SAMPLE_HTML, r#"a[title*="序章"]"#).is_empty());
        assert_eq!(engine.select(SAMPLE_HTML, "ul.meta > li:first-child").len(), 1);
        assert_eq!(engine.select(SAMPLE_HTML, "ul.meta > li:not(.tag)").len(), 2);
        assert_eq!(engine.select(SAMPLE_HTML, "ul.meta > li:nth-child(2)").len(), 1);
    }

    #[test]
    fn contains_eq_union_and_invalid_selectors() {
        let engine = HtmlQueryEngine::new();
        assert_eq!(engine.select(SAMPLE_HTML, r#"li:contains("主演:")"#).len(), 1);
        assert_eq!(engine.select(SAMPLE_HTML, r#"li:contains('演员:')"#).len(), 1);
        let cross = engine.select(SAMPLE_HTML, "div.info:contains(剧情简介) > p");
        assert_eq!(cross.len(), 1);
        assert_eq!(cross[0].text, "这是剧情简介内容");
        assert_eq!(engine.select(SAMPLE_HTML, "li:contains(主演), li:contains(演员)").len(), 2);
        assert!(engine.select(SAMPLE_HTML, "ul li:contains(高清):eq(0)")[0].text.contains("1080p"));
        assert!(engine.select(SAMPLE_HTML, "ul li:contains(高清):eq(-1)")[0].text.contains("4K"));
        for bad in ["ul li:eq(99)", "div[[[", "div:eq(abc)", "div:contains()", "div >"] {
            assert!(engine.select(SAMPLE_HTML, bad).is_empty(), "expected empty for {bad}");
        }
    }

    #[test]
    fn cache_batch_and_2mb_benchmark() {
        let engine = HtmlQueryEngine::new();
        let card = r#"<div class="card"><a href="/play/1" class="title">高清电影标题</a><p class="desc">主演: 测试演员 剧情简介示例</p><span>2026</span></div>"#;
        let filler = r#"<div class="filler-row"><span class="col">推荐条目文本内容</span><em class="meta">01:45:00</em></div>"#;
        let mut big_html = String::with_capacity(2 * 1024 * 1024 + 8192);
        big_html.push_str("<html><body><div id=\"root\">");
        for _ in 0..80 {
            big_html.push_str(card);
        }
        while big_html.len() < 2 * 1024 * 1024 {
            big_html.push_str(filler);
        }
        big_html.push_str("</div></body></html>");

        let selectors: Vec<String> = [
            "#root", "div.card", "div.card > a.title", r#"a[href^="/play"]"#,
            r#"a[href*="/play/"]"#, "div.card > p.desc", "div.card > span",
            r#"p:contains("主演")"#, "p:contains(剧情简介)", "div.card:contains(高清) > a",
            "div.card a:eq(0)", "div.card a:eq(-1)", "div.card:eq(0) > p.desc",
            "div.card > a:not(.other)", "div.card > p:nth-child(2)", "div.card > a:first-child",
            "a:contains(高清), p:contains(主演)", "div#root > div.card:eq(5) > span",
            "div.card > p.desc:contains(测试演员)", "div.card > a.title:contains(电影):eq(0)",
        ].into_iter().map(String::from).collect();

        let t0 = Instant::now();
        let batch = engine.select_batch(&big_html, &selectors);
        let cold_elapsed = t0.elapsed();
        let t1 = Instant::now();
        let batch_cached = engine.select_batch(&big_html, &selectors);
        let warm_elapsed = t1.elapsed();
        eprintln!(
            "html_v1 2MB ({} bytes) x 20 selectors: cold={:?}, warm_cache={:?}",
            big_html.len(), cold_elapsed, warm_elapsed
        );
        assert_eq!(batch.len(), 20);
        assert_eq!(batch[1].len(), 80);
        assert_eq!(batch[19].len(), 1);
        assert_eq!(batch_cached[19], batch[19]);
        assert_eq!(engine.select("<div><a>1</a></div>", "a").len(), 1);
        assert_eq!(engine.select("<div><a>2</a></div>", "a").len(), 1);
        assert_eq!(engine.select("<div><a>3</a></div>", "a").len(), 1);
    }
}
