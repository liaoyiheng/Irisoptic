use super::*;

#[tokio::test]
async fn bilibili_signed_in_default_uses_account_cookie() {
    let secure = Arc::new(MemorySecureStore::default());
    secure.set("live:bilibili", "cookie", "SESSDATA=fixture").unwrap();
    let live = LiveService::with_douyu_playback(
        Arc::new(Directory::new(false)),
        secure,
        Arc::new(FakeClock::default()),
        host(),
        Some(Arc::new(ScriptedDouyu)),
    );
    let cancel = CancellationToken::new();
    let key = room(LivePlatform::Bilibili, "12");
    for quality in [None, Some("0")] {
        let outcome = live.resolve_streams(&key, quality, &cancel).await.unwrap();
        assert!(outcome.quality_error.is_none());
        assert_eq!(outcome.streams.len(), 2);
        assert!(outcome.streams.iter().all(|stream| stream.quality_id == "400"));
        assert_eq!(
            outcome.room.detail.room.anchor_avatar_url.as_deref(),
            Some("https://img.example.org/bili-profile.jpg"),
        );
    }
    let douyu = live.resolve_streams(&room(LivePlatform::Douyu, "42"), None, &cancel).await.unwrap();
    assert_eq!(
        douyu.room.detail.room.anchor_avatar_url.as_deref(),
        Some("https://img.example.org/douyu-profile.jpg"),
    );
}

#[test]
fn blocklist_matches_case_insensitively_and_removes_queued_items() {
    let manager = LiveDanmakuManager::default();
    let session = manager.enter_room(room(LivePlatform::Bilibili, "1"));
    assert!(manager.accept(&session, message("   first SPAM message  ")));
    assert!(manager.accept(&session, message("cheers")));
    manager.set_blocked_words(["  SpAm  ".into(), " ".into()]);
    assert!(!manager.accept(&session, message("another spam message")));
    assert_eq!(manager.drain(&session), vec![message("cheers")]);
    manager.set_blocked_words([]);
    assert!(manager.accept(&session, message("spam becomes visible")));
}
