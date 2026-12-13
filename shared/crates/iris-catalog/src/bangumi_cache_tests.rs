use super::*;

#[test]
fn repeated_disk_writes_replace_value_without_leaving_temp_files() {
    let dir = tempfile::tempdir().unwrap();
    let name = "calendar.json";
    let hash = [1; 32];
    write_disk(dir.path(), name, hash, &1_u32).unwrap();
    write_disk(dir.path(), name, hash, &2_u32).unwrap();
    let (value, _) = read_disk::<u32>(dir.path(), name, hash, DISK_PAGE_TTL).unwrap();
    assert_eq!(value, 2);
    assert_eq!(directory_entries(dir.path()).count(), 1);
}

#[test]
fn remove_disk_cache_drops_stale_entries_and_preserves_current_config() {
    let dir = tempfile::tempdir().unwrap();
    let old_hash = [1; 32];
    let new_hash = [2; 32];
    write_disk(dir.path(), "calendar.json", old_hash, &10_u32).unwrap();
    write_disk(dir.path(), "browse_rank.json", new_hash, &20_u32).unwrap();
    remove_disk_cache(dir.path(), Some(new_hash));
    assert!(read_disk::<u32>(dir.path(), "calendar.json", old_hash, DISK_PAGE_TTL).is_none());
    let (kept, _) =
        read_disk::<u32>(dir.path(), "browse_rank.json", new_hash, DISK_PAGE_TTL).unwrap();
    assert_eq!(kept, 20);
    remove_disk_cache(dir.path(), None);
    assert_eq!(directory_entries(dir.path()).count(), 0);
}
