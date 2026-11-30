package dev.jj.player.media

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderPlaylistTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `naturalCompare sorts numeric segments by value`() {
        val sorted = listOf("ep10.mp4", "ep2.mp4", "ep1.mp4", "ep01.mp4")
            .sortedWith { a, b -> FolderPlaylist.naturalCompare(a, b) }
        assertEquals(listOf("ep01.mp4", "ep1.mp4", "ep2.mp4", "ep10.mp4"), sorted)
    }

    @Test
    fun `fromLocalFile filters non-videos and navigates prev and next`() {
        val dir = tempFolder.newFolder("videos")
        File(dir, "ep10.mkv").writeText("a")
        val ep2 = File(dir, "ep2.mp4").apply { writeText("b") }
        File(dir, "ep1.mp4").writeText("c")
        File(dir, "notes.txt").writeText("ignore")
        File(dir, "ep1.smi").writeText("ignore")

        val playlist = FolderPlaylist.fromLocalFile(ep2)
        assertNotNull(playlist)
        playlist!!

        assertEquals(listOf("ep1.mp4", "ep2.mp4", "ep10.mkv"), playlist.items.map { it.title })
        assertEquals(1, playlist.currentIndex)
        assertTrue(playlist.hasPrevious)
        assertTrue(playlist.hasNext)

        val prev = playlist.previous()!!
        assertEquals("ep1.mp4", prev.current()?.title)
        assertFalse(prev.hasPrevious)
        assertNull(prev.previous())

        val next = playlist.next()!!
        assertEquals("ep10.mkv", next.current()?.title)
        assertFalse(next.hasNext)
        assertNull(next.next())
    }

    @Test
    fun `fromIntentList builds playlist and selects matching URI`() {
        val u1 = Uri.parse("https://example.com/v1.mp4")
        val u2 = Uri.parse("https://example.com/v2.mp4")
        val playlist = FolderPlaylist.fromIntentList(
            uris = listOf(u1, u2),
            titles = listOf("Part 1", "Part 2"),
            currentUri = u2
        )
        assertNotNull(playlist)
        playlist!!
        assertEquals(1, playlist.currentIndex)
        assertEquals("Part 2", playlist.current()?.title)
        assertEquals("Part 1", playlist.previous()?.current()?.title)
    }
}
