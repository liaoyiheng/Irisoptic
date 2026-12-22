use super::*;

impl TmdbClient {
    pub async fn detail(&self, key: &CatalogKey) -> Result<TmdbDetail, IrisError> {
        self.request_detail(key, false).await
    }

    /// Fetch only the main movie or TV record. Other kinds retain full detail behavior.
    pub async fn detail_core(&self, key: &CatalogKey) -> Result<TmdbDetail, IrisError> {
        self.request_detail(key, true).await
    }

    async fn request_detail(&self, key: &CatalogKey, core: bool) -> Result<TmdbDetail, IrisError> {
        key.validate()?;
        if key.provider != CatalogProvider::Tmdb {
            return Err(IrisError::invalid_input("Expected a TMDB key"));
        }
        let (version, season) = {
            let state = self.state.lock();
            (state.config.clone(), state.seasons.get(&key.id).cloned())
        };
        if key.kind == CatalogKind::Season {
            let season = season.ok_or_else(|| {
                IrisError::invalid_input("TMDB season requires its series and season number")
            })?;
            return self.load_season(&version, &season).await;
        }
        let append = match key.kind {
            CatalogKind::Movie => "credits,recommendations,similar,images,videos,reviews",
            CatalogKind::Tv => "aggregate_credits,recommendations,similar,images,videos,reviews",
            CatalogKind::Person => "combined_credits,images",
            CatalogKind::Collection => "images",
            _ => return Err(IrisError::invalid_input("Unsupported TMDB detail kind")),
        };
        let detail = self
            .load_detail(
                &version,
                key,
                &format!("/{}/{}", key.kind.as_str(), key.id),
                append,
                core && matches!(key.kind, CatalogKind::Movie | CatalogKind::Tv),
            )
            .await?;
        let mut state = self.state.lock();
        http::check_cancel(&version.cancel)?;
        for season in &detail.seasons {
            state.seasons.insert(season.key.id.clone(), season.clone());
        }
        Ok(detail)
    }

    pub async fn season_detail(&self, season: &TmdbSeason) -> Result<TmdbDetail, IrisError> {
        self.load_season(&self.version(), season).await
    }

    async fn load_season(
        &self,
        version: &ConfigVersion,
        season: &TmdbSeason,
    ) -> Result<TmdbDetail, IrisError> {
        season.key.validate()?;
        season.series.validate()?;
        if season.key.provider != CatalogProvider::Tmdb
            || season.key.kind != CatalogKind::Season
            || season.series.provider != CatalogProvider::Tmdb
            || season.series.kind != CatalogKind::Tv
        {
            return Err(IrisError::invalid_input("Invalid TMDB season route"));
        }
        self.load_detail(
            version,
            &season.key,
            &format!("/tv/{}/season/{}", season.series.id, season.number),
            "aggregate_credits,images",
            false,
        )
        .await
    }

    async fn load_detail(
        &self,
        version: &ConfigVersion,
        key: &CatalogKey,
        route: &str,
        append: &str,
        core: bool,
    ) -> Result<TmdbDetail, IrisError> {
        let credential = self.credential()?;
        let full = entities::detail_query(append);
        let full_key = RequestKey::new(route, &full, &credential);
        // Never join a pending expanded request on the first-screen path.
        let (request, query) = if core {
            if let Some(detail) = version.memory.get(full_key) {
                return Ok(detail);
            }
            let query = BTreeMap::new();
            (RequestKey::new(route, &query, &credential), query)
        } else {
            (full_key, full)
        };
        version
            .memory
            .run(request.clone(), async {
                let raw: tmdb_parse::RawItem = self
                    .get(
                        version,
                        route,
                        query,
                        credential.clone(),
                        CancellationToken::new(),
                    )
                    .await?;
                http::check_cancel(&version.cancel)?;
                let mut detail = raw.into_detail(&version.config, key)?;
                if !core
                    && detail.reviews.is_empty()
                    && append.split(',').any(|section| section == "reviews")
                {
                    version.memory.preview(request, detail.clone());
                    let reviews: Result<tmdb_parse::Reviews, _> = self
                        .get_with_query(
                            version,
                            &format!("{route}/reviews"),
                            BTreeMap::new(),
                            credential,
                            CancellationToken::new(),
                        )
                        .await;
                    if let Ok(reviews) = reviews {
                        detail.reviews = reviews.parse(&version.config);
                    }
                }
                http::check_cancel(&version.cancel)?;
                Ok(detail)
            })
            .await
    }
}
