.pragma library

var TIER_EXACT = 0
var TIER_PREFIX = 1
var TIER_CONTAINS = 2
var TIER_PARTIAL = 3
var TIER_UNRELATED = 4
var UNSET_SEQ = 999999999

var BRACKET_TAG_RE = /[\(\（\[【][^)\）\]】]{1,24}[\)\）\]】]/g
var PUNCT_OR_SPACE_RE = /[\s·•:：\-_/!！?？,，.。'"《》“”‘’\(\)（）\[\]【】]+/g

function compactText(raw) {
    return String(raw || "").trim().toLowerCase().replace(PUNCT_OR_SPACE_RE, "")
}

function stripBracketTags(raw) {
    var trimmed = String(raw || "").trim()
    var stripped = trimmed.replace(BRACKET_TAG_RE, " ").trim()
    return stripped.length > 0 ? stripped : trimmed
}

function titleRelevanceTier(title, query) {
    var trimmedQuery = String(query || "").trim()
    if (trimmedQuery.length === 0) return TIER_EXACT

    var rawQuery = compactText(trimmedQuery)
    if (rawQuery.length === 0) return TIER_EXACT

    var strippedQuery = compactText(stripBracketTags(trimmedQuery))
    if (strippedQuery.length === 0) strippedQuery = rawQuery

    var rawTitle = compactText(title)
    if (rawTitle.length === 0) return TIER_UNRELATED

    var strippedTitle = compactText(stripBracketTags(title))
    if (strippedTitle.length === 0) strippedTitle = rawTitle

    if (strippedTitle === strippedQuery || rawTitle === rawQuery) return TIER_EXACT
    if (strippedTitle.indexOf(strippedQuery) === 0 || rawTitle.indexOf(rawQuery) === 0) return TIER_PREFIX
    if (strippedTitle.indexOf(strippedQuery) >= 0 || rawTitle.indexOf(rawQuery) >= 0) return TIER_CONTAINS

    var rawTokens = trimmedQuery.toLowerCase().split(/\s+/)
    var tokens = []
    var seenTok = {}
    for (var i = 0; i < rawTokens.length; ++i) {
        var tok = compactText(rawTokens[i])
        if (tok.length > 0 && !seenTok[tok]) {
            seenTok[tok] = true
            tokens.push(tok)
        }
    }
    if (tokens.length >= 2) {
        var matchedTokens = 0
        for (var t = 0; t < tokens.length; ++t) {
            if (rawTitle.indexOf(tokens[t]) >= 0) ++matchedTokens
        }
        if (matchedTokens === tokens.length) return TIER_CONTAINS
        if (matchedTokens > 0) return TIER_PARTIAL
    }

    var uniqueChars = []
    var seenChar = {}
    for (var c = 0; c < strippedQuery.length; ++c) {
        var ch = strippedQuery.charAt(c)
        if (!seenChar[ch]) {
            seenChar[ch] = true
            uniqueChars.push(ch)
        }
    }
    if (uniqueChars.length >= 2) {
        var matchedChars = 0
        for (var k = 0; k < uniqueChars.length; ++k) {
            if (rawTitle.indexOf(uniqueChars[k]) >= 0) ++matchedChars
        }
        if (matchedChars >= 2 && matchedChars * 5 >= uniqueChars.length * 3) {
            return TIER_PARTIAL
        }
    }
    return TIER_UNRELATED
}

function hasRelevantItem(items, query) {
    if (!items || items.length === 0) return false
    var trimmed = String(query || "").trim()
    if (trimmed.length === 0) return true
    for (var i = 0; i < items.length; ++i) {
        var it = items[i] || {}
        if (titleRelevanceTier(it.title, trimmed) < TIER_UNRELATED) return true
    }
    return false
}

function validArrivalSeq(obj) {
    var seq = obj ? obj.arrivalSeq : undefined
    return (typeof seq === "number" && isFinite(seq) && seq >= 0) ? seq : UNSET_SEQ
}

function queueBucket(site) {
    var st = String((site && site.status) || "pending")
    var cnt = Number((site && site.count) || 0)
    if (st === "results" && cnt > 0) {
        return (site && site.hasRelevantMatch === false) ? 1 : 0
    }
    if (st === "searching" || st === "pending") return 2
    if (st === "failed") return 4
    if (st === "cancelled") return 5
    return 3
}

function sortSiteQueue(rows) {
    return (rows || []).map(function(row, idx) {
        return { row: row, idx: idx }
    }).sort(function(a, b) {
        var bucketA = queueBucket(a.row)
        var bucketB = queueBucket(b.row)
        if (bucketA !== bucketB) return bucketA - bucketB
        if (bucketA === 2) return a.idx - b.idx
        var seqA = validArrivalSeq(a.row)
        var seqB = validArrivalSeq(b.row)
        if (seqA !== seqB) return seqA - seqB
        return a.idx - b.idx
    }).map(function(entry) {
        return entry.row
    })
}

function sortSearchResults(items, query) {
    var q = String(query || "")
    return (items || []).map(function(item, idx) {
        return {
            item: item,
            idx: idx,
            tier: titleRelevanceTier(item ? item.title : "", q),
            seq: validArrivalSeq(item),
            itemIndex: (item && typeof item.itemIndex === "number" && isFinite(item.itemIndex)) ? item.itemIndex : idx
        }
    }).sort(function(a, b) {
        if (a.tier !== b.tier) return a.tier - b.tier
        if (a.seq !== b.seq) return a.seq - b.seq
        if (a.itemIndex !== b.itemIndex) return a.itemIndex - b.itemIndex
        return a.idx - b.idx
    }).map(function(entry) {
        return entry.item
    })
}
