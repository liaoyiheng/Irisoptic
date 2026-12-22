use std::sync::Arc;

use crate::driver::PanDriver;

#[path = "drivers/aliyun.rs"]
mod aliyun;
#[path = "drivers/baidu.rs"]
mod baidu;
#[path = "drivers/crypto_util.rs"]
mod crypto_util;
#[path = "drivers/cursor.rs"]
mod cursor;
#[path = "drivers/guangya.rs"]
pub(super) mod guangya;
#[path = "drivers/p115.rs"]
mod p115;
#[path = "drivers/p115_crypto.rs"]
mod p115_crypto;
#[path = "drivers/p123.rs"]
pub(crate) mod p123;
#[path = "drivers/p139.rs"]
mod p139;
#[path = "drivers/p189.rs"]
mod p189;
#[path = "drivers/p189_tv.rs"]
pub(crate) mod p189_tv;
#[path = "drivers/quark.rs"]
mod quark;
#[path = "drivers/share_pages.rs"]
mod share_pages;
#[path = "drivers/uc.rs"]
mod uc;
#[path = "drivers/xunlei.rs"]
mod xunlei;
#[path = "drivers/xunlei_auth.rs"]
pub(crate) mod xunlei_auth;

/// Instantiates all canonical cloud-drive drivers in `ALL_PAN_IDS` order.
pub fn all_drivers() -> Vec<Arc<dyn PanDriver>> {
    vec![
        Arc::new(quark::QuarkDriver),
        Arc::new(uc::UcDriver),
        Arc::new(aliyun::AliyunDriver),
        Arc::new(baidu::BaiduDriver),
        Arc::new(p115::P115Driver),
        Arc::new(p189::P189Driver),
        Arc::new(p123::P123Driver),
        Arc::new(p139::P139Driver),
        Arc::new(xunlei::XunleiDriver),
        Arc::new(guangya::GuangyaDriver),
    ]
}

fn infer_format(name: &str) -> Option<String> {
    let extension = name.rsplit_once('.')?.1.trim().to_ascii_lowercase();
    (!extension.is_empty()).then_some(extension)
}

fn original_format(names: &[Option<&str>], mime: Option<&str>) -> Option<String> {
    names
        .iter()
        .flatten()
        .filter_map(|name| infer_format(name))
        .find_map(|extension| {
            Some(match extension.as_str() {
                "m3u8" | "m3u" => "hls".into(),
                "mpd" => "dash".into(),
                "ts" | "m2ts" | "mts" => "mpegts".into(),
                "m4v" | "mov" => "mp4".into(),
                "webm" => "mkv".into(),
                "mp3" | "m4a" | "aac" | "flac" | "wav" | "ogg" | "opus" => "audio".into(),
                "mp4" | "mkv" | "flv" | "y4m" => extension,
                _ => return None,
            })
        })
        .or_else(|| {
            let kind = mime?.split(';').next()?.trim().to_ascii_lowercase();
            Some(
                match kind.as_str() {
                    "application/vnd.apple.mpegurl" | "application/x-mpegurl" => "hls",
                    "application/dash+xml" => "dash",
                    "video/mp4" | "video/quicktime" => "mp4",
                    "video/x-matroska" | "video/webm" => "mkv",
                    "video/x-flv" => "flv",
                    "video/mp2t" => "mpegts",
                    kind if kind.starts_with("audio/") => "audio",
                    _ => return None,
                }
                .into(),
            )
        })
}

pub(crate) const VIP_QUOTA: &str = "本月存储额度不足，升级VIP可继续接收";

fn password_required(pan: &str) -> crate::driver::PanError {
    crate::driver::PanError::SharePasswordRequired {
        pan: pan.into(),
        message: "请输入正确的分享提取码".into(),
    }
}

/// Only inspect error metadata, never file names or the raw share URL.
fn check_share_password(
    pan: &str,
    json: &serde_json::Value,
) -> Result<(), crate::driver::PanError> {
    for key in [
        "message",
        "msg",
        "errmsg",
        "show_msg",
        "error",
        "error_msg",
        "error_description",
        "error_code",
        "errorCode",
        "code",
        "res_message",
        "errorMsg",
        "resultDesc",
        "res_code",
    ] {
        let Some(text) = json.get(key).and_then(|v| v.as_str()) else {
            continue;
        };
        let normalized = text.to_ascii_lowercase().replace(['_', '-', ' ', '.'], "");
        if [
            "提取码",
            "访问码",
            "分享密码",
            "密码错误",
            "密码不正确",
            "请输入密码",
            "取件码",
            "接收码",
            "访问密码",
            "分享口令",
            "sharepassword",
            "sharepwd",
            "passcode",
            "accesscode",
            "receivecode",
            "wrongpassword",
            "passwordrequired",
            "invalidpassword",
        ]
        .iter()
        .any(|k| normalized.contains(k))
        {
            return Err(password_required(pan));
        }
    }
    Ok(())
}

fn parse_provider_response(
    pan: &str,
    status: u16,
    text: &str,
) -> Result<serde_json::Value, crate::driver::PanError> {
    let json = if text.trim().is_empty() {
        serde_json::Value::Null
    } else {
        match serde_json::from_str(text) {
            Ok(value) => value,
            Err(_) if matches!(status, 401 | 403) => serde_json::Value::Null,
            Err(err) => {
                return Err(crate::driver::PanError::Network {
                    pan: pan.into(),
                    message: format!("HTTP {status} JSON 解析失败: {err}"),
                });
            }
        }
    };
    check_share_password(pan, &json)?;
    Ok(json)
}
