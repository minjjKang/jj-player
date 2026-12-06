package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SkipPrefetchTest {
    @Test
    fun `prefetches after two seconds and emits only new sync offsets`() {
        val prefetch = SkipPrefetch()
        fun offsets(position: Long) = prefetch.offsets(position, 60_000L, 10_000L) { it / 5_000L }

        assertEquals(emptyList<Long>(), offsets(29_000L))
        assertEquals(emptyList<Long>(), offsets(30_999L))
        assertEquals(listOf(8L, 4L), offsets(31_000L))
        assertEquals(emptyList<Long>(), offsets(33_000L))
        assertEquals(listOf(9L, 5L), offsets(35_000L))

        prefetch.resetPosition()
        assertEquals(emptyList<Long>(), offsets(34_000L))
        assertEquals(emptyList<Long>(), offsets(36_000L))

        prefetch.clear()
        assertEquals(emptyList<Long>(), offsets(34_000L))
        assertEquals(listOf(9L, 5L), offsets(36_000L))
    }

    @Test
    fun `skip targets use the configured interval and stay inside the timeline`() {
        val prefetch = SkipPrefetch()
        fun offsets(position: Long) = prefetch.offsets(position, 20_000L, 15_000L) { it }

        assertEquals(emptyList<Long>(), offsets(3_000L))
        assertEquals(listOf(20_000L, 0L), offsets(5_000L))
        assertEquals(emptyList<Long>(), offsets(7_000L))
        assertEquals(listOf(4_000L), offsets(19_000L))
    }
}
