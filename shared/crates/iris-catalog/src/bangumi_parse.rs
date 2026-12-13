use std::{
    collections::{BTreeMap, HashSet},
    ops::RangeInclusive,
};

use chrono::Utc;
use iris_model::{
    BangumiCalendarDay, CatalogCredit, CatalogDetail, CatalogEpisode, CatalogItem, CatalogKey,
    CatalogKind, CatalogPerson, CatalogProvider, HttpMethod, HttpRequest, IrisError,
};
use serde::Deserialize;
use url::Url;

use super::{
    BangumiCalendar, BangumiConfig, BangumiDetail, BangumiEntity, BangumiPage,
    BangumiSubjectRelation, BrowseFilter, RelationError, RelationSection, calendar_weekday,
};
use crate::http;

#[derive(Deserialize)]
pub(super) struct RawDay {
    pub weekday: Weekday,
    pub items: Vec<RawSubject>,
}

#[derive(Deserialize)]
pub(super) struct Weekday {
    pub id: u8,
}

pub(super) fn parse_calendar(
    raw: Vec<RawDay>,
    config: &BangumiConfig,
) -> Result<BangumiCalendar, IrisError> {
    let mut days: Vec<_> = (1..=7)
        .map(|weekday| BangumiCalendarDay {
            weekday,
            items: Vec::new(),
        })
        .collect();
    let mut seen = HashSet::new();
    for day in raw {
        if !(1..=7).contains(&day.weekday.id) {
            return Err(http::protocol("Invalid Bangumi calendar weekday"));
        }
        for subject in day.items.into_iter().filter(RawSubject::visible_anime) {
            if seen.insert((day.weekday.id, subject.id)) {
                days[usize::from(day.weekday.id - 1)]
                    .items
                    .push(subject.item(config)?);
            }
        }
    }
    Ok(BangumiCalendar {
        days,
        today_weekday: calendar_weekday(Utc::now()),
    })
}

pub(super) fn page_request(
    config: &BangumiConfig,
    method: HttpMethod,
    endpoint: &str,
    offset: u32,
    limit: u32,
) -> HttpRequest {
    let mut request = HttpRequest::new(method, format!("{}{endpoint}", config.api_base));
    request.query = vec![
        ("offset".into(), offset.to_string()),
        ("limit".into(), limit.clamp(1, 50).to_string()),
    ];
    request
}

pub(super) fn section<T>(
    result: Result<Vec<T>, IrisError>,
    section: RelationSection,
    errors: &mut Vec<RelationError>,
) -> Vec<T> {
    result.unwrap_or_else(|error| {
        errors.push(RelationError { section, error });
        Vec::new()
    })
}

#[derive(Deserialize)]
pub(super) struct RawPage {
    total: u32,
    offset: u32,
    limit: u32,
    data: Vec<RawSubject>,
}

impl RawPage {
    pub fn into_page(
        self,
        config: &BangumiConfig,
        tag: Option<&str>,
    ) -> Result<BangumiPage, IrisError> {
        if self.limit == 0 && self.offset < self.total {
            return Err(http::protocol("Bangumi returned a non-advancing cursor"));
        }
        let mut seen = HashSet::new();
        let items = self
            .data
            .into_iter()
            .filter(RawSubject::visible_anime)
            // Bangumi's public browse schema has no server-side tag filter.
            .filter(|raw| {
                tag.is_none_or(|tag| raw.tags.iter().any(|candidate| candidate.name == tag))
            })
            .filter(|raw| seen.insert(raw.id))
            .map(|raw| raw.item(config))
            .collect::<Result<_, _>>()?;
        Ok(BangumiPage {
            total: self.total,
            offset: self.offset,
            limit: self.limit,
            items,
        })
    }
}

#[derive(Deserialize)]
pub(super) struct RawSubject {
    pub id: u64,
    #[serde(rename = "type")]
    pub subject_type: Option<u8>,
    nsfw: Option<bool>,
    name: Option<String>,
    name_cn: Option<String>,
    date: Option<String>,
    air_date: Option<String>,
    images: Option<RawImages>,
    image: Option<String>,
    rating: Option<RawRating>,
    rank: Option<u32>,
    score: Option<f64>,
    pub summary: Option<String>,
    #[serde(default)]
    pub tags: Vec<RawTag>,
    pub relation: Option<String>,
    pub staff: Option<String>,
}

#[derive(Deserialize)]
pub(super) struct RawTag {
    pub name: String,
}

#[derive(Deserialize)]
struct RawRating {
    score: Option<f64>,
    rank: Option<u32>,
    #[serde(default)]
    count: BTreeMap<String, u64>,
}

