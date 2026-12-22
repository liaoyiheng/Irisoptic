use iris_catalog::bangumi::BangumiAnimeFilter;
use iris_model::{IrisError, TmdbDiscoverFilter};
use serde_json::{Map, Value, json};

use crate::field;

pub(super) fn parse_discover_filter(params: &Value) -> Result<TmdbDiscoverFilter, IrisError> {
    let mut object = params.as_object().cloned()
        .ok_or_else(|| IrisError::invalid_input("TMDB filter must be an object"))?;
    let nested = match object.remove("extra") {
        None | Some(Value::Null) => Map::new(),
        Some(Value::Object(extra)) => extra,
        _ => return Err(IrisError::invalid_input("TMDB extra filter must be an object")),
    };
    for (snake, camel) in [("with_genres", "withGenres"), ("without_genres", "withoutGenres"), ("sort_by", "sortBy")] {
        if let Some(value) = object.remove(snake) {
            object.entry(camel).or_insert(value);
        }
    }
    let fields = ["region", "language", "year", "withGenres", "withoutGenres", "sortBy"];
    let mut typed = Map::new();
    for key in fields {
        if let Some(value) = object.remove(key) {
            typed.insert(key.into(), value);
        }
    }
    for key in ["kind", "page"] {
        object.remove(key);
    }
    let extra = object.into_iter().chain(nested).filter_map(|(key, value)| {
        let value = scalar_text(&value)?;
        Some((key, Value::String(value)))
    }).collect();
    typed.insert("extra".into(), Value::Object(extra));
    serde_json::from_value(Value::Object(typed))
        .map_err(|_| IrisError::invalid_input("Invalid TMDB discovery filter"))
}

pub(super) fn parse_bangumi_filter(params: &Value) -> Result<BangumiAnimeFilter, IrisError> {
    let mut object = params.as_object().cloned()
        .ok_or_else(|| IrisError::invalid_input("Bangumi filter must be an object"))?;
    for (alias, field) in [("tags", "tags"), ("rank", "rank"), ("cat", "metaTags"), ("score", "rating"), ("votes", "ratingCount")] {
        if let Some(value) = object.remove(alias).filter(|value| !value.is_null()) {
            object.insert(field.into(), json!(conditions(value)?));
        }
    }
    let mut filter: BangumiAnimeFilter = serde_json::from_value(Value::Object(object))
        .map_err(|_| IrisError::invalid_input("Invalid Bangumi anime filter"))?;
    let year = field::<Option<u16>>(params, "year")?;
    let month = field::<Option<u8>>(params, "month")?;
    let quarter = field::<Option<u8>>(params, "quarter")?;
    match (year, month, quarter) {
        (None, None, None) => (),
        (Some(year), None, Some(quarter)) => {
            let seasonal = BangumiAnimeFilter::quarter(year, quarter)?;
            filter.air_date.extend(seasonal.air_date);
            if filter.sort.is_empty() {
                filter.sort = seasonal.sort;
            }
        }
        (Some(year @ 1..=9998), Some(month @ 1..=12), None) => {
            let (next_year, next_month) = if month == 12 { (year + 1, 1) } else { (year, month + 1) };
            filter.air_date.extend([format!(">={year:04}-{month:02}-01"), format!("<{next_year:04}-{next_month:02}-01")]);
        }
        (Some(year @ 1..=9998), None, None) => {
            filter.air_date.extend([format!(">={year:04}-01-01"), format!("<{:04}-01-01", year + 1)]);
        }
        _ => return Err(IrisError::invalid_input("Invalid Bangumi date filter")),
    }
    Ok(filter)
}

fn conditions(value: Value) -> Result<Vec<String>, IrisError> {
    let values = match value {
        Value::Array(values) => values,
        value => vec![value],
    };
    values.iter().map(|value| {
        scalar_text(value).ok_or_else(|| IrisError::invalid_input("Invalid filter condition"))
    }).collect()
}

fn scalar_text(value: &Value) -> Option<String> {
    match value {
        Value::String(value) => Some(value.clone()),
        Value::Bool(_) | Value::Number(_) => Some(value.to_string()),
        _ => None,
    }
}
