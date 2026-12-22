use chrono::NaiveDate;
use serde::Deserialize;

use super::{ArtMediaType, BangumiArtSubject};
use crate::normalize::normalize;

fn key(name: &str) -> String {
    normalize(name).replace(' ', "")
}

fn season_number(value: &str) -> Option<u32> {
    let n = match value {
        "一" | "壱" => 1,
        "二" | "弐" => 2,
        "三" | "参" => 3,
        "四" => 4,
        "五" => 5,
        "六" => 6,
        "七" => 7,
        "八" => 8,
        "九" => 9,
        "十" => 10,
        _ => value.parse().ok()?,
    };
    (n > 0).then_some(n)
}

// Only a terminal, unambiguous season qualifier can be represented by a TV season ID.
// Part, OVA, spin-off and theatrical qualifiers always stay in the title key.
fn suffix(name: &str) -> Option<(&str, u32)> {
    if let Some((base, number)) = name.rsplit_once('第')
        && let Some(number) = number.trim().strip_suffix(['期', '季'])
    {
        return Some((base.trim(), season_number(number.trim())?));
    }
    for suffix in ["st season", "nd season", "rd season", "th season"] {
        if let Some(prefix) = name.strip_suffix(suffix)
            && let Some((base, number)) = prefix.rsplit_once(' ')
        {
            return Some((base, season_number(number)?));
        }
    }
    for marker in ["season", " s"] {
        if let Some((base, number)) = name.rsplit_once(marker) {
            return Some((base.trim(), season_number(number.trim())?));
        }
    }
    None
}

pub(super) struct Criteria {
    title: String,
    pub base: Option<String>,
    pub season: Option<u32>,
    media: ArtMediaType,
    date: NaiveDate,
    episodes: Option<u32>,
}

#[derive(Deserialize)]
pub(super) struct SearchPage {
    pub results: Vec<Candidate>,
    pub total_pages: u32,
}

#[derive(Deserialize)]
pub(super) struct Candidate {
    pub id: u64,
    media_type: Option<String>,
    original_name: Option<String>,
    original_title: Option<String>,
    #[serde(default)]
    genre_ids: Vec<u32>,
}

#[derive(Deserialize)]
pub(super) struct Work {
    pub id: u64,
    original_name: Option<String>,
    original_title: Option<String>,
    first_air_date: Option<String>,
    release_date: Option<String>,
    number_of_episodes: Option<u32>,
    number_of_seasons: Option<u32>,
    #[serde(default)]
    genres: Vec<Genre>,
    #[serde(default)]
    seasons: Vec<Season>,
}

#[derive(Deserialize)]
struct Genre {
    id: u32,
}

#[derive(Deserialize)]
struct Season {
    season_number: u32,
    episode_count: Option<u32>,
    air_date: Option<String>,
}

impl Criteria {
    pub fn new(subject: &BangumiArtSubject) -> Result<Self, &'static str> {
        let title = normalize(&subject.original_name);
        if title.is_empty() || subject.subject_id == 0 {
            return Err("missingIdentity");
        }
        let date = subject.air_date.parse().map_err(|_| "missingAirDate")?;
        let mut base = None;
        let mut season = subject.season_number;
        match subject.media_type {
            ArtMediaType::Movie => {
                if season.is_some() || subject.episode_count.is_some_and(|n| n > 1) {
                    return Err("formConflict");
                }
            }
            ArtMediaType::Tv => {
                if subject.episode_count.unwrap_or_default() == 0 {
                    return Err("missingEpisodeCount");
                }
                if let Some((root, n)) = suffix(&title) {
                    if root.is_empty()
                        || season.is_some_and(|hint| hint != n)
                        || suffix(root).is_some()
                    {
                        return Err("seasonConflict");
                    }
                    season = Some(n);
                    base = Some(root.to_owned());
                }
                if season == Some(0) {
                    return Err("seasonConflict");
                }
            }
        }
        Ok(Self {
            title: key(&title),
            base,
            season,
            media: subject.media_type,
            date,
            episodes: subject.episode_count,
        })
    }

    fn same_title(&self, value: &str) -> bool {
        let name = key(value);
        name == self.title || self.base.as_deref().is_some_and(|base| name == key(base))
    }

    pub fn plausible(&self, candidate: &Candidate) -> bool {
        let original = match self.media {
            ArtMediaType::Movie => &candidate.original_title,
            ArtMediaType::Tv => &candidate.original_name,
        };
        candidate.id != 0
            && candidate
                .media_type
                .as_deref()
                .is_none_or(|kind| kind == self.media.path())
            && original
                .as_deref()
                .is_some_and(|name| self.same_title(name))
            && (candidate.genre_ids.is_empty() || candidate.genre_ids.contains(&16))
    }

    pub fn verify(&self, candidate: &Candidate, work: &Work) -> Result<Option<u32>, &'static str> {
        if work.id != candidate.id {
            return Err("identityConflict");
        }
        let animated = if work.genres.is_empty() {
            candidate.genre_ids.contains(&16)
        } else {
            work.genres.iter().any(|genre| genre.id == 16)
        };
        if !animated {
            return Err("notAnimation");
        }
        let original = match self.media {
            ArtMediaType::Movie => &work.original_title,
            ArtMediaType::Tv => &work.original_name,
        };
        if original
            .as_deref()
            .is_some_and(|name| !self.same_title(name))
        {
            return Err("titleConflict");
        }
        if self.media == ArtMediaType::Movie {
            self.check_date(work.release_date.as_deref())?;
            return Ok(None);
        }
        let number = self.season.unwrap_or(1);
        if number == 1 {
            self.check_date(work.first_air_date.as_deref())?;
        }
        if work.seasons.is_empty() && number == 1 && work.number_of_seasons == Some(1) {
            if work.number_of_episodes != self.episodes {
                return Err("episodeCountConflict");
            }
            return Ok(Some(1));
        }
        let mut matching = work.seasons.iter().filter(|s| s.season_number == number);
        let season = matching.next().ok_or("seasonConflict")?;
        if matching.next().is_some() || work.number_of_seasons.is_some_and(|total| number > total) {
            return Err("seasonConflict");
        }
        self.check_date(season.air_date.as_deref())?;
        if season.episode_count != self.episodes {
            return Err("episodeCountConflict");
        }
        Ok(Some(number))
    }

    fn check_date(&self, date: Option<&str>) -> Result<(), &'static str> {
        let date = date
            .and_then(|s| s.parse::<NaiveDate>().ok())
            .ok_or("missingAirDate")?;
        if (self.date - date).num_days().abs() > 1 {
            return Err("dateConflict");
        }
        Ok(())
    }
}
