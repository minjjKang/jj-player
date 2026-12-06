package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SkipPrefetchTest {
    @Test
    fun `prefetches after two seconds and emits only new GOP ranges`() {
        val prefetch = SkipPrefetch()
        fun ranges(position: Long) = prefetch.ranges(position, 60_000L, 10_000L) {
            val start = it / 5_000L * 100L
            start until start + 100L
        }

        assertEquals(emptyList<LongRange>(), ranges(29_000L))
        assertEquals(emptyList<LongRange>(), ranges(30_999L))
        assertEquals(listOf(800L..899L, 400L..499L), ranges(31_000L))
        assertEquals(emptyList<LongRange>(), ranges(33_000L))
        assertEquals(listOf(900L..999L, 500L..599L), ranges(35_000L))

        prefetch.resetPosition()
        assertEquals(emptyList<LongRange>(), ranges(34_000L))
        assertEquals(emptyList<LongRange>(), ranges(36_000L))

        prefetch.clear()
        assertEquals(emptyList<LongRange>(), ranges(34_000L))
        assertEquals(listOf(900L..999L, 500L..599L), ranges(36_000L))
    }

    @Test
    fun `skip targets use the configured interval and stay inside the timeline`() {
        val prefetch = SkipPrefetch()
        fun ranges(position: Long) = prefetch.ranges(position, 20_000L, 15_000L) { it..it + 99L }

        assertEquals(emptyList<LongRange>(), ranges(3_000L))
        assertEquals(listOf(20_000L..20_099L, 0L..99L), ranges(5_000L))
        assertEquals(emptyList<LongRange>(), ranges(7_000L))
        assertEquals(listOf(4_000L..4_099L), ranges(19_000L))
    }

    @Test
    fun `two skip targets in the same GOP emit one range`() {
        val prefetch = SkipPrefetch()
        val gop = 100L..199L

        assertEquals(emptyList<LongRange>(), prefetch.ranges(0L, 10_000L, 3_000L) { gop })
        assertEquals(listOf(gop), prefetch.ranges(2_000L, 10_000L, 3_000L) { gop })
    }
}
