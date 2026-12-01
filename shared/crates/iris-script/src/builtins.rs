//! Built-in virtual ES modules for TVBox `assets://` imports (e.g. `cheerio`, `crypto-js`, `uri`, `gbk`).

/// Returns the ES Module source for a built-in `assets://` specifier, or `None` if not an `assets://` module.
pub(crate) fn builtin_module_source(specifier: &str) -> Option<&'static str> {
    if !specifier.starts_with("assets://") {
        return None;
    }
    let lower = specifier.to_ascii_lowercase();
    if lower.contains("cheerio") {
        Some(CHEERIO_MODULE_JS)
    } else if lower.contains("crypto") {
        Some(CRYPTO_JS_MODULE_JS)
    } else if lower.contains("uri") {
        Some(URI_MODULE_JS)
    } else if lower.contains("gbk") {
        Some(GBK_MODULE_JS)
    } else {
        Some(EMPTY_ASSET_MODULE_JS)
    }
}

const CHEERIO_MODULE_JS: &str = r#"
function parseJsonSafe(raw, fallback) {
  try {
    return JSON.parse(raw);
  } catch (_) {
    return fallback;
  }
}

function selectHtml(html, selector) {
  var raw = globalThis.__iris_html_select(String(html || ""), String(selector || ""), "html");
  var arr = parseJsonSafe(raw, []);
  return Array.isArray(arr) ? arr : [];
}

function extractNode(fragmentHtml, mode) {
  var raw = globalThis.__iris_html_extract(String(fragmentHtml || ""), String(mode || ""));
  var parsed = parseJsonSafe(raw, { found: false, value: "" });
  return parsed && parsed.found ? parsed.value : undefined;
}

