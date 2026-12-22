use std::{
    fs,
    io::{self, Write},
    path::{Path, PathBuf},
};

use iris_model::{CancellationToken, IrisError};
use serde::{Serialize, de::DeserializeOwned};
use tempfile::NamedTempFile;

use super::cancelled;
use crate::manifest::verification;

pub(super) fn read_file(path: &Path) -> Result<Option<Vec<u8>>, IrisError> {
    match fs::read(path) {
        Ok(bytes) => Ok(Some(bytes)),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(error) => Err(storage(error)),
    }
}

pub(super) fn read_json<T: DeserializeOwned>(
    path: &Path,
    message: &str,
) -> Result<Option<T>, IrisError> {
    read_file(path)?
        .filter(|bytes| !bytes.iter().all(u8::is_ascii_whitespace))
        .map(|bytes| serde_json::from_slice(&bytes).map_err(|_| verification(message)))
        .transpose()
}

pub(super) fn json_bytes(value: &impl Serialize) -> Result<Vec<u8>, IrisError> {
    serde_json::to_vec(value).map_err(|_| verification("源包元数据无法序列化"))
}

pub(super) fn write_file(path: &Path, bytes: &[u8]) -> Result<(), IrisError> {
    publish(prepare(path, bytes)?, path)
}

pub(super) fn write_new_file(path: &Path, bytes: &[u8]) -> Result<(), IrisError> {
    prepare(path, bytes)?.persist_noclobber(path)
        .map(|_| ())
        .map_err(|error| storage(error.error))
}

fn prepare(path: &Path, bytes: &[u8]) -> Result<NamedTempFile, IrisError> {
    let mut temp = NamedTempFile::new_in(path.parent().expect("source pack file has a parent"))
        .map_err(storage)?;
    temp.write_all(bytes)
        .and_then(|_| temp.flush())
        .and_then(|_| temp.as_file().sync_all())
        .map_err(storage)?;
    Ok(temp)
}

fn publish(temp: NamedTempFile, path: &Path) -> Result<(), IrisError> {
    // tempfile uses atomic replacement, including MoveFileExW with REPLACE_EXISTING on Windows.
    temp.persist(path).map(|_| ()).map_err(|error| storage(error.error))
}

pub(super) fn publish_metadata(
    root: &Path,
    writes: Vec<(&str, Vec<u8>)>,
    cancel: Option<&CancellationToken>,
) -> Result<(), IrisError> {
    let mut staged = Vec::with_capacity(writes.len());
    for (name, bytes) in writes {
        let path = root.join(name);
        let backup = read_file(&path)?.map(|old| prepare(&path, &old)).transpose()?;
        staged.push((path.clone(), prepare(&path, &bytes)?, backup));
    }
    if cancel.is_some_and(CancellationToken::is_cancelled) {
        return Err(cancelled());
    }
    let mut published = Vec::with_capacity(staged.len());
    for (path, temp, backup) in staged {
        if let Err(error) = publish(temp, &path) {
            restore_metadata(published)?;
            return Err(error);
        }
        published.push((path, backup));
    }
    Ok(())
}

fn restore_metadata(files: Vec<(PathBuf, Option<NamedTempFile>)>) -> Result<(), IrisError> {
    let mut result = Ok(());
    for (path, backup) in files.into_iter().rev() {
        let restored = match backup {
            Some(temp) => publish(temp, &path),
            None => fs::remove_file(path).map_err(storage),
        };
        result = result.and(restored);
    }
    result
}

pub(super) fn storage(error: io::Error) -> IrisError {
    IrisError::new(
        iris_model::ErrorCode::Storage,
        format!("源包文件操作失败 ({:?})", error.kind()),
    )
}
