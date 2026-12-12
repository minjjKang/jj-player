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

    @Test
    fun usesTheSuppliedListingAndSkipsMetadataLookupsOnUnrelatedEntries() {
        val dir = createTempDirectory("jjplayer_sub_test").toFile()
        try {
            val video = File(dir, "Movie.mkv")
            val english = File(dir, "Movie.en.srt").apply { createNewFile() }
            val directory = File(dir, "Movie.ko.ass").apply { mkdir() }
            val subfolder = File(dir, "SUBTITLES").apply { mkdir() }
            val korean = File(subfolder, "Sub Movie.ko.ass").apply { createNewFile() }
            val other = object : File(dir, "AnotherMovie.srt") {
                override fun isFile(): Boolean = error("Unexpected file check")
                override fun isDirectory(): Boolean = error("Unexpected directory check")
            }
            val children = arrayOf(english, directory, subfolder, other)
            File(dir, "Movie.smi").createNewFile() // Added after the supplied snapshot.
            assertEquals(listOf(english, korean), SubtitleResolver.findMatchingSubtitles(video, "en", children))
            assertEquals(emptyList<File>(), SubtitleResolver.findMatchingSubtitles(video, "", null))
        } finally {
            dir.deleteRecursively()
        }
    }
}
