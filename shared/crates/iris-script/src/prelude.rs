/// Lightweight drpy-compatible JS prelude installed into every QuickJS context before user scripts.
///
/// Wraps native host bindings (`__iris_http_get`, `__iris_html_select`, `__iris_base64_encode`,
/// `__iris_base64_decode`, `__iris_md5`, `__iris_resolve_url`, `__iris_console_log`) into standard
/// drpy helpers: `req`, `pdfa`, `pdfh`, `pd`, `base64Encode`, `base64Decode`, `md5`, `local`, `console`.
pub(crate) const DRPY_PRELUDE: &str = r#"
(function (g) {
  function parseJsonSafe(raw, fallback) {
    try {
      return JSON.parse(raw);
    } catch (_) {
      return fallback;
    }
  }

  function formatConsoleArgs(args) {
    var parts = [];
    for (var i = 0; i < args.length; i++) {
      var v = args[i];
      if (typeof v === "string") {
        parts.push(v);
      } else {
        try {
          parts.push(JSON.stringify(v));
        } catch (_) {
          parts.push(String(v));
        }
      }
    }
    return parts.join(" ");
  }

  g.console = {
    log: function () {
      if (typeof g.__iris_console_log === "function") {
        g.__iris_console_log("log", formatConsoleArgs(arguments));
      }
    },
    info: function () {
      if (typeof g.__iris_console_log === "function") {
        g.__iris_console_log("log", formatConsoleArgs(arguments));
      }
    },
    debug: function () {
      if (typeof g.__iris_console_log === "function") {
        g.__iris_console_log("log", formatConsoleArgs(arguments));
      }
    },
    warn: function () {
      if (typeof g.__iris_console_log === "function") {
        g.__iris_console_log("warn", formatConsoleArgs(arguments));
      }
    },
    error: function () {
      if (typeof g.__iris_console_log === "function") {
        g.__iris_console_log("error", formatConsoleArgs(arguments));
      }
    }
  };

  function localKey(ruleKey, key) {
    if (key === undefined) {
      return String(ruleKey || "");
    }
    return String(ruleKey || "") + "::" + String(key || "");
  }

  g.local = {
    get: function (ruleKey, key) {
      var k = arguments.length >= 2 ? localKey(ruleKey, key) : localKey(ruleKey);
      return typeof g.__iris_local_get === "function" ? g.__iris_local_get(k) : "";
    },
    set: function (ruleKey, key, value) {
      var k = arguments.length >= 3 ? localKey(ruleKey, key) : localKey(ruleKey);
      var raw = arguments.length >= 3 ? value : key;
      var v = raw === undefined || raw === null ? "" : String(raw);
      if (typeof g.__iris_local_set === "function") {
        g.__iris_local_set(k, v);
      }
    },
    delete: function (ruleKey, key) {
      var k = arguments.length >= 2 ? localKey(ruleKey, key) : localKey(ruleKey);
      if (typeof g.__iris_local_delete === "function") {
        g.__iris_local_delete(k);
      }
    }
  };

  if (typeof g.getProxyUrl !== "function") {
    g.getProxyUrl = function getProxyUrl() {
      return "";
    };
  }

  g.req = function req(url, opt) {
    var payload = {
      method: "GET",
      headers: {},
      redirect: true
    };
    if (opt && typeof opt === "object") {
      if (opt.headers && typeof opt.headers === "object") {
        payload.headers = opt.headers;
      } else if (opt.header && typeof opt.header === "object") {
        payload.headers = opt.header;
      }
      if (typeof opt.method === "string" && opt.method.trim().length > 0) {
        payload.method = opt.method.trim().toUpperCase();
      }
      if (opt.body !== undefined && opt.body !== null) {
        payload.body = opt.body;
      } else if (opt.data !== undefined && opt.data !== null) {
        payload.data = opt.data;
      }
      if (opt.postType !== undefined) payload.postType = String(opt.postType);
      if (opt.redirect === 0 || opt.redirect === false) payload.redirect = false;
      if (typeof opt.timeout === "number") payload.timeout = opt.timeout;
      if (typeof opt.buffer === "number") payload.buffer = opt.buffer;
    }
    var raw = typeof g.__iris_http_req === "function"
      ? g.__iris_http_req(String(url || ""), JSON.stringify(payload))
      : g.__iris_http_get(String(url || ""), JSON.stringify(payload.headers), payload.method);
    var parsed = parseJsonSafe(raw, { status: 0, headers: {}, cookie: "", body: "", error: "invalid host response" });
    var status = typeof parsed.status === "number" ? parsed.status : 0;
    var body = typeof parsed.body === "string" ? parsed.body : "";
    return {
      code: status,
      status: status,
      headers: parsed.headers && typeof parsed.headers === "object" ? parsed.headers : {},
      cookie: typeof parsed.cookie === "string" ? parsed.cookie : "",
      content: body,
      body: body,
      error: parsed.error || null
    };
  };

  function splitRule(rule) {
    return String(rule || "")
      .split("&&")
      .map(function (s) { return s.trim(); })
      .filter(function (s) { return s.length > 0; });
  }

  g.pdfa = function pdfa(html, rule) {
    var parts = splitRule(rule);
    if (parts.length === 0) {
      return [];
    }
    var selector = parts.join(" ");
    var raw = g.__iris_html_select(String(html || ""), selector, "html");
    var arr = parseJsonSafe(raw, []);
    return Array.isArray(arr) ? arr : [];
  };

  g.pdfh = function pdfh(html, rule) {
    var parts = splitRule(rule);
    if (parts.length === 0) {
      return "";
    }
    var selector = "";
    var attr = "text";
    if (parts.length === 1) {
      selector = parts[0];
    } else {
      attr = parts[parts.length - 1];
      selector = parts.slice(0, parts.length - 1).join(" ");
    }
    var raw = g.__iris_html_select(String(html || ""), selector, attr);
    var arr = parseJsonSafe(raw, []);
    if (Array.isArray(arr) && arr.length > 0) {
      return String(arr[0]);
    }
    return "";
  };

  g.pd = function pd(html, rule, baseUrl) {
    var val = g.pdfh(html, rule);
    if (!val) {
      return "";
    }
    return g.__iris_resolve_url(String(baseUrl || ""), val);
  };

  g.base64Encode = function base64Encode(s) {
    return g.__iris_base64_encode(s === undefined || s === null ? "" : String(s));
  };

  g.base64Decode = function base64Decode(s) {
    return g.__iris_base64_decode(s === undefined || s === null ? "" : String(s));
  };

  if (typeof g.btoa !== "function") {
    g.btoa = g.base64Encode;
  }

  if (typeof g.atob !== "function") {
    g.atob = g.base64Decode;
  }

  g.md5 = function md5(s) {
    return g.__iris_md5(s === undefined || s === null ? "" : String(s));
  };

  g.joinUrl = function joinUrl(fromPath, nowPath) {
    return g.__iris_resolve_url(
      fromPath === undefined || fromPath === null ? "" : String(fromPath),
      nowPath === undefined || nowPath === null ? "" : String(nowPath)
    );
  };

  function resolveSpiderFn(fnName) {
    if (g.__iris_spider) {
      if (typeof g.__iris_spider[fnName] === "function") {
        return { fn: g.__iris_spider[fnName], thisArg: g.__iris_spider };
      }
      if (g.__iris_spider.default && typeof g.__iris_spider.default[fnName] === "function") {
        return { fn: g.__iris_spider.default[fnName], thisArg: g.__iris_spider.default };
      }
    }
    if (typeof g[fnName] === "function") {
      return { fn: g[fnName], thisArg: g };
    }
    return null;
  }

  async function ensureSpiderInit(fnName, initExt) {
    if (fnName === "init" || g.__iris_spider_initialized) {
      return;
    }
    var target = null;
    if (g.__iris_spider) {
      if (typeof g.__iris_spider.init === "function") {
        target = { fn: g.__iris_spider.init, thisArg: g.__iris_spider };
      } else if (g.__iris_spider.default && typeof g.__iris_spider.default.init === "function") {
        target = { fn: g.__iris_spider.default.init, thisArg: g.__iris_spider.default };
      }
    }
    if (target) {
      g.__iris_spider_initialized = true;
      await target.fn.call(target.thisArg, initExt === undefined || initExt === null ? "" : String(initExt));
    }
  }

  function stringifyResult(result) {
    if (typeof result === "string") {
      return result;
    }
    if (result === undefined || result === null) {
      return "{}";
    }
    return JSON.stringify(result);
  }

  g.__iris_invoke = async function __iris_invoke(fnName, argsJson, initExt) {
    var resolved = resolveSpiderFn(fnName);
    if (!resolved) {
      throw new Error("spider function '" + fnName + "' is not defined");
    }
    await ensureSpiderInit(fnName, initExt);
    var args = parseJsonSafe(argsJson, []);
    if (!Array.isArray(args)) {
      args = [];
    }
    var result;
    if (fnName === "detail" && args.length === 1 && typeof args[0] === "string") {
      try {
        result = await resolved.fn.apply(resolved.thisArg, args);
      } catch (err) {
        if (err && err.name === "SyntaxError") {
          result = await resolved.fn.apply(resolved.thisArg, [JSON.stringify([args[0]])]);
        } else {
          throw err;
        }
      }
    } else {
      result = await resolved.fn.apply(resolved.thisArg, args);
    }
    return stringifyResult(result);
  };

  g.__iris_invoke_home = async function __iris_invoke_home(argsJson, initExt) {
    var homeTarget = resolveSpiderFn("home");
    if (!homeTarget) {
      throw new Error("spider function 'home' is not defined");
    }
    await ensureSpiderInit("home", initExt);
    var args = parseJsonSafe(argsJson, []);
    if (!Array.isArray(args)) {
      args = [];
    }
    var homeRaw = stringifyResult(await homeTarget.fn.apply(homeTarget.thisArg, args));
    var parsedHome = parseJsonSafe(homeRaw, null);
    var hasList =
      parsedHome &&
      typeof parsedHome === "object" &&
      Array.isArray(parsedHome.list) &&
      parsedHome.list.length > 0;
    var homeVodRaw = null;
    if (!hasList) {
      var homeVodTarget = resolveSpiderFn("homeVod");
      if (homeVodTarget) {
        try {
          homeVodRaw = stringifyResult(await homeVodTarget.fn.apply(homeVodTarget.thisArg, []));
        } catch (err) {
          g.console.warn("homeVod failed:", err && err.message ? err.message : String(err));
        }
      }
    }
    return JSON.stringify({ home: homeRaw, homeVod: homeVodRaw });
  };
})(globalThis);
"#;
