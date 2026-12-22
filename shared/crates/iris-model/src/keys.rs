use hmac::{Hmac, Mac};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use url::Url;

use crate::IrisError;

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub struct MediaKey {
    #[serde(alias = "configId")]
    pub config_id: String,
    #[serde(alias = "siteKey")]
    pub site_key: String,
    #[serde(alias = "itemId")]
    pub item_id: String,
}

/// Same UTF-8 input and six-byte lowercase SHA-256 prefix as Android playbackRequestAlias.
pub fn proxy_task_alias(task_id: &str) -> String {
    hex::encode(&Sha256::digest(task_id.as_bytes())[..6])
}

pub fn serialize_media_key<S: serde::Serializer>(key: &MediaKey, serializer: S) -> Result<S::Ok, S::Error> {
    use serde::ser::SerializeStruct;
    let mut fields = serializer.serialize_struct("MediaKey", 3)?;
    fields.serialize_field("configId", &key.config_id)?;
    fields.serialize_field("siteKey", &key.site_key)?;
    fields.serialize_field("itemId", &key.item_id)?;
    fields.end()
}

impl MediaKey {
    pub fn canonical_key_bytes(&self) -> Vec<u8> {
        let mut encoded = Vec::new();
        for field in [&self.config_id, &self.site_key, &self.item_id] {
            encoded.extend_from_slice(&(field.len() as u64).to_be_bytes());
            encoded.extend_from_slice(field.as_bytes());
        }
        encoded
    }

    pub fn safe_storage_hash(&self) -> String {
        hex::encode(Sha256::digest(self.canonical_key_bytes()))
    }
}

macro_rules! key_enum {
    ($name:ident { $($variant:ident => $value:literal),+ $(,)? }) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
        pub enum $name { $(#[serde(rename = $value)] $variant),+ }

        impl $name {
            pub const fn as_str(self) -> &'static str {
                match self { $(Self::$variant => $value),+ }
            }
        }

        impl std::str::FromStr for $name {
            type Err = IrisError;
            fn from_str(value: &str) -> Result<Self, Self::Err> {
                match value {
                    $($value => Ok(Self::$variant),)+
                    _ => Err(IrisError::invalid_input(concat!("Invalid ", stringify!($name)))),
                }
            }
        }
    };
}

key_enum!(CatalogProvider { Tmdb => "tmdb", Bangumi => "bangumi" });
key_enum!(CatalogKind {
    Movie => "movie", Tv => "tv", Subject => "subject", Person => "person",
    Character => "character", Season => "season", Collection => "collection",
});
key_enum!(LivePlatform { Bilibili => "bilibili", Huya => "huya", Douyu => "douyu" });

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(try_from = "CatalogKeyFields")]
pub struct CatalogKey {
    pub provider: CatalogProvider,
    pub kind: CatalogKind,
    pub id: String,
}

#[derive(Deserialize)]
struct CatalogKeyFields {
    provider: CatalogProvider,
    kind: CatalogKind,
    id: String,
}

impl TryFrom<CatalogKeyFields> for CatalogKey {
    type Error = IrisError;
    fn try_from(fields: CatalogKeyFields) -> Result<Self, Self::Error> {
        Self::new(fields.provider, fields.kind, fields.id)
    }
}

impl CatalogKey {
    pub fn new(
        provider: CatalogProvider,
        kind: CatalogKind,
        id: impl Into<String>,
    ) -> Result<Self, IrisError> {
        let key = Self {
            provider,
            kind,
            id: id.into(),
        };
        key.validate()?;
        Ok(key)
    }

    pub fn validate(&self) -> Result<(), IrisError> {
        if !matches!(self.id.as_bytes().first(), Some(b'1'..=b'9'))
            || !self.id.bytes().all(|byte| byte.is_ascii_digit())
        {
            return Err(IrisError::invalid_input(
                "Catalog ID must be canonical positive decimal",
            ));
        }
        Ok(())
    }

