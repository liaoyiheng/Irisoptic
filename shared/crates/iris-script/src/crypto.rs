use aes::{Aes128, Aes192, Aes256};
use base64::Engine as _;
use cipher::block_padding::{NoPadding, Pkcs7, ZeroPadding};
use cipher::{
    BlockCipher, BlockDecrypt, BlockDecryptMut, BlockEncrypt, BlockEncryptMut, KeyInit, KeyIvInit,
};
use encoding_rs::GBK;
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};

#[derive(Debug, Clone, Default)]
pub struct AesOptions {
    pub data: String,
    pub key: String,
    pub iv: Option<String>,
    pub mode: String,
    pub padding: String,
    pub key_encoding: String,
    pub iv_encoding: String,
    pub input_encoding: String,
    pub output_encoding: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum AesMode {
    Cbc,
    Ecb,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum AesPadding {
    Pkcs7,
    Zero,
    None,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ByteEncoding {
    Utf8,
    Hex,
    Base64,
}

pub(crate) fn hex_encode(bytes: &[u8]) -> String {
    let mut s = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        use std::fmt::Write as _;
        let _ = write!(&mut s, "{b:02x}");
    }
    s
}

pub(crate) fn hex_decode(s: &str) -> Result<Vec<u8>, String> {
    let s = s.trim();
    if s.len() % 2 != 0 {
        return Err("odd length hex string".to_string());
    }
    let code = |c: u8| -> Result<u8, String> {
        match c {
            b'0'..=b'9' => Ok(c - b'0'),
            b'a'..=b'f' => Ok(c - b'a' + 10),
            b'A'..=b'F' => Ok(c - b'A' + 10),
            _ => Err(format!("invalid hex digit: {}", c as char)),
        }
    };
    let mut bytes = Vec::with_capacity(s.len() / 2);
    for pair in s.as_bytes().chunks_exact(2) {
        bytes.push((code(pair[0])? << 4) | code(pair[1])?);
    }
    Ok(bytes)
}

fn hash_bytes(algo: &str, bytes: &[u8]) -> String {
    match algo.to_ascii_lowercase().as_str() {
        "md5" => hex_encode(&md5::Md5::digest(bytes)),
        "sha1" => hex_encode(&sha1::Sha1::digest(bytes)),
        "sha256" => hex_encode(&Sha256::digest(bytes)),
        _ => String::new(),
    }
}

fn hmac_bytes(algo: &str, key: &[u8], bytes: &[u8]) -> String {
    match algo.to_ascii_lowercase().as_str() {
        "sha1" => <Hmac<sha1::Sha1> as Mac>::new_from_slice(key)
            .map(|mut m| { m.update(bytes); hex_encode(&m.finalize().into_bytes()) })
            .unwrap_or_default(),
        "sha256" => <Hmac<Sha256> as Mac>::new_from_slice(key)
            .map(|mut m| { m.update(bytes); hex_encode(&m.finalize().into_bytes()) })
            .unwrap_or_default(),
        _ => String::new(),
    }
}

pub fn md5_hex(input: &str) -> String { hash_bytes("md5", input.as_bytes()) }
pub fn sha1_hex(input: &str) -> String { hash_bytes("sha1", input.as_bytes()) }
pub fn sha256_hex(input: &str) -> String { hash_bytes("sha256", input.as_bytes()) }
pub fn hmac_sha1_hex(key: &str, input: &str) -> String { hmac_bytes("sha1", key.as_bytes(), input.as_bytes()) }
pub fn hmac_sha256_hex(key: &str, input: &str) -> String { hmac_bytes("sha256", key.as_bytes(), input.as_bytes()) }
pub fn hex_encode_utf8(input: &str) -> String { hex_encode(input.as_bytes()) }

pub fn hex_decode_utf8(hex_str: &str) -> Result<String, String> {
    String::from_utf8(hex_decode(hex_str)?).map_err(|e| format!("invalid utf-8: {e}"))
}

pub fn base64_encode_utf8(input: &str) -> String {
    base64::engine::general_purpose::STANDARD.encode(input.as_bytes())
}

pub fn base64_decode_utf8(input: &str) -> Result<String, String> {
    let bytes = base64::engine::general_purpose::STANDARD
        .decode(input.trim())
        .map_err(|e| format!("invalid base64: {e}"))?;
    String::from_utf8(bytes).map_err(|e| format!("invalid utf-8: {e}"))
}

pub fn url_encode_utf8(input: &str) -> String {
    iris_source::percent_encode_url_component(input)
}

pub fn crypto_hash(algo: &str, data_hex: &str) -> String {
    hash_bytes(algo, &hex_decode(data_hex).unwrap_or_default())
}

pub fn crypto_hmac(algo: &str, data_hex: &str, key_hex: &str) -> String {
    let bytes = hex_decode(data_hex).unwrap_or_default();
    let key = hex_decode(key_hex).unwrap_or_default();
    hmac_bytes(algo, &key, &bytes)
}

fn parse_mode(mode: &str) -> Result<AesMode, String> {
    match mode.trim().to_ascii_lowercase().as_str() {
        "" | "cbc" => Ok(AesMode::Cbc),
        "ecb" => Ok(AesMode::Ecb),
        other => Err(format!("unsupported aes mode: {other}")),
    }
}

fn parse_padding(padding: &str) -> Result<AesPadding, String> {
    match padding.trim().to_ascii_lowercase().as_str() {
        "" | "pkcs7" | "pkcs5" => Ok(AesPadding::Pkcs7),
        "zero" | "zeropadding" => Ok(AesPadding::Zero),
        "none" | "nopadding" => Ok(AesPadding::None),
        other => Err(format!("unsupported aes padding: {other}")),
    }
}

fn parse_encoding(enc: &str, default: ByteEncoding) -> Result<ByteEncoding, String> {
    match enc.trim().to_ascii_lowercase().as_str() {
        "" => Ok(default),
        "utf8" | "utf-8" => Ok(ByteEncoding::Utf8),
        "hex" => Ok(ByteEncoding::Hex),
        "base64" | "b64" => Ok(ByteEncoding::Base64),
        other => Err(format!("unsupported encoding: {other}")),
    }
}

fn decode_bytes(raw: &str, enc: ByteEncoding) -> Result<Vec<u8>, String> {
    match enc {
        ByteEncoding::Utf8 => Ok(raw.as_bytes().to_vec()),
        ByteEncoding::Hex => hex_decode(raw),
        ByteEncoding::Base64 => base64::engine::general_purpose::STANDARD
            .decode(raw.trim())
            .map_err(|e| format!("invalid base64: {e}")),
    }
}

fn encode_bytes(bytes: &[u8], enc: ByteEncoding) -> Result<String, String> {
    match enc {
        ByteEncoding::Utf8 => {
            String::from_utf8(bytes.to_vec()).map_err(|e| format!("output is not valid utf-8: {e}"))
        }
        ByteEncoding::Hex => Ok(hex_encode(bytes)),
        ByteEncoding::Base64 => Ok(base64::engine::general_purpose::STANDARD.encode(bytes)),
    }
}

fn normalize_aes_key(mut key: Vec<u8>) -> Vec<u8> {
    let target = match key.len() {
        0..=16 => 16,
        17..=24 => 24,
        _ => 32,
    };
    key.resize(target, 0);
    key
}

fn normalize_aes_iv(iv: Option<&str>, iv_enc: ByteEncoding) -> Result<[u8; 16], String> {
    let mut buf = [0u8; 16];
    if let Some(raw) = iv.filter(|s| !s.is_empty()) {
        let decoded = decode_bytes(raw, iv_enc)?;
        let n = decoded.len().min(16);
        buf[..n].copy_from_slice(&decoded[..n]);
    }
    Ok(buf)
}

fn encrypt_with_padding<E: BlockEncryptMut>(
    enc: E,
    data: &[u8],
    padding: AesPadding,
) -> Result<Vec<u8>, String> {
    if padding == AesPadding::None && data.len() % 16 != 0 {
        return Err("data length must be a multiple of 16 bytes for none padding".into());
    }
    let mut buf = vec![0u8; data.len() + 16];
    buf[..data.len()].copy_from_slice(data);
    let len = match padding {
        AesPadding::Pkcs7 => enc.encrypt_padded_mut::<Pkcs7>(&mut buf, data.len()),
        AesPadding::Zero => enc.encrypt_padded_mut::<ZeroPadding>(&mut buf, data.len()),
        AesPadding::None => enc.encrypt_padded_mut::<NoPadding>(&mut buf, data.len()),
    }
    .map_err(|e| format!("pad failed: {e}"))?
    .len();
    buf.truncate(len);
    Ok(buf)
}

fn decrypt_with_padding<D: BlockDecryptMut>(
    dec: D,
    data: &[u8],
    padding: AesPadding,
) -> Result<Vec<u8>, String> {
    if data.len() % 16 != 0 {
        return Err("ciphertext length must be a multiple of 16 bytes".into());
    }
    let mut buf = data.to_vec();
    let len = match padding {
        AesPadding::Pkcs7 => dec.decrypt_padded_mut::<Pkcs7>(&mut buf),
        AesPadding::Zero => dec.decrypt_padded_mut::<ZeroPadding>(&mut buf),
        AesPadding::None => dec.decrypt_padded_mut::<NoPadding>(&mut buf),
    }
    .map_err(|e| format!("unpad failed: {e}"))?
    .len();
    buf.truncate(len);
    Ok(buf)
}

fn aes_run_cipher<C>(
    encrypt: bool,
    mode: AesMode,
    padding: AesPadding,
    data: &[u8],
    key: &[u8],
    iv: &[u8; 16],
) -> Result<Vec<u8>, String>
where
    C: BlockCipher + BlockEncrypt + BlockDecrypt + KeyInit,
{
    match (encrypt, mode) {
        (true, AesMode::Cbc) => {
            let c = cbc::Encryptor::<C>::new_from_slices(key, iv).map_err(|e| e.to_string())?;
            encrypt_with_padding(c, data, padding)
        }
        (false, AesMode::Cbc) => {
            let c = cbc::Decryptor::<C>::new_from_slices(key, iv).map_err(|e| e.to_string())?;
            decrypt_with_padding(c, data, padding)
        }
        (true, AesMode::Ecb) => {
            let c = ecb::Encryptor::<C>::new_from_slice(key).map_err(|e| e.to_string())?;
            encrypt_with_padding(c, data, padding)
        }
        (false, AesMode::Ecb) => {
            let c = ecb::Decryptor::<C>::new_from_slice(key).map_err(|e| e.to_string())?;
            decrypt_with_padding(c, data, padding)
        }
    }
}

fn aes_execute_v1(encrypt: bool, opts: &AesOptions) -> Result<String, String> {
    let mode = parse_mode(&opts.mode)?;
    let padding = parse_padding(&opts.padding)?;
    let key_enc = parse_encoding(&opts.key_encoding, ByteEncoding::Utf8)?;
    let iv_enc = parse_encoding(&opts.iv_encoding, ByteEncoding::Utf8)?;
    let (def_in, def_out) = if encrypt {
        (ByteEncoding::Utf8, ByteEncoding::Base64)
    } else {
        (ByteEncoding::Base64, ByteEncoding::Utf8)
    };
    let in_enc = parse_encoding(&opts.input_encoding, def_in)?;
    let out_enc = parse_encoding(&opts.output_encoding, def_out)?;

    let data = decode_bytes(&opts.data, in_enc)?;
    let key = normalize_aes_key(decode_bytes(&opts.key, key_enc)?);
    let iv = normalize_aes_iv(opts.iv.as_deref(), iv_enc)?;
    let out = match key.len() {
        16 => aes_run_cipher::<Aes128>(encrypt, mode, padding, &data, &key, &iv)?,
        24 => aes_run_cipher::<Aes192>(encrypt, mode, padding, &data, &key, &iv)?,
        32 => aes_run_cipher::<Aes256>(encrypt, mode, padding, &data, &key, &iv)?,
        other => return Err(format!("unsupported aes key length: {other}")),
    };
    encode_bytes(&out, out_enc)
}

pub fn aes_encrypt_v1(opts: &AesOptions) -> Result<String, String> {
    aes_execute_v1(true, opts)
}

pub fn aes_decrypt_v1(opts: &AesOptions) -> Result<String, String> {
    aes_execute_v1(false, opts)
}

pub fn crypto_aes(
    op: &str,
    data_hex: &str,
    key_hex: &str,
    iv_hex: &str,
    mode: &str,
    padding: &str,
) -> String {
    let encrypt = match op.trim().to_ascii_lowercase().as_str() {
        "encrypt" => true,
        "decrypt" => false,
        other => {
            return serde_json::json!({"ok": false, "error": format!("unsupported aes op: {other}")})
                .to_string();
        }
    };
    let opts = AesOptions {
        data: data_hex.to_string(),
        key: key_hex.to_string(),
        iv: (!iv_hex.is_empty()).then(|| iv_hex.to_string()),
        mode: mode.to_string(),
        padding: padding.to_string(),
        key_encoding: "hex".to_string(),
        iv_encoding: "hex".to_string(),
        input_encoding: "hex".to_string(),
        output_encoding: "hex".to_string(),
    };
    match aes_execute_v1(encrypt, &opts) {
        Ok(hex) => serde_json::json!({"ok": true, "hex": hex}).to_string(),
        Err(err) => serde_json::json!({"ok": false, "error": err}).to_string(),
    }
}

pub fn gbk_encode_percent(input: &str) -> String {
    let (cow, _, _) = GBK.encode(input);
    let mut out = String::new();
    for b in cow.iter() {
        if matches!(b, b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~') {
            out.push(*b as char);
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

pub fn gbk_decode_percent(input: &str) -> String {
    let mut bytes = Vec::new();
    let chars: Vec<char> = input.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '%' && i + 2 < chars.len() {
            let hex_str: String = chars[i + 1..=i + 2].iter().collect();
            if let Ok(b) = u8::from_str_radix(&hex_str, 16) {
                bytes.push(b);
                i += 3;
                continue;
            }
        } else if chars[i] == '+' {
            bytes.push(b' ');
            i += 1;
            continue;
        }
        bytes.push(chars[i] as u8);
        i += 1;
    }
    let (cow, _, _) = GBK.decode(&bytes);
    cow.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hash_hmac_and_encoding_vectors() {
        assert_eq!(md5_hex("test"), "098f6bcd4621d373cade4e832627b4f6");
        assert_eq!(sha1_hex("test"), "a94a8fe5ccb19ba61c4c0873d391e987982fbbd3");
        assert_eq!(
            sha256_hex("test"),
            "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
        );
        assert_eq!(
            hmac_sha1_hex("key", "The quick brown fox jumps over the lazy dog"),
            "de7c9b85b8b78aa6bc8a7a36f70a90701c9db4d9"
        );
        assert_eq!(
            hmac_sha256_hex("key", "The quick brown fox jumps over the lazy dog"),
            "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8"
        );
        assert_eq!(hex_encode_utf8("中文AB"), "e4b8ade696874142");
        assert_eq!(hex_decode_utf8("e4b8ade696874142").unwrap(), "中文AB");
        assert_eq!(base64_encode_utf8("Irisoptic中文"), "SXJpc29wdGlj5Lit5paH");
        assert_eq!(base64_decode_utf8("SXJpc29wdGlj5Lit5paH").unwrap(), "Irisoptic中文");
        assert_eq!(url_encode_utf8("a b/中文?"), "a%20b%2F%E4%B8%AD%E6%96%87%3F");
    }

    #[test]
    fn aes_multiblock_matrix_roundtrip() {
        let plain_pkcs7 = "Irisoptic-Sources v2 多块AES加密测试数据，长度超过64字节以覆盖多块CBC和ECB场景！";
        assert!(plain_pkcs7.len() > 64);
        let plain_aligned = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        let keys = ["1234567890abcdef", "1234567890abcdef12345678", "1234567890abcdef1234567890abcdef"];
        for key in keys {
            for mode in ["cbc", "ecb"] {
                for padding in ["pkcs7", "zero", "none"] {
                    let data = if padding == "pkcs7" { plain_pkcs7 } else { plain_aligned };
                    for out_enc in ["base64", "hex"] {
                        let enc_opts = AesOptions {
                            data: data.to_string(),
                            key: key.to_string(),
                            iv: Some("fedcba0987654321".to_string()),
                            mode: mode.to_string(),
                            padding: padding.to_string(),
                            output_encoding: out_enc.to_string(),
                            ..Default::default()
                        };
                        let cipher = aes_encrypt_v1(&enc_opts).unwrap();
                        let dec_opts = AesOptions {
                            data: cipher,
                            input_encoding: out_enc.to_string(),
                            output_encoding: "utf8".to_string(),
                            ..enc_opts
                        };
                        assert_eq!(aes_decrypt_v1(&dec_opts).unwrap(), data, "key={} {mode}/{padding}", key.len());
                    }
                }
            }
        }
    }

    #[test]
    fn aes_explicit_encodings_and_legacy_roundtrip() {
        let key_hex = hex_encode_utf8("my-secret-key-20");
        let iv_b64 = base64_encode_utf8("1234567890abcdef");
        let enc = aes_encrypt_v1(&AesOptions {
            data: base64_encode_utf8("你好Irisoptic多块测试0123456789abcdef"),
            key: key_hex.clone(),
            iv: Some(iv_b64.clone()),
            mode: "cbc".into(),
            padding: "pkcs7".into(),
            key_encoding: "hex".into(),
            iv_encoding: "base64".into(),
            input_encoding: "base64".into(),
            output_encoding: "hex".into(),
        }).unwrap();
        let dec = aes_decrypt_v1(&AesOptions {
            data: enc,
            key: key_hex.clone(),
            iv: Some(iv_b64),
            mode: "cbc".into(),
            padding: "pkcs7".into(),
            key_encoding: "hex".into(),
            iv_encoding: "base64".into(),
            input_encoding: "hex".into(),
            output_encoding: "utf8".into(),
        }).unwrap();
        assert_eq!(dec, "你好Irisoptic多块测试0123456789abcdef");

        let legacy_enc = crypto_aes("encrypt", &hex_encode_utf8("hello multi block legacy aes test 1234567890"), &key_hex, &hex_encode_utf8("1234567890abcdef"), "CBC", "Pkcs7");
        let parsed: serde_json::Value = serde_json::from_str(&legacy_enc).unwrap();
        assert_eq!(parsed["ok"], true);
        let legacy_dec = crypto_aes("decrypt", parsed["hex"].as_str().unwrap(), &key_hex, &hex_encode_utf8("1234567890abcdef"), "CBC", "Pkcs7");
        let dec_parsed: serde_json::Value = serde_json::from_str(&legacy_dec).unwrap();
        assert_eq!(hex_decode_utf8(dec_parsed["hex"].as_str().unwrap()).unwrap(), "hello multi block legacy aes test 1234567890");
    }
}
