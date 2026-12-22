use super::{MIB, Result, trackers::tracker_url};
use iris_model::{ErrorCode, IrisError, TorrentMediaFile};
use std::{cmp::Ordering, collections::HashSet};
use url::Url;

const TRACKERS: &[&str] = &[
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://tracker.moeking.me:6969/announce",
    "udp://tracker.theoks.net:6969/announce",
    "udp://tracker.dler.org:6969/announce",
    "udp://tracker-udp.gbitt.info:80/announce",
    "udp://open.demonii.com:1337/announce",
    "udp://tracker.tiny-vps.com:6969/announce",
    "udp://tracker.bittor.pw:1337/announce",
    "https://tracker.gbitt.info/announce",
    "https://tracker.tamersunion.org:443/announce",
    "https://tracker.lilithraws.org:443/announce",
    "https://tracker2.ctix.cn:443/announce",
    "https://tracker.yemekyedim.com:443/announce",
    "http://tracker.opentrackr.org:1337/announce",
    "http://tracker.gbitt.info/announce",
    "http://tracker.dler.org:6969/announce",
    "http://tracker.bittor.pw:1337/announce",
    "udp://tracker.openbittorrent.com:6969/announce",
    "udp://open.dstud.io:6969/announce",
    "udp://tracker.filemail.com:6969/announce",
    "udp://tracker.cyberia.is:6969/announce",
    "udp://tracker.dump.cl:6969/announce",
    "https://tracker.torrent.eu.org:443/announce",
    "https://tracker.pmman.tech:443/announce",
];

pub fn is_torrent_source(input: &str, content_type: Option<&str>) -> bool {
    if input.starts_with("magnet:?") {
        return true;
    }
    Url::parse(input).is_ok_and(|u| {
        matches!(u.scheme(), "http" | "https")
            && (u.path().to_ascii_lowercase().ends_with(".torrent")
                || content_type.is_some_and(|s| {
                    s.split(';')
                        .next()
                        .unwrap_or("")
                        .trim()
                        .eq_ignore_ascii_case("application/x-bittorrent")
                }))
    })
}

pub(super) struct Input {
    pub data: Vec<u8>,
    pub magnet: bool,
    pub trackers: Vec<String>,
}

pub(super) async fn prepare(input: &str, pool: Option<&[String]>) -> Result<Input> {
    let mut seen = HashSet::new();
    let magnet = input.starts_with("magnet:?");
    let data = if magnet {
        let url = Url::parse(input).map_err(|_| IrisError::invalid_input("Invalid magnet"))?;
        let mut query = url::form_urlencoded::Serializer::new(String::new());
        for (key, value) in url.query_pairs() {
            if key == "tr"
                && !Url::parse(&value).is_ok_and(|url| {
                    matches!(url.scheme(), "http" | "https" | "udp") && seen.insert(url)
                })
            {
                continue;
            }
            query.append_pair(&key, &value);
        }
        format!("magnet:?{}", query.finish()).into_bytes()
    } else {
        download(input).await?
    };
    // Preserve originals so the native side can retract just the injected pool.
    let candidates = pool
        .into_iter()
        .flatten()
        .map(String::as_str)
        .chain(TRACKERS.iter().copied().filter(|_| pool.is_none()));
    let trackers = candidates
        .filter(|s| tracker_url(s).is_some_and(|url| seen.insert(url)))
        .map(str::to_owned)
        .collect();
    Ok(Input {
        data,
        magnet,
        trackers,
    })
}

pub(super) fn identity(input: &str) -> Option<String> {
    let url = Url::parse(input).ok()?;
    if url.scheme() != "magnet" {
        return None;
    }
    // Prefer a full v1 hash for hybrids, regardless of parameter order.
    let mut v2 = None;
    for (key, value) in url.query_pairs() {
        if !key.eq_ignore_ascii_case("xt") {
            continue;
        }
        let value = value.to_ascii_lowercase();
        if let Some(hash) = value.strip_prefix("urn:btih:") {
            if hash.len() == 40 && hash.bytes().all(|b| b.is_ascii_hexdigit()) {
                return Some(hash.to_owned());
            }
            if hash.len() == 32
                && let Some(hex) = decode_btih(hash)
            {
                return Some(hex);
            }
        } else if let Some(hash) = value.strip_prefix("urn:btmh:1220")
            && hash.len() == 64
            && hash.bytes().all(|b| b.is_ascii_hexdigit())
        {
            v2.get_or_insert_with(|| hash.to_owned());
        }
    }
    v2
}

