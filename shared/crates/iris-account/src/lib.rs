//! Account management, session state machine, on-demand QR authorization,
//! credential redaction, and cloud drive / AList adapters for Irisoptic.

pub mod alist;
pub mod drive;
pub mod qr_auth;
pub mod redact;
pub mod session;

pub use drive::{
    classify_entry, match_sibling_subtitles, AlistClient, AlistFileDetail, DriveEntry,
    DriveEntryKind, DriveErrorKind, DriveSearchPolicy, DriveSourceScope, ResolvedDriveMedia,
};
pub use qr_auth::{PendingContinuation, QrAuthSession, QrAuthState};
pub use redact::{redact_headers, redact_sensitive_text, REDACTED_PLACEHOLDER};
pub use session::{
    AccountKey, AccountManager, AccountSummary, InMemorySecretVault, SecretVault,
    SessionCheckOutcome, SessionStatus, SessionVerifier,
};
