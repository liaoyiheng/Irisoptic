use crate::{
    IrisCore,
    sources::pack_required,
    user_error::{PAN_AUTH_GUIDANCE, clean_source_reason},
};
use iris_model::{CancellationToken, ErrorCode, IrisError, MediaDetail, MediaKey, SearchCard};
use iris_source_pack::{ActivePack, output_error, play_lines::parse_play_lines};
use serde_json::Value;
use std::sync::Arc;

impl IrisCore {
    pub(crate) async fn vod_detail(
        &self,
        key: &MediaKey,
        password: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<(Arc<ActivePack>, MediaDetail, Option<String>), IrisError> {
        let pack = self.detail_pack(key).await?;
        self.fetch_detail(pack, key, password, cancel).await
    }

    pub(crate) async fn detail_pack(&self, key: &MediaKey) -> Result<Arc<ActivePack>, IrisError> {
        let pack = self.packs.active().await?.ok_or_else(pack_required)?;
        if pack.identity.config_id != key.config_id
            || !self.pack_sites(&pack)?.iter().any(|site| {
                site.key == key.site_key
                    && site.iris_meta.enabled
                    && site.capabilities.detail != Some(false)
            })
        {
            return Err(IrisError::new(
                ErrorCode::SiteUnavailable,
                "Source site is unavailable",
            ));
        }
        Ok(pack)
    }

    pub(crate) async fn fetch_detail(
        &self, pack: Arc<ActivePack>, key: &MediaKey, password: Option<&str>, cancel: CancellationToken,
    ) -> Result<(Arc<ActivePack>, MediaDetail, Option<String>), IrisError> {
        let fetched = pack
            .runtime
            .detail(
                &key.site_key,
                std::slice::from_ref(&key.item_id),
                None,
                password,
                cancel,
            )
            .await?;
        let item = checked_detail_item(&fetched, &key.item_id).map_err(|mut error| {
            if error.code == ErrorCode::SharePasswordRequired {
                error.details = Some(serde_json::json!({"pan":fetched["pan"].as_str()}));
            }
            error
        })?;
        let text = |field: &str| item[field].as_str().map(str::to_owned);
        let card = SearchCard {
            media_key: key.clone(),
            title: text("vod_name").unwrap_or_default(),
            poster_url: text("vod_pic"),
            vod_pic_landscape: text("vod_pic_landscape"),
            vod_pic_hd: text("vod_pic_hd"),
            remarks: text("vod_remarks"),
            year: text("vod_year"),
            site_name: pack
                .sites
                .iter()
                .find(|site| site.key == key.site_key)
                .map(|site| site.name.clone()),
            pack_name: Some(pack.manifest.name.clone()),
        };
        let lines = parse_play_lines(
            item["vod_play_from"].as_str().unwrap_or_default(),
            item["vod_play_url"].as_str().unwrap_or_default(),
        );
        Ok((
            pack,
            MediaDetail {
                card,
                pan: fetched["pan"].as_str().map(str::to_owned).or_else(|| text("pan")),
                truncated: fetched["truncated"].as_bool().or_else(|| item["truncated"].as_bool()),
                notes: fetched["notes"].as_str().map(str::to_owned).or_else(|| text("notes")),
                overview: text("vod_content"),
                lines,
            },
            text("shareUrl"),
        ))
    }
}

fn checked_detail_item<'a>(fetched: &'a Value, item_id: &str) -> Result<&'a Value, IrisError> {
    output_error(fetched)?;
    detail_item(fetched, item_id).ok_or_else(|| {
        ["message", "msg", "error"]
            .into_iter()
            .filter_map(|field| {
                let value = &fetched[field];
                value.as_str().or_else(|| value["message"].as_str())
            })
            .map(clean_source_reason)
            .find(|reason| !reason.is_empty())
            .map_or_else(
                || IrisError::new(ErrorCode::SiteUnavailable, "Source title was not found"),
                |reason| {
                    let code = detail_error_code(&reason);
                    if code == ErrorCode::PanAuthRequired {
                        IrisError::new(code, PAN_AUTH_GUIDANCE)
                    } else {
                        IrisError::new(code, reason)
                    }
                },
            )
    })
}