    pub fn validate_favorite(&self) -> Result<(), IrisError> {
        self.validate()?;
        if !matches!(
            (self.provider, self.kind),
            (CatalogProvider::Tmdb, CatalogKind::Movie | CatalogKind::Tv)
                | (CatalogProvider::Bangumi, CatalogKind::Subject)
        ) {
            return Err(IrisError::invalid_input(
                "Unsupported catalog favorite kind",
            ));
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VodPackIdentity {
    pub config_id: String,
    pub pack_id: String,
    pub subscription_fingerprint: Vec<u8>,
    pub pack_name: String,
}

pub fn subscription_fingerprint(
    secret: &[u8],
    subscription_url: &str,
) -> Result<[u8; 32], IrisError> {
    let mut url = Url::parse(subscription_url)
        .map_err(|_| IrisError::invalid_input("Invalid subscription URL"))?;
    if !matches!(url.scheme(), "http" | "https") || url.host().is_none() || secret.is_empty() {
        return Err(IrisError::invalid_input(
            "Subscription requires an HTTP URL and a fingerprint key",
        ));
    }
    url.set_fragment(None);
    let mut mac = Hmac::<Sha256>::new_from_slice(secret).expect("HMAC accepts every key length");
    mac.update(url.as_str().as_bytes());
    Ok(mac.finalize().into_bytes().into())
}

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub struct LiveRoomKey {
    pub platform: LivePlatform,
    #[serde(alias = "roomId")]
    pub room_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub struct IptvChannelKey {
    #[serde(alias = "sourceId")]
    pub source_id: String,
    #[serde(alias = "groupName")]
    pub group_name: String,
    #[serde(alias = "channelId")]
    pub channel_id: String,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn media_key_accepts_snake_and_camel_case_wire_input() {
        let snake: MediaKey =
            serde_json::from_str(r#"{"config_id":"c1","site_key":"s1","item_id":"i1"}"#).unwrap();
        let camel: MediaKey =
            serde_json::from_str(r#"{"configId":"c1","siteKey":"s1","itemId":"i1"}"#).unwrap();
        assert_eq!(snake, camel);
    }

    #[test]
    fn opaque_media_fields_cannot_alias_through_delimiters() {
        let first = MediaKey {
            config_id: "pack:1".into(),
            site_key: "a|b".into(),
            item_id: "c".into(),
        };
        let second = MediaKey {
            site_key: "a".into(),
            item_id: "b|c".into(),
            ..first.clone()
        };
        assert_ne!(first.canonical_key_bytes(), second.canonical_key_bytes());
        assert_ne!(first.safe_storage_hash(), second.safe_storage_hash());
    }

    #[test]
    fn catalog_ids_remain_strings_and_validate_on_input() {
        let id = "9007199254740993";
        let valid = CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, id).unwrap();
        let wire = serde_json::to_string(&valid).unwrap();
        assert_eq!(serde_json::from_str::<CatalogKey>(&wire).unwrap().id, id);
        for invalid in ["0", "01", "+1", "1.0", "１", " 1", ""] {
            assert!(CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, invalid).is_err());
        }
        assert!(serde_json::from_str::<CatalogKey>(&wire.replace(id, "01")).is_err());
    }

    #[test]
    fn subscription_identity_ignores_fragment_and_normalizes_origin() {
        let origin = "HTTPS://Pack.EXAMPLE:443/path?q=one&part=2#first";
        let normalized = "https://pack.example/path?q=one&part=2";
        let fingerprint = subscription_fingerprint(b"local key", origin).unwrap();
        assert_eq!(
            fingerprint,
            subscription_fingerprint(b"local key", normalized).unwrap()
        );
        for distinct in [
            "https://pack.example/Path?q=one&part=2",
            "https://pack.example/path?part=2&q=one",
        ] {
            assert_ne!(
                fingerprint,
                subscription_fingerprint(b"local key", distinct).unwrap()
            );
        }
        assert_ne!(
            fingerprint,
            subscription_fingerprint(b"another key", normalized).unwrap()
        );
    }
}
