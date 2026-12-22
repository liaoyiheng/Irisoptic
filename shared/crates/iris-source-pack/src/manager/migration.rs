use std::{
    fs, io,
    path::{Path, PathBuf},
};

use iris_model::IrisError;
use serde_json::Value;

use super::persistence::{json_bytes, publish_metadata, read_file, read_json, storage, write_file, write_new_file};
use super::registry::{PREVIOUS, REGISTRY};
use super::{ACTIVE, PACK_RECORD, Record};
use crate::manifest::verification;

const POINTERS: [&str; 3] = [PREVIOUS, REGISTRY, ACTIVE];

/// Copy a legacy source-pack store into an uninitialized destination without removing the source.
/// Call during startup, before either store is opened for writing.
pub fn migrate_legacy_root(legacy_root: &Path, target_root: &Path) -> Result<bool, IrisError> {
    let source = match legacy_root.canonicalize() {
        Ok(path) => path,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(false),
        Err(error) => return Err(storage(error)),
    };
    let target = resolve_target(target_root)?;
    if source == target || target_has_data(&target)? {
        return Ok(false);
    }
    let directories = source_directories(&source)?;
    let paths = MigrationPaths { legacy_root, target_root, source: &source };
    let pointers = read_pointers(&source, &paths)?;
    if directories.is_empty() && pointers.is_empty() {
        return Ok(false);
    }
    if source.starts_with(&target) || target.starts_with(&source) {
        return Err(verification("源包迁移目录不能互相包含"));
    }
    let parent = target.parent().ok_or_else(|| verification("源包迁移目标路径无效"))?;
    fs::create_dir_all(parent).map_err(storage)?;
    if !target.exists() {
        let stage = tempfile::tempdir_in(parent).map_err(storage)?;
        copy_directories(&source, stage.path(), &directories, &paths)?;
        publish_metadata(stage.path(), pointers, None)?;
        fs::rename(stage.path(), &target).map_err(storage)?;
        stage.keep();
        Ok(true)
    } else {
        let copied = copy_directories(&source, &target, &directories, &paths)?;
        let mut updated = Vec::new();
        for (name, bytes) in pointers {
            if read_file(&target.join(name))?.as_ref() != Some(&bytes) {
                updated.push((name, bytes));
            }
        }
        let changed = copied || !updated.is_empty();
        publish_metadata(&target, updated, None)?;
        Ok(changed)
    }
}

fn resolve_target(path: &Path) -> Result<PathBuf, IrisError> {
    let absolute = std::path::absolute(path).map_err(storage)?;
    for ancestor in absolute.ancestors() {
        match ancestor.canonicalize() {
            Ok(base) => return Ok(base.join(absolute.strip_prefix(ancestor).expect("target ancestor"))),
            Err(error) if error.kind() == io::ErrorKind::NotFound => continue,
            Err(error) => return Err(storage(error)),
        }
    }
    Err(verification("源包迁移目标路径无效"))
}

fn target_has_data(root: &Path) -> Result<bool, IrisError> {
    let active = read_file(&root.join(ACTIVE))?.and_then(|bytes| serde_json::from_slice::<Record>(&bytes).ok());
    if active.is_some_and(|record| record.validate().is_ok()) {
        return Ok(true);
    }
    let registry = read_file(&root.join(REGISTRY))?.and_then(|bytes| serde_json::from_slice::<Value>(&bytes).ok());
    Ok(registry.as_ref().and_then(|value| value.get("entries").or(Some(value)))
        .and_then(Value::as_array).is_some_and(|entries| !entries.is_empty()))
}

fn source_directories(root: &Path) -> Result<Vec<PathBuf>, IrisError> {
    let mut directories = Vec::new();
    for entry in fs::read_dir(root).map_err(storage)? {
        let entry = entry.map_err(storage)?;
        let name = entry.file_name();
        if name == "packs" || name.to_str().is_some_and(|name| name.starts_with("pack-")) {
            let kind = entry.file_type().map_err(storage)?;
            if kind.is_symlink() {
                return Err(verification("源包迁移目录不能是符号链接"));
            }
            if kind.is_dir() {
                directories.push(name.into());
            }
        }
    }
    Ok(directories)
}

