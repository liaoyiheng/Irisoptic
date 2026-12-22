pub mod catchup;
pub mod epg;
pub mod fixtures;
pub mod parser;
pub mod service;

pub use catchup::{build_catchup_url, catchup_fields};
pub use epg::{XmltvGuide, can_catchup_program, parse_xmltv};
pub use parser::{ParsedPlaylist, PlaylistSourceKind, classify_playlist_source, parse_m3u, parse_playlist, parse_tvbox_txt};
pub use service::{
    EpgCacheEntry, IptvCatalogSnapshot, IptvPersistence, IptvService, PersistedEpgCache,
    ProgrammesInRange,
};

#[cfg(test)]
mod tests;
