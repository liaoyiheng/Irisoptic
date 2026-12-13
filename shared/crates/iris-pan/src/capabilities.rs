use iris_model::{PanCapability, PanFieldSchema, PanId};
use serde::{Deserialize, Serialize};

pub const ALL_PANS: [PanId; 10] = [
    PanId::Quark,
    PanId::Uc,
    PanId::Aliyun,
    PanId::Baidu,
    PanId::P115,
    PanId::P189,
    PanId::P123,
    PanId::P139,
    PanId::Xunlei,
    PanId::Guangya,
];

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AuthMethod {
    ProviderQr,
    Manual,
    BrowserOauth,
    DeviceCode,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AuthPlatform {
    Windows,
    Android,
    AndroidTv,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MethodEvidence {
    CredentialSchema,
    NativeImplementation,
    RequiresProviderApproval,
}

#[derive(Debug, Clone)]
pub struct MethodCapability {
    pub method_id: AuthMethod,
    pub evidence: MethodEvidence,
    pub platforms: &'static [AuthPlatform],
    pub supports_remote_revocation: bool,
}

#[derive(Debug, Clone)]
pub struct PanCapabilities {
    pub pan: PanId,
    pub name: &'static str,
    pub fields: Vec<PanFieldSchema>,
    pub methods: Vec<MethodCapability>,
    pub operations: Vec<PanCapability>,
    pub credential_scope: String,
    pub may_resolve_public_shares: bool,
    pub supports_cleanup: bool,
}

impl PanCapabilities {
    pub fn supports_qr(&self) -> bool {
        self.has_native_method(AuthMethod::ProviderQr)
    }

    pub fn supports_device_code(&self) -> bool {
        self.has_native_method(AuthMethod::DeviceCode)
    }

    fn has_native_method(&self, method_id: AuthMethod) -> bool {
        self.methods.iter().any(|method| {
            method.method_id == method_id && method.evidence == MethodEvidence::NativeImplementation
        })
    }
}

pub fn parse_pan_id(id: &str) -> Option<PanId> {
    ALL_PANS.into_iter().find(|pan| {
        pan.as_str() == id
            || id.strip_prefix('p').is_some_and(|number| {
                number == pan.as_str() && number.as_bytes()[0].is_ascii_digit()
            })
    })
}

pub fn credential_scope(pan: PanId) -> String {
    format!("pan_creds:{}", pan.as_str())
}

pub fn web_login_url(pan: PanId) -> &'static str {
    match pan {
        PanId::Quark => "https://pan.quark.cn/",
        PanId::Uc => "https://drive.uc.cn/",
        PanId::Aliyun => "https://www.alipan.com/",
        PanId::Baidu => "https://pan.baidu.com/",
        PanId::P115 => "https://115.com/",
        PanId::P189 => "https://cloud.189.cn/",
        PanId::P123 => "https://www.123pan.com/",
        PanId::P139 => "https://yun.139.com/",
        PanId::Xunlei => "https://pan.xunlei.com/",
        PanId::Guangya => "https://www.guangyapan.com/",
    }
}

pub fn manual_hint(pan: PanId) -> &'static str {
    match pan {
        PanId::Quark | PanId::Uc | PanId::Baidu | PanId::P115 => {
            "支持扫码登录，也可在浏览器登录后粘贴 Cookie。"
        }
        PanId::Aliyun => "支持扫码登录或填写 Refresh Token。",
        PanId::P189 => {
            "支持扫码登录、填写 Cookie，或填写 TV Session 的 Access Token、Session Key 和 Session Secret。"
        }
        PanId::P123 => "可用手机号或邮箱加密码登录，也可填写 Token。",
        PanId::P139 => "可填写 Authorization 或在浏览器登录后粘贴 Cookie。",
        PanId::Xunlei => "可用账号密码登录，也可填写 Refresh Token 或 Cookie。",
        PanId::Guangya => {
            "支持扫码或打开设备验证链接登录，也可手动填写 Access Token 与 Refresh Token。"
        }
    }
}