fn read_pointers(root: &Path, paths: &MigrationPaths<'_>) -> Result<Vec<(&'static str, Vec<u8>)>, IrisError> {
    let mut pointers = Vec::new();
    for name in POINTERS {
        if let Some(mut metadata) = read_json::<Value>(&root.join(name), "旧源包元数据损坏")? {
            paths.rewrite(&mut metadata, "")?;
            pointers.push((name, json_bytes(&metadata)?));
        }
    }
    Ok(pointers)
}

fn copy_directories(source: &Path, target: &Path, directories: &[PathBuf], paths: &MigrationPaths<'_>) -> Result<bool, IrisError> {
    let mut copied = false;
    for name in directories {
        copied |= copy_directory(&source.join(name), &target.join(name), paths)?;
    }
    Ok(copied)
}

fn copy_directory(source: &Path, target: &Path, paths: &MigrationPaths<'_>) -> Result<bool, IrisError> {
    let mut copied = match fs::symlink_metadata(target) {
        Ok(metadata) if metadata.is_dir() => false,
        Ok(_) => return Err(verification("源包迁移目标目录冲突")),
        Err(error) if error.kind() == io::ErrorKind::NotFound => {
            fs::create_dir(target).map_err(storage)?;
            true
        }
        Err(error) => return Err(storage(error)),
    };
    for entry in fs::read_dir(source).map_err(storage)? {
        let entry = entry.map_err(storage)?;
        let kind = entry.file_type().map_err(storage)?;
        let destination = target.join(entry.file_name());
        if kind.is_dir() {
            copied |= copy_directory(&entry.path(), &destination, paths)?;
        } else if kind.is_file() {
            copied |= copy_file(&entry.path(), &destination, paths)?;
        } else {
            return Err(verification("源包迁移仅支持普通文件和目录"));
        }
    }
    Ok(copied)
}

fn copy_file(source: &Path, target: &Path, paths: &MigrationPaths<'_>) -> Result<bool, IrisError> {
    let mut bytes = fs::read(source).map_err(storage)?;
    if source.file_name().is_some_and(|name| name == PACK_RECORD) {
        let mut metadata = serde_json::from_slice::<Value>(&bytes)
            .map_err(|_| verification("旧源包产物记录损坏"))?;
        paths.rewrite(&mut metadata, "")?;
        bytes = json_bytes(&metadata)?;
    }
    match fs::symlink_metadata(target) {
        Ok(metadata) if metadata.is_file() && fs::read(target).map_err(storage)? == bytes => Ok(false),
        Ok(_) => Err(verification("源包迁移目标文件冲突")),
        Err(error) if error.kind() == io::ErrorKind::NotFound => write_new_file(target, &bytes).map(|()| true),
        Err(error) => Err(storage(error)),
    }
}

struct MigrationPaths<'a> {
    legacy_root: &'a Path,
    target_root: &'a Path,
    source: &'a Path,
}

impl MigrationPaths<'_> {
    fn rewrite(&self, value: &mut Value, key: &str) -> Result<(), IrisError> {
        match value {
            Value::String(text) => self.rewrite_path(text, key),
            Value::Array(values) => values.iter_mut().try_for_each(|value| self.rewrite(value, key)),
            Value::Object(values) => values.iter_mut().try_for_each(|(key, value)| self.rewrite(value, key)),
            _ => Ok(()),
        }
    }

    fn rewrite_path(&self, text: &mut String, key: &str) -> Result<(), IrisError> {
        let directory = matches!(key, "directory" | "active_directory" | "activeDirectory");
        if !directory && !matches!(key, "bundle_path" | "bundlePath" | "sites_path" | "sitesPath"
            | "directory_path" | "directoryPath" | "origin_path" | "originPath") {
            return Ok(());
        }
        let path = Path::new(text);
        let canonical = path.is_absolute().then(|| path.canonicalize().ok()).flatten();
        let suffix = path.strip_prefix(self.legacy_root)
            .or_else(|_| path.strip_prefix(self.source)).ok()
            .or_else(|| canonical.as_ref()?.strip_prefix(self.source).ok());
        let Some(suffix) = suffix else { return Ok(()) };
        if !suffix.components().all(|part| matches!(part, std::path::Component::Normal(_))) {
            return Err(verification("旧源包元数据路径无效"));
        }
        let rewritten = if directory { suffix.to_owned() } else { self.target_root.join(suffix) };
        *text = rewritten.to_str().ok_or_else(|| verification("源包迁移路径不是 UTF-8"))?.to_owned();
        Ok(())
    }
}
