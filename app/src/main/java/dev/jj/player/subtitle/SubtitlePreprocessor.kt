package dev.jj.player.subtitle

import dev.jj.player.data.AppSettings
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.security.MessageDigest

data class PreparedSubtitle(
    val playbackUri: Uri,
    val sourceUri: Uri,
    val displayName: String,
    val detectedCharset: String?,
    val smiClasses: List<String>,
    val selectedSmiClass: String?
)

object SubtitlePreprocessor {

    private const val CACHE_DIR_NAME = "subtitles"
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_CACHE_FILES = 30
    private val imageExtensions = setOf("sup", "idx", "sub")

    fun prepare(
        context: Context,
        sourceUri: Uri,
        preferredSmiClass: String? = null,
        fallbackCharset: String = "MS949",
        appearance: AppSettings = AppSettings(),
        httpUserAgent: String? = null,
        httpReferer: String? = null
    ): PreparedSubtitle? {
        val displayName = resolveDisplayName(context, sourceUri)
        val ext = displayName.substringAfterLast('.', "").lowercase()

        val http = SubtitleHttp(httpUserAgent, httpReferer)
        val textSub = ext == "sub" && (readBytes(context, sourceUri, http, prefix = true) ?: return null)
            .toString(Charsets.ISO_8859_1).trimStart().startsWith("{")
        if (ext in imageExtensions && !textSub) {
            return PreparedSubtitle(
                playbackUri = sourceUri,
                sourceUri = sourceUri,
                displayName = displayName,
                detectedCharset = null,
                smiClasses = emptyList(),
                selectedSmiClass = null
            )
        }

        val bytes = readBytes(context, sourceUri, http) ?: return null
        val decoded = CharsetSniffer.decode(bytes, fallbackCharset)
        val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        pruneCache(cacheDir)

        val family = appearance.subtitleFontFamily.takeIf {
            SubtitleFont.validFamily(it) && SubtitleFont.file(context.filesDir, appearance.subtitleFontKey) != null
        }
        val customSrt = if (ext == "srt" && family != null) SrtCues.parse(decoded.text) else null
        return if (customSrt != null || ext == "smi" || ext == "sami" || looksLikeSami(decoded.text)) {
            val parsed = if (customSrt != null) SamiParseResult(emptyList(), "", customSrt)
                else SamiParser.parse(decoded.text, preferredClass = preferredSmiClass)
            if (parsed.cues.isEmpty()) return null
            val style = appearance.sanitized()
            val assText = AssWriter.write(
                parsed.cues, displayName, family ?: "Noto Sans KR", style.subtitleColor,
                fontSize = 720 / style.subtitleRelFontSize,
                bold = style.subtitleBold,
                outline = style.subtitleOutlineThickness,
                backgroundOpacity = style.subtitleBackgroundOpacity
            )
            val hash = sha256Short("${sourceUri}|${parsed.selectedClass}|$assText")
            val outFile = File(cacheDir, "$hash.ass")
            outFile.writeText(assText, Charsets.UTF_8)
            PreparedSubtitle(
                playbackUri = Uri.fromFile(outFile),
                sourceUri = sourceUri,
                displayName = displayName,
                detectedCharset = decoded.charsetName,
                smiClasses = parsed.availableClasses,
                selectedSmiClass = parsed.selectedClass
            )
        } else {
            val safeExt = ext.takeIf { it.isNotBlank() && it.all(Char::isLetterOrDigit) } ?: "srt"
            val hash = sha256Short(sourceUri.toString())
            val outFile = File(cacheDir, "$hash.$safeExt")
            outFile.writeText(decoded.text, Charsets.UTF_8)
            PreparedSubtitle(
                playbackUri = Uri.fromFile(outFile),
                sourceUri = sourceUri,
                displayName = displayName,
                detectedCharset = decoded.charsetName,
                smiClasses = emptyList(),
                selectedSmiClass = null
            )
        }
    }

    private fun looksLikeSami(text: String): Boolean {
        return text.contains("<SAMI", ignoreCase = true) || text.contains("<SYNC", ignoreCase = true)
    }

    private fun readBytes(context: Context, uri: Uri, http: SubtitleHttp, prefix: Boolean = false): ByteArray? {
        val limit = if (prefix) 512 else MAX_BYTES
        return runCatching {
            when (uri.scheme?.lowercase()) {
                "http", "https" -> http.download(uri, limit, prefix)
                "file" -> File(uri.path ?: return null).inputStream().use { SubtitleHttp.read(it, limit, prefix) }
                else -> context.contentResolver.openInputStream(uri)?.use { SubtitleHttp.read(it, limit, prefix) }
            }
        }.getOrNull()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                val name = cursor.getString(idx)
                                if (!name.isNullOrBlank()) return name
                            }
                        }
                    }
            }
        }
        // Android decodes lastPathSegment once, including UTF-8 and percent-encoded spaces.
        return uri.lastPathSegment ?: "subtitle.srt"
    }

    private fun pruneCache(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.drop(MAX_CACHE_FILES).forEach { runCatching { it.delete() } }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
