use aes::Aes128;
use base64::Engine as _;
use base64::engine::general_purpose::{STANDARD, STANDARD_NO_PAD, URL_SAFE, URL_SAFE_NO_PAD};
use cipher::block_padding::Pkcs7;
use cipher::{BlockDecryptMut, KeyInit, KeyIvInit};
use iris_model::IrisError;
use serde_json::Value;

use crate::config_helpers::strip_json_comments;

type Aes128CbcDec = cbc::Decryptor<Aes128>;
type Aes128EcbDec = ecb::Decryptor<Aes128>;

/// Splits an optional `;pk;<key>` suffix from a TVBox configuration URL.
pub fn split_pk_key(source_url: &str) -> (&str, Option<&str>) {
    if let Some((base, key)) = source_url.split_once(";pk;") {
        let key_trimmed = key.trim();
        if key_trimmed.is_empty() {
            (base, None)
        } else {
            (base, Some(key_trimmed))
        }
    } else {
        (source_url, None)
    }
}

/// Decodes raw TVBox configuration bytes or text into a valid JSON object string.
///
/// Detection & decryption order (aligned with `q215613905/TVBoxOS` `ApiConfig.java` / `AES.java`):
/// 1. Plaintext JSON (after stripping BOM and `//` / `/* */` comments, starting with `{`).
/// 2. `2423...` hex-encoded AES-128-CBC/PKCS7 (`$#<key>#$<cipher><13-byte-iv>`).
/// 3. `;pk;<key>` AES-128-ECB/PKCS7 (hex or Base64 ciphertext).
/// 4. Image steganography / `[A-Za-z0-9]{8}**` prefix + Base64 payload.
/// 5. Pure Base64-encoded JSON configuration.
/// 6. Substring extraction between the first `{` and last `}` for payloads with surrounding noise.
pub fn decode_tvbox_config_payload(
    raw: &[u8],
    pk_key: Option<&str>,
) -> Result<String, IrisError> {
    let trimmed_bytes = strip_utf8_bom(raw);
    if trimmed_bytes.is_empty() {
        return Err(IrisError::Parse("configuration payload is empty".to_string()));
    }

    if let Ok(text) = std::str::from_utf8(trimmed_bytes) {
        let trimmed = text.trim();
        if let Some(json) = try_extract_json_object(trimmed) {
            return Ok(json);
        }

        let compact: String = trimmed.chars().filter(|c| !c.is_ascii_whitespace()).collect();
        if compact.len() >= 34 && starts_with_ascii_ignore_case(&compact, b"2423") {
            let decrypted = decrypt_tvbox_cbc_hex(&compact)?;
            return finalize_decrypted_text(&decrypted);
        }

        if let Some(key) = pk_key.map(str::trim).filter(|k| !k.is_empty()) {
            if let Ok(decrypted) = decrypt_tvbox_ecb(&compact, key) {
                if let Ok(json) = finalize_decrypted_text(&decrypted) {
                    return Ok(json);
                }
            }
        }
    }

    if let Some(stego_decoded) = extract_stego_config_bytes(trimmed_bytes) {
        if let Ok(text) = std::str::from_utf8(&stego_decoded) {
            if let Ok(json) = finalize_decrypted_text(text) {
                return Ok(json);
            }
            let compact: String = text.chars().filter(|c| !c.is_ascii_whitespace()).collect();
            if compact.len() >= 34 && starts_with_ascii_ignore_case(&compact, b"2423") {
                if let Ok(decrypted) = decrypt_tvbox_cbc_hex(&compact) {
                    if let Ok(json) = finalize_decrypted_text(&decrypted) {
                        return Ok(json);
                    }
                }
            }
        }
    }

    if let Ok(text) = std::str::from_utf8(trimmed_bytes) {
        if let Some(decoded) = decode_base64_flexible(text) {
            if let Ok(decoded_str) = std::str::from_utf8(&decoded) {
                if let Ok(json) = finalize_decrypted_text(decoded_str) {
                    return Ok(json);
                }
            }
        }

        if let Some(json) = try_extract_braced_json(text) {
            return Ok(json);
        }
    }

    Err(IrisError::Parse(
        "failed to decode TVBox configuration payload as JSON, AES, stego, or Base64".to_string(),
    ))
}

