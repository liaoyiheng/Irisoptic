use std::time::Duration;

use crate::driver::PanError;

const QUOTA_RETRY_DELAY: Duration = Duration::from_millis(350);

/// Metadata for a single file or folder inside the cloud drive's `IrisopticTemp` directory.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TempEntry {
    pub fid: String,
    pub name: String,
    pub size: u64,
    pub is_dir: bool,
}

/// Driver-provided operations on `IrisopticTemp` used by [`prepare_temp_and_save`].
#[async_trait::async_trait]
pub trait TempDirOps: Send + Sync {
    async fn ensure_temp_dir(&self) -> Result<String, PanError>;
    fn invalidate_temp_dir(&self) {}
    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError>;
    async fn delete_entries(&self, fids: &[String], permanent: bool) -> Result<(), PanError>;
    async fn purge_recycle_bin(&self) -> Result<(), PanError> {
        Ok(())
    }
    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError>;
}

/// TVBox-style pre-save auto-cleanup (NEVER runs on app startup):
/// 1. Ensure `IrisopticTemp` exists (cached per credential with automatic invalidation).
/// 2. List entries; if an entry matches `target_name` (and `target_size == 0 || entry.size == target_size`),
///    return `Ok(entry.fid)` immediately (reuse, 0 transfer!).
/// 3. Otherwise soft-delete existing entries in `IrisopticTemp` BEFORE saving (skips slow recycle-bin purge).
/// 4. Call `save_to_dir(dir_fid)`.
/// 5. If `save_to_dir` returns `Err(PanError::QuotaFull { .. })`, force-delete temp entries +
///    `purge_recycle_bin()`, wait 350ms, and retry `save_to_dir(dir_fid)` ONCE.
pub async fn prepare_temp_and_save<T: TempDirOps>(
    ops: &T,
    target_name: &str,
    target_size: u64,
) -> Result<String, PanError> {
    let mut dir_fid = ops.ensure_temp_dir().await?;
    let entries = match ops.list_temp_dir(&dir_fid).await {
        Ok(entries) => entries,
        Err(
            err @ (PanError::AuthRequired { .. }
            | PanError::AuthExpired { .. }
            | PanError::Cancelled),
        ) => return Err(err),
        Err(_) => {
            ops.invalidate_temp_dir();
            dir_fid = ops.ensure_temp_dir().await?;
            ops.list_temp_dir(&dir_fid).await?
        }
    };

    if let Some(matched) = entries.iter().find(|entry| {
        !entry.is_dir
            && entry.name == target_name
            && (target_size == 0 || entry.size == target_size)
    }) {
        tracing::info!(dir_fid = %dir_fid, fid = %matched.fid, "pan temp dir reused existing file");
        return Ok(matched.fid.clone());
    }

    let existing_fids: Vec<String> = entries.into_iter().map(|entry| entry.fid).collect();
    if !existing_fids.is_empty() {
        tracing::info!(dir_fid = %dir_fid, count = existing_fids.len(), "pan temp dir pre-save cleanup deleting stale entries");
        ops.delete_entries(&existing_fids, false).await?;
    }

    match ops.save_to_dir(&dir_fid).await {
        Ok(fid) => Ok(fid),
        Err(PanError::QuotaFull { pan, message }) => {
            tracing::warn!(pan = %pan, reason = %message, "pan save hit quota full; purging temp dir and recycle bin then retrying once");
            let leftover_fids: Vec<String> = ops
                .list_temp_dir(&dir_fid)
                .await?
                .into_iter()
                .map(|entry| entry.fid)
                .collect();
            if !leftover_fids.is_empty() {
                ops.delete_entries(&leftover_fids, true).await?;
            }
            ops.purge_recycle_bin().await?;
            tokio::time::sleep(QUOTA_RETRY_DELAY).await;
            ops.save_to_dir(&dir_fid).await.map_err(|retry_err| match retry_err {
                PanError::QuotaFull { pan, message } => PanError::QuotaFull {
                    pan,
                    message: format!(
                        "网盘空间不足（已自动清理临时目录与回收站，剩余容量仍小于当前视频体积；{message}）"
                    ),
                },
                other => other,
            })
        }
        Err(err) => Err(err),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    struct MockOps {
        state: Mutex<MockState>,
    }

    struct MockState {
        entries: Vec<TempEntry>,
        save_results: Vec<Result<String, PanError>>,
        delete_calls: Vec<(Vec<String>, bool)>,
        purge_calls: usize,
        save_calls: usize,
    }

    impl MockOps {
        fn new(entries: Vec<TempEntry>, save_results: Vec<Result<String, PanError>>) -> Self {
            Self {
                state: Mutex::new(MockState {
                    entries,
                    save_results,
                    delete_calls: Vec::new(),
                    purge_calls: 0,
                    save_calls: 0,
                }),
            }
        }
    }

    #[async_trait::async_trait]
    impl TempDirOps for MockOps {
        async fn ensure_temp_dir(&self) -> Result<String, PanError> {
            Ok("temp-dir-fid".to_string())
        }

        async fn list_temp_dir(&self, _dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
            Ok(self.state.lock().unwrap().entries.clone())
        }

        async fn delete_entries(&self, fids: &[String], permanent: bool) -> Result<(), PanError> {
            let mut st = self.state.lock().unwrap();
            st.delete_calls.push((fids.to_vec(), permanent));
            st.entries.retain(|e| !fids.contains(&e.fid));
            Ok(())
        }

        async fn purge_recycle_bin(&self) -> Result<(), PanError> {
            self.state.lock().unwrap().purge_calls += 1;
            Ok(())
        }

        async fn save_to_dir(&self, _dir_fid: &str) -> Result<String, PanError> {
            let mut st = self.state.lock().unwrap();
            st.save_calls += 1;
            st.save_results.remove(0)
        }
    }

    #[tokio::test]
    async fn reuses_matching_name_and_size_without_delete_or_save() {
        let ops = MockOps::new(
            vec![TempEntry {
                fid: "existing-fid".into(),
                name: "E01.mkv".into(),
                size: 4096,
                is_dir: false,
            }],
            vec![],
        );

        let fid = prepare_temp_and_save(&ops, "E01.mkv", 4096).await.unwrap();
        assert_eq!(fid, "existing-fid");
        let st = ops.state.lock().unwrap();
        assert!(st.delete_calls.is_empty());
        assert_eq!(st.save_calls, 0);
        assert_eq!(st.purge_calls, 0);
    }

    #[tokio::test]
    async fn deletes_different_existing_files_before_saving() {
        let ops = MockOps::new(
            vec![TempEntry {
                fid: "old-1".into(),
                name: "old.mp4".into(),
                size: 100,
                is_dir: false,
            }],
            vec![Ok("saved-new".into())],
        );

        let fid = prepare_temp_and_save(&ops, "E02.mp4", 200).await.unwrap();
        assert_eq!(fid, "saved-new");
        let st = ops.state.lock().unwrap();
        assert_eq!(st.delete_calls, vec![(vec!["old-1".to_string()], false)]);
        assert_eq!(st.save_calls, 1);
        assert_eq!(st.purge_calls, 0);
    }

    #[tokio::test]
    async fn retries_once_after_quota_full_and_returns_error_if_still_full() {
        let quota_err = PanError::QuotaFull {
            pan: "quark".into(),
            message: "空间已满".into(),
        };
        let ops_ok = MockOps::new(
            vec![TempEntry {
                fid: "stale".into(),
                name: "stale.mp4".into(),
                size: 10,
                is_dir: false,
            }],
            vec![Err(quota_err.clone()), Ok("saved-after-purge".into())],
        );
        let fid = prepare_temp_and_save(&ops_ok, "E03.mp4", 300).await.unwrap();
        assert_eq!(fid, "saved-after-purge");
        {
            let st = ops_ok.state.lock().unwrap();
            assert_eq!(st.purge_calls, 1);
            assert_eq!(st.save_calls, 2);
        }

        let ops_still_full = MockOps::new(vec![], vec![Err(quota_err.clone()), Err(quota_err.clone())]);
        let err = prepare_temp_and_save(&ops_still_full, "E04.mp4", 400)
            .await
            .unwrap_err();
        match err {
            PanError::QuotaFull { pan, message } => {
                assert_eq!(pan, "quark");
                assert!(message.contains("已自动清理临时目录与回收站"));
                assert!(message.contains("空间已满"));
            }
            other => panic!("expected QuotaFull, got {other:?}"),
        }
        let st = ops_still_full.state.lock().unwrap();
        assert_eq!(st.purge_calls, 1);
        assert_eq!(st.save_calls, 2);
    }
}
