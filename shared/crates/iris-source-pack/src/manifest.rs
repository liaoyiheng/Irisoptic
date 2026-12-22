use std::collections::HashSet;

use iris_model::{ErrorCode, IrisError, PanId, SourcePackManifest, SourceSite};
use crate::runtime::script_error;
use sha2::{Digest, Sha256};
use url::Url;

pub(crate) const MAX_MANIFEST_BYTES: usize = 256 * 1024;
pub(crate) const MAX_BUNDLE_BYTES: usize = 16 * 1024 * 1024;
pub(crate) const MAX_SITES_BYTES: usize = 8 * 1024 * 1024;

pub struct PackManifest {
    pub manifest: SourcePackManifest,
    pub bundle_url: Url,
    pub sites_url: Url,
}

impl PackManifest {
    pub fn parse(raw: &[u8], subscription: &Url, capabilities: &[&str]) -> Result<Self, IrisError> {
        Self::validate(parse_manifest(raw)?, subscription, capabilities)
    }

    pub fn validate(
        manifest: SourcePackManifest,
        subscription: &Url,
        capabilities: &[&str],
    ) -> Result<Self, IrisError> {
        validate_manifest(&manifest, capabilities)?;
        let bundle_url = resource_url(subscription, &manifest.bundle.url)?;
        let sites_url = resource_url(subscription, &manifest.sites_config.url)?;
        Ok(Self {
            manifest,
            bundle_url,
            sites_url,
        })
    }

    pub fn verify_artifacts(&self, bundle: &[u8], sites: &[u8]) -> Result<(), IrisError> {
        verify_artifacts(&self.manifest, bundle, sites)
    }
}

pub(crate) fn parse_manifest(raw: &[u8]) -> Result<SourcePackManifest, IrisError> {
    if raw.len() > MAX_MANIFEST_BYTES {
        return Err(verification("源包清单超出大小限制"));
    }
    serde_json::from_slice(raw).map_err(|_| verification("源包清单格式错误"))
}

pub(crate) fn validate_manifest(
    manifest: &SourcePackManifest,
    capabilities: &[&str],
) -> Result<(), IrisError> {
    if !safe_path_segment(&manifest.pack_id)
        || !safe_path_segment(&manifest.version)
        || manifest.name.trim().is_empty()
        || manifest.sites_config.version.trim().is_empty()
    {
        return Err(verification("源包标识、名称或版本无效"));
    }
    if manifest.requires.iter().any(|name| !capabilities.contains(&name.as_str())) {
        return Err(IrisError::new(
            ErrorCode::PackIncompatible,
            "源包要求当前宿主未提供的能力",
        ));
    }
    if manifest.bundle.size == 0
        || manifest.bundle.size > MAX_BUNDLE_BYTES as u64
        || !valid_digest(&manifest.bundle.sha256)
        || !valid_digest(&manifest.sites_config.sha256)
    {
        return Err(verification("源包资源的大小或 SHA-256 字段无效"));
    }
    Ok(())
}

pub(crate) fn verify_artifacts(
    manifest: &SourcePackManifest,
    bundle: &[u8],
    sites: &[u8],
) -> Result<(), IrisError> {
    if bundle.len() as u64 != manifest.bundle.size
        || bundle.len() > MAX_BUNDLE_BYTES
        || !digest_matches(bundle, &manifest.bundle.sha256)
    {
        return Err(verification("bundle.js 的大小或 SHA-256 不匹配"));
    }
        if sites.len() > MAX_SITES_BYTES
            || manifest.sites_config.size.is_some_and(|size| size != sites.len() as u64)
            || !digest_matches(sites, &manifest.sites_config.sha256)
            || manifest.sites_config.md5.as_deref().is_some_and(|digest| !md5_matches(sites, digest))
        {
            return Err(verification("sites.json 的大小或摘要不匹配"));
        }
    if manifest.bundle.md5.as_deref().is_some_and(|digest| !md5_matches(bundle, digest)) {
        return Err(verification("bundle.js 的 MD5 不匹配"));
    }
    Ok(())
}


