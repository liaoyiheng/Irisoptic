use super::*;

#[tokio::test]
async fn pan_capabilities_continue_to_list_all_ten_services() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().to_path_buf()).unwrap();
    let reply: serde_json::Value = serde_json::from_str(&core.call_json("pan.capabilities", "{}").await).unwrap();
    assert_eq!(reply["ok"], true, "{reply}");
    let capabilities = reply["data"]["capabilities"].as_array().unwrap();
    assert_eq!(capabilities.len(), 10);
    assert!(capabilities.iter().all(|item| item["operations"].is_array()));
}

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
    for code in ["PAN_AUTH_REQUIRED", "PAN_AUTH_EXPIRED"] {
        let raw = json!({"error_code":code, "message":"请登录夸克"});
        let auth = crate::pan_host::auth_outcome(&raw, "百度").unwrap();
        let reply = core.pan_play_outcome(auth, &target, core.vod_epoch().await).await.unwrap();
        assert_eq!(reply["outcome"], "needsAuth");
        let raw = json!({"error_code":code, "message":"夸克或百度需登录 token=private"});
        let auth = crate::pan_host::auth_outcome(&raw, "夸克").unwrap();
        let reply = core.pan_play_outcome(auth, &target, 0).await.unwrap();
        assert_eq!(reply["error"]["message"], "夸克或百度需登录");
        assert_eq!(reply["error"]["code"], "PAN_AUTH_REQUIRED");
    }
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
