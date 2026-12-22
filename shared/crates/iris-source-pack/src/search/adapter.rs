use iris_model::{CancellationToken, IrisError, MediaKey, PageResult, SearchCard, SourceSite};

use crate::{
    manager::ActivePack,
    runtime::{output_error, script_error},
};

#[async_trait::async_trait]
pub trait SearchAdapter: Send + Sync {
    async fn search_site(
        &self,
        site: &SourceSite,
        query: &str,
        page: u32,
        quick: bool,
        cancel: CancellationToken,
    ) -> Result<PageResult<SearchCard>, IrisError>;
}

#[async_trait::async_trait]
impl SearchAdapter for ActivePack {
    async fn search_site(
        &self,
        site: &SourceSite,
        query: &str,
        page: u32,
        quick: bool,
        cancel: CancellationToken,
    ) -> Result<PageResult<SearchCard>, IrisError> {
        let result = self
            .runtime
            .search(&site.key, query, page, quick, cancel)
            .await?;
        output_error(&result)?;
        let wire: SearchPage =
            serde_json::from_value(result).map_err(|_| script_error("站点搜索返回格式无效"))?;
        let items = wire
            .list
            .into_iter()
            .filter(|item| !item.vod_id.is_empty() && !item.vod_name.trim().is_empty())
            .map(|item| SearchCard {
                media_key: MediaKey {
                    config_id: self.identity.config_id.clone(),
                    site_key: site.key.clone(),
                    item_id: item.vod_id,
                },
                title: item.vod_name,
                vod_pic_landscape: item.vod_pic_landscape,
                vod_pic_hd: item.vod_pic_hd,
                poster_url: item.vod_pic,
                remarks: item.vod_remarks,
                year: item.vod_year,
                site_name: Some(site.name.clone()),
                pack_name: Some(self.identity.pack_name.clone()),
            })
            .collect();
        Ok(PageResult {
            items,
            page: wire.page,
            page_count: wire.pagecount,
            next_cursor: None,
        })
    }
}

#[derive(serde::Deserialize)]
struct SearchPage {
    page: u32,
    pagecount: Option<u32>,
    list: Vec<SiteCard>,
}
#[derive(serde::Deserialize)]
struct SiteCard {
    vod_id: String,
    vod_name: String,
    vod_pic: Option<String>,
    vod_pic_landscape: Option<String>,
    vod_pic_hd: Option<String>,
    vod_remarks: Option<String>,
    vod_year: Option<String>,
}
