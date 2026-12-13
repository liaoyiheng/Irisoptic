use aes::{Aes128, Aes192, Aes256};
use base64::{Engine as _, engine::general_purpose::STANDARD};
use cipher::{
    Block, BlockCipher, BlockDecrypt, BlockDecryptMut, BlockEncrypt, BlockEncryptMut, KeyInit,
    KeyIvInit, block_padding::{Pkcs7, RawPadding, ZeroPadding}, consts::U16,
};
use encoding_rs::GBK;
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use std::fmt::Write as _;

pub(crate) fn sha1_digest(data: &[u8]) -> [u8; 20] {
    let mut state = [0x6745_2301, 0xefcd_ab89, 0x98ba_dcfe, 0x1032_5476, 0xc3d2_e1f0];
    let mut blocks = data.chunks_exact(64);
    for block in &mut blocks {
        sha1_compress(&mut state, block);
    }
    let tail = blocks.remainder();
    let mut padded = [0; 128];
    padded[..tail.len()].copy_from_slice(tail);
    padded[tail.len()] = 0x80;
    let end = if tail.len() < 56 { 64 } else { 128 };
    padded[end - 8..end].copy_from_slice(&(data.len() as u64).wrapping_mul(8).to_be_bytes());
    for block in padded[..end].chunks_exact(64) {
        sha1_compress(&mut state, block);
    }
    let mut digest = [0; 20];
    for (bytes, word) in digest.chunks_exact_mut(4).zip(state) {
        bytes.copy_from_slice(&word.to_be_bytes());
    }
    digest
}

fn sha1_compress(state: &mut [u32; 5], block: &[u8]) {
    let mut schedule = [0u32; 80];
    for (word, bytes) in schedule.iter_mut().zip(block.chunks_exact(4)) {
        *word = u32::from_be_bytes(bytes.try_into().expect("four-byte word"));
    }
    for i in 16..80 {
        schedule[i] = (schedule[i - 3] ^ schedule[i - 8] ^ schedule[i - 14] ^ schedule[i - 16]).rotate_left(1);
    }
    let [mut a, mut b, mut c, mut d, mut e] = *state;
    for (i, word) in schedule.into_iter().enumerate() {
        let (f, k) = match i {
            0..=19 => ((b & c) | (!b & d), 0x5a82_7999),
            20..=39 => (b ^ c ^ d, 0x6ed9_eba1),
            40..=59 => ((b & c) | (b & d) | (c & d), 0x8f1b_bcdc),
            _ => (b ^ c ^ d, 0xca62_c1d6),
        };
        let next = a.rotate_left(5).wrapping_add(f).wrapping_add(e).wrapping_add(k).wrapping_add(word);
        [a, b, c, d, e] = [next, a, b.rotate_left(30), c, d];
    }
    for (word, next) in state.iter_mut().zip([a, b, c, d, e]) {
        *word = word.wrapping_add(next);
    }
}

pub(crate) fn hmac_sha1_digest(key: &[u8], data: &[u8]) -> [u8; 20] {
    let mut block = [0; 64];
    let digest;
    let key = if key.len() > 64 {
        digest = sha1_digest(key);
        &digest
    } else {
        key
    };
    block[..key.len()].copy_from_slice(key);
    let mut inner = Vec::with_capacity(64 + data.len());
    inner.extend(block.map(|byte| byte ^ 0x36));
    inner.extend_from_slice(data);
    let mut outer = [0; 84];
    outer[..64].copy_from_slice(&block.map(|byte| byte ^ 0x5c));
    outer[64..].copy_from_slice(&sha1_digest(&inner));
    sha1_digest(&outer)
}