/// Extracts disguised JAR bytes from an `img+` payload:
/// supports `[A-Za-z0-9]{8}**` + Base64 encoding as well as stripping image headers before `PK\x03\x04`.
pub fn extract_img_stego_jar_bytes(raw: &[u8]) -> Option<Vec<u8>> {
    const ZIP_MAGIC: &[u8; 4] = b"PK\x03\x04";
    if raw.starts_with(ZIP_MAGIC) {
        return Some(raw.to_vec());
    }

    if let Some(marker_end) = find_stego_marker_end(raw) {
        if let Ok(tail_str) = std::str::from_utf8(&raw[marker_end..]) {
            if let Some(decoded) = decode_base64_flexible(tail_str) {
                if !decoded.is_empty()
                    && (decoded.starts_with(ZIP_MAGIC) || find_bytes(raw, ZIP_MAGIC).is_none())
                {
                    return Some(decoded);
                }
            }
        }
    }

    find_bytes(raw, ZIP_MAGIC).map(|idx| raw[idx..].to_vec())
}

fn finalize_decrypted_text(text: &str) -> Result<String, IrisError> {
    let trimmed = text.trim_start_matches('\u{feff}').trim();
    try_extract_json_object(trimmed)
        .or_else(|| try_extract_braced_json(trimmed))
        .ok_or_else(|| IrisError::Parse("decrypted payload is not a valid JSON object".to_string()))
}

fn try_extract_json_object(text: &str) -> Option<String> {
    let stripped = strip_json_comments(text);
    let candidate = stripped.trim();
    if !candidate.starts_with('{') {
        return None;
    }
    match serde_json::from_str::<Value>(candidate) {
        Ok(Value::Object(_)) => Some(candidate.to_string()),
        _ => None,
    }
}

fn try_extract_braced_json(text: &str) -> Option<String> {
    let start = text.find('{')?;
    let end = text.rfind('}')?;
    if end <= start {
        return None;
    }
    try_extract_json_object(&text[start..=end])
}

fn decrypt_tvbox_cbc_hex(hex_str: &str) -> Result<String, IrisError> {
    // TVBoxOS AES.java format:
    // "2423" ("$#") + hex(key) + "2324" ("#$") + hex(ciphertext) + hex(13-byte IV = 26 hex chars)
    if !hex_str.is_ascii() || hex_str.len() < 34 || !starts_with_ascii_ignore_case(hex_str, b"2423") {
        return Err(IrisError::Parse("invalid 2423 AES-CBC header".to_string()));
    }
    let marker_rel = find_hex_marker(&hex_str[4..], "2324")
        .ok_or_else(|| IrisError::Parse("missing 2324 key terminator in AES-CBC payload".to_string()))?;
    let marker_pos = 4 + marker_rel;
    let iv_start = hex_str.len().saturating_sub(26);
    if marker_pos + 4 >= iv_start {
        return Err(IrisError::Parse("truncated AES-CBC ciphertext".to_string()));
    }

    let raw_key = hex_decode(&hex_str[4..marker_pos])?;
    let raw_iv = hex_decode(&hex_str[iv_start..])?;
    let mut buf = hex_decode(&hex_str[marker_pos + 4..iv_start])?;

    let key = pad_right_zero_16(&raw_key);
    let iv = pad_right_zero_16(&raw_iv);

    let dec = Aes128CbcDec::new_from_slices(&key, &iv)
        .map_err(|e| IrisError::Parse(format!("invalid AES-CBC key/iv: {e}")))?;
    let plaintext = dec
        .decrypt_padded_mut::<Pkcs7>(&mut buf)
        .map_err(|e| IrisError::Parse(format!("AES-CBC decryption failed: {e}")))?;
    String::from_utf8(plaintext.to_vec())
        .map_err(|e| IrisError::Parse(format!("decrypted AES-CBC payload is not UTF-8: {e}")))
}

fn decrypt_tvbox_ecb(compact_str: &str, pk_key: &str) -> Result<String, IrisError> {
    let key = pad_right_zero_16(pk_key.as_bytes());

    if compact_str.len() >= 32
        && compact_str.len().is_multiple_of(32)
        && compact_str.bytes().all(|b| b.is_ascii_hexdigit())
    {
        if let Ok(mut buf) = hex_decode(compact_str) {
            if let Ok(text) = decrypt_ecb_bytes(&key, &mut buf) {
                return Ok(text);
            }
        }
    }

    let mut buf = decode_base64_flexible(compact_str)
        .ok_or_else(|| IrisError::Parse("AES-ECB payload is neither valid hex nor Base64".to_string()))?;
    decrypt_ecb_bytes(&key, &mut buf)
}

