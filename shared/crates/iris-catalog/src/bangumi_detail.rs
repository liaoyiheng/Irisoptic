use std::collections::VecDeque;

use iris_model::{CatalogEpisode, CatalogKey, CatalogKind, CatalogProvider, IrisError};

use super::{
    BangumiClient, BangumiDetail, BangumiEntity, BangumiEntityDetail, BangumiSubjectRelation,
    RawEntity, RawSubject, RelationSection, RequestVersion, SubjectRelations,
    parse::subject_credits,
};
use crate::http;

#[cfg(test)]
#[path = "bangumi_detail_tests.rs"]
mod tests;

const PARTIAL_DETAIL_CAPACITY: usize = 32;
type DetailCacheKey = ([u8; 32], CatalogKind, String);

#[derive(Debug)]
pub enum CoreOutcome<T> {
    Cached(T),
    CacheMiss,
    Core(T),
}

pub type SubjectCoreOutcome = CoreOutcome<BangumiDetail>;
pub type EntityCoreOutcome = CoreOutcome<BangumiEntityDetail>;

#[derive(Debug, Clone)]
pub enum BangumiDetailSection {
    Episodes(Vec<CatalogEpisode>),
    Characters(Vec<BangumiEntity>),
    Persons(Vec<BangumiEntity>),
    Related(Vec<BangumiSubjectRelation>),
    Subjects(Vec<BangumiSubjectRelation>),
    Counterparts(Vec<BangumiEntity>),
}

impl RelationSection {
    pub fn validate_for(self, kind: CatalogKind) -> Result<(), IrisError> {
        use CatalogKind::{Character, Person, Subject};
        use RelationSection::*;
        match (kind, self) {
            (Subject, Episodes | Characters | Persons | Related)
            | (Character | Person, Subjects | Counterparts) => Ok(()),
            _ => Err(IrisError::invalid_input(
                "Invalid Bangumi detail section for kind",
            )),
        }
    }
}

impl BangumiDetailSection {
    fn from_subject(detail: BangumiDetail, section: RelationSection) -> Self {
        match section {
            RelationSection::Episodes => Self::Episodes(detail.detail.episodes),
            RelationSection::Characters => Self::Characters(detail.characters),
            RelationSection::Persons => Self::Persons(detail.persons),
            RelationSection::Related => Self::Related(detail.related_subjects),
            _ => unreachable!("validated subject detail section"),
        }
    }

    fn from_entity(detail: BangumiEntityDetail, section: RelationSection) -> Self {
        match section {
            RelationSection::Subjects => Self::Subjects(detail.subjects),
            RelationSection::Counterparts => Self::Counterparts(detail.counterparts),
            _ => unreachable!("validated entity detail section"),
        }
    }
}

#[derive(Default)]
pub(super) struct PartialDetailStore {
    entries: VecDeque<(DetailCacheKey, PartialDetail)>,
}

impl PartialDetailStore {
    pub(super) fn clear(&mut self) {
        self.entries.clear();
    }

    fn update<T>(
        &mut self,
        key: DetailCacheKey,
        update: impl FnOnce(&mut PartialDetail) -> Option<T>,
    ) -> Option<T> {
        let mut partial = self
            .entries
            .iter()
            .position(|(current, _)| *current == key)
            .and_then(|index| self.entries.remove(index))
            .map(|(_, partial)| partial)
            .unwrap_or_default();
        let complete = update(&mut partial);
        if complete.is_none() {
            if self.entries.len() == PARTIAL_DETAIL_CAPACITY {
                self.entries.pop_front();
            }
            self.entries.push_back((key, partial));
        }
        complete
    }
}

// An empty response is a completed section. Only `None` means it has not arrived.
#[derive(Default)]
struct PartialDetail {
    subject: Option<BangumiDetail>,
    entity: Option<BangumiEntityDetail>,
    episodes: Option<Vec<CatalogEpisode>>,
    characters: Option<Vec<BangumiEntity>>,
    persons: Option<Vec<BangumiEntity>>,
    subjects: Option<Vec<BangumiSubjectRelation>>,
    counterparts: Option<Vec<BangumiEntity>>,
}