#[derive(Deserialize)]
struct RawImages {
    large: Option<String>,
    common: Option<String>,
    medium: Option<String>,
    small: Option<String>,
    grid: Option<String>,
}

impl RawImages {
    fn first(&self) -> Option<&str> {
        Self::select([
            &self.large,
            &self.common,
            &self.medium,
            &self.small,
            &self.grid,
        ])
    }

    fn avatar(&self) -> Option<&str> {
        Self::select([
            &self.medium,
            &self.common,
            &self.large,
            &self.small,
            &self.grid,
        ])
    }

    fn select(images: [&Option<String>; 5]) -> Option<&str> {
        images
            .into_iter()
            .filter_map(|image| image.as_deref())
            .find(|image| !image.is_empty())
    }
}

pub(super) struct SubjectRelations {
    pub characters: Result<Vec<BangumiEntity>, IrisError>,
    pub persons: Result<Vec<BangumiEntity>, IrisError>,
    pub related: Result<Vec<BangumiSubjectRelation>, IrisError>,
    pub episodes: Result<Vec<CatalogEpisode>, IrisError>,
}

impl Default for SubjectRelations {
    fn default() -> Self {
        Self {
            characters: Ok(Vec::new()),
            persons: Ok(Vec::new()),
            related: Ok(Vec::new()),
            episodes: Ok(Vec::new()),
        }
    }
}

impl SubjectRelations {
    pub fn into_detail(
        self,
        raw: RawSubject,
        key: &CatalogKey,
        config: &BangumiConfig,
    ) -> Result<BangumiDetail, IrisError> {
        let item = raw.item(config)?;
        if &item.key != key {
            return Err(http::protocol(
                "Bangumi detail returned a different subject",
            ));
        }
        let mut relation_errors = Vec::new();
        let characters = section(
            self.characters,
            RelationSection::Characters,
            &mut relation_errors,
        );
        let persons = section(self.persons, RelationSection::Persons, &mut relation_errors);
        let related_subjects = section(
            self.related,
            RelationSection::Subjects,
            &mut relation_errors,
        );
        let episodes = section(
            self.episodes,
            RelationSection::Episodes,
            &mut relation_errors,
        );
        Ok(BangumiDetail {
            subject_type: raw.subject_type,
            detail: raw.detail(item, &characters, &persons, &related_subjects, episodes),
            characters,
            persons,
            related_subjects,
            relation_errors,
        })
    }
}

impl RawSubject {
    pub fn into_relation(
        self,
        config: &BangumiConfig,
    ) -> Result<BangumiSubjectRelation, IrisError> {
        Ok(BangumiSubjectRelation {
            item: self.item(config)?,
            subject_type: self.subject_type,
            relation: self.relation.or(self.staff),
        })
    }
    pub fn visible_anime(&self) -> bool {
        self.subject_type.is_none_or(|kind| kind == 2) && self.nsfw != Some(true)
    }

    pub fn item(&self, config: &BangumiConfig) -> Result<CatalogItem, IrisError> {
        let original_title = self.name.as_ref().filter(|s| !s.trim().is_empty()).cloned();
        let title = self
            .name_cn
            .as_ref()
            .filter(|s| !s.trim().is_empty())
            .cloned()
            .or_else(|| original_title.clone())
            .ok_or_else(|| http::protocol("Bangumi subject has no title"))?;
        Ok(CatalogItem {
            key: key(CatalogKind::Subject, self.id)?,
            title,
            original_title,
            poster_url: self
                .images
                .as_ref()
                .and_then(RawImages::first)
                .or(self.image.as_deref())
                .and_then(|image| image_url(config, image)),
            year: self
                .date
                .as_deref()
                .and_then(http::year)
                .or_else(|| self.air_date.as_deref().and_then(http::year)),
            rating: self
                .rating
                .as_ref()
                .and_then(|rating| rating.score)
                .or(self.score),
            backdrop_url: self.images.as_ref().and_then(|images| {
                images
                    .large
                    .as_deref()
                    .and_then(|url| image_url(config, url))
                    .or_else(|| images.first().and_then(|url| image_url(config, url)))
            }),
            air_date: [self.date.as_ref(), self.air_date.as_ref()]
                .into_iter()
                .flatten()
                .find(|date| !date.trim().is_empty())
                .cloned(),
            rank: self
                .rating
                .as_ref()
                .and_then(|rating| rating.rank)
                .or(self.rank),
        })
    }

