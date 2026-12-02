package dev.jj.player.subtitle

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class SubtitleResolverTest {

    @Test
    fun `prioritizes preferred language and format in same folder and Subs subfolder`() {
        val dir = createTempDirectory("jjplayer_sub_test").toFile()
        try {
            val video = File(dir, "Movie.Ep01.mkv").apply { createNewFile() }
            val srtEn = File(dir, "Movie.Ep01.en.srt").apply { createNewFile() }
            val smiExact = File(dir, "Movie.Ep01.smi").apply { createNewFile() }
            val subsDir = File(dir, "Subs").apply { mkdirs() }
            val assKo = File(subsDir, "Movie.Ep01.ko.ass").apply { createNewFile() }
            File(dir, "OtherMovie.srt").apply { createNewFile() }

            assertEquals(srtEn, SubtitleResolver.findMatchingSubtitles(video, "en").first())
            val found = SubtitleResolver.findMatchingSubtitles(video)
            assertEquals(listOf(smiExact, assKo, srtEn), found)
        } finally {
            dir.deleteRecursively()
        }
    }
}
