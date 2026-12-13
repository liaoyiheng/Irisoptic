use iris_model::{CancellationToken, HttpFetcher, IrisError, PanId};
use uuid::Uuid;

use super::{QrSession, confirmed, pending};
use super::http::{collect_redirects, format_cookies, integer, json, protocol, referer, request, set_query, text};
use crate::auth::ProviderProgress;

struct CasConfig {
    client_id: &'static str,
    cas: &'static str,
    qr_prefix: &'static str,
    qr_suffix: &'static str,
    home: &'static str,
    config_url: &'static str,
    cookie_domain: &'static str,
}

const QUARK: CasConfig = CasConfig {
    client_id: "532",
    cas: "https://uop.quark.cn",
    qr_prefix: "https://su.quark.cn/4_eMHBJ?token=",
    qr_suffix: "&client_id=532&ssb=weblogin&uc_param_str=&uc_biz_str=S%3Acustom%7COPT%3ASAREA%400%7COPT%3AIMMERSIVE%401%7COPT%3ABACK_BTN_STYLE%400",
    home: "https://pan.quark.cn/",
    config_url: "https://drive-pc.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc&uc_param_str=",
    cookie_domain: "quark.cn",
};

const UC: CasConfig = CasConfig {
    client_id: "381",
    cas: "https://api.open.uc.cn",
    qr_prefix: "https://su.uc.cn/1_n0ZCv?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt&token=",
    qr_suffix: "&client_id=381&uc_biz_str=S%3Acustom%7CC%3Atitlebar_fix",
    home: "https://drive.uc.cn/",
    config_url: "https://pc-api.uc.cn/1/clouddrive/config?pr=UCBrowser&fr=pc&uc_param_str=",
    cookie_domain: "uc.cn",
};

fn config(pan: PanId) -> &'static CasConfig {
    match pan {
        PanId::Quark => &QUARK,
        PanId::Uc => &UC,
        _ => unreachable!("CAS QR dispatch"),
    }
}

pub(super) async fn start(http: &dyn HttpFetcher, pan: PanId, cancel: &CancellationToken) -> Result<(String, QrSession), IrisError> {
    let cfg = config(pan);
    let request_id = Uuid::new_v4().simple().to_string();
    let mut req = request(format!("{}/cas/ajax/getTokenForQrcodeLogin", cfg.cas), cancel);
    set_query(&mut req, &[("client_id", cfg.client_id), ("v", "1.2"), ("request_id", &request_id)]);
    let data = json(http, req).await?;
    let token = text(&data["data"]["members"]["token"], "网盘扫码响应缺少二维码票据")?;
    let encoded: String = url::form_urlencoded::byte_serialize(token.as_bytes()).collect();
    Ok((format!("{}{encoded}{}", cfg.qr_prefix, cfg.qr_suffix), QrSession::Cas { token, request_id }))
}

pub(super) async fn poll(http: &dyn HttpFetcher, pan: PanId, token: &str, request_id: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let cfg = config(pan);
    let mut req = request(format!("{}/cas/ajax/getServiceTicketByQrcodeToken", cfg.cas), cancel);
    set_query(&mut req, &[("client_id", cfg.client_id), ("v", "1.2"), ("token", token), ("request_id", request_id)]);
    let data = json(http, req).await?;
    match integer(&data["status"]) {
        Some(50004001) => Ok(pending()),
        Some(50004002) => Ok(ProviderProgress::Expired),
        Some(2000000) => {
            let ticket = text(&data["data"]["members"]["service_ticket"], "网盘扫码确认缺少服务票据")?;
            exchange(http, cfg, &ticket, cancel).await
        }
        _ => Err(protocol("网盘扫码状态异常")),
    }
}

async fn exchange(http: &dyn HttpFetcher, cfg: &CasConfig, ticket: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let mut cookies = Default::default();
    let mut info = request(format!("{}account/info", cfg.home), cancel);
    set_query(&mut info, &[("st", ticket), ("lw", "scan")]);
    referer(&mut info, cfg.home);
    collect_redirects(http, info, &mut cookies, cfg.cookie_domain).await?;
    let mut config = request(cfg.config_url, cancel);
    referer(&mut config, cfg.home);
    collect_redirects(http, config, &mut cookies, cfg.cookie_domain).await?;
    if cookies.is_empty() {
        return Err(protocol("网盘扫码确认未返回登录凭据"));
    }
    Ok(confirmed("cookie", format_cookies(&cookies, &[])))
}
