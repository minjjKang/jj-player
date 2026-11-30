package dev.jj.player.data

import android.net.Uri
import androidx.room.Room
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaStateRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: MediaStateRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = MediaStateRepository(db.mediaStateDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `saves and restores playback state and prompts resume when mid-video`() = runBlocking {
        val uri = Uri.parse("file:///sdcard/Movies/test.mkv")
        repo.saveProgress(
            uri = uri,
            title = "Test MKV",
            durationMs = 120_000L,
            positionMs = 45_000L,
            decoderMode = DecoderMode.HW_PLUS,
            aspectMode = AspectMode.FILL,
            audioTrackId = 2,
            subtitleTrackId = 3,
            playbackRate = 1.25f,
            nowMs = 1000L
        )

        val saved = repo.getState(uri)
        assertNotNull(saved)
        assertFalse(saved!!.finished)
        assertEquals(45_000L, saved.positionMs)
        assertEquals("HW_PLUS", saved.decoderMode)
        assertEquals("FILL", saved.aspectMode)
        assertEquals(2, saved.audioTrackId)
        assertEquals(3, saved.subtitleTrackId)
        assertEquals(1.25f, saved.playbackRate)
        assertTrue(MediaStateRepository.shouldPromptResume(saved))
    }

    @Test
    fun `marks video finished near end and skips resume prompt`() = runBlocking {
        val uri = Uri.parse("file:///sdcard/Movies/done.mp4")
        repo.saveProgress(
            uri = uri,
            title = "Done MP4",
            durationMs = 100_000L,
            positionMs = 96_000L,
            decoderMode = DecoderMode.AUTO,
            aspectMode = AspectMode.FIT,
            audioTrackId = -1,
            subtitleTrackId = -1,
            playbackRate = 1f,
            nowMs = 2000L
        )

        val saved = repo.getState(uri)
        assertNotNull(saved)
        assertTrue(saved!!.finished)
        assertEquals(0L, saved.positionMs)
        assertFalse(MediaStateRepository.shouldPromptResume(saved))

        repo.delete(saved.mediaKey)
        assertNull(repo.getState(uri))
    }

    @Test
    fun `short video at 60 percent is not prematurely marked finished`() = runBlocking {
        val uri = Uri.parse("file:///sdcard/Movies/short_10s.mp4")
        repo.saveProgress(
            uri = uri,
            title = "Short 10s",
            durationMs = 10_000L,
            positionMs = 6_000L,
            decoderMode = DecoderMode.AUTO,
            aspectMode = AspectMode.FIT,
            audioTrackId = -1,
            subtitleTrackId = -1,
            playbackRate = 1f,
            nowMs = 3000L
        )

        val saved = repo.getState(uri)
        assertNotNull(saved)
        assertFalse(saved!!.finished)
        assertTrue(MediaStateRepository.shouldPromptResume(saved))
    }
}