fn decode_btih(hash: &str) -> Option<String> {
    const HEX: &[u8] = b"0123456789abcdef";
    let mut output = String::with_capacity(40);
    let (mut bits, mut count) = (0u16, 0);
    for b in hash.bytes() {
        let digit = match b {
            b'a'..=b'z' => b - b'a',
            b'2'..=b'7' => b - b'2' + 26,
            _ => return None,
        };
        bits = (bits << 5) | u16::from(digit);
        count += 5;
        if count >= 8 {
            count -= 8;
            let byte = (bits >> count) as u8;
            output.push(HEX[usize::from(byte >> 4)] as char);
            output.push(HEX[usize::from(byte & 15)] as char);
        }
    }
    Some(output)
}

#[test]
fn magnet_identities() {
    let v1 = "000102030405060708090a0b0c0d0e0f10111213";
    let v2 = "Ab".repeat(32);
    let base = "XT=UrN%3AbTiH%3AAaAQEAYEAUDAOCAJBIFQYDIOB4IBCEQT";
    let multi = format!("xt=urn:BTMH:1220{v2}");
    for query in [
        base.to_owned(),
        format!("{multi}&{base}"),
        format!("{base}&{multi}"),
        format!("xt=urn:btih:{}", v1.to_uppercase()),
    ] {
        assert_eq!(identity(&format!("magnet:?{query}")).as_deref(), Some(v1));
    }
    assert_eq!(
        identity(&format!("magnet:?xt=bad&{multi}")),
        Some(v2.to_lowercase())
    );
    for bad in [
        base.replace('Q', "0"),
        format!("{base}A"),
        format!("{multi}f"),
        multi.replace("1220", "1221"),
        format!("xt=urn:btih:{v1}g"),
    ] {
        assert_eq!(identity(&format!("magnet:?{bad}")), None);
    }
}

async fn download(input: &str) -> Result<Vec<u8>> {
    let url = Url::parse(input).map_err(|_| IrisError::invalid_input("Invalid torrent URL"))?;
    if !matches!(url.scheme(), "http" | "https")
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return Err(IrisError::invalid_input("Invalid torrent URL"));
    }
    let failed = |_| IrisError::new(ErrorCode::Network, "Torrent fetch failed");
    let mut response = reqwest::Client::builder()
        .redirect(reqwest::redirect::Policy::limited(5))
        .build()
        .map_err(failed)?
        .get(url)
        .send()
        .await
        .map_err(failed)?
        .error_for_status()
        .map_err(failed)?;
    let too_large = || IrisError::invalid_input("Torrent exceeds 8 MiB");
    if response.content_length().is_some_and(|n| n > 8 * MIB) {
        return Err(too_large());
    }
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(failed)? {
        if bytes.len() + chunk.len() > (8 * MIB) as usize {
            return Err(too_large());
        }
        bytes.extend_from_slice(&chunk);
    }
    Ok(bytes)
}

pub(super) struct Metadata {
    pub hash: String,
    pub files: Vec<TorrentMediaFile>,
}
impl Metadata {
    pub fn new(hash: String, list: Vec<(usize, String, u64)>) -> Result<Self> {
        let files = video_files(list.into_iter());
        if files.is_empty() {
            return Err(IrisError::new(
                ErrorCode::PlaybackUnsupported,
                "No playable video",
            ));
        }
        Ok(Self { hash, files })
    }
}

