//! Pure-function parsers for Irisoptic configurations, VOD payloads, play lines, and IPTV lists.
//!
//! This crate performs no network or filesystem IO.

mod cms_json;
mod cms_xml;
mod config;
mod config_decode;
mod config_helpers;
mod danmaku;
pub mod epg;
mod live;
mod play_lines;

pub use cms_json::{parse_cms_json_detail, parse_cms_json_home, parse_cms_json_list};
pub use cms_xml::{parse_cms_xml_detail, parse_cms_xml_home, parse_cms_xml_list};
pub use config::{classify_source_protocol, parse_config_document};
pub use config_decode::{
    decode_tvbox_config_payload, extract_img_stego_jar_bytes, split_pk_key,
};
pub use config_helpers::resolve_relative_url;
pub use danmaku::{parse_danmaku_json, parse_danmaku_xml};
pub use epg::{
    EpgChannel, EpgGuide, EpgProgram, current_and_next_program, match_epg_channel,
    parse_xmltv_streaming, parse_xmltv_timestamp_ms,
};
pub use live::{is_iptv_m3u, is_tvbox_txt, parse_iptv_m3u, parse_tvbox_txt_lives};
pub use play_lines::{match_episode_across_lines, normalize_episode_name, parse_play_lines};