pub fn safe_path_segment(segment: &str) -> bool {
    if segment.is_empty()
        || segment.len() > 128
        || segment.starts_with('.')
        || segment.ends_with('.')
        || !segment
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'.' | b'_' | b'-'))
    {
        return false;
    }
    let base = segment
        .split('.')
        .next()
        .unwrap_or_default()
        .to_ascii_uppercase();
    !matches!(base.as_str(), "CON" | "PRN" | "AUX" | "NUL")
        && !["COM", "LPT"].iter().any(|prefix| {
            base.strip_prefix(prefix)
                .is_some_and(|suffix| suffix.len() == 1 && suffix.as_bytes()[0].is_ascii_digit())
        })
}

fn valid_digest(digest: &str) -> bool {
    digest.len() == 64 && digest.bytes().all(|byte| byte.is_ascii_hexdigit())
}

fn md5_matches(raw: &[u8], expected: &str) -> bool {
    use md5::{Digest as _, Md5};
    hex::encode(Md5::digest(raw)).eq_ignore_ascii_case(expected)
}

fn digest_matches(raw: &[u8], digest: &str) -> bool {
    hex::encode(Sha256::digest(raw)).eq_ignore_ascii_case(digest)
}

fn resource_url(base: &Url, relative: &str) -> Result<Url, IrisError> {
    if relative.trim().is_empty() {
        return Err(verification("源包资源 URL 为空"));
    }
    let mut url = base
        .join(relative)
        .map_err(|_| verification("源包资源 URL 无效"))?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return Err(verification("源包资源 URL 无效"));
    }
    url.set_fragment(None);
    Ok(url)
}

pub(crate) fn verification(message: &str) -> IrisError {
    IrisError::new(ErrorCode::PackVerificationFailed, message)
}

pub(crate) fn parse_sites(mut value: serde_json::Value) -> Result<Vec<SourceSite>, IrisError> {
    // PanId's serde form is the internal key, while getSites uses source identifiers.
    if let Some(descriptors) = value.as_array_mut() {
        for descriptor in descriptors {
            let Some(meta) = descriptor.get_mut("irisMeta").and_then(|v| v.as_object_mut()) else {
                continue;
            };
            let mut pans = Vec::new();
            for key in ["panDependencies", "requiredPans"] {
                let Some(value) = meta.remove(key) else { continue };
                let invalid = || script_error("站点依赖的网盘标识无效");
                for id in value.as_array().ok_or_else(invalid)? {
                    let pan = id.as_str().and_then(PanId::parse_alias).ok_or_else(invalid)?;
                    if !pans.contains(&pan) {
                        pans.push(pan);
                    }
                }
            }
            meta.insert("panDependencies".into(), serde_json::json!(pans));
        }
    }
    let mut sites: Vec<SourceSite> = serde_json::from_value(value)
        .map_err(|_| script_error("返回的站点列表格式无效"))?;
    let mut keys = HashSet::new();
    for site in &mut sites {
        if site.key.trim().is_empty() || site.name.trim().is_empty() || !keys.insert(&site.key) {
            return Err(script_error("站点键重复或站点身份为空"));
        }
        site.searchable = site.capabilities.search.unwrap_or(site.searchable);
    }
    Ok(sites)
}

#[test]
fn normalize_site_pan_aliases() {
    for meta in [
        serde_json::json!({"requiredPans":["pan115","thunder"]}),
        serde_json::json!({"panDependencies":["p115","xunlei"]}),
        serde_json::json!({"panDependencies":["115"],"requiredPans":["p115","thunder"]}),
    ] {
        let sites = parse_sites(serde_json::json!([{"key":"k","name":"n","irisMeta":meta}])).unwrap();
        assert_eq!(sites[0].iris_meta.pan_dependencies, [PanId::P115, PanId::Xunlei]);
    }
}
