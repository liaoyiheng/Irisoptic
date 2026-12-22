use std::sync::Arc;

use iris_model::{CancellationToken, ErrorCode, IrisError};
use iris_source_pack::ActivePack;

use super::SourcePacks;

impl SourcePacks {
    pub(super) async fn rollback(&self) -> Result<Arc<ActivePack>, IrisError> {
        let manager = self.manager.lock().await;
        let pack = manager
            .rollback_to_previous(CancellationToken::new())
            .await
            .map_err(|error| {
                // Keep the RPC error for an empty rollback history distinct from corrupt data.
                if error.code == ErrorCode::PackVerificationFailed && error.message == "没有可回滚的源包" {
                    IrisError::new(ErrorCode::NotConfigured, error.message)
                } else {
                    error
                }
            })?;
        if let Some((_, cancel)) = self.active_search.lock().take() {
            cancel.cancel();
        }
        self.completed_search.lock().await.take();
        Ok(pack)
    }
}
