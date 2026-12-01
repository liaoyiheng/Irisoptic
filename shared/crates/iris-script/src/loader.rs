//! ES Module detection, Resolver, and Loader for QuickJS-NG (`rquickjs`).

use std::collections::HashMap;
use std::sync::{Arc, RwLock};

use iris_net::HttpFetcher;
use iris_parse::resolve_relative_url;
use rquickjs::loader::{ImportAttributes, Loader, Resolver};
use rquickjs::module::Declared;
use rquickjs::{Ctx, Error as JsError, Module};
use tokio::runtime::Handle;
use tokio_util::sync::CancellationToken;

use crate::builtins::builtin_module_source;

/// Detects whether a JS source string contains top-level ES Module `import` or `export` syntax.
/// Ignores comments, string literals, `import(...)` dynamic calls, and identifiers like `exports`.
pub(crate) fn is_es_module(source: &str) -> bool {
    let bytes = source.trim_start_matches('\u{feff}').as_bytes();
    let len = bytes.len();
    let mut i = 0;
    let mut brace_depth: usize = 0;
    let mut at_stmt_start = true;

    while i < len {
        let b = bytes[i];
        if b.is_ascii_whitespace() {
            if b == b'\n' || b == b'\r' {
                at_stmt_start = true;
            }
            i += 1;
            continue;
        }
        // Line comment
        if b == b'/' && i + 1 < len && bytes[i + 1] == b'/' {
            i += 2;
            while i < len && bytes[i] != b'\n' {
                i += 1;
            }
            continue;
        }
        // Block comment
        if b == b'/' && i + 1 < len && bytes[i + 1] == b'*' {
            i += 2;
            while i + 1 < len && !(bytes[i] == b'*' && bytes[i + 1] == b'/') {
                i += 1;
            }
            i = (i + 2).min(len);
            continue;
        }
        // String or template literal
        if b == b'\'' || b == b'"' || b == b'`' {
            let quote = b;
            i += 1;
            while i < len {
                if bytes[i] == b'\\' {
                    i = (i + 2).min(len);
                    continue;
                }
                if bytes[i] == quote {
                    i += 1;
                    break;
                }
                i += 1;
            }
            at_stmt_start = false;
            continue;
        }

        if brace_depth == 0 && at_stmt_start {
            if starts_with_import_stmt(&bytes[i..]) || starts_with_export_stmt(&bytes[i..]) {
                return true;
            }
        }

        match b {
            b'{' => {
                brace_depth += 1;
                at_stmt_start = true;
            }
            b'}' => {
                brace_depth = brace_depth.saturating_sub(1);
                at_stmt_start = true;
            }
            b';' => {
                at_stmt_start = true;
            }
            _ => {
                at_stmt_start = false;
            }
        }
        i += 1;
    }

    false
}

fn starts_with_import_stmt(slice: &[u8]) -> bool {
    if !slice.starts_with(b"import") || slice.len() <= 6 {
        return false;
    }
    let next = slice[6];
    next.is_ascii_whitespace() || matches!(next, b'{' | b'*' | b'"' | b'\'')
}

fn starts_with_export_stmt(slice: &[u8]) -> bool {
    if !slice.starts_with(b"export") || slice.len() <= 6 {
        return false;
    }
    let next = slice[6];
    next.is_ascii_whitespace() || matches!(next, b'{' | b'*')
}

/// Resolves `assets://`, absolute `http(s)://`, and relative `./` / `../` module specifiers.
pub(crate) struct IrisModuleResolver {
    base_url: Option<String>,
}

impl IrisModuleResolver {
    pub(crate) fn new(base_url: Option<String>) -> Self {
        Self { base_url }
    }
}

impl Resolver for IrisModuleResolver {
    fn resolve<'js>(
        &mut self,
        _ctx: &Ctx<'js>,
        base: &str,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<String> {
        let specifier = name.trim();
        if specifier.starts_with("assets://")
            || specifier.starts_with("http://")
            || specifier.starts_with("https://")
        {
            return Ok(specifier.to_string());
        }

        if specifier.starts_with('.') || specifier.starts_with('/') {
            let effective_base = if base.starts_with("http://") || base.starts_with("https://") {
                Some(base)
            } else {
                self.base_url.as_deref()
            };

            if let Some(url_base) = effective_base {
                if !url_base.is_empty() {
                    return Ok(resolve_relative_url(url_base, specifier));
                }
            }
        }

        Ok(specifier.to_string())
    }
}

/// Loads built-in `assets://` virtual modules and remote HTTP(S) ES modules via `HttpFetcher`,
/// sharing a thread-safe URL cache across spider invocations.
pub(crate) struct IrisModuleLoader {
    fetcher: Arc<dyn HttpFetcher>,
    handle: Handle,
    cancel: CancellationToken,
    cache: Arc<RwLock<HashMap<String, String>>>,
}

impl IrisModuleLoader {
    pub(crate) fn new(
        fetcher: Arc<dyn HttpFetcher>,
        handle: Handle,
        cancel: CancellationToken,
        cache: Arc<RwLock<HashMap<String, String>>>,
    ) -> Self {
        Self {
            fetcher,
            handle,
            cancel,
            cache,
        }
    }
}

impl Loader for IrisModuleLoader {
    fn load<'js>(
        &mut self,
        ctx: &Ctx<'js>,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<Module<'js, Declared>> {
        if let Some(source) = builtin_module_source(name) {
            return Module::declare(ctx.clone(), name, source);
        }

        if name.starts_with("http://") || name.starts_with("https://") {
            let cached = self
                .cache
                .read()
                .ok()
                .and_then(|guard| guard.get(name).cloned());
            if let Some(source) = cached {
                return Module::declare(ctx.clone(), name, source.as_str());
            }
            if self.cancel.is_cancelled() {
                return Err(JsError::new_loading_message(name, "module load cancelled"));
            }
            let fetched = self
                .handle
                .block_on(self.fetcher.get_text(name, &[], self.cancel.clone()))
                .map_err(|err| {
                    JsError::new_loading_message(name, format!("failed to fetch module: {err}"))
                })?;
            let cleaned = fetched.trim_start_matches('\u{feff}').to_string();
            let module = Module::declare(ctx.clone(), name, cleaned.as_str())?;
            if let Ok(mut guard) = self.cache.write() {
                guard.insert(name.to_string(), cleaned);
            }
            return Ok(module);
        }

        Err(JsError::new_loading_message(
            name,
            "unsupported module specifier",
        ))
    }
}
