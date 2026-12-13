use std::collections::{BTreeMap, HashSet};
use std::sync::Arc;

use iris_model::{ErrorCode, IrisError, PanId, PanTempCopyRecord, PanTempCopyState};
use parking_lot::Mutex;

use crate::capabilities::capabilities;
use crate::driver::{PanContext, PanError};

pub type CopyKey = (PanId, String, String);

#[derive(Clone, Default)]
pub struct PanTempCopyManager {
    records: Arc<Mutex<BTreeMap<CopyKey, PanTempCopyRecord>>>,
}

impl PanTempCopyManager {
    /// Restores a host-persisted ledger after all playback and cast sessions have ended.
    pub fn from_records(records: impl IntoIterator<Item = PanTempCopyRecord>) -> Self {
        let manager = Self::default();
        for mut row in records {
            row.active_leases = 0;
            if row.ownership_confirmed && row.state != PanTempCopyState::Pending {
                row.state = PanTempCopyState::Finished;
                manager.records.lock().insert(key(&row), row);
            }
        }
        manager
    }

    pub fn records(&self) -> Vec<PanTempCopyRecord> {
        self.records.lock().values().cloned().collect()
    }

    pub(crate) fn confirm(&self, mut row: PanTempCopyRecord) -> IrisResult<CopyLease> {
        if row.remote_file_id.is_empty() || row.account_ref.is_empty() {
            return Err(IrisError::invalid_input("转存结果缺少确认身份"));
        }
        let id = key(&row);
        row.ownership_confirmed = true;
        row.state = PanTempCopyState::Finished;
        row.active_leases = 0;
        let mut records = self.records.lock();
        let row = records.entry(id.clone()).or_insert(row);
        self.acquire(row, &id)
            .ok_or_else(|| IrisError::new(ErrorCode::PanQuotaFull, "临时副本正在清理"))
    }

    /// Acquire one lease per playback or cast consumer and hold it until output stops.
    pub fn lease(&self, id: &CopyKey) -> Option<CopyLease> {
        let mut records = self.records.lock();
        self.acquire(records.get_mut(id)?, id)
    }

    fn acquire(&self, row: &mut PanTempCopyRecord, id: &CopyKey) -> Option<CopyLease> {
        if !row.ownership_confirmed
            || !matches!(
                row.state,
                PanTempCopyState::Ready | PanTempCopyState::Finished
            )
        {
            return None;
        }
        row.active_leases = row.active_leases.checked_add(1)?;
        row.state = PanTempCopyState::Ready;
        Some(CopyLease {
            ledger: self.clone(),
            id: id.clone(),
        })
    }

    pub async fn clean<F, Fut>(&self, pan: PanId, account: &str, mut delete: F) -> IrisResult<usize>
    where
        F: FnMut(String) -> Fut,
        Fut: Future<Output = IrisResult<()>>,
    {
        if !capabilities(pan).supports_cleanup {
            return Err(IrisError::new(
                ErrorCode::PanQuotaFull,
                "该网盘无法按确认的临时文件 ID 清理",
            ));
        }
        let candidates: Vec<_> = self
            .records
            .lock()
            .iter()
            .filter(|(_, row)| row.pan == pan && row.account_ref == account && can_delete(row))
            .map(|(id, _)| id.clone())
            .collect();
        let mut removed = 0;
        for id in candidates {
            let Some(mut deletion) = self.reserve_delete(id) else {
                continue;
            };
            delete(deletion.id.2.clone()).await?;
            deletion.confirm();
            removed += 1;
        }
        Ok(removed)
    }

    fn reserve_delete(&self, id: CopyKey) -> Option<Deletion> {
        let mut rows = self.records.lock();
        let row = rows.get_mut(&id)?;
        if !can_delete(row) {
            return None;
        }
        row.state = PanTempCopyState::Deleting;
        Some(Deletion {
            ledger: self.clone(),
            id,
            removed: false,
        })
    }
}

type IrisResult<T> = Result<T, IrisError>;

fn key(row: &PanTempCopyRecord) -> CopyKey {
    (row.pan, row.account_ref.clone(), row.remote_file_id.clone())
}

