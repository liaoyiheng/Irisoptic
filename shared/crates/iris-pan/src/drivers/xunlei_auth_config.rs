const PEER_ID: &str = "00000000000000000000000000000000";
pub(crate) const CHALLENGE: &str =
    "迅雷需要人机验证，请在官方客户端完成验证后重试或粘贴 thunderCfg JSON";

impl AuthInner {
    fn from_fields(fields: &BTreeMap<String, String>) -> Result<Self, PanError> {
        let config = match cred_str(fields, &["thunderCfg"]) {
            Some(raw) => serde_json::from_str::<Value>(raw)
                .ok()
                .filter(Value::is_object)
                .ok_or_else(|| PanError::AuthRequired {
                    pan: PAN_ID.into(),
                    message: "thunderCfg 必须是 JSON 对象".into(),
                })?,
            None => json!({}),
        };
        let get = |key: &str, alias: &str| {
            val_str(config.get(key))
                .or_else(|| cred_str(fields, &[key, alias]))
                .map(str::to_owned)
        };
        let username = cred_str(fields, &["username", "account"]).map(str::to_owned);
        let password = fields
            .get("password")
            .filter(|p| !p.trim().is_empty())
            .cloned();
        let refresh_token = get("refreshToken", "refresh_token");
        let access_token = get("accessToken", "access_token")
            .or_else(|| cred_str(fields, &["token"]).map(str::to_owned));
        let cookie = cred_str(fields, &["cookie"]).map(str::to_owned);
        let has_password = username.is_some() && password.is_some();
        let seed = username
            .as_deref()
            .filter(|_| has_password)
            .or(refresh_token.as_deref())
            .or(access_token.as_deref())
            .or(cookie.as_deref())
            .ok_or_else(|| PanError::AuthRequired {
                pan: PAN_ID.into(),
                message: "请先登录迅雷或填写 thunderCfg".into(),
            })?;
        let device_id = get("deviceId", "device_id").unwrap_or_else(|| derive_device_id(seed));
        let package =
            get("authPackage", "auth_package").unwrap_or_else(|| BROWSER_PACKAGE_NAME.into());
        let device_sign = get("deviceSign", "device_sign")
            .unwrap_or_else(|| generate_device_sign(&device_id, &package));
        let client_id = get("authClientId", "client_id").unwrap_or_else(|| {
            if has_password && refresh_token.is_none() && access_token.is_none() {
                BROWSER_CLIENT_ID.into()
            } else {
                WEB_CLIENT_ID.into()
            }
        });
        let expiry = config["expireTime"]
            .as_u64()
            .or_else(|| get("expireTime", "expire_time")?.parse().ok());
        Ok(Self {
            token_type: get("tokenType", "token_type").unwrap_or_else(|| "Bearer".into()),
            peer_id: get("peerId", "peer_id").unwrap_or_else(|| PEER_ID.into()),
            version: get("authVersion", "auth_version")
                .unwrap_or_else(|| BROWSER_CLIENT_VERSION.into()),
            user_id: get("userId", "user_id")
                .or_else(|| config["userId"].as_u64().map(|id| id.to_string())),
            captcha_token: get("captchaToken", "captcha_token"),
            expiry,
            device_sign,
            package,
            device_id,
            client_id,
            access_token,
            refresh_token,
            cookie,
            username,
            password,
            nickname: None,
            refreshed: false,
            captcha_changed: false,
            config,
        })
    }

    fn expiring(&self) -> bool {
        self.expiry.is_some_and(|t| {
            let millis = if t < 10_000_000_000 { t * 1000 } else { t };
            millis as u128 <= now_millis() + 300_000
        })
    }

    fn serialized(&self) -> String {
        let mut config = self.config.clone();
        let fields = json!({
            "deviceId":self.device_id,"deviceSign":self.device_sign,"peerId":self.peer_id,
            "accessToken":self.access_token,"refreshToken":self.refresh_token,"tokenType":self.token_type,
            "userId":self.user_id,"expireTime":self.expiry,"captchaToken":self.captcha_token,
            "authVersion":self.version,"authPackage":self.package,"authClientId":self.client_id
        });
        config
            .as_object_mut()
            .unwrap()
            .extend(fields.as_object().unwrap().clone());
        config.to_string()
    }
}

fn user_id(json: &Value, key: &str) -> Option<String> {
    val_str(json.get(key))
        .map(str::to_owned)
        .or_else(|| json[key].as_u64().map(|n| n.to_string()))
}

#[test]
fn config_precedence_and_round_trip() {
    let fields=BTreeMap::from([
        ("thunderCfg".into(),json!({"accessToken":"nested","userId":42,"peerId":"peer","mobile":"retained","deviceId":"d","authVersion":"v","authPackage":"pkg","authClientId":"cid","expireTime":1}).to_string()),
        ("accessToken".into(),"flat".into()),("tokenType".into(),"custom".into()),
        ("refreshToken".into(),"rt".into()),("refresh_token".into(),"old".into()),
    ]);
    let mut auth = AuthInner::from_fields(&fields).unwrap();
    assert_eq!(auth.access_token.as_deref(), Some("nested"));
    assert_eq!(auth.refresh_token.as_deref(), Some("rt"));
    assert!(auth.expiring());
    auth.access_token = Some("new".into());
    let data: Value = serde_json::from_str(&auth.serialized()).unwrap();
    for (key, value) in [
        ("accessToken", "new"),
        ("mobile", "retained"),
        ("userId", "42"),
        ("peerId", "peer"),
        ("authPackage", "pkg"),
        ("authVersion", "v"),
        ("authClientId", "cid"),
        ("tokenType", "custom"),
    ] {
        assert_eq!(data[key], value);
    }
}
