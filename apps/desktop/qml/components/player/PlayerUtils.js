.pragma library

function computeAmbientHue(seedText) {
    var palette = [
        "#B87333", "#2B6E8C", "#7A4E78", "#3E735E",
        "#9C4A4A", "#48638A", "#8C6D3B", "#3A7578",
        "#6E5A8A", "#8F5742", "#4F6D5A", "#5B5F8C"
    ]
    var s = String(seedText || "").trim()
    if (s.length === 0) return "#2B6E8C"
    var hash = 2166136261
    for (var i = 0; i < s.length; ++i) {
        hash ^= s.charCodeAt(i)
        hash = (hash * 16777619) >>> 0
    }
    return palette[hash % palette.length]
}

function formatTimecode(sec) {
    var total = Math.max(0, Math.floor(Number(sec || 0)))
    var h = Math.floor(total / 3600)
    var m = Math.floor((total % 3600) / 60)
    var s = total % 60
    var pad = function(n) { return String(n).padStart(2, "0") }
    return h > 0 ? (pad(h) + ":" + pad(m) + ":" + pad(s)) : (pad(m) + ":" + pad(s))
}

function parseBoolSetting(rawValue, fallback) {
    var raw = String(rawValue || "").trim().toLowerCase()
    if (raw === "true" || raw === "1" || raw === "yes" || raw === "on") return true
    if (raw === "false" || raw === "0" || raw === "no" || raw === "off") return false
    return fallback
}

function extractTitleFromPath(pathStr) {
    if (!pathStr) return "Irisoptic Media"
    var cleaned = String(pathStr).replace(/\\/g, "/")
    var parts = cleaned.split("/")
    var last = parts.length > 0 ? parts[parts.length - 1] : cleaned
    return last.length > 0 ? last : cleaned
}

function buildFullHeaders(rawHeaders, ua, ref) {
    var out = []
    var seen = {}
    if (rawHeaders && rawHeaders.length > 0) {
        for (var i = 0; i < rawHeaders.length; ++i) {
            var item = rawHeaders[i] || {}
            var hn = String(item.name || item.key || "").trim()
            var hv = String(item.value || "").trim()
            if (hn.length > 0 && hv.length > 0 && !seen[hn.toLowerCase()]) {
                seen[hn.toLowerCase()] = true
                out.push({ name: hn, value: hv })
            }
        }
    }
    var uaStr = String(ua || "").trim()
    if (uaStr.length > 0 && !seen["user-agent"]) out.push({ name: "User-Agent", value: uaStr })
    var refStr = String(ref || "").trim()
    if (refStr.length > 0 && !seen["referer"]) out.push({ name: "Referer", value: refStr })
    return out
}

function mergeHeaderLists(primary, secondary) {
    return buildFullHeaders((primary || []).concat(secondary || []), "", "")
}

function extractUaRef(headersList) {
    var ua = ""
    var ref = ""
    var list = headersList || []
    for (var i = 0; i < list.length; ++i) {
        var hn = String(list[i].name || list[i].key || "").toLowerCase()
        var hv = String(list[i].value || "")
        if (hn === "user-agent" && ua.length === 0) ua = hv
        else if (hn === "referer" && ref.length === 0) ref = hv
    }
    return { ua: ua, ref: ref }
}

