//! M115 hybrid XOR + 1024-bit RSA-65537 cipher for `proapi.115.com/app/chrome/downurl`.
//!
//! Matches `SheltonZhu/115driver/pkg/crypto/m115` (used by OpenList/AList) without external crates.

use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine;

const KEY_LEN: usize = 128; // 1024-bit RSA modulus length in bytes

/// 1024-bit M115 RSA modulus N (big-endian bytes).
const RSA_MODULUS_BE: [u8; KEY_LEN] = [
    0x86, 0x86, 0x98, 0x0c, 0x0f, 0x5a, 0x24, 0xc4, 0xb9, 0xd4, 0x30, 0x20, 0xcd, 0x2c, 0x22, 0x70,
    0x3f, 0xf3, 0xf4, 0x50, 0x75, 0x65, 0x29, 0x05, 0x8b, 0x1c, 0xf8, 0x8f, 0x09, 0xb8, 0x60, 0x21,
    0x36, 0x47, 0x71, 0x98, 0xa6, 0xe2, 0x68, 0x31, 0x49, 0x65, 0x9b, 0xd1, 0x22, 0xc3, 0x35, 0x92,
    0xfd, 0xb5, 0xad, 0x47, 0x94, 0x4a, 0xd1, 0xea, 0x4d, 0x36, 0xc6, 0xb1, 0x72, 0xaa, 0xd6, 0x33,
    0x8c, 0x3b, 0xb6, 0xac, 0x62, 0x27, 0x50, 0x2d, 0x01, 0x09, 0x93, 0xac, 0x96, 0x7d, 0x1a, 0xef,
    0x00, 0xf0, 0xc8, 0xe0, 0x38, 0xde, 0x2e, 0x4d, 0x3b, 0xc2, 0xec, 0x36, 0x8a, 0xf2, 0xe9, 0xf1,
    0x0a, 0x6f, 0x1e, 0xda, 0x4f, 0x72, 0x62, 0xf1, 0x36, 0x42, 0x0c, 0x07, 0xc3, 0x31, 0xb8, 0x71,
    0xbf, 0x13, 0x9f, 0x74, 0xf3, 0x01, 0x0e, 0x3c, 0x4f, 0xe5, 0x7d, 0xf3, 0xaf, 0xb7, 0x16, 0x83,
];

const XOR_KEY_SEED: [u8; 144] = [
    0xf0, 0xe5, 0x69, 0xae, 0xbf, 0xdc, 0xbf, 0x8a,
    0x1a, 0x45, 0xe8, 0xbe, 0x7d, 0xa6, 0x73, 0xb8,
    0xde, 0x8f, 0xe7, 0xc4, 0x45, 0xda, 0x86, 0xc4,
    0x9b, 0x64, 0x8b, 0x14, 0x6a, 0xb4, 0xf1, 0xaa,
    0x38, 0x01, 0x35, 0x9e, 0x26, 0x69, 0x2c, 0x86,
    0x00, 0x6b, 0x4f, 0xa5, 0x36, 0x34, 0x62, 0xa6,
    0x2a, 0x96, 0x68, 0x18, 0xf2, 0x4a, 0xfd, 0xbd,
    0x6b, 0x97, 0x8f, 0x4d, 0x8f, 0x89, 0x13, 0xb7,
    0x6c, 0x8e, 0x93, 0xed, 0x0e, 0x0d, 0x48, 0x3e,
    0xd7, 0x2f, 0x88, 0xd8, 0xfe, 0xfe, 0x7e, 0x86,
    0x50, 0x95, 0x4f, 0xd1, 0xeb, 0x83, 0x26, 0x34,
    0xdb, 0x66, 0x7b, 0x9c, 0x7e, 0x9d, 0x7a, 0x81,
    0x32, 0xea, 0xb6, 0x33, 0xde, 0x3a, 0xa9, 0x59,
    0x34, 0x66, 0x3b, 0xaa, 0xba, 0x81, 0x60, 0x48,
    0xb9, 0xd5, 0x81, 0x9c, 0xf8, 0x6c, 0x84, 0x77,
    0xff, 0x54, 0x78, 0x26, 0x5f, 0xbe, 0xe8, 0x1e,
    0x36, 0x9f, 0x34, 0x80, 0x5c, 0x45, 0x2c, 0x9b,
    0x76, 0xd5, 0x1b, 0x8f, 0xcc, 0xc3, 0xb8, 0xf5,
];

const XOR_CLIENT_KEY: [u8; 12] = [
    0x78, 0x06, 0xad, 0x4c, 0x33, 0x86, 0x5d, 0x18,
    0x4c, 0x01, 0x3f, 0x46,
];

static PRNG_SEQ: AtomicU64 = AtomicU64::new(1);

