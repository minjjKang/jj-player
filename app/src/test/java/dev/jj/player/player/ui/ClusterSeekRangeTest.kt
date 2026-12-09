package dev.jj.player.player.ui

import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClusterSeekRangeTest {
    @Test fun multipleCuesInOneClusterResolveToTheFirstDistinctOffset() {
        val offsets = listOf(64L, 64L, 64L, 400L, 400L, 800L)
        val map = object : SeekMap {
            override fun isSeekable() = true
            override fun getDurationUs() = 6_000_000L
            override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                fun point(i: Int) = SeekPoint(i * 1_000_000L, offsets[i])
                val first = (timeUs / 1_000_000).toInt().coerceAtMost(offsets.lastIndex)
                val second = if (timeUs % 1_000_000 == 0L) first else minOf(first + 1, offsets.lastIndex)
                return SeekMap.SeekPoints(point(first), point(second))
            }
        }
        val frames = ScrubKeyframes()
        assertEquals(400L, frames.nextClusterOffset(map, 0L, 64L))
        assertEquals(400L, frames.nextClusterOffset(map, 1_500_000L, 64L))
        assertEquals(800L, frames.nextClusterOffset(map, 3_500_000L, 400L))
        assertNull(frames.nextClusterOffset(map, 5_400_000L, 800L))
    }
}
