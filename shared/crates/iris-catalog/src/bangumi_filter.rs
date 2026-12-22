use super::*;

/// Search constraints use Bangumi's comparison syntax, e.g. `>=100` for votes.
#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct BangumiAnimeFilter {
    pub keyword: String,
    pub sort: String,
    pub tags: Vec<String>,
    pub meta_tags: Vec<String>,
    pub air_date: Vec<String>,
    pub rating: Vec<String>,
    pub rating_count: Vec<String>,
    pub rank: Vec<String>,
}

impl BangumiAnimeFilter {
    /// Natural quarters 1–4 use a half-open interval, including leap days.
    pub fn quarter(year: u16, quarter: u8) -> Result<Self, IrisError> {
        if !(1..=4).contains(&quarter) || !(1..=9998).contains(&year) {
            return Err(IrisError::invalid_input("Invalid Bangumi quarter"));
        }
        let month = 3 * (quarter - 1) + 1;
        let end_year = year + u16::from(quarter == 4);
        let end_month = (month + 2) % 12 + 1;
        Ok(Self {
            sort: "heat".into(),
            air_date: vec![
                format!(">={year:04}-{month:02}-01"),
                format!("<{end_year:04}-{end_month:02}-01"),
            ],
            ..Self::default()
        })
    }
}

impl BangumiClient {
    pub async fn filter_anime(
        &self,
        filter: &BangumiAnimeFilter,
        offset: u32,
        limit: u32,
        cancel: CancellationToken,
    ) -> Result<BangumiPage, IrisError> {
        http::check_cancel(&cancel)?;
        let version = self.request_version()?;
        let mut request = page_request(
            &version.config,
            HttpMethod::Post,
            "/v0/search/subjects",
            offset,
            limit,
        );
        let mut conditions = json!({"type":[2], "nsfw":false});
        for (key, values) in [
            ("tag", &filter.tags),
            ("meta_tags", &filter.meta_tags),
            ("air_date", &filter.air_date),
            ("rating", &filter.rating),
            ("rating_count", &filter.rating_count),
            ("rank", &filter.rank),
        ] {
            if !values.is_empty() {
                conditions[key] = json!(values);
            }
        }
        let sort = match filter.sort.as_str() {
            "" => "match",
            value @ ("match" | "heat" | "score" | "rank") => value,
            _ => return Err(IrisError::invalid_input("Invalid Bangumi search order")),
        };
        request
            .headers
            .insert("Content-Type".into(), "application/json".into());
        request.body = Some(
            json!({"keyword":filter.keyword.trim(), "sort":sort, "filter":conditions})
                .to_string()
                .into(),
        );
        request.cancel = cancel;
        let payload: RawPage = version.request(request).await?;
        payload.into_page(&version.config, None)
    }
}