/// Generates a 16-byte ephemeral session key for a single `downurl` request/response pair.
pub(crate) fn generate_key() -> [u8; 16] {
    let mut key = [0u8; 16];
    let mut state = next_entropy_seed();
    for chunk in key.chunks_exact_mut(8) {
        state = splitmix64(state);
        chunk.copy_from_slice(&state.to_le_bytes());
    }
    key
}

/// Encrypts `input` payload with `key` into the Base64 `data` field expected by `proapi.115.com`.
pub(crate) fn encode(input: &[u8], key: &[u8; 16]) -> String {
    let mut buf = Vec::with_capacity(16 + input.len());
    buf.extend_from_slice(key);
    buf.extend_from_slice(input);

    let derived = xor_derive_key(key, 4);
    xor_transform(&mut buf[16..], &derived);
    buf[16..].reverse();
    xor_transform(&mut buf[16..], &XOR_CLIENT_KEY);

    let encrypted = rsa_encrypt(&buf);
    base64::engine::general_purpose::STANDARD.encode(encrypted)
}

/// Decrypts the Base64 `data` response from `proapi.115.com` using the same session `key`.
pub(crate) fn decode(encoded_b64: &str, key: &[u8; 16]) -> Result<Vec<u8>, String> {
    let raw = base64::engine::general_purpose::STANDARD
        .decode(encoded_b64.trim())
        .map_err(|e| format!("base64 decode failed: {e}"))?;
    let decrypted = rsa_decrypt(&raw);
    if decrypted.len() < 16 {
        return Err("m115 decrypted payload shorter than 16-byte header".to_string());
    }
    let server_seed = &decrypted[..16];
    let mut output = decrypted[16..].to_vec();
    let k12 = xor_derive_key(server_seed, 12);
    xor_transform(&mut output, &k12);
    output.reverse();
    let k4 = xor_derive_key(key, 4);
    xor_transform(&mut output, &k4);
    Ok(output)
}

fn xor_derive_key(seed: &[u8], size: usize) -> Vec<u8> {
    let mut key = vec![0u8; size];
    for i in 0..size {
        let mut b = seed[i].wrapping_add(XOR_KEY_SEED[size * i]);
        b ^= XOR_KEY_SEED[size * (size - i - 1)];
        key[i] = b;
    }
    key
}

fn xor_transform(data: &mut [u8], key: &[u8]) {
    let data_len = data.len();
    let key_len = key.len();
    let mod4 = data_len % 4;
    for i in 0..mod4 {
        data[i] ^= key[i % key_len];
    }
    for i in mod4..data_len {
        data[i] ^= key[(i - mod4) % key_len];
    }
}

fn rsa_encrypt(input: &[u8]) -> Vec<u8> {
    let max_chunk = KEY_LEN - 11;
    let mut out = Vec::with_capacity(((input.len() + max_chunk - 1) / max_chunk.max(1)) * KEY_LEN);
    let mut rng_state = next_entropy_seed();
    for chunk in input.chunks(max_chunk) {
        let pad_len = KEY_LEN - chunk.len() - 3;
        let mut block = [0u8; KEY_LEN];
        block[0] = 0x00;
        block[1] = 0x02;
        for byte in &mut block[2..2 + pad_len] {
            rng_state = splitmix64(rng_state);
            *byte = ((rng_state as u8) % 0xff).wrapping_add(1);
        }
        block[2 + pad_len] = 0x00;
        block[3 + pad_len..].copy_from_slice(chunk);

        let ct = rsa_exp_65537(&block);
        out.extend_from_slice(&ct);
    }
    out
}

fn rsa_decrypt(input: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(input.len());
    for chunk in input.chunks(KEY_LEN) {
        let mut block = [0u8; KEY_LEN];
        let offset = KEY_LEN - chunk.len();
        block[offset..].copy_from_slice(chunk);
        let pt = rsa_exp_65537(&block);
        // Strip leading zero bytes just like big.Int.Bytes(), then locate 0x00 separator after i=0.
        let first_nz = pt.iter().position(|&b| b != 0).unwrap_or(pt.len());
        let trimmed = &pt[first_nz..];
        if let Some(sep_pos) = trimmed.iter().enumerate().skip(1).find(|(_, b)| **b == 0).map(|(i, _)| i) {
            out.extend_from_slice(&trimmed[sep_pos + 1..]);
        }
    }
    out
}

/// Computes `msg^65537 mod RSA_MODULUS_BE` on 1024-bit big-endian integers.
/// Since `65537 = 2^16 + 1`, this is 16 modular squarings followed by 1 modular multiplication.
fn rsa_exp_65537(msg_be: &[u8; KEY_LEN]) -> [u8; KEY_LEN] {
    let m = from_be_bytes(&RSA_MODULUS_BE);
    let base = reduce_u1024(&from_be_bytes(msg_be), &m);
    let mut acc = base;
    for _ in 0..16 {
        acc = mul_mod(&acc, &acc, &m);
    }
    acc = mul_mod(&acc, &base, &m);
    to_be_bytes(&acc)
}

