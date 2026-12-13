use std::{
    sync::Arc,
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};

use iris_model::{CancellationToken, HttpFetcher, HttpRequest};
use md5::{Digest, Md5};
use parking_lot::Mutex;

use crate::sites::{fetch_json, i64_value, text};

use super::check_code;

pub(super) const NAV: &str = "https://api.bilibili.com/x/web-interface/nav";
const SPI: &str = "https://api.bilibili.com/x/frontend/finger/spi";
const TTL: Duration = Duration::from_secs(3600);
const MIXIN_KEY_ENC_TAB: [usize; 64] = [
    46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9, 42, 19, 29,
    28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4, 22, 25,
    54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
];

#[derive(Clone, Default)]
pub(crate) struct BilibiliWbiCache(Arc<Mutex<Cache>>);

#[derive(Default)]
struct Cache {
    visitor: Option<Cached>,
    mixin: Option<Cached>,
}

struct Cached {
    value: String,
    since: Instant,
}

impl Cached {
    fn new(value: String) -> Self {
        Self {
            value,
            since: Instant::now(),
        }
    }

    fn fresh(entry: &Option<Self>) -> Option<String> {
        let entry = entry.as_ref().filter(|entry| entry.since.elapsed() < TTL)?;
        Some(entry.value.clone())
    }
}

impl BilibiliWbiCache {
    pub(super) async fn visitor_cookie(
        &self,
        http: &dyn HttpFetcher,
        cancel: &CancellationToken,
    ) -> Option<String> {
        if let Some(cookie) = Cached::fresh(&self.0.lock().visitor) {
            return Some(cookie);
        }
        let value = fetch_json(http, web_request(SPI), cancel).await.ok()?;
        check_code(&value).ok()?;
        let data = &value["data"];
        let b3 = visitor_id(text(&data["b_3"])?)?;
        let b4 = visitor_id(text(&data["b_4"])?)?;
        let cookie = format!("buvid3={b3}; buvid4={b4}");
        self.0.lock().visitor = Some(Cached::new(cookie.clone()));
        Some(cookie)
    }

    async fn mixin_key(
        &self,
        http: &dyn HttpFetcher,
        cookie: &str,
        cancel: &CancellationToken,
    ) -> Option<String> {
        if let Some(key) = Cached::fresh(&self.0.lock().mixin) {
            return Some(key);
        }
        let mut req = web_request(NAV);
        req.headers.insert("Cookie".into(), cookie.into());
        let value = fetch_json(http, req, cancel).await.ok()?;
        // Guest nav may report -101 while still supplying the WBI keys.
        if !matches!(i64_value(&value["code"]), Some(0 | -101)) {
            return None;
        }
        let image = &value["data"]["wbi_img"];
        let key = mixin_key(text(&image["img_url"])?, text(&image["sub_url"])?)?;
        self.0.lock().mixin = Some(Cached::new(key.clone()));
        Some(key)
    }

    pub(crate) async fn sign_query(
        &self,
        http: &dyn HttpFetcher,
        params: Vec<(String, String)>,
        cancel: &CancellationToken,
    ) -> (Vec<(String, String)>, Option<String>) {
        let Some(cookie) = self.visitor_cookie(http, cancel).await else {
            return (params, None);
        };
        let Some(key) = self.mixin_key(http, &cookie, cancel).await else {
            return (params, None);
        };
        let now_secs = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs();
        (sign_params(params, &key, now_secs), Some(cookie))
    }
}

fn visitor_id(value: &str) -> Option<&str> {
    (value.len() <= 4096
        && value
            .bytes()
            .all(|byte| byte.is_ascii_graphic() && !matches!(byte, b';' | b',')))
    .then_some(value)
}

pub(super) fn web_request(url: &str) -> HttpRequest {
    let mut req = HttpRequest::get(url);
    req.headers
        .insert("Referer".into(), "https://www.bilibili.com/".into());
    req.headers
        .insert("Origin".into(), "https://www.bilibili.com".into());
    req
}

fn mixin_key(img: &str, sub: &str) -> Option<String> {
    fn component(value: &str) -> Option<String> {
        let url = url::Url::parse(value).ok()?;
        let (stem, _) = url.path_segments()?.next_back()?.rsplit_once('.')?;
        (stem.len() == 32 && stem.bytes().all(|byte| byte.is_ascii_alphanumeric()))
            .then(|| stem.to_owned())
    }
    let combined = component(img)? + &component(sub)?;
    Some(
        MIXIN_KEY_ENC_TAB[..32]
            .iter()
            .map(|&i| char::from(combined.as_bytes()[i]))
            .collect(),
    )
}

fn sign_params(
    mut params: Vec<(String, String)>,
    mixin_key: &str,
    now_secs: u64,
) -> Vec<(String, String)> {
    for (_, value) in &mut params {
        value.retain(|character| !matches!(character, '!' | '\'' | '(' | ')' | '*'));
    }
    params.push(("wts".into(), now_secs.to_string()));
    params.sort_by(|(left, _), (right, _)| left.cmp(right));
    let query = params
        .iter()
        .map(|(key, value)| format!("{}={}", rfc3986(key), rfc3986(value)))
        .collect::<Vec<_>>()
        .join("&");
    let digest = Md5::digest(format!("{query}{mixin_key}"));
    params.push(("w_rid".into(), hex::encode(digest)));
    params
}

fn rfc3986(value: &str) -> String {
    use std::fmt::Write as _;
    let mut encoded = String::new();
    for byte in value.bytes() {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'.' | b'_' | b'~') {
            encoded.push(char::from(byte));
        } else {
            write!(&mut encoded, "%{byte:02X}").unwrap();
        }
    }
    encoded
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signs_sorted_rfc3986_query_and_filters_values() {
        let params = vec![
            ("z".into(), "a!/b".into()),
            ("a".into(), "中 +'()*~".into()),
        ];
        let signed = sign_params(params, "0123456789abcdef0123456789abcdef", 1_702_204_169);
        assert_eq!(
            signed,
            [
                ("a".into(), "中 +~".into()),
                ("wts".into(), "1702204169".into()),
                ("z".into(), "a/b".into()),
                ("w_rid".into(), "81a10a9cc7683779cead5642221a494a".into()),
            ]
        );
    }

    #[test]
    fn derives_the_mixin_from_image_filenames() {
        let img = "https://example.invalid/wbi/7cd084941338484aae1ad9425b84077c.png";
        let sub = "https://example.invalid/wbi/4932caff0ff746eab6f01bf08b70ac45.png?cache=1";
        assert_eq!(
            mixin_key(img, sub).as_deref(),
            Some("ea1db124af3c7062474693fa704f4ff8")
        );
        assert!(mixin_key(img, "https://example.invalid/short.png").is_none());
    }
}
