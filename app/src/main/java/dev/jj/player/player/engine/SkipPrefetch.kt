package dev.jj.player.player.engine

/** Rate-limits playback prefetch and avoids repeating offsets shared by successive skip targets. */
internal class SkipPrefetch {
    private var lastPositionMs: Long? = null
    private var lastOffsets = emptySet<Long>()

    fun offsets(
        positionMs: Long,
        durationMs: Long,
        skipDeltaMs: Long,
        seekOffset: (Long) -> Long?
    ): List<Long> {
        if (durationMs <= 0L) return emptyList()
        val previous = lastPositionMs
        if (previous == null || positionMs < previous) {
            lastPositionMs = positionMs
            return emptyList()
        }
        if (positionMs - previous < 2_000L) return emptyList()
        lastPositionMs = positionMs
        val targets = setOf(
            positionMs + minOf(skipDeltaMs, (durationMs - positionMs).coerceAtLeast(0L)),
            (positionMs - skipDeltaMs).coerceAtLeast(0L)
        )
        val offsets = targets.mapNotNull(seekOffset).toSet()
        val changed = offsets - lastOffsets
        lastOffsets = offsets
        return changed.toList()
    }

    fun resetPosition() {
        lastPositionMs = null
    }

    fun clear() {
        resetPosition()
        lastOffsets = emptySet()
    }
}
