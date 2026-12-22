impl XunleiAuth<'_> {
    async fn init_login_captcha(
        &self,
        username: &str,
        device_id: &str,
    ) -> Result<String, PanError> {
        let meta = if username.contains('@') {
            json!({ "email": username })
        } else if username.len() >= 11 && username.chars().all(|c| c.is_ascii_digit() || c == '+') {
            json!({ "phone_number": username })
        } else {
            json!({ "username": username })
        };
        let body = json!({
            "action": "POST:/v1/auth/signin/token",
            "captcha_token": "",
            "client_id": BROWSER_CLIENT_ID,
            "device_id": device_id,
            "meta": meta,
            "redirect_uri": "xlaccsdk01://xunlei.com/callback?state=harbor",
        });
        self.request_captcha_token(BROWSER_CLIENT_ID, device_id, body)
            .await
    }

    async fn refresh_drive_captcha(&self, method: &str, url: &str) -> Result<(), PanError> {
        let (cid, dev_id, uid, prev_cap, version, package) = {
            let g = self.inner.lock().await;
            (
                g.client_id.clone(),
                g.device_id.clone(),
                g.user_id.clone().unwrap_or_default(),
                g.captcha_token.clone().unwrap_or_default(),
                g.version.clone(),
                g.package.clone(),
            )
        };
        let action = build_captcha_action(method, url);
        let (ts, sign) = get_captcha_sign(&cid, &version, &package, &dev_id, now_millis());
        let body = json!({
            "action": action,
            "captcha_token": prev_cap,
            "client_id": cid,
            "device_id": dev_id,
            "meta": {
                "client_version": version,
                "package_name": package,
                "user_id": uid,
                "timestamp": ts,
                "captcha_sign": sign,
            },
            "redirect_uri": "xlaccsdk01://xunlei.com/callback?state=harbor",
        });
        let tok = self.request_captcha_token(&cid, &dev_id, body).await?;
        let mut g = self.inner.lock().await;
        g.captcha_token = Some(tok);
        g.captcha_changed = true;
        Ok(())
    }

    async fn request_captcha_token(
        &self,
        client_id: &str,
        device_id: &str,
        body: Value,
    ) -> Result<String, PanError> {
        let headers = vec![
            hdr("User-Agent", CHROME_UA),
            hdr("Content-Type", "application/json"),
            hdr("Accept", "application/json;charset=UTF-8"),
            hdr("x-device-id", device_id),
            hdr("x-client-id", client_id),
            hdr(
                "x-client-version",
                val_str(body.pointer("/meta/client_version")).unwrap_or(BROWSER_CLIENT_VERSION),
            ),
        ];
        let (status, _, resp) = http_json_request(
            self.ctx,
            "POST",
            CAPTCHA_INIT_URL,
            headers,
            Some(serde_json::to_vec(&body).unwrap_or_default()),
            PAN_ID,
        )
        .await?;
        if val_str(resp.get("url")).is_some() {
            return Err(PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: CHALLENGE.into(),
            });
        }
        check_xunlei_resp(status, &resp, "获取迅雷验证码令牌失败")?;
        val_str(resp.get("captcha_token"))
            .map(str::to_string)
            .ok_or_else(|| PanError::AuthExpired {
                pan: PAN_ID.into(),
                message: "迅雷未返回 captcha_token".into(),
            })
    }
}
