//! Shared QuickJS-NG (drpy-compatible) JS spider runtime and `SourceAdapter` implementation.

mod adapter;
mod builtins;
mod engine;
mod host;
mod loader;
mod prelude;
mod resolve;

#[cfg(test)]
mod tests;

pub use adapter::JsSpiderAdapter;
pub use engine::{JsRuntimeConfig, JsSpiderEngine};
