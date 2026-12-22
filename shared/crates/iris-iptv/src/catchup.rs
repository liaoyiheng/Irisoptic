use chrono::{DateTime, Utc};
use iris_model::{EpgProgramme, IptvChannel};

use crate::{epg::can_catchup_program, parser::ChannelMetadata};

/// Builds the archive URL for an EPG programme using its channel's parsed M3U catchup settings.
pub fn build_catchup_url(
    channel: &IptvChannel,
    programme: &EpgProgramme,
    metadata: &ChannelMetadata,
    now_unix: i64,
) -> Option<String> {
    let config = &metadata.catchup;
    let now_ms = now_unix.checked_mul(1000)?;
    if !can_catchup_program(config, true, programme, now_ms) {
        return None;
    }
    let template = config.template.as_deref()?.trim();
    let mode = config.mode.as_deref().unwrap_or("default").to_ascii_lowercase();
    let start = programme.start_at_ms.div_euclid(1000);
    let end = programme.end_at_ms.div_euclid(1000);
    let duration = end.checked_sub(start)?;
    let offset = now_unix.checked_sub(start)?;
    let live = &channel.lines.first()?.url;
    let rendered = replace_dates(template, start, end)
        .replace("${start}", &start.to_string())
        .replace("{start}", &start.to_string())
        .replace("${end}", &end.to_string())
        .replace("{end}", &end.to_string())
        .replace("${timestamp}", &start.to_string())
        .replace("${duration}", &duration.to_string())
        .replace("{duration}", &duration.to_string())
        .replace("${offset}", &offset.to_string())
        .replace("${utc}", &start.to_string())
        .replace("{utc}", &start.to_string())
        .replace("${utcend}", &end.to_string())
        .replace("${lutc}", &now_unix.to_string())
        .replace("{lutc}", &now_unix.to_string());

    match mode.as_str() {
        "default" | "xc" => Some(rendered),
        "append" => Some(append_suffix(live, &rendered)),
        "shift" => {
            if rendered == template {
                Some(append_suffix(live, &format!("?utc={start}&lutc={now_unix}")))
            } else {
                Some(rendered)
            }
        }
        "flussonic" | "fs" => {
            if rendered.contains("/index-") || rendered.contains("/archive-") {
                return Some(rendered);
            }
            let date = DateTime::<Utc>::from_timestamp(start, 0)?
                .format("%Y-%m-%dT%H-%M-%S");
            Some(format!(
                "{}/index-{}-{}.m3u8",
                rendered.trim_end_matches('/'),
                date,
                duration
            ))
        }
        _ => None,
    }
}

fn append_suffix(live: &str, suffix: &str) -> String {
    let (base, fragment) = live.split_once('#').unwrap_or((live, ""));
    let Some(query) = suffix.strip_prefix(['?', '&']) else {
        return format!("{live}{suffix}");
    };
    let separator = if base.ends_with(['?', '&']) {
        ""
    } else if base.contains('?') {
        "&"
    } else {
        "?"
    };
    let fragment_separator = if fragment.is_empty() { "" } else { "#" };
    format!("{base}{separator}{query}{fragment_separator}{fragment}")
}

fn replace_dates(template: &str, start: i64, end: i64) -> String {
    let Some(begin) = DateTime::<Utc>::from_timestamp(start, 0) else {
        return template.to_owned();
    };
    let Some(finish) = DateTime::<Utc>::from_timestamp(end, 0) else {
        return template.to_owned();
    };
    template
        .replace("${(b)yyyyMMddHHmmss}", &begin.format("%Y%m%d%H%M%S").to_string())
        .replace("${(e)yyyyMMddHHmmss}", &finish.format("%Y%m%d%H%M%S").to_string())
        .replace("${(b)yyyy-MM-dd-HH-mm-ss}", &begin.format("%Y-%m-%d-%H-%M-%S").to_string())
        .replace("${(e)yyyy-MM-dd-HH-mm-ss}", &finish.format("%Y-%m-%d-%H-%M-%S").to_string())
}