pub fn capabilities(pan: PanId) -> PanCapabilities {
    let (name, fields, copies, cleanup, qr, public) = provider(pan);
    let mut operations = vec![PanCapability::ListShareFiles, PanCapability::ResolveMedia];
    if copies {
        operations.push(PanCapability::SaveTemporaryCopy);
    }
    if cleanup {
        operations.push(PanCapability::CleanTemporaryCopies);
    }
    PanCapabilities {
        pan,
        name,
        fields,
        methods: methods(qr, pan == PanId::Guangya),
        operations,
        credential_scope: credential_scope(pan),
        may_resolve_public_shares: public,
        supports_cleanup: cleanup,
    }
}

fn provider(pan: PanId) -> (&'static str, Vec<PanFieldSchema>, bool, bool, bool, bool) {
    use PanId::*;
    match pan {
        Quark => (
            "夸克网盘",
            vec![field("cookie", "Cookie", true)],
            true,
            true,
            true,
            false,
        ),
        Uc => (
            "UC 网盘",
            vec![field("cookie", "Cookie", true)],
            true,
            true,
            true,
            false,
        ),
        Aliyun => (
            "阿里云盘",
            vec![field("refresh_token", "Refresh Token", true)],
            true,
            true,
            true,
            true,
        ),
        Baidu => (
            "百度网盘",
            vec![field("cookie", "Cookie", true)],
            true,
            false,
            true,
            false,
        ),
        P115 => (
            "115 网盘",
            vec![field("cookie", "Cookie", true)],
            true,
            true,
            true,
            false,
        ),
        P189 => (
            "天翼云盘",
            vec![
                field("cookie", "Cookie", false),
                field("access_token", "Access Token", false),
                field("session_key", "Session Key", false),
                field("session_secret", "Session Secret", false),
            ],
            false,
            false,
            true,
            true,
        ),
        P123 => (
            "123 云盘",
            vec![
                field("passport", "手机号 / 邮箱", false),
                field("password", "密码", false),
                field("token", "Token", false),
            ],
            false,
            false,
            false,
            true,
        ),
        P139 => (
            "中国移动云盘",
            vec![
                field("authorization", "Authorization", false),
                field("cookie", "Cookie", false),
            ],
            false,
            false,
            false,
            true,
        ),
        Xunlei => (
            "迅雷云盘",
            vec![
                field("username", "账号 / 手机号", false),
                field("password", "密码", false),
                field("refresh_token", "Refresh Token", false),
                field("cookie", "Cookie", false),
            ],
            true,
            true,
            false,
            false,
        ),
        Guangya => (
            "光鸭网盘",
            vec![
                field("access_token", "Access Token", true),
                field("refresh_token", "Refresh Token", false),
                field("token_type", "Token Type", false),
                field("sub", "账号标识 (sub)", false),
            ],
            false,
            false,
            false,
            false,
        ),
    }
}

fn methods(qr: bool, device_code: bool) -> Vec<MethodCapability> {
    use AuthMethod::*;
    use MethodEvidence::*;
    let mut methods = vec![
        (Manual, CredentialSchema),
        (BrowserOauth, RequiresProviderApproval),
    ];
    if device_code {
        methods.insert(0, (DeviceCode, NativeImplementation));
    } else {
        methods.push((DeviceCode, RequiresProviderApproval));
    }
    if qr {
        methods.insert(0, (ProviderQr, NativeImplementation));
    } else {
        methods.push((ProviderQr, RequiresProviderApproval));
    }
    methods
        .into_iter()
        .map(|(method_id, evidence)| MethodCapability {
            method_id,
            evidence,
            platforms: if evidence == RequiresProviderApproval {
                &[]
            } else {
                &[
                    AuthPlatform::Windows,
                    AuthPlatform::Android,
                    AuthPlatform::AndroidTv,
                ]
            },
            supports_remote_revocation: false,
        })
        .collect()
}

fn field(key: &str, label: &str, required: bool) -> PanFieldSchema {
    PanFieldSchema {
        key: key.into(),
        label: label.into(),
        required,
        secret: !matches!(key, "passport" | "username" | "token_type" | "sub"),
    }
}
