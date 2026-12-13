use iris_model::HttpRequest;
use iris_net::filter_headers_for_redirect;

use crate::registry::{Source, Task};

const MAX_URI_BYTES: usize = 8192;
const MAX_REWRITTEN_BYTES: usize = 4 * 1024 * 1024;
const MAX_REFERENCES: usize = 16_384;

pub(super) fn rewrite(
    task: &Task,
    parent: &Source,
    origin: &str,
    manifest: &str,
) -> Result<String, &'static str> {
    let mut references = 0;
    let mut local = |uri: &str, playlist: bool| -> Result<String, &'static str> {
        references += 1;
        if references > MAX_REFERENCES {
            return Err("reference_limit");
        }
        if uri.is_empty() || uri.len() > MAX_URI_BYTES {
            return Err("invalid_uri_length");
        }
        let joined = parent.url.join(uri).map_err(|_| "invalid_uri")?;
        let url = HttpRequest::get(joined.as_str())
            .resolved_url()
            .map_err(|_| "invalid_uri")?;
        let headers =
            filter_headers_for_redirect(&parent.url, &url, &parent.headers, &task.allowed_domains);
        let token = task
            .child(Source {
                url,
                headers,
                hls: playlist,
                depth: parent.depth + 1,
            })
            .map_err(|_| "resource_registration_failed")?;
        Ok(format!("{origin}/{token}"))
    };
    let mut rewritten = String::with_capacity(manifest.len());
    let mut next_is_playlist = false;
    for line in manifest.lines() {
        let line = line.trim();
        if !line.is_empty() && !line.starts_with('#') {
            rewritten.push_str(&local(line, next_is_playlist)?);
            next_is_playlist = false;
        } else if let Some((tag, value)) = line
            .split_once(':')
            .filter(|(tag, _)| tag.starts_with("#EXT-X-"))
        {
            next_is_playlist |= tag == "#EXT-X-STREAM-INF";
            let playlist_attribute = matches!(
                tag,
                "#EXT-X-MEDIA"
                    | "#EXT-X-I-FRAME-STREAM-INF"
                    | "#EXT-X-RENDITION-REPORT"
                    | "#EXT-X-IMAGE-STREAM-INF"
            );
            rewritten.push_str(tag);
            rewritten.push(':');
            rewrite_attributes(value, &mut rewritten, |uri| local(uri, playlist_attribute))?;
        } else {
            rewritten.push_str(line);
        }
        rewritten.push('\n');
        if rewritten.len() > MAX_REWRITTEN_BYTES {
            return Err("rewritten_size_limit");
        }
    }
    Ok(rewritten)
}

fn rewrite_attributes(
    value: &str,
    output: &mut String,
    mut local: impl FnMut(&str) -> Result<String, &'static str>,
) -> Result<(), &'static str> {
    let mut quoted = false;
    let mut start = 0;
    for (index, byte) in value.bytes().enumerate().chain([(value.len(), b',')]) {
        if byte == b'"' {
            quoted = !quoted;
        }
        if byte != b',' || quoted {
            continue;
        }
        let attribute = &value[start..index];
        if let Some((key, original)) = attribute.split_once('=')
            && (key.trim() == "URI" || key.trim().ends_with("-URI"))
            && let Some(uri) = original
                .trim()
                .strip_prefix('"')
                .and_then(|value| value.strip_suffix('"'))
        {
            output.push_str(key);
            output.push_str("=\"");
            output.push_str(&local(uri)?);
            output.push('"');
        } else {
            output.push_str(attribute);
        }
        if index < value.len() {
            output.push(',');
        }
        start = index + 1;
    }
    if quoted {
        return Err("unterminated_attribute");
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rewrites_multiple_uri_attributes_and_preserves_other_quoted_values() {
        let mut output = String::new();
        rewrite_attributes(
            r#"NAME="english, URI=",URI="keys/a,b",SERVER-URI="index""#,
            &mut output,
            |uri| Ok(format!("http://127.0.0.1/{uri}")),
        )
        .unwrap();
        assert_eq!(
            output,
            r#"NAME="english, URI=",URI="http://127.0.0.1/keys/a,b",SERVER-URI="http://127.0.0.1/index""#
        );
    }
}
