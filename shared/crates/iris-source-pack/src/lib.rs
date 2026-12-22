#[allow(dead_code)]
pub(crate) mod crypto;
pub mod fixture_pack;
mod host_bridge;
pub mod manager;
pub mod manifest;
pub mod play_lines;
#[allow(dead_code)]
pub(crate) mod prelude;
pub mod runtime;
pub mod search;

pub use manager::{
    ARTIFACT_TIMEOUT_MS, ActivePack, InstallOutcome, InstalledPackSummary, MANIFEST_TIMEOUT_MS,
    PackSource, SourcePackManager, UpdateStatus, migrate_legacy_root,
};
pub use runtime::{PanHost, PanResolveRequest, PanScope, RuntimeHost, SourcePackRuntime, output_error};
pub use search::{SearchAdapter, SearchCoordinator, SearchHandle};

#[cfg(test)]
mod tests;

#[cfg(test)]
mod fast_status_tests {
    use std::{fs, sync::Arc};

    use iris_model::CancellationToken;

    use super::{RuntimeHost, SourcePackManager, fixture_pack, runtime::HostPlatform};

    #[tokio::test]
    async fn registration_is_read_only_and_independent_of_bundle_contents() {
        let root = tempfile::tempdir().unwrap();
        let open = || {
            SourcePackManager::new(
                root.path(),
                b"fixture-key".to_vec(),
                Arc::new(fixture_pack::FixturePack::default()),
                RuntimeHost {
                    version: "test".into(),
                    platform: HostPlatform::Windows,
                    http: None,
                    proxy: None,
                    pan: None,
                },
            )
        };
        let cold = open();
        assert_eq!(cold.has_registered_pack_fast(), Ok(false));
        open()
            .install(fixture_pack::SUBSCRIPTION, CancellationToken::new())
            .await
            .unwrap();
        let pointer = root.path().join("active.json");
        let record: serde_json::Value =
            serde_json::from_slice(&fs::read(&pointer).unwrap()).unwrap();
        let bundle = root
            .path()
            .join(record["directory"].as_str().unwrap())
            .join("bundle.js");
        fs::write(&bundle, [0xff]).unwrap();
        assert_eq!(cold.has_registered_pack_fast(), Ok(true));
        assert!(cold.active().is_none());
        assert!(cold.recover(CancellationToken::new()).await.is_err());
        fs::remove_file(bundle).unwrap();
        fs::remove_file(&pointer).unwrap();
        assert_eq!(cold.has_registered_pack_fast(), Ok(true));
        assert!(!pointer.exists());
        fs::write(pointer, b"null").unwrap();
        assert_eq!(cold.has_registered_pack_fast(), Ok(false));
    }
}