type U1024 = [u64; 16]; // little-endian limbs

fn from_be_bytes(bytes: &[u8; KEY_LEN]) -> U1024 {
    let mut limbs = [0u64; 16];
    for i in 0..16 {
        let start = (15 - i) * 8;
        limbs[i] = u64::from_be_bytes([
            bytes[start],
            bytes[start + 1],
            bytes[start + 2],
            bytes[start + 3],
            bytes[start + 4],
            bytes[start + 5],
            bytes[start + 6],
            bytes[start + 7],
        ]);
    }
    limbs
}

fn to_be_bytes(limbs: &U1024) -> [u8; KEY_LEN] {
    let mut out = [0u8; KEY_LEN];
    for i in 0..16 {
        let start = (15 - i) * 8;
        out[start..start + 8].copy_from_slice(&limbs[i].to_be_bytes());
    }
    out
}

fn reduce_u1024(a: &U1024, m: &U1024) -> U1024 {
    let mut r = [0u64; 17];
    r[..16].copy_from_slice(a);
    while gte_17(&r, m) {
        sub_assign_17(&mut r, m);
    }
    let mut out = [0u64; 16];
    out.copy_from_slice(&r[..16]);
    out
}

fn mul_mod(a: &U1024, b: &U1024, m: &U1024) -> U1024 {
    let mut prod = [0u64; 32];
    for i in 0..16 {
        let ai = u128::from(a[i]);
        let mut carry = 0u128;
        for j in 0..16 {
            let cur = u128::from(prod[i + j]) + ai * u128::from(b[j]) + carry;
            prod[i + j] = cur as u64;
            carry = cur >> 64;
        }
        prod[i + 16] = carry as u64;
    }

    let mut rem = [0u64; 17];
    for limb_idx in (0..32).rev() {
        let word = prod[limb_idx];
        for bit in (0..64).rev() {
            shl1_with_bit(&mut rem, (word >> bit) & 1);
            if gte_17(&rem, m) {
                sub_assign_17(&mut rem, m);
            }
        }
    }
    let mut out = [0u64; 16];
    out.copy_from_slice(&rem[..16]);
    out
}

fn shl1_with_bit(rem: &mut [u64; 17], low_bit: u64) {
    let mut carry = low_bit;
    for limb in rem.iter_mut() {
        let next_carry = *limb >> 63;
        *limb = (*limb << 1) | carry;
        carry = next_carry;
    }
}

fn gte_17(rem: &[u64; 17], m: &U1024) -> bool {
    if rem[16] != 0 {
        return true;
    }
    for i in (0..16).rev() {
        if rem[i] != m[i] {
            return rem[i] > m[i];
        }
    }
    true
}

fn sub_assign_17(rem: &mut [u64; 17], m: &U1024) {
    let mut borrow = 0u128;
    for i in 0..16 {
        let lhs = u128::from(rem[i]);
        let rhs = u128::from(m[i]) + borrow;
        if lhs >= rhs {
            rem[i] = (lhs - rhs) as u64;
            borrow = 0;
        } else {
            rem[i] = ((1u128 << 64) + lhs - rhs) as u64;
            borrow = 1;
        }
    }
    rem[16] = rem[16].wrapping_sub(borrow as u64);
}

fn next_entropy_seed() -> u64 {
    let seq = PRNG_SEQ.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0x1150_CAFE_BABE_1234);
    splitmix64(nanos ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15))
}

fn splitmix64(mut x: u64) -> u64 {
    x = x.wrapping_add(0x9E37_79B9_7F4A_7C15);
    x = (x ^ (x >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    x = (x ^ (x >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    x ^ (x >> 31)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rsa_exp_65537_matches_small_value_identity() {
        // 2^65537 mod N can be cross-checked, and 1^65537 mod N == 1, 0^65537 mod N == 0.
        let mut one = [0u8; KEY_LEN];
        one[KEY_LEN - 1] = 1;
        assert_eq!(rsa_exp_65537(&one), one);

        let zero = [0u8; KEY_LEN];
        assert_eq!(rsa_exp_65537(&zero), zero);
    }

    #[test]
    fn xor_transform_is_self_inverse_and_encode_produces_128_byte_blocks() {
        let key = [0x11u8; 16];
        let payload = br#"{"pickcode":"abc123"}"#;
        let encoded = encode(payload, &key);
        let raw = base64::engine::general_purpose::STANDARD.decode(&encoded).unwrap();
        assert_eq!(raw.len(), KEY_LEN);

        let mut sample = b"hello-115-world!".to_vec();
        let orig = sample.clone();
        let derived = xor_derive_key(&key, 12);
        xor_transform(&mut sample, &derived);
        xor_transform(&mut sample, &derived);
        assert_eq!(sample, orig);
    }
}
