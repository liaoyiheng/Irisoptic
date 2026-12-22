use std::collections::HashSet;

use serde_json::Value;

use crate::driver::{PanError, PanShareFile};

pub(super) const MAX_PAGES: usize = 100;

#[derive(Default)]
pub(super) struct SharePages {
    pub files: Vec<PanShareFile>,
    seen: HashSet<(bool, String)>,
}

impl SharePages {
    pub fn append(
        &mut self,
        pan: &str,
        items: Vec<PanShareFile>,
        has_more: bool,
    ) -> Result<(), PanError> {
        let previous = self.files.len();
        let had_items = !items.is_empty();
        self.files.extend(
            items
                .into_iter()
                .filter(|item| self.seen.insert((item.is_dir, item.fid.clone()))),
        );
        if has_more && had_items && self.files.len() == previous {
            return Err(PanError::Network {
                pan: pan.into(),
                message: "网盘返回了重复的目录页".into(),
            });
        }
        Ok(())
    }
}

pub(super) fn limit_error(pan: &str) -> PanError {
    PanError::Network {
        pan: pan.into(),
        message: "网盘目录超过安全分页上限".into(),
    }
}

pub(super) fn array(value: &Value) -> &[Value] {
    value.as_array().map(Vec::as_slice).unwrap_or_default()
}

pub(super) fn count(value: &Value) -> Option<usize> {
    value
        .as_u64()
        .and_then(|n| n.try_into().ok())
        .or_else(|| value.as_str()?.parse().ok())
}

#[cfg(test)]
#[path = "share_pages/tests.rs"]
mod tests;