impl PartialDetail {
    fn record_section(&mut self, section: BangumiDetailSection) {
        match section {
            BangumiDetailSection::Episodes(items) => self.episodes = Some(items),
            BangumiDetailSection::Characters(items) => self.characters = Some(items),
            BangumiDetailSection::Persons(items) => self.persons = Some(items),
            BangumiDetailSection::Related(items) | BangumiDetailSection::Subjects(items) => {
                self.subjects = Some(items);
            }
            BangumiDetailSection::Counterparts(items) => self.counterparts = Some(items),
        }
    }

    fn finish_subject(&mut self) -> Option<BangumiDetail> {
        self.episodes.as_ref()?;
        self.characters.as_ref()?;
        self.persons.as_ref()?;
        self.subjects.as_ref()?;
        let mut detail = self.subject.take()?;
        detail.detail.episodes = self.episodes.take().unwrap();
        detail.characters = self.characters.take().unwrap();
        detail.persons = self.persons.take().unwrap();
        detail.related_subjects = self.subjects.take().unwrap();
        detail.detail.credits = subject_credits(&detail.characters, &detail.persons);
        detail.detail.related = detail
            .related_subjects
            .iter()
            .map(|entry| entry.item.clone())
            .collect();
        Some(detail)
    }

    fn finish_entity(&mut self) -> Option<BangumiEntityDetail> {
        self.subjects.as_ref()?;
        self.counterparts.as_ref()?;
        let mut detail = self.entity.take()?;
        detail.subjects = self.subjects.take().unwrap();
        detail.counterparts = self.counterparts.take().unwrap();
        Some(detail)
    }
}

impl BangumiClient {
    pub async fn subject_detail_core(
        &self,
        id: &str,
        cache_only: bool,
    ) -> Result<SubjectCoreOutcome, IrisError> {
        let key = CatalogKey::new(CatalogProvider::Bangumi, CatalogKind::Subject, id)?;
        let version = self.request_version()?;
        if let Some(detail) = self.cached_subject(&version, id).await? {
            return Ok(CoreOutcome::Cached(detail));
        }
        if cache_only {
            return Ok(CoreOutcome::CacheMiss);
        }
        let raw: RawSubject = self.get(&version, &format!("/v0/subjects/{id}")).await?;
        let detail = SubjectRelations::default().into_detail(raw, &key, &version.config)?;
        self.record_subject(&version, &key, |partial| {
            partial.subject = Some(detail.clone())
        })
        .await?;
        Ok(CoreOutcome::Core(detail))
    }

    pub async fn subject_detail_section(
        &self,
        id: &str,
        section: RelationSection,
    ) -> Result<BangumiDetailSection, IrisError> {
        let key = CatalogKey::new(CatalogProvider::Bangumi, CatalogKind::Subject, id)?;
        section.validate_for(key.kind)?;
        let version = self.request_version()?;
        if let Some(detail) = self.cached_subject(&version, id).await? {
            return Ok(BangumiDetailSection::from_subject(detail, section));
        }
        let path = format!("/v0/subjects/{id}");
        let data = match section {
            RelationSection::Episodes => {
                BangumiDetailSection::Episodes(self.episodes(&version, id).await?)
            }
            RelationSection::Characters => BangumiDetailSection::Characters(
                self.entities(
                    &version,
                    &format!("{path}/characters"),
                    CatalogKind::Character,
                    true,
                )
                .await?,
            ),
            RelationSection::Persons => BangumiDetailSection::Persons(
                self.entities(
                    &version,
                    &format!("{path}/persons"),
                    CatalogKind::Person,
                    true,
                )
                .await?,
            ),
            RelationSection::Related => BangumiDetailSection::Related(
                self.subjects(&version, &format!("{path}/subjects")).await?,
            ),
            _ => unreachable!("validated subject detail section"),
        };
        self.record_subject(&version, &key, |partial| {
            partial.record_section(data.clone())
        })
        .await?;
        Ok(data)
    }

