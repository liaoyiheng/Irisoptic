use super::*;
use disk::directory_entries;
use iris_model::CancellationToken;

#[tokio::test]
async fn repeated_disk_writes_replace_value_without_leaving_temp_files() {
    let dir = tempfile::tempdir().unwrap();
    let name = "calendar.json";
    let hash = [1; 32];
    disk::write(
        dir.path().to_owned(),
        name.into(),
        hash,
        1_u32,
        CancellationToken::new(),
    )
    .await
    .unwrap();
    disk::write(
        dir.path().to_owned(),
        name.into(),
        hash,
        2_u32,
        CancellationToken::new(),
    )
    .await
    .unwrap();
    let (value, _) = disk::read::<u32>(dir.path(), name, hash, DISK_PAGE_TTL)
        .await
        .unwrap();
    assert_eq!(value, 2);
    assert_eq!(directory_entries(dir.path()).count(), 1);
}

#[tokio::test]
async fn remove_disk_cache_drops_stale_entries_and_preserves_current_config() {
    let dir = tempfile::tempdir().unwrap();
    let old_hash = [1; 32];
    let new_hash = [2; 32];
    disk::write(
        dir.path().to_owned(),
        "calendar.json".into(),
        old_hash,
        10_u32,
        CancellationToken::new(),
    )
    .await
    .unwrap();
    disk::write(
        dir.path().to_owned(),
        "browse_rank.json".into(),
        new_hash,
        20_u32,
        CancellationToken::new(),
    )
    .await
    .unwrap();
    remove_disk_cache(dir.path(), Some(new_hash));
    assert!(
        disk::read::<u32>(dir.path(), "calendar.json", old_hash, DISK_PAGE_TTL)
            .await
            .is_none()
    );
    let (kept, _) = disk::read::<u32>(dir.path(), "browse_rank.json", new_hash, DISK_PAGE_TTL)
        .await
        .unwrap();
    assert_eq!(kept, 20);
    remove_disk_cache(dir.path(), None);
    assert_eq!(directory_entries(dir.path()).count(), 0);
}

#[tokio::test]
async fn cancelled_disk_write_cannot_replace_the_current_snapshot() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("pages");
    let name = "calendar.json";
    let hash = [3; 32];
    disk::write(
        path.clone(),
        name.into(),
        hash,
        7_u32,
        CancellationToken::new(),
    )
    .await
    .unwrap();
    let cancelled = CancellationToken::new();
    cancelled.cancel();
    assert!(
        disk::write(path.clone(), name.into(), hash, 9_u32, cancelled)
            .await
            .is_none()
    );
    let (value, _) = disk::read::<u32>(&path, name, hash, DISK_PAGE_TTL)
        .await
        .unwrap();
    assert_eq!(value, 7);
}
