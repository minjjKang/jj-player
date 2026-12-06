package dev.jj.player.media

import org.junit.Assert.assertEquals
import org.junit.Test

class UriResolverTest {

    @Test
    fun contentUriPrefersDisplayName() {
        val name = UriResolver.resolveFileNameFromParts(
            scheme = "content",
            path = "/document/video:12345",
            lastPathSegment = "video:12345",
            displayName = "Vacation_2026.mp4",
            fallbackTitle = "video:12345",
            rawUri = "content://com.android.providers.media.documents/document/video%3A12345"
        )
        assertEquals("Vacation_2026.mp4", name)
    }

    @Test
    fun externalStorageDocumentExtractsFileNamePreservingColons() {
        val name = UriResolver.resolveFileNameFromParts(
            scheme = "content",
            path = "/document/primary:Movies/Avengers: Endgame.mkv",
            lastPathSegment = "primary:Movies/Avengers: Endgame.mkv",
            displayName = null,
            fallbackTitle = null,
            rawUri = "content://com.android.externalstorage.documents/document/primary%3AMovies%2FAvengers%3A%20Endgame.mkv"
        )
        assertEquals("Avengers: Endgame.mkv", name)
    }

    @Test
    fun fileUriUsesActualFileNameOverShortTitle() {
        val name = UriResolver.resolveFileNameFromParts(
            scheme = "file",
            path = "/storage/emulated/0/Download/Sample.Clip.mkv",
            lastPathSegment = "Sample.Clip.mkv",
            displayName = null,
            fallbackTitle = "Sample",
            rawUri = "file:///storage/emulated/0/Download/Sample.Clip.mkv"
        )
        assertEquals("Sample.Clip.mkv", name)
    }

    @Test
    fun networkUrlWithExtensionUsesFileName() {
        val name = UriResolver.resolveFileNameFromParts(
            scheme = "http",
            path = "/share/Anime/Episode 01.mkv",
            lastPathSegment = "Episode 01.mkv",
            displayName = null,
            fallbackTitle = "Episode 1",
            rawUri = "http://192.168.1.10/share/Anime/Episode%2001.mkv"
        )
        assertEquals("Episode 01.mkv", name)
    }

    @Test
    fun opaqueStreamingUrlFallsBackToTitle() {
        val name = UriResolver.resolveFileNameFromParts(
            scheme = "http",
            path = "/Videos/abc123/stream",
            lastPathSegment = "stream",
            displayName = null,
            fallbackTitle = "My.Movie.2026.mkv",
            rawUri = "http://192.168.1.10:8096/Videos/abc123/stream?static=true"
        )
        assertEquals("My.Movie.2026.mkv", name)
    }
}