/// Returns whether catchup is configured, its mode, and its window in days.
pub fn catchup_fields(metadata: &ChannelMetadata) -> (bool, Option<String>, Option<u32>) {
    let catchup = &metadata.catchup;
    (
        catchup.template.as_ref().is_some_and(|value| !value.is_empty()),
        catchup.mode.clone(),
        catchup.window_hours.map(|hours| hours / 24),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{IptvChannelKey, IptvChannelLine};

    fn fixture() -> (IptvChannel, EpgProgramme, i64) {
        let start = 1_700_000_000_i64;
        let channel = IptvChannel {
            key: IptvChannelKey { source_id: "s".into(), group_name: "g".into(), channel_id: "c".into() },
            name: "channel".into(), logo_url: None, epg_channel_id: None, number: None,
            lines: vec![IptvChannelLine { line_id: "l".into(), url: "https://tv.test/live".into(), headers: Default::default() }],
        };
        let programme = EpgProgramme {
            channel_id: "c".into(), title: "programme".into(), start_at_ms: start * 1000,
            end_at_ms: (start + 3600) * 1000, description: None,
        };
        (channel, programme, start + 7200)
    }

    fn render(mode: &str, template: &str) -> String {
        let (channel, programme, now) = fixture();
        let mut metadata = ChannelMetadata::default();
        metadata.catchup.mode = Some(mode.into());
        metadata.catchup.template = Some(template.into());
        metadata.catchup.window_hours = Some(24);
        build_catchup_url(&channel, &programme, &metadata, now).unwrap()
    }

    #[test]
    fn appends_query_to_live_url_with_existing_parameters() {
        let (mut channel, programme, now) = fixture();
        channel.lines[0].url.push_str("?id=cctv1#stream");
        let metadata = ChannelMetadata {
            catchup: crate::parser::Catchup {
                mode: Some("append".into()),
                template: Some("?lutc=${lutc}&end={end}".into()),
                window_hours: Some(24),
            },
            ..ChannelMetadata::default()
        };
        assert_eq!(
            build_catchup_url(&channel, &programme, &metadata, now).unwrap(),
            format!("https://tv.test/live?id=cctv1&lutc={now}&end={}#stream", programme.end_at_ms / 1000),
        );
    }

    #[test]
    fn supports_catchup_modes_and_date_placeholders() {
        let (channel, programme, now) = fixture();
        let begin = DateTime::<Utc>::from_timestamp(programme.start_at_ms / 1000, 0).unwrap();
        let finish = DateTime::<Utc>::from_timestamp(programme.end_at_ms / 1000, 0).unwrap();
        let template = "${(b)yyyyMMddHHmmss}/${(e)yyyyMMddHHmmss}";
        assert_eq!(render("default", template), format!("{}/{}", begin.format("%Y%m%d%H%M%S"), finish.format("%Y%m%d%H%M%S")));
        assert_eq!(render("default", "${(b)yyyy-MM-dd-HH-mm-ss}/${(e)yyyy-MM-dd-HH-mm-ss}"), format!("{}/{}", begin.format("%Y-%m-%d-%H-%M-%S"), finish.format("%Y-%m-%d-%H-%M-%S")));
        assert_eq!(render("xc", "xc/${start}/${duration}"), format!("xc/{}/3600", programme.start_at_ms / 1000));
        assert_eq!(render("append", "?utc={utc}&lutc={lutc}"), format!("https://tv.test/live?utc={}&lutc={now}", programme.start_at_ms / 1000));
        assert_eq!(render("shift", "shift/${timestamp}/${offset}"), format!("shift/{}/7200", programme.start_at_ms / 1000));
        assert_eq!(render("shift", "https://archive.test/${(b)yyyyMMddHHmmss}"), format!("https://archive.test/{}", begin.format("%Y%m%d%H%M%S")));
        assert!(render("flussonic", "https://tv.test/stream").contains("/index-"));
        assert!(render("fs", "https://tv.test/stream").ends_with(".m3u8"));
        assert_eq!(render("fs", "https://tv.test/archive-${(b)yyyyMMddHHmmss}.m3u8"), format!("https://tv.test/archive-{}.m3u8", begin.format("%Y%m%d%H%M%S")));
        let mut metadata = ChannelMetadata::default();
        metadata.catchup.template = Some("${start}".into());
        metadata.catchup.window_hours = Some(0);
        assert!(build_catchup_url(&channel, &programme, &metadata, now).is_none());
    }
}
