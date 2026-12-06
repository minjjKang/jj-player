package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrubPlaybackTest {
    private val calls = mutableListOf<String>()
    private val scrub = ScrubPlayback(
        pause = { calls += "pause" },
        play = { calls += "play" },
        setScrubbing = { calls += "scrubbing=$it" },
        seek = { target, fast -> calls += "seek=$target, fast=$fast" }
    )

    @Test
    fun `playing media pauses immediately and only resumes after the final exact seek`() {
        scrub.begin(wasPlaying = true)
        assertTrue(scrub.isActive)
        assertEquals(listOf("pause", "scrubbing=true"), calls)

        scrub.begin(wasPlaying = false)
        scrub.preview(1_000, fast = true)
        scrub.preview(1_000, fast = true)
        scrub.preview(2_000, fast = false)
        val previewCalls = listOf("pause", "scrubbing=true", "seek=1000, fast=true", "seek=2000, fast=false")
        assertEquals(previewCalls, calls)

        scrub.end(finalPositionMs = 2_150)
        assertFalse(scrub.isActive)
        assertEquals(previewCalls + listOf("scrubbing=false", "seek=2150, fast=false", "play"), calls)
    }

    @Test
    fun `paused media stays paused after a preview and commit`() {
        scrub.begin(wasPlaying = false)
        scrub.preview(500, fast = true)
        scrub.end(finalPositionMs = 500)
        assertEquals(
            listOf("pause", "scrubbing=true", "seek=500, fast=true", "scrubbing=false", "seek=500, fast=false"),
            calls
        )
    }

    @Test
    fun `explicit pause cancels pending resume and cancellation restores the original position`() {
        scrub.begin(wasPlaying = true)
        scrub.cancelResume()
        scrub.end(finalPositionMs = 900)
        assertEquals(listOf("pause", "scrubbing=true", "scrubbing=false", "seek=900, fast=false"), calls)
    }

    @Test
    fun `teardown disables scrub mode without playing and ignores stale gesture callbacks`() {
        scrub.begin(wasPlaying = true)
        scrub.end(resumePlayback = false)
        scrub.preview(500, fast = true)
        scrub.end(finalPositionMs = 900)
        assertEquals(listOf("pause", "scrubbing=true", "scrubbing=false"), calls)
    }
}
