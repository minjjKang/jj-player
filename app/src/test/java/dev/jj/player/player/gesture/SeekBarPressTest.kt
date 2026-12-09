package dev.jj.player.player.gesture

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekBarPressTest {
    private val calls = mutableListOf<String>()
    private fun press() = SeekBarPress(100, { calls += "start $it" }, { calls += "tap $it" },
        { calls += "commit $it" }, { calls += "cancel" })

    @Test fun quickTapHasOnlyOneCommitAndPendingCancellationDoesNothing() {
        press().cancelPress()
        press().release(102)
        assertEquals(listOf("tap 102"), calls)
    }

    @Test fun motionOrTimeoutStartsOnceAndReleaseUsesTheFinalPointer() {
        val p = press()
        p.beginDrag()
        p.beginDrag()
        p.release(300)
        assertEquals(listOf("start 100", "commit 300"), calls)
    }

    @Test fun cancellingADragRevertsThePreview() {
        val p = press()
        p.beginDrag()
        p.cancelPress()
        assertEquals(listOf("start 100", "cancel"), calls)
    }
}
