package app.irisoptic.uimobile.search

internal const val UnclassifiedSourceTier = 5

internal fun sourceTierLabel(tier: Int?): String = when (tier) {
    1 -> "4K 网盘"
    2 -> "在线站"
    3 -> "CMS 采集"
    4 -> "磁力"
    else -> "未分级"
}

internal val SourceSiteGroupUi.tierOrder: Int
    get() = tier?.takeIf { it in 1..4 } ?: UnclassifiedSourceTier

internal fun SourceSearchBuckets.tierHitCounts(): Map<Int, Int> {
    val counts = hits.groupingBy { it.tierOrder }.eachCount()
    return (1..UnclassifiedSourceTier).associateWith { counts[it] ?: 0 }
}

internal fun SourceSearchBuckets.forTier(tier: Int?): SourceSearchBuckets {
    if (tier == null) return this
    return copy(
        hits = hits.filter { it.tierOrder == tier },
        pending = pending.filter { it.tierOrder == tier },
        failed = failed.filter { it.tierOrder == tier },
        empty = empty.filter { it.tierOrder == tier },
    )
}