pub(crate) fn mime(name: &str) -> Option<&'static str> {
    Some(
        match name.rsplit_once('.')?.1.to_ascii_lowercase().as_str() {
            "mp4" | "m4v" => "video/mp4",
            "mkv" => "video/x-matroska",
            "webm" => "video/webm",
            "avi" => "video/x-msvideo",
            "mov" => "video/quicktime",
            "ts" | "m2ts" | "mts" => "video/mp2t",
            "flv" => "video/x-flv",
            "wmv" => "video/x-ms-wmv",
            "rmvb" | "rm" => "application/vnd.rn-realmedia",
            "mpg" | "mpeg" => "video/mpeg",
            _ => return None,
        },
    )
}

fn video_files(input: impl Iterator<Item = (usize, String, u64)>) -> Vec<TorrentMediaFile> {
    let mut files: Vec<_> = input
        .filter_map(|(file_index, relative_path, size_bytes)| {
            let name = relative_path.rsplit('/').next()?.to_string();
            mime(&name)?;
            if size_bytes == 0
                || (size_bytes < 10 * MIB && name.to_ascii_lowercase().contains("sample"))
            {
                return None;
            }
            Some(TorrentMediaFile {
                file_id: file_index.to_string(),
                file_index,
                name,
                relative_path,
                size_bytes,
            })
        })
        .collect();
    files.sort_by(|a, b| natural(&a.relative_path, &b.relative_path));
    files
}

fn natural(a: &str, b: &str) -> Ordering {
    let (mut a, mut b) = (a.as_bytes(), b.as_bytes());
    while let (Some(x), Some(y)) = (a.first(), b.first()) {
        let order = if x.is_ascii_digit() && y.is_ascii_digit() {
            let digits = |v: &[u8]| v.iter().take_while(|c| c.is_ascii_digit()).count();
            let (x, rest) = a.split_at(digits(a));
            a = rest;
            let (y, rest) = b.split_at(digits(b));
            b = rest;
            let number = |v: &[u8]| v.iter().take_while(|&&b| b == b'0').count();
            let (x, y) = (&x[number(x)..], &y[number(y)..]);
            x.len().cmp(&y.len()).then(x.cmp(y))
        } else {
            a = &a[1..];
            b = &b[1..];
            x.to_ascii_lowercase().cmp(&y.to_ascii_lowercase())
        };
        if !order.is_eq() {
            return order;
        }
    }
    a.len().cmp(&b.len())
}

#[tokio::test]
async fn sources_and_tracker_order() {
    let link = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789&tr=udp://a:80/announce&tr=udp://a:80/announce";
    assert!(is_torrent_source(link, None));
    let input = prepare(
        &format!(
            "{link}&tr=https%3A%2F%2Fhost%2Fannounce%3Fx%3D1%26y%3D2&tr={}",
            TRACKERS[0]
        ),
        None,
    )
    .await
    .unwrap();
    let uri = Url::parse(std::str::from_utf8(&input.data).unwrap()).unwrap();
    let tr: Vec<_> = uri
        .query_pairs()
        .filter(|(k, _)| k == "tr")
        .map(|(_, v)| v.into_owned())
        .collect();
    assert_eq!(
        tr,
        [
            "udp://a:80/announce",
            "https://host/announce?x=1&y=2",
            TRACKERS[0]
        ]
    );
    assert_eq!(input.trackers.len(), TRACKERS.len() - 1);
    assert!(!input.trackers.iter().any(|url| url == TRACKERS[0]));
    assert!(is_torrent_source("https://host/file.TORRENT?x=1", None));
    assert!(is_torrent_source(
        "https://host/api",
        Some("application/x-bittorrent; charset=binary")
    ));
    assert!(!is_torrent_source("file:///tmp/x.torrent", None));
}

#[test]
fn videos_preserve_indices() {
    let files = video_files(
        ["e10.mkv", "sample.mp4", "e2.MP4", "cover.jpg", "s/e02.ts"]
            .into_iter()
            .enumerate()
            .map(|(i, s)| (i, s.into(), MIB)),
    );
    assert_eq!(
        files.iter().map(|f| f.file_index).collect::<Vec<_>>(),
        [2, 0, 4]
    );
}
