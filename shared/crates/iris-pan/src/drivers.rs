use std::sync::Arc;

use crate::driver::PanDriver;

#[path = "drivers/aliyun.rs"]
mod aliyun;
#[path = "drivers/baidu.rs"]
mod baidu;
#[path = "drivers/crypto_util.rs"]
mod crypto_util;
#[path = "drivers/cursor.rs"]
mod cursor;
#[path = "drivers/guangya.rs"]
pub(super) mod guangya;
#[path = "drivers/p115.rs"]
mod p115;
#[path = "drivers/p115_crypto.rs"]
mod p115_crypto;
#[path = "drivers/p123.rs"]
mod p123;
#[path = "drivers/p139.rs"]
mod p139;
#[path = "drivers/p189.rs"]
mod p189;
#[path = "drivers/p189_tv.rs"]
mod p189_tv;
#[path = "drivers/quark.rs"]
mod quark;
#[path = "drivers/uc.rs"]
mod uc;
#[path = "drivers/xunlei.rs"]
mod xunlei;
#[path = "drivers/xunlei_auth.rs"]
mod xunlei_auth;

/// Instantiates all canonical cloud-drive drivers in `ALL_PAN_IDS` order.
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
        Arc::new(guangya::GuangyaDriver),
    ]
}