function extractUrlOrigin(rawUrl) {
    var m = String(rawUrl || "").trim().match(/^(https?):\/\/([^\/?#]+)/i)
    return m ? (m[1].toLowerCase() + "://" + m[2] + "/") : ""
}

function isLocalProxyUrl(rawUrl) {
    return /^https?:\/\/(?:127\.0\.0\.1|localhost|\[::1\])(?::\d+)?(?:\/|$)/i.test(String(rawUrl || "").trim())
}

function ensurePlayReferer(headersList, playUrl, pageUrl) {
    var out = buildFullHeaders(headersList, "", "")
    for (var i = 0; i < out.length; ++i) {
        if (String(out[i].name || "").toLowerCase() === "referer") return out
    }
    var fallbackRef = extractUrlOrigin(pageUrl)
    if (fallbackRef.length === 0 && !isLocalProxyUrl(playUrl)) fallbackRef = extractUrlOrigin(playUrl)
    if (fallbackRef.length > 0) out.push({ name: "Referer", value: fallbackRef })
    return out
}

function parsePlayTargetArgs(argCount, arg0, arg1, arg2, arg3, arg4, arg5) {
    var urlPattern = /^(https?:\/\/|ffmpeg:\/\/|file:\/\/|[a-zA-Z]:[\\/])/i
    var isCompactSig = argCount <= 4
        && (Array.isArray(arg2)
            || (typeof arg3 === "object" && arg3 !== null)
            || (urlPattern.test(String(arg0 || "")) && !urlPattern.test(String(arg1 || ""))))
    if (isCompactSig) {
        var compactMeta = (arg3 && typeof arg3 === "object") ? arg3 : null
        return {
            url: arg0 ? String(arg0) : "",
            title: arg1 ? String(arg1) : "",
            explicitHeaders: Array.isArray(arg2) ? arg2 : null,
            watchMeta: compactMeta,
            userAgent: "",
            referer: "",
            episodeName: compactMeta && compactMeta.episodeName ? String(compactMeta.episodeName) : ""
        }
    }
    return {
        title: arg0 ? String(arg0) : "",
        url: arg1 ? String(arg1) : "",
        userAgent: arg2 ? String(arg2) : "",
        referer: arg3 ? String(arg3) : "",
        episodeName: arg4 ? String(arg4) : "",
        watchMeta: (arg5 && typeof arg5 === "object") ? arg5 : null,
        explicitHeaders: null
    }
}

function findSelectedVideoCodec(videoTracks) {
    var vt = videoTracks || []
    for (var i = 0; i < vt.length; ++i) {
        if (vt[i] && vt[i].selected && vt[i].codec) return String(vt[i].codec)
    }
    return vt.length > 0 && vt[0].codec ? String(vt[0].codec) : ""
}

function buildHeaderDetails(siteKey, lineName, codec, startupLatency) {
    return [
        siteKey || "",
        lineName || "",
        codec || "",
        startupLatency >= 0 ? ("起播 " + startupLatency + " ms") : ""
    ].filter(Boolean).join(" · ")
}

function resolveInitialIndices(watchMeta) {
    var lineIdx = 0
    var epIdx = 0
    if (watchMeta) {
        if (watchMeta.activeLineIdx !== undefined && watchMeta.activeLineIdx !== null) lineIdx = Number(watchMeta.activeLineIdx)
        else if (watchMeta.lineIndex !== undefined && watchMeta.lineIndex !== null) lineIdx = Number(watchMeta.lineIndex)
        if (watchMeta.activeEpIdx !== undefined && watchMeta.activeEpIdx !== null) epIdx = Number(watchMeta.activeEpIdx)
        else if (watchMeta.episodeIndex !== undefined && watchMeta.episodeIndex !== null) epIdx = Number(watchMeta.episodeIndex)
    }
    var startMs = Number((watchMeta && (watchMeta.startPositionMs !== undefined ? watchMeta.startPositionMs
        : (watchMeta.start_position_ms !== undefined ? watchMeta.start_position_ms : watchMeta.position_ms))) || 0)
    return {
        lineIndex: lineIdx,
        episodeIndex: epIdx,
        pendingSeekSeconds: startMs > 1000 ? (startMs / 1000.0) : 0
    }
}

function buildWatchHistoryRecord(meta, activeMediaTitle, activeEpisodeName, posMs, durMs) {
    return {
        configId: String(meta.configId || "desktop-active-config"),
        siteKey: String(meta.siteKey || ""),
        itemId: String(meta.itemId || ""),
        title: String(meta.title || activeMediaTitle || "未命名影片"),
        posterUrl: String(meta.posterUrl || ""),
        lineKey: String(meta.lineKey || ""),
        episodeKey: String(meta.episodeKey || ""),
        episodeName: String(meta.episodeName || activeEpisodeName || ""),
        position_ms: posMs,
        duration_ms: durMs
    }
}

function mergeResolvedWatchMeta(meta, target, episodeName, fullHeaders, lineIdx, epIdx) {
    return Object.assign({}, meta, {
        lineKey: String(target.lineKey || ""),
        episodeKey: String(target.epKey || ""),
        episodeName: episodeName,
        headers: fullHeaders,
        lineIndex: lineIdx,
        activeLineIdx: lineIdx,
        episodeIndex: epIdx,
        activeEpIdx: epIdx
    })
}

function normalizeQualityOptions(rawList) {
    var len = (rawList && typeof rawList.length === "number") ? rawList.length : 0
    var out = []
    for (var i = 0; i < len && out.length < 8; ++i) {
        var it = rawList[i]
        if (!it || !it.url) continue
        var url = String(it.url).trim()
        if (url.length === 0) continue
        var quality = String(it.quality || "").trim().toLowerCase()
        var label = String(it.label || "").trim()
        if (label.length === 0) label = quality.length > 0 && quality !== "unknown" ? quality.toUpperCase() : "默认"
        out.push({
            quality: quality.length > 0 ? quality : "unknown",
            label: label,
            url: url,
            format: it.format ? String(it.format) : "",
            adaptive: Boolean(it.adaptive)
        })
    }
    return out
}

function filterAvailableQualities(options, failedMap) {
    var len = (options && typeof options.length === "number") ? options.length : 0
    var failed = failedMap || {}
    var out = []
    for (var i = 0; i < len; ++i) {
        if (options[i] && options[i].url && !failed[options[i].url]) out.push(options[i])
    }
    return out
}

function pickPreferredQualityIndex(options, preferredKey) {
    var len = (options && typeof options.length === "number") ? options.length : 0
    if (len === 0) return -1
    var pref = String(preferredKey || "").trim().toLowerCase()
    if (pref.length > 0 && pref !== "unknown") {
        for (var i = 0; i < len; ++i) {
            if (options[i] && String(options[i].quality || "").toLowerCase() === pref) return i
        }
    }
    return 0
}

function findNextUntriedQuality(options, failedMap, currentUrl) {
    var len = (options && typeof options.length === "number") ? options.length : 0
    var failed = failedMap || {}
    for (var i = 0; i < len; ++i) {
        var u = options[i] ? options[i].url : ""
        if (u && u !== currentUrl && !failed[u]) return options[i]
    }
    return null
}

function buildPipelineStages(ctx) {
    var hasUrl = ctx.activeMediaUrl && ctx.activeMediaUrl.length > 0
    var hasErr = ctx.playerError && ctx.playerError.length > 0
    var resolving = ctx.pendingLineResolve || ctx.pendingSniffResolve
    return [
        {
            name: "目录",
            ok: ctx.hasLines || hasUrl,
            busy: false,
            detail: ctx.hasLines ? (ctx.lineCount + " 线路") : (hasUrl ? "直连" : "待加载")
        },
        {
            name: "解析",
            ok: !resolving && hasUrl && !hasErr,
            busy: resolving,
            detail: ctx.pendingSniffResolve ? "嗅探中"
                : ctx.pendingLineResolve ? "解析中"
                : (hasErr ? "异常" : (hasUrl ? "就绪" : "待命"))
        },
        {
            name: "分片",
            ok: ctx.hasLoadedCurrentStream && ctx.bufferingPercent >= 100 && !hasErr,
            busy: ctx.isBuffering,
            detail: ctx.bufferingPercent < 100 ? (ctx.bufferingPercent + "%")
                : (ctx.startupLatency >= 0 ? (ctx.startupLatency + " ms")
                : (ctx.hasLoadedCurrentStream ? "流畅" : "缓冲"))
        },
        {
            name: "硬解",
            ok: ctx.hwdecEnabled && (ctx.selectedVideoCodec.length > 0 || ctx.hasLoadedCurrentStream),
            busy: false,
            detail: !ctx.hwdecEnabled ? "软解"
                : (ctx.selectedVideoCodec.length > 0 ? ctx.selectedVideoCodec.toUpperCase() : "D3D11VA")
        }
    ]
}
