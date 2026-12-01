use std::fs::File;
use std::io::{BufReader, Read};
use std::path::Path;

use iris_model::IrisError;
use sha2::{Digest, Sha256};

const HASH_BUFFER_SIZE: usize = 64 * 1024;

/// Computes the lowercase hex SHA-256 digest of a byte slice.
pub fn sha256_bytes_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(bytes);
    encode_lower_hex(&hasher.finalize())
}

/// Streams a file from disk and computes its lowercase hex SHA-256 digest.
pub fn sha256_file_hex(path: impl AsRef<Path>) -> Result<String, IrisError> {
    let path_ref = path.as_ref();
    let file = File::open(path_ref).map_err(|err| {
        IrisError::Storage(format!(
            "failed to open file '{}' for sha256: {err}",
            path_ref.display()
        ))
    })?;
    let mut reader = BufReader::with_capacity(HASH_BUFFER_SIZE, file);
    let mut hasher = Sha256::new();
    let mut buf = [0u8; HASH_BUFFER_SIZE];

    loop {
        let n = reader.read(&mut buf).map_err(|err| {
            IrisError::Storage(format!(
                "failed to read file '{}' for sha256: {err}",
                path_ref.display()
            ))
        })?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }

    Ok(encode_lower_hex(&hasher.finalize()))
}

/// Verifies whether a file matches an expected SHA-256 hex digest (case-insensitive).
pub fn verify_file_sha256(path: impl AsRef<Path>, expected_hex: &str) -> Result<bool, IrisError> {
    let actual = sha256_file_hex(path)?;
    Ok(actual.eq_ignore_ascii_case(expected_hex.trim()))
}

fn encode_lower_hex(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}
