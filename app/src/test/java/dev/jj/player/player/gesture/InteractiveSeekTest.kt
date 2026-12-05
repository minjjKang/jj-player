package dev.jj.player.player.gesture

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class InteractiveSeekTest {
    @Test
    fun quickBarTapSeeksOnDownAndKeepsThePlayingClockRunning() = runBlocking {
        val events = mutableListOf<String>()
        val scrubber = SeekScrubber(this, { events += "pause" }, {}, { events += "seek $it" })
        scrubber.onStart(isLocalMedia = false, prepareDuringDrag = true, prepareFirstTarget = true)
        scrubber.onUpdate(10_017)
        assertEquals(listOf("seek 10017"), events)
        scrubber.onCommit(10_017)
        assertEquals(listOf("seek 10017"), events)
    }

    @Test
    fun movingTheBarPausesAndCommitsTheFinalCoordinate() = runBlocking {
        val events = mutableListOf<String>()
        val scrubber = SeekScrubber(this, { events += "pause" }, { events += "finish" },
            { events += "seek $it" }, seekSyncFrame = { events += "sync $it" }, nowMs = { 0L })
        scrubber.onStart(isLocalMedia = false, prepareDuringDrag = true, prepareFirstTarget = true)
        scrubber.onUpdate(14_025)
        scrubber.onUpdate(15_200)
        scrubber.onCommit(16_011)
        assertEquals(listOf("seek 14025", "pause", "seek 16011", "finish"), events)
    }

    @Test
    fun nativeNetworkScrubsShowSyncFramesAndRestoreExactOriginOnCancel() = runBlocking {
        val events = mutableListOf<String>()
        val scrubber = SeekScrubber(this, {}, {}, { events += "exact $it" }, seekSyncFrame = { events += "sync $it" })
        scrubber.onStart(isLocalMedia = false, highResolution = true, prepareDuringDrag = true)
        scrubber.onUpdate(12_000)
        scrubber.onRevert(8_080)
        assertEquals(listOf("sync 12000", "exact 8080"), events)
    }
}
