package app.irisoptic.uimobile.player

private const val GestureUpdateIntervalNanos = 32_000_000L

internal fun shouldEmitThrottledGestureUpdate(
    lastNanos: Long?,
    nowNanos: Long,
    forceCommit: Boolean,
): Boolean = forceCommit || lastNanos == null || nowNanos - lastNanos >= GestureUpdateIntervalNanos
