.pragma library

function parsePlayCapabilityFromExt(rawExt) {
    var trimmed = String(rawExt || "").trim()
    if (trimmed.length === 0 || trimmed.charAt(0) !== "{") return ""
    try {
        var parsed = JSON.parse(trimmed)
        if (parsed && typeof parsed === "object") {
            var cap = String(parsed.playCapability || parsed.play_capability || "").trim().toLowerCase()
            if (cap === "m3u8" || cap === "pan" || cap === "parse" || cap === "none") return cap
        }
    } catch (err) {
        console.debug("[SiteCapabilityUtils] ignored invalid site ext JSON:", err)
    }
    return ""
}

function parseSitePlayCapability(site) {
    if (!site) return ""
    var direct = String(site.playCapability || site.play_capability || "").trim().toLowerCase()
    if (direct === "m3u8" || direct === "pan" || direct === "parse" || direct === "none") return direct
    return parsePlayCapabilityFromExt(site.ext)
}

function resolveSitePlayCapability(sites, siteKey) {
    var key = String(siteKey || "").trim()
    var list = sites || []
    for (var i = 0; i < list.length; ++i) {
        if (String(list[i].key || "") === key) {
            return parseSitePlayCapability(list[i])
        }
    }
    return ""
}

function playCapabilityRank(cap) {
    var norm = String(cap || "").trim().toLowerCase()
    if (norm === "m3u8") return 0
    if (norm === "pan") return 1
    if (norm === "parse") return 2
    if (norm === "none") return 4
    return 3
}
