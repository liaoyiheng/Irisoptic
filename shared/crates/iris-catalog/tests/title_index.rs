use iris_catalog::CatalogPreviewFixtures;
use iris_catalog::bangumi_archive::{diff, read_titles};
use iris_catalog::title_index::{
    IndexedTitle, NORMALIZER_VERSION, SCHEMA_VERSION, SearchMode, TitleChanges, TitleIndex,
    TitleSnapshot,
};
use iris_model::{CatalogKey, CatalogKind, CatalogProvider, ErrorCode};
use sha2::{Digest, Sha256};

fn title(
    provider: CatalogProvider,
    kind: CatalogKind,
    id: &str,
    localized: Option<&str>,
    original: Option<&str>,
    aliases: &[&str],
) -> IndexedTitle {
    IndexedTitle {
        key: CatalogKey::new(provider, kind, id).unwrap(),
        title_cn: localized.map(str::to_owned),
        original_title: original.map(str::to_owned),
        year: Some(2026),
        aliases: aliases.iter().map(|s| s.to_string()).collect(),
    }
}

#[test]
fn suggestions_preserve_input_and_support_pinyin_native_prefixes_and_compatibility_folding() {
    let index = TitleIndex::in_memory().unwrap();
    let raw = " 无结果／候选　";
    let cold = index.suggest(SearchMode::Sources, raw, 10).unwrap();
    assert_eq!(cold.raw_query, raw);
    assert!(cold.items.is_empty());
    let tmdb = CatalogProvider::Tmdb;
    let bangumi = CatalogProvider::Bangumi;
    let star = title(
        tmdb,
        CatalogKind::Movie,
        "42",
        Some("星空旅行"),
        Some("Star Journey"),
        &["星旅"],
    );
    let cq = title(tmdb, CatalogKind::Tv, "42", Some("重庆间奏曲"), None, &[]);
    let bare = title(tmdb, CatalogKind::Movie, "99", None, None, &[]);
    let japanese = title(
        bangumi,
        CatalogKind::Subject,
        "42",
        None,
        Some("葬送のフリーレン"),
        &[],
    );
    let korean = title(
        bangumi,
        CatalogKind::Subject,
        "77",
        Some("　"),
        Some("다크"),
        &[],
    );
    let latin = title(
        bangumi,
        CatalogKind::Subject,
        "78",
        None,
        Some("Straße – Café ﬃ"),
        &[],
    );
    let greek = title(bangumi, CatalogKind::Subject, "79", None, Some("ᾎσμα"), &[]);
    index
        .apply_changes(
            tmdb,
            &TitleChanges {
                upsert: vec![star.clone(), cq.clone(), bare],
                delete: vec![],
            },
        )
        .unwrap();
    index
        .apply_changes(
            bangumi,
            &TitleChanges {
                upsert: vec![
                    japanese.clone(),
                    korean.clone(),
                    latin.clone(),
                    greek.clone(),
                ],
                delete: vec![],
            },
        )
        .unwrap();
    for (input, expected) in [
        ("星空旅行", &star),
        ("星旅", &star),
        ("Star Journey", &star),
        ("xklx", &star),
        ("xingkonglv", &star),
        ("ＳＴＡＲ　ＪＯＵＲＮＥＹ", &star),
        ("重庆间奏曲", &cq),
        ("chongqing", &cq),
        ("cq", &cq),
        ("葬送のフリー", &japanese),
        ("다", &korean),
        ("STRASSE / CAFE\u{301} FFI", &latin),
        ("Α\u{345}\u{313}\u{342}σμα", &greek),
    ] {
        let result = index.suggest(SearchMode::Sources, input, 10).unwrap();
        assert_eq!(result.raw_query, input);
        assert_eq!(
            result.items.first().map(|item| &item.key),
            Some(&expected.key),
            "{input}"
        );
        assert_eq!(
            result.items[0].title,
            expected
                .title_cn
                .as_deref()
                .filter(|title| !title.trim().is_empty())
                .or(expected.original_title.as_deref())
                .unwrap()
        );
    }
    for (mode, input) in [
        (SearchMode::Tmdb, "99"),
        (SearchMode::Tmdb, "葬送"),
        (SearchMode::Bangumi, "星空"),
    ] {
        assert!(index.suggest(mode, input, 10).unwrap().items.is_empty());
    }
}

#[test]
fn title_exact_and_prefix_precede_alias_and_romanization() {
    let index = TitleIndex::in_memory().unwrap();
    let provider = CatalogProvider::Tmdb;
    let work = |id, localized, aliases| {
        title(
            provider,
            CatalogKind::Movie,
            id,
            Some(localized),
            None,
            aliases,
        )
    };
    let exact = work("9", "cong", &["cong2"]);
    let prefix = work("8", "congress", &["cong3"]);
    let alias = work("7", "其他", &["cong alias 1", "cong alias 2"]);
    let pinyin = work("6", "丛林", &[]);
    index
        .apply_changes(
            provider,
            &TitleChanges {
                upsert: vec![pinyin, alias, prefix, exact],
                delete: vec![],
            },
        )
        .unwrap();
    let items = index.suggest(SearchMode::Sources, "cong", 4).unwrap().items;
    assert_eq!(
        items
            .iter()
            .map(|item| item.key.id.as_str())
            .collect::<Vec<_>>(),
        ["9", "8", "7", "6"]
    );
    assert_eq!(items[2].matched_title, "cong alias 1");
}

