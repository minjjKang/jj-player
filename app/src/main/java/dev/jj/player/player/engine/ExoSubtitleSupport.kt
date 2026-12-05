package dev.jj.player.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser

internal object ExoSubtitleSupport {
    private val mimeByExtension = mapOf(
        "ass" to MimeTypes.TEXT_SSA,
        "ssa" to MimeTypes.TEXT_SSA,
        "srt" to MimeTypes.APPLICATION_SUBRIP,
        "vtt" to MimeTypes.TEXT_VTT,
        "ttml" to MimeTypes.APPLICATION_TTML,
        "xml" to MimeTypes.APPLICATION_TTML
    )

    fun mimeTypeFor(uri: Uri): String? {
        val name = uri.lastPathSegment ?: uri.path ?: return null
        val ext = name.substringAfterLast('.', "").lowercase()
        return mimeByExtension[ext]
    }

    fun canHandleAll(uris: Collection<Uri>): Boolean = uris.all { mimeTypeFor(it) != null }

    fun labelFor(playbackUri: Uri, sourceUri: Uri? = null, displayName: String? = null, index: Int = 0): String {
        val candidate = displayName?.takeIf { it.isNotBlank() }
            ?: sourceUri?.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: playbackUri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        return candidate ?: "Subtitle ${index + 1}"
    }
}

@OptIn(UnstableApi::class)
internal class DelayedSubtitleExtractor(
    parser: SubtitleParser,
    format: Format,
    private val delayUsProvider: () -> Long
) : SubtitleExtractor(parser, format) {
    override fun seek(position: Long, timeUs: Long) {
        val delayUs = delayUsProvider()
        val adjusted = if (delayUs > 0L) (timeUs - delayUs).coerceAtLeast(0L) else timeUs
        super.seek(position, adjusted)
    }
}
