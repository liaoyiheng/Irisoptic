use std::collections::BTreeMap;

use iris_model::EpgProgramme;

use super::{Programmes, XmltvGuide};

pub(crate) struct IndexedGuide {
    pub(crate) guide: XmltvGuide,
    latest_ends: BTreeMap<String, Vec<i64>>,
}

impl IndexedGuide {
    pub(crate) fn new(guide: XmltvGuide) -> Self {
        let latest_ends = guide
            .programmes
            .iter()
            .map(|(id, programmes)| {
                // End times can be out of order when programmes overlap.
                let ends = programmes
                    .iter()
                    .scan(i64::MIN, |latest, programme| {
                        *latest = (*latest).max(programme.end_at_ms);
                        Some(*latest)
                    })
                    .collect();
                (id.clone(), ends)
            })
            .collect();
        Self { guide, latest_ends }
    }

    pub(crate) fn programmes_in_range(
        &self,
        id: &str,
        start_ms: i64,
        end_ms: i64,
    ) -> impl Iterator<Item = &EpgProgramme> {
        let slice = if end_ms > start_ms {
            self.guide.programmes.get(id).map(|programmes| {
                let first = self.latest_ends[id].partition_point(|&end| end <= start_ms);
                let last = programmes.partition_point(|programme| programme.start_at_ms < end_ms);
                &programmes[first..last]
            })
        } else {
            None
        };
        slice
            .into_iter()
            .flatten()
            .filter(move |programme| programme.end_at_ms > start_ms)
    }

    pub(crate) fn programmes_at(&self, id: &str, at_ms: i64) -> Programmes<'_> {
        let Some(programmes) = self.guide.programmes.get(id) else {
            return Programmes::default();
        };
        let first = self.latest_ends[id].partition_point(|&end| end <= at_ms);
        let next = programmes.partition_point(|programme| programme.start_at_ms <= at_ms);
        Programmes {
            now: (first < next).then(|| &programmes[first]),
            next: programmes.get(next),
        }
    }
}
