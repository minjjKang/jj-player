package dev.jj.player.player.gesture

/** One pointer owns either a direct seek or a scrub session through release/cancel. */
internal class SeekBarPress(
    private val startTarget: Long,
    private val start: (Long) -> Unit,
    private val tap: (Long) -> Unit,
    private val commit: (Long) -> Unit,
    private val cancel: () -> Unit
) {
    var dragging = false
        private set

    fun beginDrag() {
        if (dragging) return
        dragging = true
        start(startTarget)
    }

    fun release(target: Long) {
        if (dragging) commit(target) else tap(target)
    }

    fun cancelPress() {
        if (dragging) cancel()
    }

    companion object {
        const val HOLD_MS = 140L
    }
}