    pub async fn entity_detail_core(
        &self,
        key: &CatalogKey,
        cache_only: bool,
    ) -> Result<EntityCoreOutcome, IrisError> {
        let (path, _, _) = entity_paths(key)?;
        let version = self.request_version()?;
        let cache_key = detail_cache_key(&version, key);
        if let Some(detail) = self.with_cache(&version, |cache| cache.entities.get(&cache_key))? {
            return Ok(CoreOutcome::Cached(detail));
        }
        if cache_only {
            return Ok(CoreOutcome::CacheMiss);
        }
        let raw: RawEntity = self
            .get(&version, &format!("/v0/{path}/{}", key.id))
            .await?;
        let person = raw.into_entity(&version.config, key.kind, false)?.person;
        if &person.key != key {
            return Err(http::protocol("Bangumi detail returned a different entity"));
        }
        let detail = BangumiEntityDetail {
            person,
            subjects: Vec::new(),
            counterparts: Vec::new(),
            relation_errors: Vec::new(),
        };
        self.record_entity(&version, cache_key, |partial| {
            partial.entity = Some(detail.clone())
        })?;
        Ok(CoreOutcome::Core(detail))
    }

    pub async fn entity_detail_section(
        &self,
        key: &CatalogKey,
        section: RelationSection,
    ) -> Result<BangumiDetailSection, IrisError> {
        let (path, other_path, other_kind) = entity_paths(key)?;
        section.validate_for(key.kind)?;
        let version = self.request_version()?;
        let cache_key = detail_cache_key(&version, key);
        if let Some(detail) = self.with_cache(&version, |cache| cache.entities.get(&cache_key))? {
            return Ok(BangumiDetailSection::from_entity(detail, section));
        }
        let path = format!("/v0/{path}/{}", key.id);
        let data = match section {
            RelationSection::Subjects => BangumiDetailSection::Subjects(
                self.subjects(&version, &format!("{path}/subjects")).await?,
            ),
            RelationSection::Counterparts => BangumiDetailSection::Counterparts(
                self.entities(&version, &format!("{path}/{other_path}"), other_kind, false)
                    .await?,
            ),
            _ => unreachable!("validated entity detail section"),
        };
        self.record_entity(&version, cache_key, |partial| {
            partial.record_section(data.clone())
        })?;
        Ok(data)
    }

    async fn record_subject(
        &self,
        version: &RequestVersion,
        key: &CatalogKey,
        record: impl FnOnce(&mut PartialDetail),
    ) -> Result<(), IrisError> {
        let complete = self.update_partial(version, detail_cache_key(version, key), |partial| {
            record(partial);
            partial.finish_subject()
        })?;
        if let Some(detail) = complete {
            self.cache_subject(version, &key.id, &detail).await?;
        }
        Ok(())
    }

    fn record_entity(
        &self,
        version: &RequestVersion,
        cache_key: DetailCacheKey,
        record: impl FnOnce(&mut PartialDetail),
    ) -> Result<(), IrisError> {
        self.with_cache(version, |cache| {
            if let Some(detail) = self
                .partial_details
                .lock()
                .update(cache_key.clone(), |partial| {
                    record(partial);
                    partial.finish_entity()
                })
            {
                cache.entities.insert(cache_key, &detail);
            }
        })
    }

    fn update_partial<T>(
        &self,
        version: &RequestVersion,
        key: DetailCacheKey,
        update: impl FnOnce(&mut PartialDetail) -> Option<T>,
    ) -> Result<Option<T>, IrisError> {
        let mut partials = self.partial_details.lock();
        http::check_cancel(&version.cancel)?;
        Ok(partials.update(key, update))
    }
}

fn detail_cache_key(version: &RequestVersion, key: &CatalogKey) -> DetailCacheKey {
    (version.token_hash(), key.kind, key.id.clone())
}

fn entity_paths(key: &CatalogKey) -> Result<(&'static str, &'static str, CatalogKind), IrisError> {
    key.validate()?;
    match (key.provider, key.kind) {
        (CatalogProvider::Bangumi, CatalogKind::Character) => {
            Ok(("characters", "persons", CatalogKind::Person))
        }
        (CatalogProvider::Bangumi, CatalogKind::Person) => {
            Ok(("persons", "characters", CatalogKind::Character))
        }
        _ => Err(IrisError::invalid_input(
            "Expected a Bangumi person or character",
        )),
    }
}