fn decrypt_ecb_bytes(key: &[u8; 16], buf: &mut [u8]) -> Result<String, IrisError> {
    let dec = Aes128EcbDec::new_from_slice(key)
        .map_err(|e| IrisError::Parse(format!("invalid AES-ECB key: {e}")))?;
    let plaintext = dec
        .decrypt_padded_mut::<Pkcs7>(buf)
        .map_err(|e| IrisError::Parse(format!("AES-ECB decryption failed: {e}")))?;
    String::from_utf8(plaintext.to_vec())
        .map_err(|e| IrisError::Parse(format!("decrypted AES-ECB payload is not UTF-8: {e}")))
}

fn extract_stego_config_bytes(raw: &[u8]) -> Option<Vec<u8>> {
    let mut offset = 0;
    while offset < raw.len() {
        let marker_end = find_stego_marker_end(&raw[offset..])?;
        let abs_end = offset + marker_end;
        if let Ok(tail_str) = std::str::from_utf8(&raw[abs_end..]) {
            if let Some(decoded) = decode_base64_flexible(tail_str) {
                return Some(decoded);
            }
        }
        offset = abs_end;
    }
    None
}

fn find_stego_marker_end(raw: &[u8]) -> Option<usize> {
    if raw.len() < 10 {
        return None;
    }
    for i in 0..=raw.len() - 10 {
        if raw[i + 8] == b'*'
            && raw[i + 9] == b'*'
            && raw[i..i + 8].iter().all(u8::is_ascii_alphanumeric)
        {
            return Some(i + 10);
        }
    }
    None
}

fn starts_with_ascii_ignore_case(text: &str, prefix: &[u8]) -> bool {
    text.as_bytes()
        .get(..prefix.len())
        .is_some_and(|head| head.eq_ignore_ascii_case(prefix))
}

fn find_bytes(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    haystack.windows(needle.len()).position(|w| w == needle)
}

fn find_hex_marker(haystack: &str, marker: &str) -> Option<usize> {
    let bytes = haystack.as_bytes();
    let needle = marker.as_bytes();
    if bytes.len() < needle.len() {
        return None;
    }
    (0..=bytes.len() - needle.len())
        .step_by(2)
        .find(|&idx| bytes[idx..idx + needle.len()].eq_ignore_ascii_case(needle))
}

fn pad_right_zero_16(raw: &[u8]) -> [u8; 16] {
    let mut out = [b'0'; 16];
    let len = raw.len().min(16);
    out[..len].copy_from_slice(&raw[..len]);
    out
}

fn strip_utf8_bom(raw: &[u8]) -> &[u8] {
    raw.strip_prefix(&[0xEF, 0xBB, 0xBF]).unwrap_or(raw)
}

fn hex_decode(hex: &str) -> Result<Vec<u8>, IrisError> {
    if !hex.len().is_multiple_of(2) {
        return Err(IrisError::Parse("hex string has odd length".to_string()));
    }
    let bytes = hex.as_bytes();
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for pair in bytes.chunks_exact(2) {
        let hi = hex_nibble(pair[0])?;
        let lo = hex_nibble(pair[1])?;
        out.push((hi << 4) | lo);
    }
    Ok(out)
}

fn hex_nibble(b: u8) -> Result<u8, IrisError> {
    match b {
        b'0'..=b'9' => Ok(b - b'0'),
        b'a'..=b'f' => Ok(b - b'a' + 10),
        b'A'..=b'F' => Ok(b - b'A' + 10),
        _ => Err(IrisError::Parse(format!("invalid hex byte: 0x{b:02x}"))),
    }
}

fn decode_base64_flexible(input: &str) -> Option<Vec<u8>> {
    let compact: String = input
        .trim_end_matches('\0')
        .chars()
        .filter(|c| !c.is_ascii_whitespace())
        .collect();
    if compact.is_empty() {
        return None;
    }
    STANDARD
        .decode(&compact)
        .or_else(|_| STANDARD_NO_PAD.decode(&compact))
        .or_else(|_| URL_SAFE.decode(&compact))
        .or_else(|_| URL_SAFE_NO_PAD.decode(&compact))
        .ok()
}

#[cfg(test)]
mod tests {
    use super::*;
    use cipher::BlockEncryptMut;

    type Aes128CbcEnc = cbc::Encryptor<Aes128>;
    type Aes128EcbEnc = ecb::Encryptor<Aes128>;

    fn hex_encode(bytes: &[u8]) -> String {
        const HEX: &[u8; 16] = b"0123456789abcdef";
        let mut out = String::with_capacity(bytes.len() * 2);
        for &b in bytes {
            out.push(HEX[(b >> 4) as usize] as char);
            out.push(HEX[(b & 0x0F) as usize] as char);
        }
        out
    }