    pub fn detail(
        self,
        item: CatalogItem,
        characters: &[BangumiEntity],
        persons: &[BangumiEntity],
        related: &[BangumiSubjectRelation],
        episodes: Vec<CatalogEpisode>,
    ) -> CatalogDetail {
        let credits = subject_credits(characters, persons);
        CatalogDetail {
            backdrop_url: item.backdrop_url.clone(),
            air_date: item.air_date.clone(),
            rank: item.rank,
            rating_counts: self.rating.map(|rating| rating.count).unwrap_or_default(),
            episodes,
            stills: Vec::new(),
            trailers: Vec::new(),
            item,
            overview: self.summary,
            genres: self.tags.into_iter().map(|tag| tag.name).collect(),
            runtime_ms: None,
            credits,
            related: related.iter().map(|entry| entry.item.clone()).collect(),
        }
    }
}

pub(super) fn subject_credits(
    characters: &[BangumiEntity],
    persons: &[BangumiEntity],
) -> Vec<CatalogCredit> {
    persons
        .iter()
        .map(|entry| CatalogCredit {
            person: entry.person.clone(),
            role: entry.relation.clone().unwrap_or_default(),
            character: None,
        })
        .chain(characters.iter().flat_map(|entry| {
            entry.actors.iter().map(|person| CatalogCredit {
                person: person.clone(),
                role: "Voice Actor".into(),
                character: Some(entry.person.name.clone()),
            })
        }))
        .collect()
}

impl BrowseFilter {
    pub(super) fn browse_month(&self) -> Option<String> {
        let months = self.season_months()?;
        (months.start() == months.end()).then(|| format!("{:02}", months.start()))
    }

    pub fn matches_season(&self, item: &CatalogItem) -> bool {
        self.season_months().is_none_or(|months| {
            item.air_date
                .as_deref()
                .and_then(|date| date.trim().split('-').nth(1))
                .and_then(|month| month.parse::<u8>().ok())
                .is_some_and(|month| months.contains(&month))
        })
    }

    fn season_months(&self) -> Option<RangeInclusive<u8>> {
        let season = self.season.as_deref()?.trim().to_ascii_lowercase();
        match season.as_str() {
            "winter" | "q1" | "1" => Some(1..=3),
            "spring" | "q2" | "2" => Some(4..=6),
            "summer" | "q3" | "3" => Some(7..=9),
            "autumn" | "fall" | "q4" | "4" => Some(10..=12),
            month if month.len() == 2 && month.bytes().all(|byte| byte.is_ascii_digit()) => {
                let month = month.parse::<u8>().ok()?;
                (1..=12).contains(&month).then_some(month..=month)
            }
            _ => None,
        }
    }
}

#[derive(Deserialize)]
pub(super) struct RawEntity {
    id: u64,
    name: String,
    images: Option<RawImages>,
    image: Option<String>,
    summary: Option<String>,
    relation: Option<String>,
    staff: Option<String>,
    subject_id: Option<u64>,
    #[serde(default)]
    actors: Vec<RawEntity>,
}

impl RawEntity {
    pub fn into_entity(
        mut self,
        config: &BangumiConfig,
        kind: CatalogKind,
        prefer_small_avatar: bool,
    ) -> Result<BangumiEntity, IrisError> {
        let actors = std::mem::take(&mut self.actors)
            .into_iter()
            .map(|actor| actor.into_person(config, CatalogKind::Person, prefer_small_avatar))
            .collect::<Result<Vec<_>, _>>()?;
        let subject = self
            .subject_id
            .map(|id| key(CatalogKind::Subject, id))
            .transpose()?;
        let relation = self.relation.take().or_else(|| self.staff.take());
        let person = self.into_person(config, kind, prefer_small_avatar)?;
        Ok(BangumiEntity {
            person,
            relation,
            subject,
            actors,
        })
    }

    fn into_person(
        self,
        config: &BangumiConfig,
        kind: CatalogKind,
        prefer_small_avatar: bool,
    ) -> Result<CatalogPerson, IrisError> {
        let select_image = if prefer_small_avatar {
            RawImages::avatar
        } else {
            RawImages::first
        };
        let image = self
            .images
            .as_ref()
            .and_then(select_image)
            .or(self.image.as_deref());
        Ok(CatalogPerson {
            key: key(kind, self.id)?,
            name: self.name,
            image_url: image.and_then(|url| image_url(config, url)),
            biography: self.summary,
        })
    }
}

fn key(kind: CatalogKind, id: u64) -> Result<CatalogKey, IrisError> {
    CatalogKey::new(CatalogProvider::Bangumi, kind, id.to_string())
        .map_err(|_| http::protocol("Invalid Bangumi entity ID"))
}

fn image_url(config: &BangumiConfig, image: &str) -> Option<String> {
    let url = Url::parse(image).ok()?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return None;
    }
    let Some(base) = &config.image_base else {
        return Some(url.into());
    };
    let mut target = Url::parse(&format!("{base}{}", url.path())).ok()?;
    target.set_query(url.query());
    Some(target.into())
}
