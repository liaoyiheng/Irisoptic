use iris_model::{
    CatalogDetail, CatalogEpisode, CatalogItem, CatalogKey, CatalogKind, CatalogPerson,
    CatalogProvider, CatalogTrailer, ErrorCode, IrisError,
};
use serde::{Deserialize, Serialize};

use crate::bangumi::{
    BangumiDetail, BangumiEntity, BangumiEntityDetail, BangumiPage, BangumiSubjectRelation,
    RelationError, RelationSection,
};
use crate::tmdb::{TmdbDetail, TmdbPage};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SourceSearchScope {
    Sources,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourceSearchParams {
    pub term: String,
    pub alt_term: Option<String>,
    pub catalog_key: CatalogKey,
    pub scope: SourceSearchScope,
}

impl From<&CatalogItem> for SourceSearchParams {
    fn from(item: &CatalogItem) -> Self {
        Self {
            term: item.title.clone(),
            alt_term: item
                .original_title
                .as_ref()
                .filter(|title| !title.trim().is_empty() && *title != &item.title)
                .cloned(),
            catalog_key: item.key.clone(),
            scope: SourceSearchScope::Sources,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogPreviewFixtures {
    pub tmdb_success: TmdbPage,
    pub tmdb_empty: TmdbPage,
    pub bangumi_success: BangumiPage,
    pub bangumi_empty: BangumiPage,
    pub partial_detail: BangumiDetail,
    #[serde(default)]
    pub tmdb_details: Vec<TmdbDetail>,
    #[serde(default)]
    pub bangumi_entities: Vec<BangumiEntityDetail>,
    pub without_tmdb_credentials: IrisError,
    pub source_search: SourceSearchParams,
}

impl Default for CatalogPreviewFixtures {
    fn default() -> Self {
        let mut movie = fixture_item(
            CatalogProvider::Tmdb,
            CatalogKind::Movie,
            "101",
            "星空旅行",
            "Star Journey",
        );
        movie.backdrop_url =
            Some("https://image.tmdb.org/t/p/w1280/rAiYTfKGqDCRIIqo664sY9XZIvQ.jpg".into());
        let mut anime = fixture_item(
            CatalogProvider::Bangumi,
            CatalogKind::Subject,
            "202",
            "星夜回信",
            "星夜の手紙",
        );
        anime.rank = Some(42);
        anime.backdrop_url =
            Some("https://image.tmdb.org/t/p/w500/39wmItIWsg5sZMyRUHLkWBcuVCM.jpg".into());
        anime.poster_url.clone_from(&anime.backdrop_url);
        let (partial_detail, bangumi_entities) = bangumi_details(anime.clone());
        Self {
            tmdb_details: tmdb_details(movie.clone()),
            partial_detail,
            bangumi_entities,
            source_search: (&movie).into(),
            tmdb_success: TmdbPage {
                page: 1,
                total_pages: 1,
                items: vec![movie],
            },
            tmdb_empty: TmdbPage {
                page: 1,
                total_pages: 1,
                items: Vec::new(),
            },
            bangumi_success: BangumiPage {
                total: 1,
                offset: 0,
                limit: 20,
                items: vec![anime.clone()],
            },
            bangumi_empty: BangumiPage {
                total: 0,
                offset: 0,
                limit: 20,
                items: Vec::new(),
            },
            without_tmdb_credentials: IrisError::new(
                ErrorCode::NotConfigured,
                "尚未配置 TMDB 凭据",
            ),
        }
    }
}

fn work_detail(item: CatalogItem, overview: Option<&str>) -> CatalogDetail {
    CatalogDetail {
        backdrop_url: item.backdrop_url.clone(),
        air_date: item.air_date.clone(),
        rank: item.rank,
        stills: item.backdrop_url.iter().cloned().collect(),
        item,
        overview: overview.map(str::to_owned),
        genres: Vec::new(),
        runtime_ms: None,
        credits: Vec::new(),
        related: Vec::new(),
        trailers: Vec::new(),
        rating_counts: Default::default(),
        episodes: Vec::new(),
    }
}

fn tmdb_details(movie: CatalogItem) -> Vec<TmdbDetail> {
    let key = "zSWdZVtXT7E";
    let mut detail = work_detail(movie.clone(), Some("两位旅行者踏上寻找新家园的旅程。"));
    detail.trailers.push(CatalogTrailer {
        id: "preview-trailer".into(),
        name: "Official Trailer".into(),
        site: "YouTube".into(),
        key: key.into(),
        url: format!("https://www.youtube.com/watch?v={key}"),
        kind: Some("Trailer".into()),
    });
    let movie_detail = TmdbDetail {
        detail,
        person: None,
        recommendations: Vec::new(),
        similar: Vec::new(),
        appearances: Vec::new(),
        collections: Vec::new(),
        seasons: Vec::new(),
        episodes: Vec::new(),
        reviews: Vec::new(),
        images: Default::default(),
    };
    let mut item = fixture_item(
        CatalogProvider::Tmdb,
        CatalogKind::Person,
        "103",
        "诺兰",
        "Christopher Nolan",
    );
    item.year = None;
    item.rating = None;
    item.air_date = None;
    let mut detail = work_detail(item, Some("电影导演、编剧和制片人。"));
    detail.related.push(movie.clone());
    let person_detail = TmdbDetail {
        person: Some(CatalogPerson {
            key: detail.item.key.clone(),
            name: detail.item.title.clone(),
            image_url: detail.item.poster_url.clone(),
            biography: detail.overview.clone(),
        }),
        detail,
        appearances: vec![movie],
        ..movie_detail.clone()
    };
    vec![movie_detail, person_detail]
}

fn bangumi_details(anime: CatalogItem) -> (BangumiDetail, Vec<BangumiEntityDetail>) {
    let actor = fixture_entity(CatalogKind::Person, "203", "林星", "动画声优。");
    let character = fixture_entity(CatalogKind::Character, "204", "夏夜", "故事的主角。");
    let subject = BangumiSubjectRelation {
        item: anime.clone(),
        subject_type: Some(2),
        relation: Some("主演".into()),
    };
    let entities = vec![
        BangumiEntityDetail {
            person: actor.person.clone(),
            subjects: vec![subject.clone()],
            counterparts: vec![character.clone()],
            relation_errors: Vec::new(),
        },
        BangumiEntityDetail {
            person: character.person.clone(),
            subjects: vec![subject],
            counterparts: vec![actor.clone()],
            relation_errors: Vec::new(),
        },
    ];
    let mut detail = work_detail(anime, Some("一封在星夜寄出的信改变了两人的旅行计划。"));
    detail.genres = vec!["奇幻".into()];
    detail.rating_counts = (1..=10)
        .zip([1, 1, 2, 3, 5, 13, 34, 89, 55, 21])
        .map(|(rating, count)| (rating.to_string(), count))
        .collect();
    detail.episodes = [("301", 0, "星夜之信"), ("302", 1, "星夜特辑")]
        .into_iter()
        .map(|(id, ep_type, name)| CatalogEpisode {
            id: id.into(),
            sort: 1.0,
            ep: Some(1.0),
            ep_type,
            name: name.into(),
            name_cn: Some(name.into()),
            air_date: detail.air_date.clone(),
            duration: Some("24:00".into()),
        })
        .collect();
    (
        BangumiDetail {
            detail,
            platform: Some("TV".into()),
            main_episode_count: Some(1),
            subject_type: Some(2),
            characters: vec![character],
            persons: vec![actor],
            related_subjects: Vec::new(),
            relation_errors: vec![RelationError {
                section: RelationSection::Subjects,
                error: IrisError::new(ErrorCode::Network, "关联条目暂时无法加载").retryable(true),
            }],
        },
        entities,
    )
}

fn fixture_entity(kind: CatalogKind, id: &str, name: &str, biography: &str) -> BangumiEntity {
    BangumiEntity {
        person: CatalogPerson {
            key: CatalogKey::new(CatalogProvider::Bangumi, kind, id)
                .expect("valid fixture catalog key"),
            name: name.into(),
            image_url: None,
            biography: Some(biography.into()),
        },
        relation: None,
        subject: None,
        actors: Vec::new(),
    }
}

fn fixture_item(
    provider: CatalogProvider,
    kind: CatalogKind,
    id: &str,
    title: &str,
    original: &str,
) -> CatalogItem {
    CatalogItem {
        key: CatalogKey::new(provider, kind, id).expect("valid fixture catalog key"),
        title: title.into(),
        original_title: Some(original.into()),
        poster_url: None,
        year: Some(2026),
        rating: Some(8.4),
        air_date: Some("2026-04-03".into()),
        backdrop_url: None,
        rank: None,
    }
}
