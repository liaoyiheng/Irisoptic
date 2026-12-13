use iris_model::{IrisError, PanId, PanTempCopyRecord};
use rusqlite::{OptionalExtension, params};

use crate::{IrisStore, StoreResult, storage_error};

impl IrisStore {
    /// Record the target returned by the copy request. Ownership is confirmed separately.
    pub fn record_pan_temp_copy(&self, copy: &PanTempCopyRecord) -> StoreResult<bool> {
        if [
            &copy.account_ref,
            &copy.remote_file_id,
            &copy.request_id,
            &copy.share_file_id,
            &copy.remote_dir_id,
        ]
        .iter()
        .any(|value| value.trim().is_empty())
        {
            return Err(IrisError::invalid_input(
                "Pan temporary copy identity is incomplete",
            ));
        }
        self.write(|tx| {
            tx.execute(
                "INSERT INTO pan_temp_copies(pan_id, account_ref, remote_file_id, request_id,
            share_file_id, remote_dir_id, state, ownership_confirmed, active_leases, updated_at_ms)
            VALUES (?1, ?2, ?3, ?4, ?5, ?6, 'pending', 0, 0, ?7) ON CONFLICT DO NOTHING",
                params![
                    copy.pan.as_str(),
                    copy.account_ref,
                    copy.remote_file_id,
                    copy.request_id,
                    copy.share_file_id,
                    copy.remote_dir_id,
                    copy.updated_at_ms
                ],
            )
            .map(|count| count != 0)
        })
    }

    pub fn confirm_pan_temp_copy(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        request_id: &str,
        now_ms: i64,
    ) -> StoreResult<bool> {
        self.write(|tx| tx.execute("UPDATE pan_temp_copies SET state = 'ready', ownership_confirmed = 1, updated_at_ms = ?5
            WHERE (pan_id, account_ref, remote_file_id, request_id) = (?1, ?2, ?3, ?4) AND state = 'pending'",
            params![pan.as_str(), account_ref, remote_file_id, request_id, now_ms]).map(|count| count != 0))
    }

    /// Use a unique lease ID for each playback or cast consumer and reuse it when retrying.
    pub fn acquire_pan_temp_copy(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        lease_id: &str,
        now_ms: i64,
    ) -> StoreResult<bool> {
        if lease_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Pan lease ID is empty"));
        }
        self.write(|tx| {
            let inserted = tx.execute("INSERT INTO pan_temp_copy_leases(lease_id, pan_id, account_ref, remote_file_id)
                SELECT ?4, pan_id, account_ref, remote_file_id FROM pan_temp_copies WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3)
                  AND ownership_confirmed = 1 AND state IN ('ready', 'finished') ON CONFLICT DO NOTHING",
                params![pan.as_str(), account_ref, remote_file_id, lease_id])?;
            if inserted == 0 {
                return tx.query_row("SELECT EXISTS(SELECT 1 FROM pan_temp_copy_leases
                    WHERE (pan_id, account_ref, remote_file_id, lease_id) = (?1, ?2, ?3, ?4))",
                    params![pan.as_str(), account_ref, remote_file_id, lease_id], |row| row.get(0));
            }
            tx.execute("UPDATE pan_temp_copies SET state = 'ready', active_leases = active_leases + 1, updated_at_ms = ?4
                WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3)", params![pan.as_str(), account_ref, remote_file_id, now_ms])?;
            Ok(true)
        })
    }

    pub fn release_pan_temp_copy(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        lease_id: &str,
        now_ms: i64,
    ) -> StoreResult<bool> {
        self.write(|tx| {
            let removed = tx.execute(
                "DELETE FROM pan_temp_copy_leases
                WHERE (pan_id, account_ref, remote_file_id, lease_id) = (?1, ?2, ?3, ?4)",
                params![pan.as_str(), account_ref, remote_file_id, lease_id],
            )?;
            if removed == 0 {
                return Ok(false);
            }
            tx.execute(
                "UPDATE pan_temp_copies SET active_leases = active_leases - 1,
                state = CASE active_leases WHEN 1 THEN 'finished' ELSE state END, updated_at_ms = ?4
                WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3)",
                params![pan.as_str(), account_ref, remote_file_id, now_ms],
            )?;
            Ok(true)
        })
    }

    pub fn finish_unused_pan_temp_copy(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        now_ms: i64,
    ) -> StoreResult<bool> {
        self.write(|tx| tx.execute("UPDATE pan_temp_copies SET state = 'finished', updated_at_ms = ?4
            WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3) AND state = 'ready' AND ownership_confirmed = 1 AND active_leases = 0",
            params![pan.as_str(), account_ref, remote_file_id, now_ms]).map(|count| count != 0))
    }

    pub fn list_deletable_pan_temp_copies(
        &self,
        pan: PanId,
        account_ref: &str,
        limit: u32,
    ) -> StoreResult<Vec<String>> {
        let connection = self.connection.lock();
        let mut statement = connection.prepare_cached("SELECT remote_file_id FROM pan_temp_copies WHERE pan_id = ?1 AND account_ref = ?2
            AND state = 'finished' AND ownership_confirmed = 1 AND active_leases = 0 ORDER BY updated_at_ms, remote_file_id LIMIT ?3")
            .map_err(storage_error)?;
        statement
            .query_map(params![pan.as_str(), account_ref, limit], |row| row.get(0))
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    /// Claim immediately before remote deletion. Playback cannot acquire a claimed file.
    pub fn claim_pan_temp_copy_for_delete(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        now_ms: i64,
    ) -> StoreResult<Option<String>> {
        self.write(|tx| tx.query_row("UPDATE pan_temp_copies SET state = 'deleting', updated_at_ms = ?4
            WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3) AND state = 'finished' AND ownership_confirmed = 1 AND active_leases = 0
            RETURNING remote_file_id", params![pan.as_str(), account_ref, remote_file_id, now_ms], |row| row.get(0)).optional())
    }

    /// After a timeout, keep the claim until the same account confirms disappearance or non-deletion.
    pub fn finish_pan_temp_copy_delete(
        &self,
        pan: PanId,
        account_ref: &str,
        remote_file_id: &str,
        deleted: bool,
    ) -> StoreResult<bool> {
        let sql = if deleted {
            "DELETE FROM pan_temp_copies WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3) AND state = 'deleting'"
        } else {
            "UPDATE pan_temp_copies SET state = 'finished' WHERE (pan_id, account_ref, remote_file_id) = (?1, ?2, ?3) AND state = 'deleting'"
        };
        self.write(|tx| {
            tx.execute(sql, params![pan.as_str(), account_ref, remote_file_id])
                .map(|count| count != 0)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::PanTempCopyState;

    #[test]
    fn pan_temp_copy_ledger_only_deletes_owned_finished() {
        let store = IrisStore::open_in_memory().unwrap();
        let pan = PanId::Quark;
        for (account, id) in [
            ("a", "finished"),
            ("a", "playing"),
            ("a", "unconfirmed"),
            ("b", "finished"),
        ] {
            let copy = PanTempCopyRecord {
                pan,
                account_ref: account.into(),
                remote_file_id: id.into(),
                request_id: id.into(),
                share_file_id: "file".into(),
                remote_dir_id: "parent".into(),
                state: PanTempCopyState::Pending,
                ownership_confirmed: false,
                active_leases: 0,
                updated_at_ms: 100,
            };
            assert!(store.record_pan_temp_copy(&copy).unwrap());
            assert!(
                !store
                    .confirm_pan_temp_copy(pan, account, id, "wrong", 101)
                    .unwrap()
            );
            if id != "unconfirmed" {
                assert!(
                    store
                        .confirm_pan_temp_copy(pan, account, id, id, 101)
                        .unwrap()
                );
                assert!(
                    store
                        .acquire_pan_temp_copy(pan, account, id, &format!("{account}-{id}"), 103)
                        .unwrap()
                );
            }
        }
        assert!(
            store
                .acquire_pan_temp_copy(pan, "a", "finished", "cast-a", 104)
                .unwrap()
        );
        assert!(
            store
                .acquire_pan_temp_copy(pan, "a", "finished", "cast-a", 104)
                .unwrap()
        );
        assert!(
            store
                .release_pan_temp_copy(pan, "a", "finished", "a-finished", 105)
                .unwrap()
        );
        assert!(
            !store
                .release_pan_temp_copy(pan, "a", "finished", "a-finished", 105)
                .unwrap()
        );
        assert!(
            store
                .list_deletable_pan_temp_copies(pan, "a", 10)
                .unwrap()
                .is_empty()
        );
        assert!(
            store
                .release_pan_temp_copy(pan, "a", "finished", "cast-a", 106)
                .unwrap()
        );
        assert_eq!(
            store.list_deletable_pan_temp_copies(pan, "a", 10).unwrap(),
            ["finished"]
        );
        for (account, id) in [
            ("b", "finished"),
            ("a", "playing"),
            ("a", "unconfirmed"),
            ("a", "user-added"),
        ] {
            assert!(
                store
                    .claim_pan_temp_copy_for_delete(pan, account, id, 107)
                    .unwrap()
                    .is_none()
            );
        }
        assert_eq!(
            store
                .claim_pan_temp_copy_for_delete(pan, "a", "finished", 107)
                .unwrap()
                .as_deref(),
            Some("finished")
        );
        assert!(
            !store
                .acquire_pan_temp_copy(pan, "a", "finished", "late", 108)
                .unwrap()
        );
        assert!(
            store
                .finish_pan_temp_copy_delete(pan, "a", "finished", true)
                .unwrap()
        );
        assert!(
            !store
                .finish_pan_temp_copy_delete(pan, "a", "finished", true)
                .unwrap()
        );
    }
}
