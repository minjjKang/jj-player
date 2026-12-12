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
    fun `naturalCompare handles zero runs and numbers larger than a Long`() {
        val longNumber = "9".repeat(30)
        val names = listOf("S2E$longNumber", "S2E0", "S2E00", "s2e10", "S2E11", "S1E12")
        assertEquals(
            listOf("S1E12", "S2E00", "S2E0", "s2e10", "S2E11", "S2E$longNumber"),
            names.sortedWith(FolderPlaylist::naturalCompare)
        )
    }

    @Test
    fun `shared listing avoids probing unrelated files or resolving an exact path`() {
        val dir = tempFolder.newFolder("mixed")
        var canonicalLookups = 0
        val current = object : File(dir, "movie.MKV") {
            override fun getCanonicalPath(): String {
                canonicalLookups++
                return super.getCanonicalPath()
            }
        }
        current.writeText("video")
        val notes = object : File(dir, "notes.txt") {
            override fun isFile(): Boolean = error("Non-video files need no metadata lookup")
        }
        val folder = File(dir, "extras.mp4").apply { mkdir() }
        File(dir, "another.mp4").writeText("outside snapshot")

        val playlist = FolderPlaylist.fromLocalFile(current, arrayOf(notes, folder, current))!!
        assertEquals(listOf("movie.MKV"), playlist.items.map { it.title })
        assertEquals(0, playlist.currentIndex)
        assertEquals(0, canonicalLookups)
    }

    @Test
    fun `missing name can still resolve to a canonical sibling`() {
        val dir = tempFolder.newFolder("aliases")
        val movie = File(dir, "movie.mkv").apply { writeText("video") }
        val alias = object : File(dir, "alias.mkv") {
            override fun getCanonicalPath() = movie.canonicalPath
        }

        assertEquals("movie.mkv", FolderPlaylist.fromLocalFile(alias)?.current()?.title)
        assertNull(FolderPlaylist.fromLocalFile(File(dir, "missing.mkv")))
        assertNull(FolderPlaylist.fromLocalFile(movie, children = null))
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
