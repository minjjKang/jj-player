package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkReadRecoveryTest {
    @Test
    fun `network EOF well before the advertised end still reconnects`() {
        assertTrue(shouldReconnect(positionMs = 45_000L, durationMs = 600_000L))
        assertTrue(shouldReconnect(positionMs = 1_000L, durationMs = 30_000L))
    }

    @Test
    fun `ordinary near end and short EOF complete playback`() {
        assertFalse(shouldReconnect(positionMs = 597_000L, durationMs = 600_000L))
        assertFalse(shouldReconnect(positionMs = 5_000L, durationMs = 10_000L))
        assertFalse(shouldReconnect(positionMs = 0L, durationMs = 60_000L))
    }

    @Test
    fun `HTTP MP4 sample read failure reconnects despite the EOF position`() {
        assertTrue(shouldReconnect(positionMs = 597_000L, durationMs = 600_000L, sampleFailure = true))
        assertTrue(shouldReconnect(positionMs = 5_000L, durationMs = 10_000L, sampleFailure = true))
        assertTrue(shouldReconnect(positionMs = 0L, durationMs = 0L, sampleFailure = true))
        assertFalse(shouldReconnect(isNetwork = false, positionMs = 5_000L, durationMs = 10_000L, sampleFailure = true))
    }

    @Test
    fun `an interrupted reopen can fail before reporting a length`() {
        assertTrue(shouldReconnect(positionMs = 5_000L, durationMs = 0L, interruptedReopen = true))
    }

    @Test
    fun `loopback HTTP startup failure starts recovery at the saved position`() {
        val savedPositionMs = 40_000L
        assertFalse(shouldReconnect(positionMs = savedPositionMs, durationMs = 0L))
        assertTrue(shouldReconnectAfterStartupFailure())

        val recovery = NetworkReadRecovery()
        val target = recovery.resumePosition(positionMs = savedPositionMs, durationMs = 0L)
        assertEquals(NetworkReadRecovery.Attempt(1, savedPositionMs), recovery.nextAttempt(target))
    }

    @Test
    fun `startup recovery requires a loopback HTTP input that never played or reported a length`() {
        assertFalse(shouldReconnectAfterStartupFailure(isHttp = false))
        assertFalse(shouldReconnectAfterStartupFailure(host = "192.168.0.1"))
        assertFalse(shouldReconnectAfterStartupFailure(hasPlayed = true))
        assertFalse(shouldReconnectAfterStartupFailure(durationMs = 1_000L))
    }

    @Test
    fun `an input that showed an interactive prompt keeps its existing startup failure handling`() {
        assertFalse(shouldReconnectAfterStartupFailure(interactivePromptShown = true))
    }

    @Test
    fun `reconnects stay bounded when subsequent inputs never reach their resume point`() {
        val recovery = NetworkReadRecovery()
        assertEquals(NetworkReadRecovery.Attempt(1, 40_000L), recovery.nextAttempt(40_000L))
        repeat(NetworkReadRecovery.MAX_ATTEMPTS - 1) { index ->
            recovery.onPlaybackTime(0L)
            val target = recovery.resumePosition(positionMs = 0L, durationMs = 0L)
            assertEquals(NetworkReadRecovery.Attempt(index + 2, 40_000L), recovery.nextAttempt(target))
        }
        assertNull(recovery.nextAttempt(40_000L))
    }

    @Test
    fun `HTTP loopback retries allow time for the upstream connection to recover`() {
        val recovery = NetworkReadRecovery()
        val delays = List(NetworkReadRecovery.MAX_ATTEMPTS) {
            checkNotNull(recovery.nextAttempt(40_000L)).delayMs(isLoopbackHttp = true)
        }

        assertEquals(listOf(600L, 2_500L, 6_000L), delays)
        assertNull(recovery.nextAttempt(40_000L))
    }

    @Test
    fun `other inputs keep the original retry delay`() {
        val recovery = NetworkReadRecovery()
        repeat(NetworkReadRecovery.MAX_ATTEMPTS) {
            val attempt = checkNotNull(recovery.nextAttempt(40_000L))
            assertEquals(600L, attempt.delayMs(isLoopbackHttp = false))
        }
        assertNull(recovery.nextAttempt(40_000L))
    }

    @Test
    fun `playback progress replenishes retries and a manual seek updates the resume point`() {
        val recovery = NetworkReadRecovery()
        recovery.nextAttempt(40_000L)
        recovery.onSeek(10_000L)
        assertEquals(10_000L, recovery.resumePosition(positionMs = 5_000L, durationMs = 60_000L))
        recovery.onPlaybackTime(14_999L)
        assertTrue(recovery.inProgress)
        recovery.onPlaybackTime(15_000L)
        assertFalse(recovery.inProgress)
        assertEquals(NetworkReadRecovery.Attempt(1, 15_000L), recovery.nextAttempt(15_000L))
    }

    @Test
    fun `a failure at the exact end resumes inside the media`() {
        val recovery = NetworkReadRecovery()
        assertEquals(9_000L, recovery.resumePosition(positionMs = 10_000L, durationMs = 10_000L))
        assertEquals(0L, recovery.resumePosition(positionMs = 800L, durationMs = 800L))
    }

    @Test
    fun `explicit retry renews the budget and retains the saved position`() {
        val recovery = NetworkReadRecovery()
        repeat(NetworkReadRecovery.MAX_ATTEMPTS) { recovery.nextAttempt(40_000L) }
        recovery.startManualRetry(40_000L)
        assertTrue(recovery.inProgress)
        assertEquals(40_000L, recovery.resumePosition(positionMs = 0L, durationMs = 0L))
        assertEquals(NetworkReadRecovery.Attempt(1, 40_000L), recovery.nextAttempt(40_000L))
    }

    @Test
    fun `fresh open guidance only applies to loopback hosts`() {
        assertTrue(NetworkReadRecovery.isLoopbackHost("Localhost"))
        assertTrue(NetworkReadRecovery.isLoopbackHost("127.1.2.3"))
        assertTrue(NetworkReadRecovery.isLoopbackHost("[::1]"))
        assertFalse(NetworkReadRecovery.isLoopbackHost("127.0.0.1.example.com"))
        assertFalse(NetworkReadRecovery.isLoopbackHost("127.300.1.2"))
        assertFalse(NetworkReadRecovery.isLoopbackHost("192.168.0.1"))
    }

    private fun shouldReconnect(
        positionMs: Long,
        durationMs: Long,
        sampleFailure: Boolean = false,
        interruptedReopen: Boolean = false,
        isNetwork: Boolean = true
    ): Boolean = NetworkReadRecovery.shouldReconnectOnEnd(
        isNetwork, sampleFailure, interruptedReopen, positionMs, durationMs
    )

    private fun shouldReconnectAfterStartupFailure(
        isHttp: Boolean = true,
        host: String = "127.0.0.1",
        hasPlayed: Boolean = false,
        durationMs: Long = 0L,
        interactivePromptShown: Boolean = false
    ): Boolean = NetworkReadRecovery.shouldReconnectAfterStartupFailure(
        isHttp, host, hasPlayed, durationMs, interactivePromptShown
    )
}