pub(crate) fn md5_hex(input: &str) -> String {
    hex::encode(md5::Md5::digest(input.as_bytes()))
}
pub(crate) fn sha1_hex(input: &str) -> String {
    hex::encode(sha1_digest(input.as_bytes()))
}
pub(crate) fn sha256_hex(input: &str) -> String {
    hex::encode(Sha256::digest(input.as_bytes()))
}
pub(crate) fn hmac_sha1_hex(key: &str, input: &str) -> String {
    hex::encode(hmac_sha1_digest(key.as_bytes(), input.as_bytes()))
}
pub(crate) fn hmac_sha256_hex(key: &str, input: &str) -> String {
    let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(key.as_bytes()).expect("HMAC accepts any key length");
    mac.update(input.as_bytes());
    hex::encode(mac.finalize().into_bytes())
}
pub(crate) fn base64_encode_utf8(input: &str) -> String {
    STANDARD.encode(input.as_bytes())
}
pub(crate) fn base64_decode_utf8(input: &str) -> Result<String, String> {
    Encoding::Base64.decode(input).and_then(decode_utf8)
}
pub(crate) fn hex_encode_utf8(input: &str) -> String {
    hex::encode(input.as_bytes())
}
pub(crate) fn hex_decode_utf8(input: &str) -> Result<String, String> {
    Encoding::Hex.decode(input).and_then(decode_utf8)
}
pub(crate) fn url_encode_utf8(input: &str) -> String {
    percent_encode(input.as_bytes())
}
pub(crate) fn gbk_encode_percent(input: &str) -> String {
    percent_encode(&GBK.encode(input).0)
}

fn percent_encode(bytes: &[u8]) -> String {
    let mut result = String::with_capacity(bytes.len());
    for &byte in bytes {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_' | b'.' | b'~') {
            result.push(char::from(byte));
        } else {
            write!(&mut result, "%{byte:02X}").expect("writing to a string cannot fail");
        }
    }
    result
}

pub(crate) fn gbk_decode_percent(input: &str) -> Result<String, String> {
    let mut bytes = Vec::with_capacity(input.len());
    let mut rest = input.as_bytes();
    while let Some((&byte, tail)) = rest.split_first() {
        rest = tail;
        bytes.push(match byte {
            b'%' => {
                let pair = rest.get(..2).ok_or("百分号编码无效")?;
                let mut decoded = [0];
                hex::decode_to_slice(pair, &mut decoded).map_err(|_| "百分号编码无效")?;
                rest = &rest[2..];
                decoded[0]
            }
            b'+' => b' ',
            _ => byte,
        });
    }
    let (text, _, had_errors) = GBK.decode(&bytes);
    if had_errors {
        return Err("国标编码无效".into());
    }
    Ok(text.into_owned())
}

fn decode_utf8(bytes: Vec<u8>) -> Result<String, String> {
    String::from_utf8(bytes).map_err(|_| "文本编码无效".into())
}

#[derive(Debug, Clone, Default)]
pub(crate) struct AesOptions {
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

#[derive(Clone, Copy)]
enum Encoding { Utf8, Hex, Base64 }

impl Encoding {
    fn parse(label: &str, default: Self) -> Result<Self, String> {
        match label.trim().to_ascii_lowercase().as_str() {
            "" => Ok(default),
            "utf8" | "utf-8" => Ok(Self::Utf8),
            "hex" => Ok(Self::Hex),
            "base64" | "b64" => Ok(Self::Base64),
            _ => Err("不支持该编码".into()),
        }
    }

    fn decode(self, input: &str) -> Result<Vec<u8>, String> {
        match self {
            Self::Utf8 => Ok(input.as_bytes().to_vec()),
            Self::Hex => hex::decode(input.trim()).map_err(|_| "十六进制编码无效".into()),
            Self::Base64 => STANDARD.decode(input.trim()).map_err(|_| "六十四进制编码无效".into()),
        }
    }

    fn encode(self, bytes: Vec<u8>) -> Result<String, String> {
        match self {
            Self::Utf8 => decode_utf8(bytes),
            Self::Hex => Ok(hex::encode(bytes)),
            Self::Base64 => Ok(STANDARD.encode(bytes)),
        }
    }
}

#[derive(Clone, Copy)]
enum Padding { Pkcs7, Zero, None }

impl Padding {
    fn parse(label: &str) -> Result<Self, String> {
        match label.trim().to_ascii_lowercase().as_str() {
            "" | "pkcs7" | "pkcs5" => Ok(Self::Pkcs7),
            "zero" | "zeropadding" => Ok(Self::Zero),
            "none" | "nopadding" => Ok(Self::None),
            _ => Err("不支持该填充方式".into()),
        }
    }

