package app.irisoptic.player.exo

/** Bytes counted from a monotonic clock. Each transfer retains the epoch it opened in. */
class ExoMediaTransferTracker(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private data class Sample(val timeMs: Long, val bytes: Long)

    private val samples = ArrayDeque<Sample>()
    private var generation = 0L
    private var startedAtMs: Long? = null
    private var bytesInWindow = 0L

    @Synchronized
    fun beginTransfer(): Long {
        startSampling(generation)
        return generation
    }

    @Synchronized
    internal fun currentEpoch(): Long = generation

    @Synchronized
    internal fun startSampling(epoch: Long) {
        if (epoch == generation && startedAtMs == null) startedAtMs = nowMs()
    }

    @Synchronized
    fun addBytes(transferGeneration: Long, bytes: Int) {
        if (transferGeneration != generation || bytes <= 0) return
        val now = nowMs()
        expire(now)
        val previous = samples.lastOrNull()
        if (previous?.timeMs == now) samples.removeLast()
        samples.addLast(Sample(now, bytes + (previous?.takeIf { it.timeMs == now }?.bytes ?: 0)))
        bytesInWindow += bytes
    }

    @Synchronized
    fun bytesPerSecond(): Long? {
        val startedAt = startedAtMs ?: return null
        val now = nowMs()
        expire(now)
        val elapsed = (now - startedAt).coerceAtMost(WINDOW_MS)
        if (elapsed <= 0) return null
        return (bytesInWindow * 1000.0 / elapsed).toLong()
    }

    @Synchronized
    fun reset() {
        generation++
        startedAtMs = null
        samples.clear()
        bytesInWindow = 0
    }

    private fun expire(now: Long) {
        while (samples.firstOrNull()?.let { it.timeMs <= now - WINDOW_MS } == true) {
            bytesInWindow -= samples.removeFirst().bytes
        }
    }

    private companion object { const val WINDOW_MS = 3_000L }
}
