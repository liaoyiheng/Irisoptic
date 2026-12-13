use super::*;

#[tokio::test]
async fn pan_auth_error_without_builtin_pan_returns_failure_with_message() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().to_path_buf()).unwrap();
    let target: VodTarget = serde_json::from_value(json!({
        "mediaKey": {"configId": "cfg", "siteKey": "site", "itemId": "1"},
        "title": "t",
        "lineKey": "l",
        "lineName": "l",
        "episodeKey": "e",
        "episodeName": "e",
        "episodeToken": "tok",
        "historyScope": "drama"
    }))
    .unwrap();
    let res = core
        .pan_play_outcome(
            json!({"kind":"error","error_code":"PAN_AUTH_REQUIRED","message":"未配置光鸭网盘凭据"}),
            &target,
            0,
        )
        .await
        .unwrap();
    assert_eq!(res["outcome"], "failure");
    assert_eq!(res["error"]["code"], "PAN_AUTH_REQUIRED");
    assert_eq!(res["error"]["message"], "未配置光鸭网盘凭据");
}