fn detail_error_code(reason: &str) -> ErrorCode {
    let lower = reason.to_ascii_lowercase();
    let has_any = |terms: &[&str]| terms.iter().any(|term| lower.contains(term));
    let share = has_any(&["分享", "share"]);
    let invalid = has_any(&[
        "失效",
        "封禁",
        "取消",
        "已删除",
        "不存在",
        "过期",
        "expired",
        "invalid",
        "not found",
        "deleted",
        "revoked",
        "banned",
    ]);
    if lower.contains("41031") || (share && invalid) {
        ErrorCode::ShareInvalid
    } else if has_any(&[
        "未登录",
        "未配置",
        "cookie",
        "token",
        "授权",
        "鉴权",
        "401",
        "login",
        "auth",
    ]) {
        ErrorCode::PanAuthRequired
    } else {
        ErrorCode::SiteUnavailable
    }
}

fn detail_item<'a>(fetched: &'a Value, item_id: &str) -> Option<&'a Value> {
    let items = fetched["list"].as_array()?;
    let mut valid = items.iter().filter(|item| {
        ["vod_play_url", "shareUrl"].iter().any(|key| {
            item[*key].as_str().is_some_and(|s| !s.trim().is_empty())
        })
    });
    valid.clone()
        .find(|item| {
            item["vod_id"].as_str() == Some(item_id) || item["vod_id"].to_string() == item_id
        })
        .or_else(|| valid.next())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn explicit_detail_error_takes_precedence() {
        for (wire, code) in [
            ("SHARE_INVALID", ErrorCode::ShareInvalid),
            ("PAN_AUTH_REQUIRED", ErrorCode::PanAuthRequired),
            ("PAN_AUTH_EXPIRED", ErrorCode::PanAuthExpired),
        ] {
            let response = json!({"list":[{"vod_id":"001"}], "error_code":wire});
            assert_eq!(
                checked_detail_item(&response, "001").unwrap_err().code,
                code
            );
        }
    }

    #[test]
    fn empty_detail_preserves_the_first_safe_reason() {
        for (response, code, reason) in [
            (
                json!({"list":[], "message":"夸克分享链接失效或已取消 https://host/s?token=secret Cookie: sid=private"}),
                ErrorCode::ShareInvalid,
                "夸克分享链接失效或已取消",
            ),
            (
                json!({"list":[], "message":"请先配置夸克网盘 Cookie"}),
                ErrorCode::PanAuthRequired,
                PAN_AUTH_GUIDANCE,
            ),
            (
                json!({"list":[], "message":" ", "msg":{"message":"上游服务器正在维护"}, "error":"ignored"}),
                ErrorCode::SiteUnavailable,
                "上游服务器正在维护",
            ),
            (
                json!({"list":[], "error":{"message":"Share not found"}}),
                ErrorCode::ShareInvalid,
                "Share not found",
            ),
            (
                json!({"list":[]}),
                ErrorCode::SiteUnavailable,
                "Source title was not found",
            ),
        ] {
            let error = checked_detail_item(&response, "001").unwrap_err();
            assert_eq!(error.code, code);
            assert_eq!(error.message, reason);
        }
    }

    #[test]
    fn prefer_exact_then_first_usable_detail() {
        let response = json!({"list":[{"vod_play_url":" "},{"shareUrl":"share"},
            {"vod_id":1,"vod_play_url":"episode$url"}]});
        assert_eq!(detail_item(&response, "001"), Some(&response["list"][1]));
        assert_eq!(detail_item(&response, "1"), Some(&response["list"][2]));
        assert!(checked_detail_item(&json!({"list":[{},{"shareUrl":" "}]}), "1").is_err());
    }

    #[test]
    fn strip_internal_operation_labels() {
        for prefix in ["[quark](shareToken) ", "quark](shareToken) ", "[baidu](play) ", "[uc](detail): "] {
            assert_eq!(clean_source_reason(&format!("{prefix}分享已取消")), "分享已取消");
        }
    }
}
