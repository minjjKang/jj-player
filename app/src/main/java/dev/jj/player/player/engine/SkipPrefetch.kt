package dev.jj.player.player.engine

/** Rate-limits playback prefetch and avoids repeating GOP ranges shared by successive skip targets. */
internal class SkipPrefetch {
    private var lastPositionMs: Long? = null
    private var lastRanges = emptySet<LongRange>()

    fun ranges(
        positionMs: Long,
        durationMs: Long,
        skipDeltaMs: Long,
        seekRange: (Long) -> LongRange?
    ): List<LongRange> {
        if (durationMs <= 0L || skipDeltaMs <= 0L) return emptyList()
        val previous = lastPositionMs
        if (previous == null || positionMs < previous) {
            lastPositionMs = positionMs
            return emptyList()
        }
        if (positionMs - previous < 2_000L) return emptyList()
        lastPositionMs = positionMs
        val forward = (minOf(positionMs, durationMs - skipDeltaMs) + skipDeltaMs).coerceAtLeast(0L)
        val backward = (maxOf(positionMs, skipDeltaMs) - skipDeltaMs).coerceAtMost(durationMs)
        val ranges = setOf(forward, backward).mapNotNull(seekRange).toSet()
        val changed = ranges - lastRanges
        lastRanges = ranges
        return changed.toList()
    }

    fun resetPosition() {
        lastPositionMs = null
    }

    fun clear() {
        resetPosition()
        lastRanges = emptySet()
    }
}
