use super::*;
use iris_model::{HttpMethod, HttpResponse, MemorySecureStore};
use iris_net::{MockHttpFetcher, MockRoute};
use std::fs;

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    let result: Value = serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
    assert_eq!(result["ok"], true, "{method}: {result}");
    result["data"].clone()
}

#[tokio::test]
async fn concurrent_host_writes_create_one_account_and_broadcast_only_changes() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut events = core.subscribe_events();
    let host = core.pan.runtime_host(core.events.clone()).pan.unwrap();
    let pan = PanId::P139;
    assert!(host.get_pan_creds(pan).is_none());
    std::thread::scope(|scope| {
        for (key, value) in [("device", r#"{"a":1}"#), ("session", r#"{"b":2}"#), ("cookie", "test")] {
            let host = host.clone();
            scope.spawn(move || assert!(host.save_pan_creds(pan, [(key.into(), value.into())].into()).unwrap()));
        }
    });
    assert!(
        !host
            .save_pan_creds(pan, [("session".into(), " ".into())].into())
            .unwrap()
    );
    let map = host.all_pan_creds();
    assert!(!map.contains_key("139"));
    assert_eq!(map["p139"].len(), 3);
    assert_eq!(map["p139"]["session"], r#"{"b":2}"#);
    assert_eq!(core.pan.engine.credentials().load(pan).unwrap().credential_revision, 3);
    for _ in 0..3 {
        let event: Value = serde_json::from_str(&events.try_recv().unwrap()).unwrap();
        assert_eq!(
            event,
            json!({"kind":"pan_auth_changed","panId":"139","sourcePanId":"p139"})
        );
    }
    assert!(events.try_recv().is_err());
}

#[tokio::test]
async fn native_password_sms_and_fallbacks() {
    let dir = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    http.add_route(MockRoute::new(
        HttpMethod::Post,
        "/api/user/sign_in",
        HttpResponse::new(200, r#"{"code":200,"data":{"token":"test-token"}}"#),
    ));
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        "/b/api/user/info",
        HttpResponse::new(200, r#"{"code":200,"data":{"Nickname":"sample"}}"#),
    ));
    let core = IrisCore::open_in_memory(dir.path().into(), Arc::new(MemorySecureStore::default()), http).unwrap();
    let mut events = core.subscribe_events();
    let login = rpc(
        &core,
        "pan.login_password",
        json!({"panId":"p123","passport":"test","password":"secret"}),
    )
    .await;
    assert_eq!(login["account"]["panId"], "123");
    assert_eq!(
        core.pan.engine.credentials().load(PanId::P123).unwrap().fields["cookie"],
        "test-token"
    );
    assert!(events.try_recv().unwrap().contains("pan_auth_changed"));
    let verified = rpc(&core, "pan.verify", json!({"panId":"pan123"})).await;
    assert_eq!(verified["sourceDelegated"], false);
    assert_eq!(verified["account"]["label"], "sample");
    rpc(&core, "pan.delete_creds", json!({"panId":"123"})).await;
    assert!(events.try_recv().unwrap().contains("p123"));
    for id in ["thunder", "p139"] {
        for method in ["pan.sms_send", "pan.sms_verify"] {
            let params = json!({"panId":id,"phone":"13800000000","code":"123456"});
            let result: Value = serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
            assert_eq!(result["error"]["code"], "INVALID_INPUT", "{result}");
            assert!(result["error"]["message"].as_str().unwrap().contains("短信"));
        }
    }
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    core.pan
        .engine
        .credentials()
        .merge_non_empty(PanId::Quark, &[("cookie".into(), "fixture-cookie".into())].into())
        .unwrap();
    assert_eq!(
        rpc(&core, "pan.verify_account", json!({"panId":"quark"})).await["sourceDelegated"],
        false
    );
    assert_eq!(
        rpc(&core, "pan.cleanup_temp_copies", json!({"panId":"p139"})).await["sourceDelegated"],
        false
    );
}

const BUNDLE: &str = r#"let sites;
globalThis.__IRIS_SOURCES__={
 init(raw){sites=JSON.parse(raw).sites}, getSites(){return sites}, search(){return {list:[]}},
 getCapabilities(){return {pans:[{panId:"p123",fields:[{key:"cookie",label:"Token",type:"text",required:true}],supportsCleanup:true,supportsSubs:true,tempDirDefault:"test",proxyTokenDefaultTtlSec:240}]}},
 verifyPanCreds(id,creds){return {ok:id==="p123" && creds.cookie==="test"}},
 cleanupPanTemp(id,creds){return {deletedCount:id==="p123" && creds.cookie==="test"?3:0}},
 detail(site,ids,creds,opt){
   if(!opt || opt.sharePassword!=="open")return {error_code:"SHARE_PASSWORD_REQUIRED",pan:"p123"};
   return {pan:"p123",truncated:true,notes:"note",list:[{vod_id:ids[0],vod_name:"title",vod_pic_landscape:"wide",vod_pic_hd:"hd",vod_play_from:"f",vod_play_url:"ep$token"}]}
 },
 play(site,flag,token,creds,opt){
   if(!opt)return {error_code:"SHARE_PASSWORD_REQUIRED",pan:"p123"};
   if(opt.sharePassword==="open")return {parse:1,url:"https://sample.invalid/watch",header:{"X-Test":"yes"}};
   return {parse:0,url:"https://sample.invalid/movie",format:"mp4",needsProxy:true,streams:[{quality:"hd",label:"HD",url:"https://sample.invalid/movie",format:"mp4"}]}
 }
};"#;

async fn installed(dir: &std::path::Path) -> (IrisCore, Value) {
    let core = IrisCore::open_in_memory(
        dir.join("cache"),
        Arc::new(MemorySecureStore::default()),
        Arc::new(MockHttpFetcher::new()),
    )
    .unwrap();
    let mut fixture = iris_source_pack::fixture_pack::FixturePack::default();
    let root = dir.join("fixture");
    let version = root.join("2026.12.1");
    fs::create_dir_all(&version).unwrap();
    fixture.manifest.bundle.sha256 = "a1ab767191c33900b0fcf2db0e2e0e005f0b824343b0d03ce38ccd328c225a09".into();
    fixture.manifest.bundle.size = BUNDLE.len() as u64;
    fs::write(version.join("bundle.js"), BUNDLE).unwrap();
    fs::write(version.join("sites.json"), fixture.sites).unwrap();
    fs::write(
        root.join("manifest.json"),
        serde_json::to_vec(&fixture.manifest).unwrap(),
    )
    .unwrap();
    let data = rpc(&core, "sources.import_local", json!({"path":root,"activate":true})).await;
    (
        core,
        json!({"configId":data["pack"]["configId"],"siteKey":"sample","itemId":"1"}),
    )
}

#[tokio::test]
async fn dynamic_capabilities_and_provider_delegation() {
    let dir = tempfile::tempdir().unwrap();
    let (core, _) = installed(dir.path()).await;
    core.pan
        .engine
        .credentials()
        .merge_non_empty(PanId::P123, &[("cookie".into(), "test".into())].into())
        .unwrap();
    for (method, key) in [("pan.capabilities", "capabilities"), ("pan.accounts", "accounts")] {
        let data = rpc(&core, method, json!({})).await;
        let items = data[key].as_array().unwrap();
        assert_eq!(items.len(), 10);
        for pan in ALL_PANS {
            let item = items.iter().find(|item| item["panId"] == pan.as_str()).unwrap();
            assert_eq!(item["sourcePanId"], pan.source_pan_id());
            if key == "capabilities" && pan == PanId::P123 {
                assert!(item["nativeLoginMethods"].is_array());
                assert_eq!(item["fields"][0]["label"], "Token");
                assert_eq!(item["supportsSubs"], true);
                assert_eq!(item["proxyTokenDefaultTtlSec"], 240);
            }
        }
    }
    let params = json!({"panId":"123"});
    let verify = rpc(&core, "pan.verify_account", params.clone()).await;
    assert_eq!(verify["sourceDelegated"], true);
    assert!(verify["account"]["verifiedAtMs"].is_number());
    let cleanup = rpc(&core, "pan.cleanup_temp_copies", params).await;
    assert_eq!(cleanup["sourceDelegated"], true);
    assert_eq!(cleanup["deletedCount"], 3);
}

#[tokio::test]
async fn password_retries_sniff_and_media_metadata() {
    let dir = tempfile::tempdir().unwrap();
    let (core, key) = installed(dir.path()).await;
    let first = rpc(&core, "source_pack.site_detail", json!({"mediaKey":key})).await;
    assert_eq!(first["sharePasswordRequirement"]["action"], "detail");
    assert_eq!(first["sharePasswordRequirement"]["pan"], "p123");
    let data = rpc(
        &core,
        "source_pack.site_detail",
        json!({"mediaKey":key,"sharePassword":"open"}),
    )
    .await;
    let detail = &data["detail"];
    assert_eq!(detail["truncated"], true);
    assert_eq!(detail["notes"], "note");
    assert_eq!(detail["card"]["vodPicLandscape"], "wide");
    assert_eq!(detail["card"]["vodPicHd"], "hd");
    let mut target = json!({"mediaKey":key,"lineKey":"f","lineName":"f","episodeName":"ep",
        "episodeKey":detail["lines"][0]["episodes"][0]["key"],"episodeToken":"token","title":"title"});
    let first = rpc(&core, "playback.select", json!({"target":target})).await;
    assert_eq!(first["sharePasswordRequirement"]["action"], "play");
    assert_eq!(first["sharePasswordRequirement"]["episodeToken"], "token");
    let sniff = rpc(
        &core,
        "playback.select",
        json!({"target":target,"sharePassword":"open"}),
    )
    .await;
    assert_eq!(sniff["needsSniff"], true);
    assert_eq!(sniff["sniffUrl"], "https://sample.invalid/watch");
    assert_eq!(sniff["headers"]["X-Test"], "yes");
    assert!(sniff["loadToken"].is_string());
    let resolved = rpc(&core,"playback.engine_event",json!({
        "type":"resolved","requestId":sniff["state"]["requestId"],"loadToken":sniff["loadToken"]
    })).await;
    assert_ne!(resolved["state"]["phase"], sniff["state"]["phase"]);
    target["sharePassword"] = json!("media");
    let media = rpc(&core, "source_pack.resolve_episode", target).await;
    assert_eq!(media["streams"][0]["quality"], "hd");
    assert_eq!(media["playRequest"]["format"], "mp4");
    assert_eq!(media["needsProxy"], true);
}

#[test]
fn direct_never_prompts_for_auth_and_quota_is_preserved() {
    let raw = json!({"pan":"direct","error_code":"PAN_AUTH_REQUIRED","message":"夸克"});
    assert!(crate::pan_host::auth_outcome(&raw, "quark").is_none());
    let message = "本月存储额度不足，升级VIP可继续接收";
    assert_eq!(
        error_value(IrisError::new(ErrorCode::PanQuotaFull, message))["message"],
        message
    );
}
