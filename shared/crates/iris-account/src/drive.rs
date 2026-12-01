//! Cloud drive types, search inclusion policy, entry classification,
//! and sibling subtitle matching.

use std::fmt;

use serde::{Deserialize, Serialize};

pub use crate::alist::{AlistClient, AlistFileDetail, ResolvedDriveMedia};

/// Classification of an entry inside a cloud drive or AList directory.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DriveEntryKind {
    Folder,
    Video,
    Audio,
    Subtitle,
    Other,
}

/// Normalized directory/file entry returned by drive adapters.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DriveEntry {
    pub path: String,
    pub name: String,
    pub kind: DriveEntryKind,
    pub size_bytes: u64,
    pub modified_at_ms: Option<i64>,
}

/// Distinct, user-actionable error categories for drive and share operations.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum DriveErrorKind {
    ShareExpired,
    EmptyDirectory,
    PermissionDenied,
    SessionExpired,
    UnsupportedFile,
    Network(String),
}

impl fmt::Display for DriveErrorKind {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::ShareExpired => write!(f, "share link has expired"),
            Self::EmptyDirectory => write!(f, "directory is empty"),
            Self::PermissionDenied => write!(f, "permission denied"),
            Self::SessionExpired => write!(f, "account session expired"),
            Self::UnsupportedFile => write!(f, "unsupported file format"),
            Self::Network(msg) => write!(f, "network error: {msg}"),
        }
    }
}

impl std::error::Error for DriveErrorKind {}

/// Distinguishes whether a drive source is a public share or a user's private library.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DriveSourceScope {
    PublicShare,
    PrivateDrive,
}

/// Search inclusion policy for cloud drives.
///
/// Default: public shares are included (`true`), while private drives are excluded (`false`)
/// until the user explicitly enables them.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct DriveSearchPolicy {
    pub include_public_shares: bool,
    pub include_private_drives: bool,
}

impl Default for DriveSearchPolicy {
    fn default() -> Self {
        Self {
            include_public_shares: true,
            include_private_drives: false,
        }
    }
}

impl DriveSearchPolicy {
    pub fn allows(&self, scope: DriveSourceScope) -> bool {
        match scope {
            DriveSourceScope::PublicShare => self.include_public_shares,
            DriveSourceScope::PrivateDrive => self.include_private_drives,
        }
    }
}

/// Finds subtitle entries in the same directory whose filename stem matches `media_entry`.
///
/// Matches exact stems (`movie.srt`) as well as language-tagged variants (`movie.zh.ass`,
/// `movie.en-US.vtt`, `movie_chs.srt`).
pub fn match_sibling_subtitles<'a>(
    media_entry: &DriveEntry,
    dir_entries: &'a [DriveEntry],
) -> Vec<&'a DriveEntry> {
    let media_parent = parent_dir(&media_entry.path);
    let media_stem = file_stem_lower(&media_entry.name);
    if media_stem.is_empty() {
        return Vec::new();
    }

    dir_entries
        .iter()
        .filter(|candidate| candidate.kind == DriveEntryKind::Subtitle)
        .filter(|candidate| parent_dir(&candidate.path) == media_parent)
        .filter(|candidate| {
            let sub_stem = file_stem_lower(&candidate.name);
            if sub_stem == media_stem {
                return true;
            }
            sub_stem
                .strip_prefix(&media_stem)
                .and_then(|rest| rest.chars().next())
                .is_some_and(|sep| matches!(sep, '.' | '_' | '-' | ' '))
        })
        .collect()
}

/// Classifies a drive entry by `is_dir` flag and file extension.
pub fn classify_entry(name: &str, is_dir: bool) -> DriveEntryKind {
    if is_dir {
        return DriveEntryKind::Folder;
    }
    match file_extension_lower(name).as_deref() {
        Some(
            "mp4" | "mkv" | "avi" | "mov" | "wmv" | "flv" | "webm" | "ts" | "m2ts" | "m3u8"
            | "rmvb" | "mpg" | "mpeg" | "iso",
        ) => DriveEntryKind::Video,
        Some("mp3" | "flac" | "aac" | "wav" | "ogg" | "m4a" | "opus" | "wma" | "alac") => {
            DriveEntryKind::Audio
        }
        Some("srt" | "ass" | "ssa" | "vtt" | "sub" | "lrc" | "sup") => DriveEntryKind::Subtitle,
        _ => DriveEntryKind::Other,
    }
}

pub(crate) fn parent_dir(path: &str) -> &str {
    match path.rfind('/') {
        Some(0) | None => "/",
        Some(idx) => &path[..idx],
    }
}

pub(crate) fn file_extension_lower(name: &str) -> Option<String> {
    let (_, ext) = name.rsplit_once('.')?;
    let trimmed = ext.trim();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_ascii_lowercase())
    }
}

pub(crate) fn file_stem_lower(name: &str) -> String {
    match name.rsplit_once('.') {
        Some((stem, _)) => stem.to_ascii_lowercase(),
        None => name.to_ascii_lowercase(),
    }
}

pub(crate) fn infer_subtitle_language(sub_name: &str, media_name: &str) -> Option<String> {
    let media_stem = file_stem_lower(media_name);
    let sub_stem = file_stem_lower(sub_name);
    let suffix = sub_stem.strip_prefix(&media_stem)?;
    let trimmed = suffix.trim_start_matches(['.', '_', '-', ' ']);
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn default_search_policy_excludes_private_drives() {
        let policy = DriveSearchPolicy::default();
        assert!(policy.include_public_shares);
        assert!(!policy.include_private_drives);
        assert!(policy.allows(DriveSourceScope::PublicShare));
        assert!(!policy.allows(DriveSourceScope::PrivateDrive));

        let opted_in = DriveSearchPolicy {
            include_public_shares: true,
            include_private_drives: true,
        };
        assert!(opted_in.allows(DriveSourceScope::PrivateDrive));
    }
}
