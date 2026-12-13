use iris_model::{ErrorCode, IrisError, SourcePackManifest};
use sha2::{Digest, Sha256};
use url::Url;

const MAX_MANIFEST_BYTES: usize = 256 * 1024;
pub(crate) const MAX_BUNDLE_BYTES: usize = 16 * 1024 * 1024;
pub(crate) const MAX_SITES_BYTES: usize = 8 * 1024 * 1024;

pub struct PackManifest {
    pub manifest: SourcePackManifest,
    pub bundle_url: Url,
    pub sites_url: Url,
}

impl PackManifest {
    pub fn parse(raw: &[u8], subscription: &Url, capabilities: &[&str]) -> Result<Self, IrisError> {
        if raw.len() > MAX_MANIFEST_BYTES {
            return Err(verification("源包清单超出大小限制"));
        }
        let manifest = serde_json::from_slice(raw).map_err(|_| verification("源包清单格式错误"))?;
        Self::validate(manifest, subscription, capabilities)
    }

    pub fn validate(
        manifest: SourcePackManifest,
        subscription: &Url,
        capabilities: &[&str],
    ) -> Result<Self, IrisError> {
        if !safe_path_segment(&manifest.pack_id)
            || !safe_path_segment(&manifest.version)
            || manifest.name.trim().is_empty()
            || manifest.sites_config.version.trim().is_empty()
        {
            return Err(verification("源包标识、名称或版本无效"));
        }
        if manifest
            .requires
            .iter()
            .any(|name| !capabilities.contains(&name.as_str()))
        {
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
    if sites.len() > MAX_SITES_BYTES || !digest_matches(sites, &manifest.sites_config.sha256) {
        return Err(verification("sites.json 的大小或 SHA-256 不匹配"));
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
