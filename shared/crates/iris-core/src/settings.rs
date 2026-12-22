use iris_model::IrisError;
use serde_json::Value;

pub(crate) fn setting_default(key: &str) -> Option<String> {
    match key {
        "glassTransparency" => Some("0.5".into()),
        "catalogPreferences" => Some(r#"{"language":"zh-CN","region":"CN","certification":"","includeAdult":false}"#.into()),
        "liveDanmakuBlocklist" => Some("[]".into()),
        _ => None,
    }
}

pub(crate) fn normalize_setting(key: &str, value: String) -> Result<String, IrisError> {
    match key {
        "glassTransparency" => {
            let number: f64 = value.parse().map_err(|_| IrisError::invalid_input("glassTransparency must be a number"))?;
            if !number.is_finite() { return Err(IrisError::invalid_input("glassTransparency must be finite")); }
            Ok(number.clamp(0.0, 1.0).to_string())
        }
        "catalogPreferences" => {
            let parsed: Value = serde_json::from_str(&value).map_err(|_| IrisError::invalid_input("catalogPreferences must be JSON"))?;
            if !parsed.is_object()
                || !parsed.get("includeAdult").is_some_and(Value::is_boolean)
                || !["language", "region", "certification"].iter().all(|key| parsed.get(*key).is_some_and(Value::is_string))
            {
                return Err(IrisError::invalid_input("Invalid catalogPreferences"));
            }
            serde_json::to_string(&parsed).map_err(|_| IrisError::new(iris_model::ErrorCode::Internal, "Cannot encode settings"))
        }
        "liveDanmakuBlocklist" => {
            let items: Vec<String> = serde_json::from_str(&value).map_err(|_| IrisError::invalid_input("liveDanmakuBlocklist must be a string array"))?;
            serde_json::to_string(&items).map_err(|_| IrisError::new(iris_model::ErrorCode::Internal, "Cannot encode settings"))
        }
        _ => Ok(value),
    }
}