#[test]
fn archive_diff_removes_hidden_and_deleted_rows_and_updates_aliases() {
    let previous = read_titles(
        r#"
{"id":1,"type":2,"nsfw":false,"name":"A","name_cn":"旧片名","date":"2002-01-01"}
{"id":2,"type":2,"nsfw":false,"name":"B"}
{"id":3,"type":2,"nsfw":false,"name":"C"}
"#
        .as_bytes(),
    )
    .unwrap();
    let current = read_titles(r#"
{"id":1,"type":2,"nsfw":false,"name":"A","name_cn":"新片名","date":"2002-01-01","infobox":"{{Infobox animanga\n|别名={\n[英文|New Journey]\n[新旅]\n}\n|制片=非别名\n}}"}
{"id":2,"type":2,"nsfw":true,"name":"B"}
{"id":4,"type":2,"name":"Unknown privacy"}
{"id":5,"type":1,"nsfw":false,"name":"Novel"}
"#.as_bytes()).unwrap();
    let changes = diff(&previous, &current);
    assert_eq!(changes.upsert.len(), 1);
    assert_eq!(
        changes
            .delete
            .iter()
            .map(|key| key.id.as_str())
            .collect::<Vec<_>>(),
        ["2", "3"]
    );
    assert_eq!(changes.upsert[0].aliases, ["New Journey", "新旅"]);
    assert_eq!(changes.upsert[0].year, Some(2002));
    let provider = CatalogProvider::Bangumi;
    let index = TitleIndex::in_memory().unwrap();
    index
        .apply_changes(provider, &diff(&Default::default(), &previous))
        .unwrap();
    index.apply_changes(provider, &changes).unwrap();
    assert!(
        index
            .suggest(SearchMode::Bangumi, "旧片名", 5)
            .unwrap()
            .items
            .is_empty()
    );
    assert!(
        index
            .suggest(SearchMode::Bangumi, "B", 5)
            .unwrap()
            .items
            .is_empty()
    );
    assert_eq!(
        index
            .suggest(SearchMode::Bangumi, "New J", 5)
            .unwrap()
            .items[0]
            .title,
        "新片名"
    );
    assert!(read_titles("{broken\n".as_bytes()).is_err());
}

fn encoded(snapshot: &TitleSnapshot) -> (Vec<u8>, [u8; 32]) {
    let wire = serde_json::to_vec(snapshot).unwrap();
    let digest = Sha256::digest(&wire).into();
    (wire, digest)
}

#[test]
fn file_snapshot_commit_persists_and_invalid_delta_leaves_previous_version_intact() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("titles.db");
    let index = TitleIndex::open(&path).unwrap();
    let provider = CatalogProvider::Bangumi;
    let original = title(
        provider,
        CatalogKind::Subject,
        "42",
        Some("旧版"),
        None,
        &[],
    );
    let snapshot = TitleSnapshot {
        provider,
        schema_version: SCHEMA_VERSION,
        normalizer_version: NORMALIZER_VERSION,
        from: None,
        to: "v1".into(),
        changes: TitleChanges {
            upsert: vec![original.clone()],
            delete: vec![],
        },
    };
    let (bytes, sha) = encoded(&snapshot);
    index.apply_snapshot(&bytes, &sha).unwrap();
    let replacement = title(
        provider,
        CatalogKind::Subject,
        "43",
        Some("新版"),
        None,
        &[],
    );
    let delta = TitleSnapshot {
        from: Some("bad".into()),
        to: "v2".into(),
        changes: TitleChanges {
            upsert: vec![replacement],
            delete: vec![original.key],
        },
        ..snapshot
    };
    let (bytes, sha) = encoded(&delta);
    for digest in [[0; 32], sha] {
        assert_eq!(
            index.apply_snapshot(&bytes, &digest).unwrap_err().code,
            ErrorCode::PackVerificationFailed
        );
    }
    assert_eq!(index.version(provider).unwrap().as_deref(), Some("v1"));
    assert_eq!(
        index
            .suggest(SearchMode::Bangumi, "旧", 5)
            .unwrap()
            .items
            .len(),
        1
    );
    let (bytes, sha) = encoded(&TitleSnapshot {
        from: Some("v1".into()),
        ..delta
    });
    index.apply_snapshot(&bytes, &sha).unwrap();
    drop(index);
    let index = TitleIndex::open(&path).unwrap();
    assert_eq!(index.version(provider).unwrap().as_deref(), Some("v2"));
    assert!(
        index
            .suggest(SearchMode::Bangumi, "旧", 5)
            .unwrap()
            .items
            .is_empty()
    );
    assert_eq!(
        index
            .suggest(SearchMode::Bangumi, "新", 5)
            .unwrap()
            .items
            .len(),
        1
    );
}

#[test]
fn preview_models_show_independent_availability_and_source_search_fields() {
    let fixture = CatalogPreviewFixtures::default();
    assert_eq!(
        fixture.without_tmdb_credentials.code,
        ErrorCode::NotConfigured
    );
    assert!(!fixture.bangumi_success.items.is_empty());
    assert!(fixture.tmdb_empty.items.is_empty());
    assert!(!fixture.partial_detail.relation_errors.is_empty());
    let source = serde_json::to_value(fixture.source_search).unwrap();
    assert_eq!(source["term"], "星空旅行");
    assert_eq!(source["altTerm"], "Star Journey");
    assert_eq!(source["catalogKey"]["kind"], "movie");
    assert_eq!(source["scope"], "sources");
}
