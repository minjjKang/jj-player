package dev.jj.player.entry

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Parcelable
import dev.jj.player.player.engine.DecoderMode

data class PlayRequest(
    val uri: Uri,
    val title: String?,
    val startPositionMs: Long,
    val decoderMode: DecoderMode?,
    val subtitleUris: List<Uri>,
    val playlistUris: List<Uri> = emptyList(),
    val playlistTitles: List<String> = emptyList(),
    val returnResult: Boolean = false,
    val httpUserAgent: String? = null,
    val httpReferer: String? = null
)

object IntentParser {

    private val streamSchemes = setOf("http", "https", "rtsp", "rtmp", "mms", "smb", "ftp", "sftp")
    private val urlRegex = Regex("""(?:https?|rtsp|rtmp|mms|smb|ftp|sftp)://\S+""", RegexOption.IGNORE_CASE)

    fun parse(intent: Intent?): PlayRequest? {
        if (intent == null) return null

        val uri = extractUri(intent) ?: return null
        val title = intent.getStringExtra("title")?.takeIf { it.isNotBlank() }
        val startPositionMs = extractStartPosition(intent)
        val decoderMode = if (intent.hasExtra("decode_mode")) {
            DecoderMode.fromMxDecodeMode(intent.getIntExtra("decode_mode", -1))
        } else {
            null
        }
        val subtitleUris = extractSubtitles(intent)
        val playlistUris = extractUriList(intent, "video_list")
        val playlistTitles = intent.getStringArrayExtra("video_list.name")?.toList().orEmpty()
        val returnResult = intent.getBooleanExtra("return_result", false)
        val (userAgent, referer) = extractHttpHeaders(intent)

        return PlayRequest(
            uri = uri,
            title = title,
            startPositionMs = startPositionMs,
            decoderMode = decoderMode,
            subtitleUris = subtitleUris,
            playlistUris = playlistUris,
            playlistTitles = playlistTitles,
            returnResult = returnResult,
            httpUserAgent = userAgent,
            httpReferer = referer
        )
    }

    private fun extractUri(intent: Intent): Uri? {
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                getParcelableExtraCompat<Uri>(intent, Intent.EXTRA_STREAM)
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::extractUrlFromText)
            }
            else -> intent.data
        }
    }

    private fun extractUrlFromText(text: String): Uri? {
        val match = urlRegex.find(text.trim())?.value ?: return null
        val parsed = runCatching { Uri.parse(match) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        return if (scheme in streamSchemes) parsed else null
    }

    @Suppress("DEPRECATION")
    private fun extractStartPosition(intent: Intent): Long {
        if (intent.getBooleanExtra("from_start", false)) return 0L
        val extras = intent.extras ?: return 0L
        val raw = extras.get("position") ?: return 0L
        return when (raw) {
            is Long -> raw.coerceAtLeast(0L)
            is Int -> raw.toLong().coerceAtLeast(0L)
            else -> 0L
        }
    }

    private fun extractSubtitles(intent: Intent): List<Uri> {
        val result = mutableListOf<Uri>()
        result.addAll(extractUriList(intent, "subs"))

        val vlcSub = getParcelableExtraCompat<Uri>(intent, "subtitles_location")
            ?: intent.getStringExtra("subtitles_location")
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { Uri.parse(it) }.getOrNull() }

        if (vlcSub != null && vlcSub !in result) {
            result.add(vlcSub)
        }
        return result
    }

    private fun extractUriList(intent: Intent, name: String): List<Uri> {
        val array = getParcelableArrayCompat(intent, name) ?: return emptyList()
        return array.mapNotNull { it as? Uri }
    }

    private fun extractHttpHeaders(intent: Intent): Pair<String?, String?> {
        val headers = intent.getStringArrayExtra("headers") ?: return null to null
        var ua: String? = null
        var referer: String? = null
        var i = 0
        while (i + 1 < headers.size) {
            val key = headers[i].trim()
            val value = headers[i + 1].trim()
            when {
                key.equals("User-Agent", ignoreCase = true) && value.isNotEmpty() -> ua = value
                (key.equals("Referer", ignoreCase = true) || key.equals("Referrer", ignoreCase = true)) && value.isNotEmpty() -> {
                    referer = value
                }
            }
            i += 2
        }
        return ua to referer
    }

    @Suppress("DEPRECATION")
    private inline fun <reified T : Parcelable> getParcelableExtraCompat(intent: Intent, name: String): T? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(name, T::class.java)
        } else {
            intent.getParcelableExtra(name)
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableArrayCompat(intent: Intent, name: String): Array<Parcelable>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(name, Parcelable::class.java)
        } else {
            intent.getParcelableArrayExtra(name)
        }
    }
}