function makeCollection(elements) {
  var list = Array.isArray(elements) ? elements : [];

  var api = {
    __iris_elements: list,
    get length() {
      return list.length;
    },
    find: function (selector) {
      var found = [];
      var sel = String(selector || "").trim();
      if (!sel) {
        return makeCollection(found);
      }
      for (var i = 0; i < list.length; i++) {
        var matches = selectHtml(list[i], sel);
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    text: function () {
      var out = "";
      for (var i = 0; i < list.length; i++) {
        var val = extractNode(list[i], "text");
        if (typeof val === "string") {
          out += val;
        }
      }
      return out;
    },
    html: function () {
      if (list.length === 0) {
        return null;
      }
      var val = extractNode(list[0], "inner_html");
      return typeof val === "string" ? val : "";
    },
    attr: function (name) {
      if (list.length === 0 || !name) {
        return undefined;
      }
      return extractNode(list[0], "attr:" + String(name));
    },
    eq: function (index) {
      var idx = Number(index);
      if (isNaN(idx)) {
        return makeCollection([]);
      }
      if (idx < 0) {
        idx = list.length + idx;
      }
      if (idx < 0 || idx >= list.length) {
        return makeCollection([]);
      }
      return makeCollection([list[idx]]);
    },
    first: function () {
      return api.eq(0);
    },
    last: function () {
      return api.eq(list.length - 1);
    },
    each: function (fn) {
      if (typeof fn !== "function") {
        return api;
      }
      for (var i = 0; i < list.length; i++) {
        var item = makeCollection([list[i]]);
        if (fn.call(item, i, item) === false) {
          break;
        }
      }
      return api;
    },
    map: function (fn) {
      var results = [];
      if (typeof fn === "function") {
        for (var i = 0; i < list.length; i++) {
          var item = makeCollection([list[i]]);
          var mapped = fn.call(item, i, item);
          if (mapped !== null && mapped !== undefined) {
            if (Array.isArray(mapped)) {
              for (var j = 0; j < mapped.length; j++) {
                results.push(mapped[j]);
              }
            } else {
              results.push(mapped);
            }
          }
        }
      }
      results.get = function () {
        return Array.prototype.slice.call(results);
      };
      results.toArray = results.get;
      return results;
    },
    get: function (index) {
      if (index === undefined) {
        return list.map(function (el) { return makeCollection([el]); });
      }
      var idx = Number(index);
      if (idx < 0) {
        idx = list.length + idx;
      }
      return idx >= 0 && idx < list.length ? makeCollection([list[idx]]) : undefined;
    },
    toArray: function () {
      return api.get();
    },
    toString: function () {
      return list.join("");
    }
  };

  for (var i = 0; i < list.length; i++) {
    api[i] = list[i];
  }
  return api;
}

export function load(html) {
  var rootHtml = typeof html === "string" ? html : String(html || "");
  function $(selector, context) {
    if (selector === null || selector === undefined) {
      return makeCollection([]);
    }
    if (typeof selector === "object" && Array.isArray(selector.__iris_elements)) {
      return makeCollection(selector.__iris_elements);
    }
    var sel = String(selector).trim();
    if (!sel) {
      return makeCollection([]);
    }
    if (sel.charAt(0) === "<") {
      return makeCollection([sel]);
    }
    if (context !== undefined && context !== null) {
      var ctxHtml =
        typeof context === "object" && Array.isArray(context.__iris_elements)
          ? context.__iris_elements.join("")
          : String(context);
      return makeCollection(selectHtml(ctxHtml, sel));
    }
    return makeCollection(selectHtml(rootHtml, sel));
  }
  $.html = function (target) {
    if (target === undefined) {
      return rootHtml;
    }
    if (typeof target === "object" && Array.isArray(target.__iris_elements)) {
      return target.__iris_elements.join("");
    }
    return String(target || "");
  };
  $.text = function () {
    return makeCollection([rootHtml]).text();
  };
  $.root = function () {
    return makeCollection([rootHtml]);
  };
  return $;
}

function collectRecursive(node, key, out) {
  if (node === null || node === undefined || typeof node !== "object") {
    return;
  }
  if (Array.isArray(node)) {
    for (var i = 0; i < node.length; i++) {
      collectRecursive(node[i], key, out);
    }
    return;
  }
  if (Object.prototype.hasOwnProperty.call(node, key)) {
    out.push(node[key]);
  }
  var keys = Object.keys(node);
  for (var j = 0; j < keys.length; j++) {
    collectRecursive(node[keys[j]], key, out);
  }
}

function jp(path, data) {
  var obj = typeof data === "string" ? parseJsonSafe(data, null) : data;
  if (obj === null || obj === undefined) {
    return [];
  }
  var expr = String(path || "").trim();
  if (!expr) {
    return [];
  }
  if (expr === "$") {
    return [obj];
  }
  if (expr.indexOf("$.") === 0) {
    expr = expr.slice(2);
  } else if (expr.charAt(0) === "$") {
    expr = expr.slice(1);
  }
  if (expr.indexOf("..") === 0) {
    var recKey = expr.slice(2).split(".")[0];
    var found = [];
    collectRecursive(obj, recKey, found);
    return found;
  }
  var tokens = [];
  var re = /([^.\[\]]+)|\[(\*|\d+|'[^']*'|"[^"]*")\]/g;
  var m;
  while ((m = re.exec(expr)) !== null) {
    var tok = m[1] !== undefined ? m[1] : m[2];
    if (
      (tok.charAt(0) === "'" && tok.charAt(tok.length - 1) === "'") ||
      (tok.charAt(0) === '"' && tok.charAt(tok.length - 1) === '"')
    ) {
      tok = tok.slice(1, -1);
    }
    tokens.push(tok);
  }
  var current = [obj];
  for (var i = 0; i < tokens.length; i++) {
    var key = tokens[i];
    var next = [];
    for (var j = 0; j < current.length; j++) {
      var cur = current[j];
      if (cur === null || cur === undefined || typeof cur !== "object") {
        continue;
      }
      if (key === "*") {
        if (Array.isArray(cur)) {
          for (var k = 0; k < cur.length; k++) {
            next.push(cur[k]);
          }
        } else {
          var ks = Object.keys(cur);
          for (var k2 = 0; k2 < ks.length; k2++) {
            next.push(cur[ks[k2]]);
          }
        }
      } else if (Object.prototype.hasOwnProperty.call(cur, key)) {
        next.push(cur[key]);
      }
    }
    current = next;
  }
  return current;
}

function jinja2(template, ctx) {
  var tpl = String(template || "");
  if (!ctx || typeof ctx !== "object") {
    return tpl;
  }
  return tpl.replace(/\{\{\s*([a-zA-Z0-9_$.]+)\s*\}\}/g, function (_, path) {
    var parts = path.split(".");
    var val = ctx;
    for (var i = 0; i < parts.length; i++) {
      if (val === null || val === undefined) {
        return "";
      }
      val = val[parts[i]];
    }
    return val === null || val === undefined ? "" : String(val);
  });
}

const cheerio = {
  load: load,
  jp: jp,
  jinja2: jinja2,
  pdfa: function (html, rule) { return globalThis.pdfa ? globalThis.pdfa(html, rule) : []; },
  pdfh: function (html, rule) { return globalThis.pdfh ? globalThis.pdfh(html, rule) : ""; },
  pd: function (html, rule, baseUrl) { return globalThis.pd ? globalThis.pd(html, rule, baseUrl) : ""; }
};

export { jp, jinja2 };
export default cheerio;
"#;

const CRYPTO_JS_MODULE_JS: &str = r#"
function makeWordArray(text) {
  var str = text === undefined || text === null ? "" : String(text);
  return {
    __iris_text: str,
    toString: function (encoder) {
      if (encoder && typeof encoder.stringify === "function") {
        return encoder.stringify(this);
      }
      return str;
    }
  };
}

function toHex(str) {
  var out = "";
  for (var i = 0; i < str.length; i++) {
    var code = str.charCodeAt(i).toString(16);
    out += code.length < 2 ? "0" + code : code;
  }
  return out;
}

function fromHex(hex) {
  var clean = String(hex || "").replace(/[^0-9a-fA-F]/g, "");
  var out = "";
  for (var i = 0; i + 1 < clean.length; i += 2) {
    out += String.fromCharCode(parseInt(clean.slice(i, i + 2), 16));
  }
  return out;
}

export const enc = {
  Utf8: {
    parse: function (str) {
      return makeWordArray(str);
    },
    stringify: function (wa) {
      if (!wa) return "";
      return typeof wa.__iris_text === "string" ? wa.__iris_text : String(wa);
    }
  },
  Base64: {
    parse: function (b64) {
      return makeWordArray(globalThis.__iris_base64_decode(String(b64 || "")));
    },
    stringify: function (wa) {
      var text = wa && typeof wa.__iris_text === "string" ? wa.__iris_text : String(wa || "");
      return globalThis.__iris_base64_encode(text);
    }
  },
  Hex: {
    parse: function (hex) {
      return makeWordArray(fromHex(hex));
    },
    stringify: function (wa) {
      var text = wa && typeof wa.__iris_text === "string" ? wa.__iris_text : String(wa || "");
      return toHex(text);
    }
  }
};

export function MD5(input) {
  var text = input && typeof input.__iris_text === "string" ? input.__iris_text : String(input || "");
  return makeWordArray(globalThis.__iris_md5(text));
}

export const mode = {
  CBC: "CBC",
  ECB: "ECB",
  CFB: "CFB",
  OFB: "OFB",
  CTR: "CTR"
};

export const pad = {
  Pkcs7: "Pkcs7",
  ZeroPadding: "ZeroPadding",
  NoPadding: "NoPadding"
};

export const AES = {
  encrypt: function (message) {
    return makeWordArray(message && typeof message.__iris_text === "string" ? message.__iris_text : String(message || ""));
  },
  decrypt: function (ciphertext) {
    return makeWordArray(ciphertext && typeof ciphertext.__iris_text === "string" ? ciphertext.__iris_text : String(ciphertext || ""));
  }
};

const CryptoJS = {
  MD5: MD5,
  enc: enc,
  mode: mode,
  pad: pad,
  AES: AES
};

globalThis.CryptoJS = CryptoJS;
export default CryptoJS;
"#;

const URI_MODULE_JS: &str = r#"
function URI(raw) {
  if (!(this instanceof URI)) {
    return new URI(raw);
  }
  this._raw = raw === undefined || raw === null ? "" : String(raw);
}

URI.prototype.toString = function () {
  return this._raw;
};

URI.prototype.href = function (val) {
  if (val !== undefined) {
    this._raw = String(val);
    return this;
  }
  return this._raw;
};

URI.prototype.absoluteTo = function (base) {
  return new URI(globalThis.__iris_resolve_url(String(base || ""), this._raw));
};

URI.prototype.resolve = function (base) {
  return this.absoluteTo(base);
};

globalThis.URI = URI;
export default URI;
"#;

const GBK_MODULE_JS: &str = r#"
export function gbkTool() {
  return {
    encode: function (str) {
      try {
        return encodeURIComponent(String(str || ""));
      } catch (_) {
        return String(str || "");
      }
    },
    decode: function (str) {
      try {
        return decodeURIComponent(String(str || ""));
      } catch (_) {
        return String(str || "");
      }
    }
  };
}

export default gbkTool;
"#;

const EMPTY_ASSET_MODULE_JS: &str = "export default {};\n";
