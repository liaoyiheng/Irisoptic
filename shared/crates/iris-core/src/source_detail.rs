use crate::{IrisCore, sources::pack_required};
use iris_model::{CancellationToken, ErrorCode, IrisError, MediaDetail, MediaKey, SearchCard};
use iris_source_pack::{ActivePack, play_lines::parse_play_lines};
use serde_json::Value;
use std::sync::Arc;

impl IrisCore {
    pub(crate) async fn vod_detail(
        &self,
        key: &MediaKey,
        cancel: CancellationToken,
    ) -> Result<(Arc<ActivePack>, MediaDetail, Option<String>), IrisError> {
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
        let fetched = pack
            .runtime
            .detail(
                &key.site_key,
                std::slice::from_ref(&key.item_id),
                None,
                cancel,
            )
            .await?;
        let item = detail_item(&fetched, &key.item_id).ok_or_else(|| {
            IrisError::new(ErrorCode::SiteUnavailable, "Source title was not found")
        })?;
        let text = |field: &str| item[field].as_str().map(str::to_owned);
        let card = SearchCard {
            media_key: key.clone(),
            title: text("vod_name").unwrap_or_default(),
            poster_url: text("vod_pic"),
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
                overview: text("vod_content"),
                lines,
            },
            text("shareUrl"),
        ))
    }
}

fn detail_item<'a>(fetched: &'a Value, item_id: &str) -> Option<&'a Value> {
    let items = fetched["list"].as_array()?;
    items
        .iter()
        .find(|item| {
            item["vod_id"].as_str() == Some(item_id) || item["vod_id"].to_string() == item_id
        })
        .or_else(|| (items.len() == 1).then(|| &items[0]))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn single_detail_without_vod_id_is_accepted() {
        let response = json!({"list":[{"vod_name":"Title"}]});
        assert_eq!(detail_item(&response, "001"), Some(&response["list"][0]));
        let response = json!({"list":[{"vod_id":1,"vod_name":"Title"}]});
        assert_eq!(detail_item(&response, "001"), Some(&response["list"][0]));
    }

    #[test]
    fn multiple_details_require_an_exact_id_match() {
        let response = json!({"list":[{"vod_name":"Other"},{"vod_id":1}]});
        assert!(detail_item(&response, "001").is_none());
        assert_eq!(detail_item(&response, "1"), Some(&response["list"][1]));
    }
}