    fn add(self, bytes: &mut Vec<u8>) {
        let missing = 16 - bytes.len() % 16;
        match self {
            Self::Pkcs7 => bytes.resize(bytes.len() + missing, missing as u8),
            Self::Zero if missing < 16 => bytes.resize(bytes.len() + missing, 0),
            _ => {}
        }
    }

    fn remove(self, bytes: &mut Vec<u8>) -> Result<(), String> {
        let last_block = bytes.len().saturating_sub(16);
        let tail = &bytes[last_block..];
        let unpadded = match self {
            Self::Pkcs7 if tail.is_empty() => return Err("密文填充无效".into()),
            Self::Pkcs7 => Pkcs7::raw_unpad(tail),
            Self::Zero => ZeroPadding::raw_unpad(tail),
            Self::None => return Ok(()),
        }.map_err(|_| "密文填充无效")?;
        bytes.truncate(last_block + unpadded.len());
        Ok(())
    }
}

pub(crate) fn aes_encrypt_v1(opts: &AesOptions) -> Result<String, String> {
    aes_transform(opts, true)
}
pub(crate) fn aes_decrypt_v1(opts: &AesOptions) -> Result<String, String> {
    aes_transform(opts, false)
}

fn aes_transform(opts: &AesOptions, encrypt: bool) -> Result<String, String> {
    let cbc = match opts.mode.trim().to_ascii_lowercase().as_str() {
        "" | "cbc" => true,
        "ecb" => false,
        _ => return Err("不支持该加密模式".into()),
    };
    let padding = Padding::parse(&opts.padding)?;
    let (input, output) = if encrypt { (Encoding::Utf8, Encoding::Base64) } else { (Encoding::Base64, Encoding::Utf8) };
    let mut bytes = Encoding::parse(&opts.input_encoding, input)?.decode(&opts.data)?;
    let mut key = Encoding::parse(&opts.key_encoding, Encoding::Utf8)?.decode(&opts.key)?;
    let iv = if cbc {
        let mut bytes = Encoding::parse(&opts.iv_encoding, Encoding::Utf8)?.decode(opts.iv.as_deref().unwrap_or_default())?;
        bytes.resize(16, 0);
        Some(bytes.try_into().expect("normalized initialization vector"))
    } else { None };
    if encrypt { padding.add(&mut bytes); }
    if bytes.len() % 16 != 0 { return Err("数据长度必须为十六字节的倍数".into()); }
    let key_len = match key.len() { 0..=16 => 16, 17..=24 => 24, _ => 32 };
    key.resize(key_len, 0);
    match key_len {
        16 => transform_blocks::<Aes128>(&key, iv, &mut bytes, encrypt),
        24 => transform_blocks::<Aes192>(&key, iv, &mut bytes, encrypt),
        _ => transform_blocks::<Aes256>(&key, iv, &mut bytes, encrypt),
    }
    if !encrypt { padding.remove(&mut bytes)?; }
    Encoding::parse(&opts.output_encoding, output)?.encode(bytes)
}

fn transform_blocks<A>(key: &[u8], iv: Option<[u8; 16]>, bytes: &mut [u8], encrypt: bool)
where A: BlockCipher<BlockSize = U16> + BlockEncrypt + BlockDecrypt + KeyInit {
    match (iv, encrypt) {
        (Some(iv), true) => {
            let mut cipher = cbc::Encryptor::<A>::new_from_slices(key, &iv).expect("normalized key and initialization vector");
            for block in bytes.chunks_exact_mut(16) { cipher.encrypt_block_mut(Block::<A>::from_mut_slice(block)); }
        }
        (Some(iv), false) => {
            let mut cipher = cbc::Decryptor::<A>::new_from_slices(key, &iv).expect("normalized key and initialization vector");
            for block in bytes.chunks_exact_mut(16) { cipher.decrypt_block_mut(Block::<A>::from_mut_slice(block)); }
        }
        (None, _) => {
            let cipher = A::new_from_slice(key).expect("normalized key");
            for block in bytes.chunks_exact_mut(16).map(Block::<A>::from_mut_slice) {
                if encrypt { cipher.encrypt_block(block); } else { cipher.decrypt_block(block); }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hashes_and_hmac_match_vectors() {
        assert_eq!(sha1_hex("abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert_eq!(sha1_hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"), "84983e441c3bd26ebaae4aa1f95129e5e54670f1");
        assert_eq!(hex::encode(sha1_digest(&[b'a'; 1_000_000])), "34aa973cd4c4daa4f61eeb2bdbad27316534016f");
        assert_eq!(hmac_sha1_hex(&"\x0b".repeat(20), "Hi There"), "b617318655057264e28bc0b6fb378c8ef146be00");
        assert_eq!(hex::encode(hmac_sha1_digest(&[0xaa; 80], b"Test Using Larger Than Block-Size Key - Hash Key First")), "aa4ae5e15272d00e95705637ce8a3b55ed402112");
        assert_eq!(md5_hex("abc"), "900150983cd24fb0d6963f7d28e17f72");
        assert_eq!(sha256_hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assert_eq!(hmac_sha256_hex(&"\x0b".repeat(20), "Hi There"), "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7");
    }

    #[test]
    fn encodings_match_utf8_and_gbk_vectors() {
        assert_eq!(hex_encode_utf8("中"), "e4b8ad");
        assert_eq!(hex_decode_utf8("E4B8AD").unwrap(), "中");
        assert_eq!(base64_encode_utf8("中"), "5Lit");
        assert_eq!(base64_decode_utf8("5Lit").unwrap(), "中");
        assert_eq!(url_encode_utf8("AZaz09-_.~ 中+"), "AZaz09-_.~%20%E4%B8%AD%2B");
        assert_eq!(gbk_encode_percent("中文 ~+"), "%D6%D0%CE%C4%20~%2B");
        assert_eq!(gbk_decode_percent("%d6%d0%CE%C4+~%2B").unwrap(), "中文 ~+");
        assert!(gbk_decode_percent("%Z0").is_err());
        assert!(gbk_decode_percent("%D6").is_err());
        assert!(hex_decode_utf8("ff").is_err());
        assert!(base64_decode_utf8("/w==").is_err());
    }

    #[test]
    fn aes_matches_nist_vectors_and_supports_all_padding() {
        let plain = "6bc1bee22e409f96e93d7e117393172aae2d8a571e03ac9c9eb76fac45af8e51";
        let vectors = [
            ("2b7e151628aed2a6abf7158809cf4f3c", "7649abac8119b246cee98e9b12e9197d5086cb9b507219ee95db113a917678b2", "3ad77bb40d7a3660a89ecaf32466ef97f5d3d58503b9699de785895a96fdbaaf"),
            ("8e73b0f7da0e6452c810f32b809079e562f8ead2522c6b7b", "4f021db243bc633d7178183a9fa071e8b4d9ada9ad7dedf4e5e738763f69145a", "bd334f1d6e45f25ff712a214571fa5cc974104846d0ad3ad7734ecb3ecee4eef"),
            ("603deb1015ca71be2b73aef0857d77811f352c073b6108d72d9810a30914dff4", "f58c4c04d6e5f1ba779eabfb5f7bfbd69cfc4e967edb808d679f777bc6702c7d", "f3eed1bdb5d2a03c064b5a7e3db181f8591ccb10d410ed26dc5ba74a31362870"),
        ];
        for (key, cbc, ecb) in vectors {
            for (mode, expected) in [("cbc", cbc), ("ecb", ecb)] {
                let mut opts = AesOptions {
                    data: plain.into(), key: key.into(), iv: Some("000102030405060708090a0b0c0d0e0f".into()),
                    mode: mode.into(), padding: "none".into(), key_encoding: "hex".into(), iv_encoding: "hex".into(),
                    input_encoding: "hex".into(), output_encoding: "hex".into(),
                };
                assert_eq!(aes_encrypt_v1(&opts).unwrap(), expected);
                opts.data = expected.into();
                assert_eq!(aes_decrypt_v1(&opts).unwrap(), plain);
                for padding in ["pkcs5", "zeropadding"] {
                    opts.padding = padding.into();
                    opts.data = "e4b8ad".into();
                    let encrypted = aes_encrypt_v1(&opts).unwrap();
                    assert_eq!(encrypted.len(), 32);
                    opts.data = encrypted;
                    assert_eq!(aes_decrypt_v1(&opts).unwrap(), "e4b8ad");
                }
            }
        }
    }
}
