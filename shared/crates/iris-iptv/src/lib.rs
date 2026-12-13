pub mod epg;
pub mod fixtures;
pub mod parser;
pub mod service;

pub use epg::{XmltvGuide, can_catchup_program, parse_xmltv};
pub use parser::{ParsedPlaylist, parse_m3u, parse_playlist, parse_tvbox_txt};
pub use service::{IptvPersistence, IptvService};

#[cfg(test)]
mod tests;