    #[test]
    fn decodes_tvbox_2423_aes_cbc_hex_payload() {
        let plaintext = br#"{"sites":[{"key":"k1","name":"Demo","type":1,"api":"https://a.test"}]}"#;
        let raw_key = b"mykey";
        let raw_iv_13 = b"1700000000123"; // 13 bytes -> 26 hex chars
        let key = pad_right_zero_16(raw_key);
        let iv = pad_right_zero_16(raw_iv_13);

        let mut buf = vec![0u8; plaintext.len() + 16];
        buf[..plaintext.len()].copy_from_slice(plaintext);
        let encrypted = Aes128CbcEnc::new_from_slices(&key, &iv)
            .expect("cbc enc")
            .encrypt_padded_mut::<Pkcs7>(&mut buf, plaintext.len())
            .expect("encrypt padded");

        let payload = format!(
            "2423{}2324{}{}",
            hex_encode(raw_key),
            hex_encode(encrypted),
            hex_encode(raw_iv_13)
        );
        let decoded = decode_tvbox_config_payload(payload.as_bytes(), None).expect("decode cbc");
        assert_eq!(decoded, std::str::from_utf8(plaintext).unwrap());
    }

    #[test]
    fn decodes_tvbox_ecb_with_pk_key_both_base64_and_hex() {
        let plaintext = br#"{"sites":[{"key":"ecb","type":1,"api":"https://b.test"}]}"#;
        let pk_key = "secretpk";
        let key = pad_right_zero_16(pk_key.as_bytes());

        let mut buf = vec![0u8; plaintext.len() + 16];
        buf[..plaintext.len()].copy_from_slice(plaintext);
        let encrypted = Aes128EcbEnc::new_from_slice(&key)
            .expect("ecb enc")
            .encrypt_padded_mut::<Pkcs7>(&mut buf, plaintext.len())
            .expect("encrypt padded")
            .to_vec();

        let b64_payload = STANDARD.encode(&encrypted);
        let decoded_b64 =
            decode_tvbox_config_payload(b64_payload.as_bytes(), Some(pk_key)).expect("ecb b64");
        assert_eq!(decoded_b64, std::str::from_utf8(plaintext).unwrap());

        let hex_payload = hex_encode(&encrypted);
        let decoded_hex =
            decode_tvbox_config_payload(hex_payload.as_bytes(), Some(pk_key)).expect("ecb hex");
        assert_eq!(decoded_hex, std::str::from_utf8(plaintext).unwrap());
    }

    #[test]
    fn decodes_image_stego_double_star_and_pure_base64_and_noise() {
        let json = r#"{"sites":[{"key":"s1","type":1,"api":"https://c.test"}]}"#;
        let b64 = STANDARD.encode(json.as_bytes());

        // 1. Image header + 8 alphanumeric + "**" + Base64
        let mut stego = vec![0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A];
        stego.extend_from_slice(b"Ab12Cd34**");
        stego.extend_from_slice(b64.as_bytes());
        let decoded_stego = decode_tvbox_config_payload(&stego, None).expect("stego decode");
        assert_eq!(decoded_stego, json);

        // 2. Pure Base64
        let decoded_b64 = decode_tvbox_config_payload(b64.as_bytes(), None).expect("pure b64");
        assert_eq!(decoded_b64, json);

        // 3. Surrounding garbage noise around braces
        let noisy = format!("notice: prefix == {json} == trailing");
        let decoded_noisy = decode_tvbox_config_payload(noisy.as_bytes(), None).expect("noisy");
        assert_eq!(decoded_noisy, json);
    }

    #[test]
    fn extracts_img_stego_jar_bytes_from_marker_or_pk_magic() {
        let fake_jar = b"PK\x03\x04\x14\x00demo-dex-jar-bytes";
        let mut stego_b64 = vec![0xFF, 0xD8, 0xFF, 0xE0];
        stego_b64.extend_from_slice(b"Xy90Zw12**");
        stego_b64.extend_from_slice(STANDARD.encode(fake_jar).as_bytes());
        assert_eq!(
            extract_img_stego_jar_bytes(&stego_b64).as_deref(),
            Some(fake_jar.as_slice())
        );

        let mut appended_pk = vec![0x89, 0x50, 0x4E, 0x47, 0x00, 0x01];
        appended_pk.extend_from_slice(fake_jar);
        assert_eq!(
            extract_img_stego_jar_bytes(&appended_pk).as_deref(),
            Some(fake_jar.as_slice())
        );

        assert_eq!(extract_img_stego_jar_bytes(b"\x89PNG\r\n\x1a\n"), None);
    }
}

