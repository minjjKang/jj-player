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
    private const val MAX_CACHE_FILES = 30
    private val imageExtensions = setOf("sup", "idx", "sub")

    fun prepare(
        context: Context,
        sourceUri: Uri,
        preferredSmiClass: String? = null,
        fallbackCharset: String = "MS949",
        appearance: AppSettings = AppSettings()
    ): PreparedSubtitle? {
        val displayName = resolveDisplayName(context, sourceUri)
        val ext = displayName.substringAfterLast('.', "").lowercase()

        if (ext in imageExtensions && !isTextSubFile(context, sourceUri, ext)) {
            return PreparedSubtitle(
                playbackUri = sourceUri,
                sourceUri = sourceUri,
                displayName = displayName,
                detectedCharset = null,
                smiClasses = emptyList(),
                selectedSmiClass = null
            )
        }

        val bytes = readBytes(context, sourceUri) ?: return null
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
            val assText = AssWriter.write(
                parsed.cues, displayName, family ?: "Noto Sans KR", appearance.subtitleColor,
                fontSize = if (customSrt != null) 720 / appearance.subtitleRelFontSize else 44,
                bold = customSrt != null && appearance.subtitleBold,
                outline = if (customSrt != null) appearance.subtitleOutlineThickness else 2,
                backgroundOpacity = if (customSrt != null) appearance.subtitleBackgroundOpacity else 0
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
            val safeExt = ext.takeIf { it.isNotBlank() } ?: "srt"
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

    private fun isTextSubFile(context: Context, uri: Uri, ext: String): Boolean {
        if (ext != "sub") return false
        val head = readBytes(context, uri, limit = 512) ?: return false
        val text = String(head, Charsets.ISO_8859_1)
        return text.trimStart().startsWith("{")
    }

    private fun looksLikeSami(text: String): Boolean {
        return text.contains("<SAMI", ignoreCase = true) || text.contains("<SYNC", ignoreCase = true)
    }

    private fun readBytes(context: Context, uri: Uri, limit: Int? = null): ByteArray? {
        return runCatching {
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val file = File(uri.path ?: return null)
                if (!file.exists()) return null
                file.inputStream().use { input ->
                    if (limit != null) readUpTo(input, limit) else input.readBytes()
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    if (limit != null) readUpTo(input, limit) else input.readBytes()
                }
            }
        }.getOrNull()
    }

    private fun readUpTo(input: java.io.InputStream, limit: Int): ByteArray {
        val buf = ByteArray(limit)
        var offset = 0
        while (offset < limit) {
            val read = input.read(buf, offset, limit - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == limit) buf else buf.copyOf(offset)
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