fn can_delete(row: &PanTempCopyRecord) -> bool {
    row.ownership_confirmed && row.active_leases == 0 && row.state == PanTempCopyState::Finished
}

pub struct CopyLease {
    ledger: PanTempCopyManager,
    id: CopyKey,
}

impl CopyLease {
    pub fn key(&self) -> &CopyKey {
        &self.id
    }
}

impl Drop for CopyLease {
    fn drop(&mut self) {
        let mut rows = self.ledger.records.lock();
        let row = rows
            .get_mut(&self.id)
            .expect("leased temporary copy exists");
        row.active_leases -= 1;
        if row.active_leases == 0 {
            row.state = PanTempCopyState::Finished;
        }
    }
}

struct Deletion {
    ledger: PanTempCopyManager,
    id: CopyKey,
    removed: bool,
}

impl Deletion {
    fn confirm(&mut self) {
        self.ledger.records.lock().remove(&self.id);
        self.removed = true;
    }
}

impl Drop for Deletion {
    fn drop(&mut self) {
        if !self.removed
            && let Some(row) = self.ledger.records.lock().get_mut(&self.id)
        {
            row.state = PanTempCopyState::Finished;
        }
    }
}

pub(crate) struct Transfer<'a> {
    pub ledger: &'a PanTempCopyManager,
    pub pan: PanId,
    pub account: &'a str,
    pub request: &'a str,
    pub file: &'a str,
    pub lease: &'a Mutex<Option<CopyLease>>,
    pub uncertain: &'a Mutex<HashSet<String>>,
}

#[derive(Clone)]
pub(crate) struct TempEntry {
    pub fid: String,
    pub name: String,
    pub is_dir: bool,
}

#[async_trait::async_trait]
pub(crate) trait TempDirOps: Send + Sync {
    async fn ensure_temp_dir(&self) -> Result<String, PanError>;
    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError>;
}

pub(crate) async fn prepare_temp_and_save(
    ctx: &PanContext<'_>,
    ops: &impl TempDirOps,
) -> Result<String, PanError> {
    let Some(transfer) = ctx.transfer.as_ref() else {
        return Err(PanError::Unsupported {
            pan: String::new(),
            message: "转存操作缺少宿主台账".into(),
        });
    };
    let known = transfer
        .ledger
        .records
        .lock()
        .values()
        .find(|row| {
            row.pan == transfer.pan
                && row.account_ref == transfer.account
                && row.request_id == transfer.request
                && row.share_file_id == transfer.file
                && row.ownership_confirmed
        })
        .map(key);
    if let Some(id) = known
        && let Some(lease) = transfer.ledger.lease(&id)
    {
        *transfer.lease.lock() = Some(lease);
        return Ok(id.2);
    }
    let dir = ops.ensure_temp_dir().await?;
    if !transfer.uncertain.lock().insert(transfer.request.into()) {
        return Err(PanError::Network {
            pan: transfer.pan.as_str().into(),
            message: "等待确认此前的转存结果".into(),
        });
    }
    let fid = match ops.save_to_dir(&dir).await {
        Ok(fid) => fid,
        Err(error) => {
            if matches!(
                error,
                PanError::AuthRequired { .. }
                    | PanError::AuthExpired { .. }
                    | PanError::QuotaFull { .. }
            ) {
                transfer.uncertain.lock().remove(transfer.request);
            }
            return Err(error);
        }
    };
    let lease = transfer
        .ledger
        .confirm(PanTempCopyRecord {
            pan: transfer.pan,
            account_ref: transfer.account.into(),
            remote_file_id: fid.clone(),
            request_id: transfer.request.into(),
            share_file_id: transfer.file.into(),
            remote_dir_id: dir,
            state: PanTempCopyState::Ready,
            ownership_confirmed: true,
            active_leases: 0,
            updated_at_ms: i64::try_from(crate::driver::now_millis()).unwrap_or(i64::MAX),
        })
        .map_err(|error| PanError::Unsupported {
            pan: transfer.pan.as_str().into(),
            message: error.message,
        })?;
    *transfer.lease.lock() = Some(lease);
    transfer.uncertain.lock().remove(transfer.request);
    Ok(fid)
}
