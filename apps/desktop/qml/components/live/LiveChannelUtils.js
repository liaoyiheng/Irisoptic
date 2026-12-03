.pragma library

function channelUrls(channelObj) {
    if (!channelObj) return []
    if (channelObj.urls && channelObj.urls.length > 0) return channelObj.urls
    return channelObj.url ? [String(channelObj.url)] : []
}

function isSameChannel(a, b) {
    if (!a || !b) return false
    if (a === b) return true
    var ua = (a.urls && a.urls.length > 0) ? String(a.urls[0] || "") : String(a.url || "")
    var ub = (b.urls && b.urls.length > 0) ? String(b.urls[0] || "") : String(b.url || "")
    return String(a.name || "") === String(b.name || "") && ua === ub
}

function channelKey(channelObj) {
    if (!channelObj) return ""
    var urls = channelUrls(channelObj)
    return String(channelObj.name || "") + "::" + (urls.length > 0 ? String(urls[0] || "") : "")
}

function detectProto(urlStr) {
    var lower = String(urlStr || "").toLowerCase()
    if (lower.indexOf(".m3u8") >= 0) return "HLS"
    if (lower.indexOf(".flv") >= 0) return "FLV"
    if (lower.indexOf("rtmp://") === 0) return "RTMP"
    if (lower.indexOf("rtsp://") === 0) return "RTSP"
    return "LIVE"
}

function formatChannelNo(idx) {
    var n = Math.max(0, idx) + 1
    return n < 10 ? ("0" + n) : String(n)
}

function formatLiveError(rawErr) {
    var raw = String(rawErr || "").trim()
    if (raw.length === 0) return "当前直播源无法连接，请检查网络或切换其他直播源"
    var lower = raw.toLowerCase()
    if (lower.indexOf("timeout") >= 0 || lower.indexOf("timed out") >= 0) {
        return "直播源连接超时，请检查网络或切换其他直播源"
    }
    if (lower.indexOf("404") >= 0 || lower.indexOf("not found") >= 0) {
        return "直播源地址无效或已失效（404），请更换订阅链接"
    }
    if (lower.indexOf("401") >= 0 || lower.indexOf("403") >= 0 || lower.indexOf("unauthorized") >= 0 || lower.indexOf("forbidden") >= 0) {
        return "直播源拒绝访问，请检查订阅权限或切换其他直播源"
    }
    if (lower.indexOf("network error") >= 0 || lower.indexOf("request failed") >= 0
            || lower.indexOf("http://") >= 0 || lower.indexOf("https://") >= 0
            || lower.indexOf("connect") >= 0 || lower.indexOf("dns") >= 0
            || lower.indexOf("tls") >= 0 || lower.indexOf("ssl") >= 0
            || lower.indexOf("socket") >= 0 || lower.indexOf("eof") >= 0
            || /^[A-Za-z0-9\s:_\-\/\.\?\=&%]+$/.test(raw)) {
        return "当前直播源无法连接，请检查网络或切换其他直播源"
    }
    return raw.length > 72 ? (raw.slice(0, 72) + "…") : raw
}

function findEpgInfo(channelObj, xmltvGuide) {
    if (!channelObj || !xmltvGuide || !xmltvGuide.programs || xmltvGuide.programs.length === 0) {
        return { now: "", next: "" }
    }
    var epgId = String(channelObj.epg_id || "").trim().toLowerCase()
    var chName = String(channelObj.name || "").trim().toLowerCase()
    var matchedIds = {}
    if (epgId.length > 0) matchedIds[epgId] = true
    var chs = xmltvGuide.channels || []
    for (var c = 0; c < chs.length; ++c) {
        var ec = chs[c] || {}, cid = String(ec.id || "").trim().toLowerCase()
        if (cid === epgId || cid === chName) matchedIds[cid] = true
        var names = ec.display_names || []
        for (var n = 0; n < names.length; ++n) {
            var dn = String(names[n] || "").trim().toLowerCase()
            if (dn === chName || (epgId.length > 0 && dn === epgId)) matchedIds[cid] = true
        }
    }
    var nowMs = Date.now(), nowProg = "", nextProg = "", earliestNext = 0, progs = xmltvGuide.programs || []
    for (var p = 0; p < progs.length; ++p) {
        var pr = progs[p] || {}, pCid = String(pr.channel_id || "").trim().toLowerCase()
        if (!matchedIds[pCid] && pCid !== chName) continue
        var s = Number(pr.start_ms || 0), e = Number(pr.end_ms || 0)
        if (s <= nowMs && e > nowMs) nowProg = String(pr.title || "")
        else if (s > nowMs && (earliestNext === 0 || s < earliestNext)) {
            earliestNext = s
            nextProg = String(pr.title || "")
        }
    }
    return { now: nowProg, next: nextProg }
}
