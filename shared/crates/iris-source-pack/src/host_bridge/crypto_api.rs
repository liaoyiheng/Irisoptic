use rquickjs::{Ctx, Exception, Object, function::Func};
use serde::Deserialize;

use crate::crypto;

pub(super) fn namespace<'js>(ctx: &Ctx<'js>) -> rquickjs::Result<Object<'js>> {
    let object = Object::new(ctx.clone())?;
    for (name, encode) in [
        ("md5", crypto::md5_hex as fn(&str) -> String),
        ("sha1", crypto::sha1_hex),
        ("sha256", crypto::sha256_hex),
        ("base64Encode", crypto::base64_encode_utf8),
        ("hexEncode", crypto::hex_encode_utf8),
        ("urlEncode", crypto::url_encode_utf8),
        ("gbkEncode", crypto::gbk_encode_percent),
    ] {
        object.set(name, Func::from(move |text: String| encode(&text)))?;
    }
    for (name, decode) in [
        ("base64Decode", crypto::base64_decode_utf8 as fn(&str) -> Result<String, String>),
        ("hexDecode", crypto::hex_decode_utf8),
        ("gbkDecode", crypto::gbk_decode_percent),
    ] {
        object.set(name, Func::from(move |ctx: Ctx<'js>, text: String| {
            decode(&text).map_err(|error| Exception::throw_message(&ctx, &error))
        }))?;
    }
    object.set("hmacSha1", Func::from(|key: String, text: String| crypto::hmac_sha1_hex(&key, &text)))?;
    object.set("hmacSha256", Func::from(|key: String, text: String| crypto::hmac_sha256_hex(&key, &text)))?;
    object.set("aesEncrypt", Func::from(|ctx: Ctx<'js>, raw: String| aes(&ctx, &raw, crypto::aes_encrypt_v1)))?;
    object.set("aesDecrypt", Func::from(|ctx: Ctx<'js>, raw: String| aes(&ctx, &raw, crypto::aes_decrypt_v1)))?;
    Ok(object)
}

fn aes(ctx: &Ctx<'_>, raw: &str, transform: fn(&crypto::AesOptions) -> Result<String, String>) -> rquickjs::Result<String> {
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Options {
        data: String,
        key: String,
        iv: Option<String>,
        mode: Option<String>,
        padding: Option<String>,
        key_encoding: Option<String>,
        iv_encoding: Option<String>,
        input: Option<String>,
        input_encoding: Option<String>,
        output: Option<String>,
        output_encoding: Option<String>,
    }

    let options: Options = serde_json::from_str(raw)
        .map_err(|_| Exception::throw_message(ctx, "请求参数无效"))?;
    transform(&crypto::AesOptions {
        data: options.data,
        key: options.key,
        iv: options.iv,
        mode: options.mode.unwrap_or_default(),
        padding: options.padding.unwrap_or_default(),
        key_encoding: options.key_encoding.unwrap_or_default(),
        iv_encoding: options.iv_encoding.unwrap_or_default(),
        input_encoding: options.input_encoding.or(options.input).unwrap_or_default(),
        output_encoding: options.output_encoding.or(options.output).unwrap_or_default(),
    })
    .map_err(|error| Exception::throw_message(ctx, &error))
}
