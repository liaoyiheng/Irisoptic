use std::sync::Arc;

use iris_model::{PanCapability, PanFieldSchema};

use crate::driver::PanDriver;

pub mod aliyun;
pub mod baidu;
pub(crate) mod crypto_util;
pub mod p115;
pub(crate) mod p115_crypto;
pub mod p123;
pub mod p139;
pub mod p189;
pub(crate) mod p189_tv;
pub mod quark;
pub mod uc;
pub mod xunlei;
pub(crate) mod xunlei_auth;

/// Instantiates all 9 canonical cloud-drive drivers in `ALL_PAN_IDS` order.
pub fn all_drivers() -> Vec<Arc<dyn PanDriver>> {
    vec![
        Arc::new(quark::QuarkDriver),
        Arc::new(uc::UcDriver),
        Arc::new(aliyun::AliyunDriver),
        Arc::new(baidu::BaiduDriver),
        Arc::new(p115::P115Driver),
        Arc::new(p189::P189Driver),
        Arc::new(p123::P123Driver),
        Arc::new(p139::P139Driver),
        Arc::new(xunlei::XunleiDriver),
    ]
}

pub(crate) fn field(
    key: &str,
    label: &str,
    field_type: &str,
    required: bool,
    help_text: &str,
) -> PanFieldSchema {
    PanFieldSchema {
        key: key.to_string(),
        label: label.to_string(),
        field_type: field_type.to_string(),
        required,
        placeholder: String::new(),
        help_text: help_text.to_string(),
    }
}

pub(crate) fn capability(
    id: &str,
    name: &str,
    fields: Vec<PanFieldSchema>,
) -> PanCapability {
    PanCapability {
        id: id.to_string(),
        name: name.to_string(),
        fields,
        supports_cleanup: false,
    }
}
