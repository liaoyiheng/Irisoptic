use super::*;

pub(super) const MOVIE_SHELVES: [TmdbShelfKind; 5] = [
    TmdbShelfKind::MoviePopular,
    TmdbShelfKind::MovieNowPlaying,
    TmdbShelfKind::MovieUpcoming,
    TmdbShelfKind::MovieTopRated,
    TmdbShelfKind::MovieTrending,
];
pub(super) const TV_SHELVES: [TmdbShelfKind; 5] = [
    TmdbShelfKind::TvPopular,
    TmdbShelfKind::TvAiringToday,
    TmdbShelfKind::TvOnTheAir,
    TmdbShelfKind::TvTopRated,
    TmdbShelfKind::TvTrending,
];

pub(super) fn preview_shelf(
    fixture: &crate::CatalogPreviewFixtures,
    shelf: TmdbShelfKind,
    page: u32,
) -> TmdbShelf {
    let kind = if MOVIE_SHELVES.contains(&shelf) {
        CatalogKind::Movie
    } else {
        CatalogKind::Tv
    };
    let items = fixture
        .tmdb_success
        .items
        .iter()
        .filter(|item| page == 1 && item.key.kind == kind)
        .cloned()
        .collect();
    TmdbShelf {
        id: shelf.id().into(),
        title: shelf.title().into(),
        kind,
        items,
        total_pages: 1,
    }
}

pub(super) fn preview_tmdb_person(
    fixture: &crate::CatalogPreviewFixtures,
    id: u64,
) -> Result<Value, IrisError> {
    let id_text = id.to_string();
    let (detail, person) = fixture
        .tmdb_details
        .iter()
        .find_map(|detail| {
            let person = detail
                .person
                .as_ref()
                .filter(|person| person.key.id == id_text)?;
            Some((detail, person))
        })
        .ok_or_else(missing_preview_detail)?;
    Ok(json!({
        "id": id, "name": person.name, "biography": person.biography, "profileUrl": person.image_url,
        "profiles": [], "alsoKnownAs": [], "knownFor": detail.appearances,
        "knownForFromCredits": true, "creditsByRole": {},
    }))
}
