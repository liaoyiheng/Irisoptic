use std::{
    io::{self, Write},
    path::Path,
    sync::Arc,
};

use iris_model::{CancellationToken, ErrorCode, IrisError};
use iris_source_pack::{ActivePack, SourcePackManager, manifest::safe_path_segment};
use serde::Deserialize;

use super::{SourcePacks, pack_storage};

const ACTIVE: &str = "active.json";
const PREVIOUS: &str = "previous.json";

#[derive(Deserialize)]
struct Pointer {
    directory: String,
}

impl SourcePacks {
    pub(super) fn read_active_pointer(&self) -> Result<Option<Vec<u8>>, IrisError> {
        read_pointer(&self.root.join(ACTIVE))
    }

    pub(super) fn save_previous_pointer(&self, previous: &[u8]) -> Result<(), IrisError> {
        write_pointer(&self.root, PREVIOUS, previous)
    }

    pub(super) async fn rollback(&self) -> Result<Arc<ActivePack>, IrisError> {
        let mut manager = self.manager.lock().await;
        let current = self.read_active_pointer()?.ok_or_else(no_previous)?;
        let previous = read_pointer(&self.root.join(PREVIOUS))?
            .filter(|previous| *previous != current)
            .ok_or_else(no_previous)?;
        let pack = self.verify_previous(&previous).await?;
        write_pointer(&self.root, ACTIVE, &previous)?;
        *manager = self.manager_at(&self.root);
        if let Some((_, cancel)) = self.active_search.lock().take() {
            cancel.cancel();
        }
        self.completed_search.lock().await.take();
        Ok(pack)
    }

    async fn verify_previous(&self, previous: &[u8]) -> Result<Arc<ActivePack>, IrisError> {
        let pointer: Pointer = serde_json::from_slice(previous).map_err(|_| invalid_previous())?;
        if !safe_path_segment(&pointer.directory) {
            return Err(invalid_previous());
        }
        let staging = tempfile::tempdir_in(&self.root).map_err(pack_storage)?;
        let source = self.root.join(&pointer.directory);
        let linked = staging.path().join(&pointer.directory);
        std::fs::create_dir(&linked).map_err(pack_storage)?;
        for name in ["bundle.js", "sites.json"] {
            std::fs::hard_link(source.join(name), linked.join(name)).map_err(pack_storage)?;
        }
        write_pointer(staging.path(), ACTIVE, previous)?;
        self.manager_at(staging.path())
            .recover(CancellationToken::new())
            .await?
            .ok_or_else(invalid_previous)
    }

    fn manager_at(&self, path: &Path) -> SourcePackManager {
        SourcePackManager::new(
            path,
            self.fingerprint_key.clone(),
            self.http.clone(),
            self.host.clone(),
        )
    }
}

fn read_pointer(path: &Path) -> Result<Option<Vec<u8>>, IrisError> {
    match std::fs::read(path) {
        Ok(bytes) => Ok(Some(bytes)),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(error) => Err(pack_storage(error)),
    }
}

fn write_pointer(root: &Path, name: &str, bytes: &[u8]) -> Result<(), IrisError> {
    let mut file = tempfile::NamedTempFile::new_in(root).map_err(pack_storage)?;
    file.write_all(bytes)
        .and_then(|_| file.as_file().sync_all())
        .map_err(pack_storage)?;
    file.persist(root.join(name))
        .map_err(|error| pack_storage(error.error))?;
    Ok(())
}

fn no_previous() -> IrisError {
    IrisError::new(
        ErrorCode::NotConfigured,
        "No previous source pack is available",
    )
}

fn invalid_previous() -> IrisError {
    IrisError::new(
        ErrorCode::PackVerificationFailed,
        "Previous source pack snapshot is invalid",
    )
}
