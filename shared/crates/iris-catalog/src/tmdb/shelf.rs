use iris_model::{CatalogKind, IrisError};
use serde::{Deserialize, Serialize};

use super::{TmdbClient, TmdbPage, page_query};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TmdbShelfKind {
    MoviePopular,
    MovieNowPlaying,
    MovieUpcoming,
    MovieTopRated,
    MovieTrending,
    TvPopular,
    TvAiringToday,
    TvOnTheAir,
    TvTopRated,
    TvTrending,
}

impl TmdbShelfKind {
    pub fn id(self) -> &'static str {
        match self {
            Self::MoviePopular => "movie.popular",
            Self::MovieNowPlaying => "movie.now_playing",
            Self::MovieUpcoming => "movie.upcoming",
            Self::MovieTopRated => "movie.top_rated",
            Self::MovieTrending => "movie.trending",
            Self::TvPopular => "tv.popular",
            Self::TvAiringToday => "tv.airing_today",
            Self::TvOnTheAir => "tv.on_the_air",
            Self::TvTopRated => "tv.top_rated",
            Self::TvTrending => "tv.trending",
        }
    }

    pub fn title(self) -> &'static str {
        match self {
            Self::MoviePopular => "热门电影",
            Self::MovieNowPlaying => "正在上映",
            Self::MovieUpcoming => "即将上映",
            Self::MovieTopRated => "高分电影",
            Self::MovieTrending => "本周电影趋势",
            Self::TvPopular => "热门剧集",
            Self::TvAiringToday => "今日播出",
            Self::TvOnTheAir => "未来七天播出",
            Self::TvTopRated => "高分剧集",
            Self::TvTrending => "本周剧集趋势",
        }
    }

    fn route(self) -> (&'static str, CatalogKind) {
        match self {
            Self::MoviePopular => ("/movie/popular", CatalogKind::Movie),
            Self::MovieNowPlaying => ("/movie/now_playing", CatalogKind::Movie),
            Self::MovieUpcoming => ("/movie/upcoming", CatalogKind::Movie),
            Self::MovieTopRated => ("/movie/top_rated", CatalogKind::Movie),
            Self::MovieTrending => ("/trending/movie/week", CatalogKind::Movie),
            Self::TvPopular => ("/tv/popular", CatalogKind::Tv),
            Self::TvAiringToday => ("/tv/airing_today", CatalogKind::Tv),
            Self::TvOnTheAir => ("/tv/on_the_air", CatalogKind::Tv),
            Self::TvTopRated => ("/tv/top_rated", CatalogKind::Tv),
            Self::TvTrending => ("/trending/tv/week", CatalogKind::Tv),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbShelf {
    pub id: String,
    pub title: String,
    pub kind: CatalogKind,
    pub items: Vec<iris_model::CatalogItem>,
    pub total_pages: u32,
}

impl TmdbShelf {
    fn new(kind: TmdbShelfKind, page: TmdbPage) -> Self {
        Self {
            id: kind.id().into(),
            title: kind.title().into(),
            kind: kind.route().1,
            items: page.items,
            total_pages: page.total_pages,
        }
    }
}

impl TmdbClient {
    pub async fn shelf(&self, kind: TmdbShelfKind, page: u32) -> Result<TmdbShelf, IrisError> {
        let version = self.version();
        let (path, media_kind) = kind.route();
        let query = page_query(page)?;
        let result = Box::pin(self.fetch_page(&version, path, query, Some(media_kind))).await?;
        Ok(TmdbShelf::new(kind, result))
    }

    pub async fn movie_shelves(&self, page: u32) -> Result<Vec<TmdbShelf>, IrisError> {
        self.shelves(
            [
                TmdbShelfKind::MoviePopular,
                TmdbShelfKind::MovieNowPlaying,
                TmdbShelfKind::MovieUpcoming,
                TmdbShelfKind::MovieTopRated,
                TmdbShelfKind::MovieTrending,
            ],
            page,
        )
        .await
    }

    pub async fn tv_shelves(&self, page: u32) -> Result<Vec<TmdbShelf>, IrisError> {
        self.shelves(
            [
                TmdbShelfKind::TvPopular,
                TmdbShelfKind::TvAiringToday,
                TmdbShelfKind::TvOnTheAir,
                TmdbShelfKind::TvTopRated,
                TmdbShelfKind::TvTrending,
            ],
            page,
        )
        .await
    }

    async fn shelves(
        &self,
        kinds: [TmdbShelfKind; 5],
        page: u32,
    ) -> Result<Vec<TmdbShelf>, IrisError> {
        let [a, b, c, d, e] = kinds.map(|kind| Box::pin(self.shelf(kind, page)));
        let (a, b, c, d, e) = tokio::join!(a, b, c, d, e);
        let mut shelves = Vec::with_capacity(kinds.len());
        let mut first_error = None;
        for (kind, result) in kinds.into_iter().zip([a, b, c, d, e]) {
            match result {
                Ok(shelf) => shelves.push(shelf),
                Err(error) => {
                    eprintln!("WARN TMDB shelf {} failed: {:?}", kind.id(), error.code);
                    first_error.get_or_insert(error);
                }
            }
        }
        if shelves.is_empty() {
            return Err(first_error.expect("all five shelves failed"));
        }
        Ok(shelves)
    }
}

#[cfg(test)]
mod tests {
    use std::{mem::size_of_val, sync::Arc};

    use iris_model::MemorySecureStore;
    use iris_net::MockHttpFetcher;

    use super::*;

    #[test]
    fn shelf_future_sizes() {
        let client = TmdbClient::new(
            Arc::new(MockHttpFetcher::new()),
            Arc::new(MemorySecureStore::default()),
            Default::default(),
        )
        .unwrap();
        let kinds = [TmdbShelfKind::MoviePopular; 5];
        for (name, bytes) in [
            ("TmdbClient::shelf", size_of_val(&client.shelf(kinds[0], 1))),
            ("TmdbClient::shelves", size_of_val(&client.shelves(kinds, 1))),
            ("TmdbClient::movie_shelves", size_of_val(&client.movie_shelves(1))),
            ("TmdbClient::tv_shelves", size_of_val(&client.tv_shelves(1))),
        ] {
            println!("{name}: {bytes} bytes");
            assert!(bytes < 16 * 1024, "{name} future is {bytes} bytes");
        }
    }
}
