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
  var h = String(html || "");
  var raw = globalThis.__iris_html_select(h, String(selector || ""), "html");
  var arr = parseJsonSafe(raw, []);
  if ((!arr || arr.length === 0) && h.indexOf("<") !== -1) {
    raw = globalThis.__iris_html_select("<div>" + h + "</div>", String(selector || ""), "html");
    arr = parseJsonSafe(raw, []);
  }
  // If still empty, search with container as fragment
  if ((!arr || arr.length === 0) && h.indexOf("<") !== -1) {
    var rawTraverse = globalThis.__iris_html_traverse ? globalThis.__iris_html_traverse(h, "children", String(selector || "")) : "[]";
    var arrTrav = parseJsonSafe(rawTraverse, []);
    if (Array.isArray(arrTrav) && arrTrav.length > 0) {
      arr = arrTrav;
    }
  }
  return Array.isArray(arr) ? arr : [];
}

function extractNode(fragmentHtml, mode) {
  var raw = globalThis.__iris_html_extract(String(fragmentHtml || ""), String(mode || ""));
  var parsed = parseJsonSafe(raw, { found: false, value: "" });
  return parsed && parsed.found ? parsed.value : undefined;
}

function traverseHtml(fragmentHtml, op, selector) {
  var raw = globalThis.__iris_html_traverse ? globalThis.__iris_html_traverse(String(fragmentHtml || ""), String(op || ""), String(selector || "")) : "[]";
  var arr = parseJsonSafe(raw, []);
  return Array.isArray(arr) ? arr : [];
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
    children: function (selector) {
      var found = [];
      for (var i = 0; i < list.length; i++) {
        var matches = traverseHtml(list[i], "children", selector || "");
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    parent: function () {
      var found = [];
      for (var i = 0; i < list.length; i++) {
        var matches = traverseHtml(list[i], "parent", "");
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    next: function (selector) {
      var found = [];
      for (var i = 0; i < list.length; i++) {
        var matches = traverseHtml(list[i], "next", selector || "");
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    prev: function (selector) {
      var found = [];
      for (var i = 0; i < list.length; i++) {
        var matches = traverseHtml(list[i], "prev", selector || "");
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    siblings: function (selector) {
      var found = [];
      for (var i = 0; i < list.length; i++) {
        var matches = traverseHtml(list[i], "siblings", selector || "");
        for (var j = 0; j < matches.length; j++) {
          found.push(matches[j]);
        }
      }
      return makeCollection(found);
    },
    val: function () {
      if (list.length === 0) return "";
      var v = extractNode(list[0], "attr:value");
      if (v !== undefined && v !== null && v !== "") return v;
      v = extractNode(list[0], "attr:val");
      if (v !== undefined && v !== null && v !== "") return v;
      // Also search children if list[0] is container html
      var subInputs = selectHtml(list[0], "input");
      if (subInputs.length > 0) {
        var subV = extractNode(subInputs[0], "attr:value");
        if (subV !== undefined && subV !== null && subV !== "") return subV;
      }
      var matches = traverseHtml(list[0], "val", "");
      return matches.length > 0 ? matches[0] : "";
    },
    hasClass: function (cls) {
      if (list.length === 0) return false;
      var matches = traverseHtml(list[0], "has_class", cls);
      return matches.length > 0 && matches[0] === "true";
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
            results.push(mapped);
          }
        }
      }
      var outArr = results;
      outArr.get = function () {
        return outArr;
      };
      outArr.toArray = function () {
        return outArr;
      };
      return outArr;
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
    }
  };

  return api;
}

export function load(html) {
  var docHtml = String(html || "");
  var rootFn = function (selector, context) {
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
    return makeCollection(selectHtml(docHtml, sel));
  };

  rootFn.html = function (target) {
    if (target === undefined) {
      return docHtml;
    }
    if (typeof target === "object" && Array.isArray(target.__iris_elements)) {
      return target.__iris_elements.join("");
    }
    return String(target || "");
  };
  rootFn.text = function () {
    return makeCollection([docHtml]).text();
  };
  rootFn.root = function () {
    return makeCollection([docHtml]);
  };
  rootFn.load = load;
  return rootFn;
}

export default {
  load: load,
  pdfa: function (html, rule) { return globalThis.pdfa ? globalThis.pdfa(html, rule) : []; },
  pdfh: function (html, rule) { return globalThis.pdfh ? globalThis.pdfh(html, rule) : ""; },
  pd: function (html, rule, baseUrl) { return globalThis.pd ? globalThis.pd(html, rule, baseUrl) : ""; }
};
"#;

const CRYPTO_JS_MODULE_JS: &str = r#"
function parseJsonSafe(raw, fallback) {
  try {
    return JSON.parse(raw);
  } catch (_) {
    return fallback;
  }
}

function strToHex(str) {
  var utf8 = unescape(encodeURIComponent(String(str || "")));
  var hex = "";
  for (var i = 0; i < utf8.length; i++) {
    var b = utf8.charCodeAt(i).toString(16);
    if (b.length < 2) b = "0" + b;
    hex += b;
  }
  return hex;
}

function hexToStr(hex) {
  var str = "";
  for (var i = 0; i < hex.length; i += 2) {
    var code = parseInt(hex.substr(i, 2), 16);
    if (!isNaN(code)) str += String.fromCharCode(code);
  }
  try {
    return decodeURIComponent(escape(str));
  } catch (_) {
    return str;
  }
}

function hexToBase64(hex) {
  if (globalThis.__iris_hex_to_b64) {
    return globalThis.__iris_hex_to_b64(hex);
  }
  var bin = "";
  for (var i = 0; i < hex.length; i += 2) {
    bin += String.fromCharCode(parseInt(hex.substr(i, 2), 16) || 0);
  }
  return btoa(bin);
}

function base64ToHex(b64) {
  if (globalThis.__iris_b64_to_hex) {
    return globalThis.__iris_b64_to_hex(b64);
  }
  try {
    var bin = atob(b64);
    var hex = "";
    for (var i = 0; i < bin.length; i++) {
      var h = bin.charCodeAt(i).toString(16);
      if (h.length < 2) h = "0" + h;
      hex += h;
    }
    return hex;
  } catch (_) {
    return "";
  }
}

function WordArray(sigBytes, words, isHex) {
  this.sigBytes = sigBytes !== undefined ? sigBytes : 0;
  this.words = words || [];
}
WordArray.prototype = {
  toString: function (encoder) {
    var hex = "";
    for (var i = 0; i < this.words.length; i++) {
      var w = (this.words[i] >>> 0).toString(16);
      while (w.length < 8) w = "0" + w;
      hex += w;
    }
    hex = hex.substr(0, this.sigBytes * 2);
    if (encoder === Enc.Base64) {
      return hexToBase64(hex);
    }
    if (encoder === Enc.Hex) {
      return hex;
    }
    return hexToStr(hex);
  }
};

WordArray.create = function (words, sigBytes) {
  return new WordArray(sigBytes, words);
};

var Enc = {
  Utf8: {
    parse: function (str) {
      var hex = strToHex(str);
      return parseHexToWordArray(hex);
    },
    stringify: function (wa) {
      return wa.toString(Enc.Utf8);
    }
  },
  Base64: {
    parse: function (b64) {
      var hex = base64ToHex(b64);
      return parseHexToWordArray(hex);
    },
    stringify: function (wa) {
      return wa.toString(Enc.Base64);
    }
  },
  Hex: {
    parse: function (hex) {
      return parseHexToWordArray(hex);
    },
    stringify: function (wa) {
      return wa.toString(Enc.Hex);
    }
  },
  Latin1: {
    parse: function (str) {
      var hex = "";
      for (var i = 0; i < str.length; i++) {
        var h = str.charCodeAt(i).toString(16);
        if (h.length < 2) h = "0" + h;
        hex += h;
      }
      return parseHexToWordArray(hex);
    },
    stringify: function (wa) {
      return wa.toString(Enc.Latin1);
    }
  }
};

function parseHexToWordArray(hex) {
  var bytes = hex.length / 2;
  var words = [];
  for (var i = 0; i < hex.length; i += 8) {
    var chunk = hex.substr(i, 8);
    while (chunk.length < 8) chunk += "0";
    words.push(parseInt(chunk, 16));
  }
  return new WordArray(bytes, words);
}

function parseInputToHex(message) {
  if (!message) return "";
  if (typeof message === "string") {
    return strToHex(message);
  }
  if (message.words && Array.isArray(message.words)) {
    return message.toString(Enc.Hex);
  }
  return strToHex(String(message));
}

var CryptoJS = {
  enc: Enc,
  MD5: function (message) {
    var hex = parseInputToHex(message);
    var resHex = globalThis.__iris_crypto_hash ? globalThis.__iris_crypto_hash("md5", hex) : "";
    return parseHexToWordArray(resHex);
  },
  SHA1: function (message) {
    var hex = parseInputToHex(message);
    var resHex = globalThis.__iris_crypto_hash ? globalThis.__iris_crypto_hash("sha1", hex) : "";
    return parseHexToWordArray(resHex);
  },
  SHA256: function (message) {
    var hex = parseInputToHex(message);
    var resHex = globalThis.__iris_crypto_hash ? globalThis.__iris_crypto_hash("sha256", hex) : "";
    return parseHexToWordArray(resHex);
  },
  HmacSHA1: function (message, key) {
    var mHex = parseInputToHex(message);
    var kHex = parseInputToHex(key);
    var resHex = globalThis.__iris_crypto_hmac ? globalThis.__iris_crypto_hmac("sha1", mHex, kHex) : "";
    return parseHexToWordArray(resHex);
  },
  HmacSHA256: function (message, key) {
    var mHex = parseInputToHex(message);
    var kHex = parseInputToHex(key);
    var resHex = globalThis.__iris_crypto_hmac ? globalThis.__iris_crypto_hmac("sha256", mHex, kHex) : "";
    return parseHexToWordArray(resHex);
  },
  mode: {
    CBC: "CBC",
    ECB: "ECB"
  },
  pad: {
    Pkcs7: "Pkcs7",
    ZeroPadding: "ZeroPadding",
    NoPadding: "NoPadding"
  },
  AES: {
    encrypt: function (message, key, cfg) {
      cfg = cfg || {};
      var mHex = parseInputToHex(message);
      var kHex = parseInputToHex(key);
      var ivHex = cfg.iv ? parseInputToHex(cfg.iv) : "";
      var mode = cfg.mode ? String(cfg.mode) : "CBC";
      var padding = cfg.padding ? String(cfg.padding) : "Pkcs7";

      var resJson = globalThis.__iris_crypto_aes ? globalThis.__iris_crypto_aes("encrypt", mHex, kHex, ivHex, mode, padding) : '{"ok":false,"error":"no host"}';
      var parsed = parseJsonSafe(resJson, { ok: false, error: "bad json" });
      var ciphertextWa = parsed.ok ? parseHexToWordArray(parsed.hex) : parseHexToWordArray("");
      return {
        ciphertext: ciphertextWa,
        toString: function (encoder) {
          return ciphertextWa.toString(encoder || Enc.Base64);
        }
      };
    },
    decrypt: function (ciphertext, key, cfg) {
      cfg = cfg || {};
      var cHex = "";
      if (typeof ciphertext === "string") {
        cHex = base64ToHex(ciphertext);
      } else if (ciphertext && ciphertext.words) {
        cHex = ciphertext.toString(Enc.Hex);
      }
      var kHex = parseInputToHex(key);
      var ivHex = cfg.iv ? parseInputToHex(cfg.iv) : "";
      var mode = cfg.mode ? String(cfg.mode) : "CBC";
      var padding = cfg.padding ? String(cfg.padding) : "Pkcs7";

      var resJson = globalThis.__iris_crypto_aes ? globalThis.__iris_crypto_aes("decrypt", cHex, kHex, ivHex, mode, padding) : '{"ok":false,"error":"no host"}';
      var parsed = parseJsonSafe(resJson, { ok: false, error: "bad json" });
      return parsed.ok ? parseHexToWordArray(parsed.hex) : parseHexToWordArray("");
    }
  }
};

export default CryptoJS;
globalThis.CryptoJS = CryptoJS;
export { CryptoJS };
"#;

const GBK_MODULE_JS: &str = r#"
export function encode(str) {
  if (globalThis.__iris_gbk_encode) {
    return globalThis.__iris_gbk_encode(String(str || ""));
  }
  return encodeURIComponent(String(str || ""));
}

export function decode(str) {
  if (globalThis.__iris_gbk_decode) {
    return globalThis.__iris_gbk_decode(String(str || ""));
  }
  return decodeURIComponent(String(str || ""));
}

export function gbkTool() {
  return {
    encode: encode,
    decode: decode
  };
}

export default { encode: encode, decode: decode, gbkTool: gbkTool };
"#;

const URI_MODULE_JS: &str = r#"
function URI(raw) {
  if (!(this instanceof URI)) {
    return new URI(raw);
  }
  this._raw = raw === undefined || raw === null ? "" : String(raw);
}
URI.prototype.toString = function () { return this._raw; };
URI.prototype.href = function (val) {
  if (val !== undefined) { this._raw = String(val); return this; }
  return this._raw;
};
URI.prototype.absoluteTo = function (base) {
  return new URI(globalThis.__iris_resolve_url(String(base || ""), this._raw));
};
URI.prototype.resolve = function (base) { return this.absoluteTo(base); };
globalThis.URI = URI;
export default URI;
"#;

const EMPTY_ASSET_MODULE_JS: &str = "export default {};";
