//! Shared QuickJS-NG (drpy-compatible) JS spider runtime and `SourceAdapter` implementation.

mod adapter;
mod builtins;
mod crypto;
mod engine;
mod host;
pub mod html_v1;
mod loader;
mod prelude;
mod resolve;
pub mod source_pack;

#[cfg(test)]
mod tests;

pub use adapter::JsSpiderAdapter;
pub use engine::{JsRuntimeConfig, JsSpiderEngine};
