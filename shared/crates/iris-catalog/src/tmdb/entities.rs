use super::*;

impl TmdbClient {
    pub async fn person_detail(&self, id: u64) -> Result<TmdbPersonDetail, IrisError> {
        self.entity(
            id,
            &format!("/person/{id}"),
            "combined_credits,images",
            |raw: tmdb_parse::RawPerson, config| raw.parse(config, id),
        )
        .await
    }

    pub async fn collection_detail(&self, id: u64) -> Result<TmdbCollectionDetail, IrisError> {
        self.entity(
            id,
            &format!("/collection/{id}"),
            "images",
            |raw: tmdb_parse::RawItem, config| raw.collection(config, id),
        )
        .await
    }

    pub async fn episode_detail(
        &self,
        series_id: u64,
        season: u32,
        episode: u32,
    ) -> Result<TmdbEpisode, IrisError> {
        let path = format!("/tv/{series_id}/season/{season}/episode/{episode}");
        self.entity(
            series_id,
            &path,
            "",
            |raw: tmdb_parse::RawEpisode, config| {
                let result = raw.parse(config)?;
                if (result.season_number, result.episode_number) != (season, episode) {
                    return Err(http::protocol("TMDB returned a different episode"));
                }
                Ok(result)
            },
        )
        .await
    }

    async fn entity<T: DeserializeOwned, V: Clone + Send + Sync + 'static>(
        &self,
        id: u64,
        path: &str,
        append: &str,
        parse: impl FnOnce(T, &TmdbConfig) -> Result<V, IrisError>,
    ) -> Result<V, IrisError> {
        if id == 0 {
            return Err(IrisError::invalid_input("TMDB ID must be positive"));
        }
        let version = self.version();
        let query = detail_query(append);
        let credential = self.credential()?;
        let key = RequestKey::new(path, &query, &credential);
        let result = version
            .memory
            .run(key, async {
                let response = self
                    .get(&version, path, query, credential, CancellationToken::new())
                    .await?;
                parse(response, &version.config)
            })
            .await;
        http::check_cancel(&version.cancel)?;
        result
    }
}

pub(super) fn detail_query(append: &str) -> BTreeMap<String, String> {
    let mut query = BTreeMap::new();
    if !append.is_empty() {
        query.insert("append_to_response".into(), append.into());
    }
    if append.split(',').any(|section| section == "images") {
        query.insert("include_image_language".into(), "zh,en,null".into());
    }
    query
}
