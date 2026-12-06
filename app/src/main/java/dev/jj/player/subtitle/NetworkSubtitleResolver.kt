package dev.jj.player.subtitle

import android.net.Uri
import android.text.Html
import dev.jj.player.media.trackLanguages
import java.net.URL
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object NetworkSubtitleResolver {
    data class Result(val subtitles: List<Uri> = emptyList(), val fonts: List<Uri> = emptyList())

    private val extensions = listOf("ass", "ssa", "smi", "sami", "srt", "vtt")
    private val fontExtensions = setOf("ttf", "otf", "ttc")
    private val href = Regex(
        """<a\s+[^>]*?\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))|<(?:[\w.-]+:)?href\b[^>]*>([^<]+)</""",
        RegexOption.IGNORE_CASE
    )

    private fun directory(video: Uri): Uri? {
        if (video.scheme !in setOf("http", "https") || video.host.isNullOrEmpty()) return null
        val path = video.encodedPath ?: return null
        if (path.endsWith('/') || video.lastPathSegment.isNullOrBlank()) return null
        return video.buildUpon().encodedPath(path.substringBeforeLast('/') + "/").fragment(null).build()
    }

    private fun listDirectory(parent: Uri, http: SubtitleHttp): List<Uri> = runCatching {
        http.request(parent, connectMs = 1500, readMs = 1500) { connection ->
            if (connection.responseCode !in 200..299) return@request emptyList()
            val listing = connection.inputStream.use { SubtitleHttp.read(it, 256 * 1024, prefix = true) }.decodeToString()
            val base = URL(parent.toString())
            href.findAll(listing).take(2048).mapNotNull { match ->
                val raw = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: return@mapNotNull null
                val link = if ('&' in raw) Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString() else raw
                val url = runCatching { URL(base, link) }.getOrNull() ?: return@mapNotNull null
                if (url.protocol != base.protocol || !url.authority.equals(base.authority, true)) return@mapNotNull null
                if (Uri.decode(url.path.substringBeforeLast('/') + "/") != parent.path) return@mapNotNull null
                val name = Uri.decode(url.path.substringAfterLast('/'))
                if (name.isBlank() || '/' in name || '\\' in name || name in setOf(".", "..")) return@mapNotNull null
                parent.buildUpon().appendPath(name).encodedQuery(url.query ?: parent.encodedQuery).build()
            }.distinct().toList()
        }
    }.getOrDefault(emptyList())

    fun findFonts(video: Uri, agent: String?, referer: String?): List<Uri> =
        directory(video)?.let { listDirectory(it, SubtitleHttp(agent, referer)).filter(::isFont).take(16) }.orEmpty()

    private fun isFont(uri: Uri) = uri.lastPathSegment?.substringAfterLast('.')?.lowercase() in fontExtensions

    fun findMatchingSubtitles(
        video: Uri, language: String, httpUserAgent: String? = null, httpReferer: String? = null
    ): Result {
        val parent = directory(video) ?: return Result()
        val stem = video.lastPathSegment.orEmpty().substringBeforeLast('.')
        if (stem.isBlank() || '/' in stem || '\\' in stem) return Result()
        val tagged = language in trackLanguages
        val langs = if (tagged) SubtitleResolver.aliases(language) else SubtitleResolver.defaultLanguages
        val ranks = mutableMapOf<Uri, SubtitleResolver.Rank>()
        val order = compareBy<Uri> { ranks.getValue(it) }.thenBy { it.toString() }
        val listed = sortedSetOf(order)
        val guesses = sortedSetOf(order)
        fun enqueue(uri: Uri, fromIndex: Boolean = false) {
            if (uri in ranks) {
                if (fromIndex && guesses.remove(uri)) listed.add(uri)
                return
            }
            val rank = SubtitleResolver.rank(uri.lastPathSegment.orEmpty(), stem, langs, tagged) ?: return
            ranks[uri] = rank
            if (fromIndex) listed.add(uri) else guesses.add(uri)
        }
        val tags = (langs + SubtitleResolver.defaultLanguages).distinct()
        for (ext in extensions) {
            enqueue(parent.buildUpon().appendPath("$stem.$ext").build())
            for (tag in tags) {
                enqueue(parent.buildUpon().appendPath("$stem.$tag.$ext").build())
                enqueue(parent.buildUpon().appendPath("${stem}_$tag.$ext").build())
            }
        }

        val http = SubtitleHttp(httpUserAgent, httpReferer)
        val pool = Executors.newFixedThreadPool(4)
        val completed = ExecutorCompletionService<Pair<Uri, List<Uri>>>(pool)
        val active = mutableSetOf(parent)
        val found = sortedSetOf(order)
        var fonts = emptyList<Uri>()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        try {
            completed.submit { parent to listDirectory(parent, http) }
            while (true) {
                val cutoff = found.elementAtOrNull(2)
                while (active.size < 4) {
                    // Check an advertised file before speculative language/extension combinations.
                    val queue = listOf(listed, guesses).firstOrNull { queue ->
                        val best = queue.firstOrNull()
                        best != null && (cutoff == null || order.compare(best, cutoff) < 0)
                    } ?: break
                    val uri = queue.first()
                    queue.remove(uri)
                    active.add(uri)
                    completed.submit { uri to if (probe(uri, http)) listOf(uri) else emptyList() }
                }
                if (active.isEmpty() || (cutoff != null && active.none { it == parent || order.compare(it, cutoff) < 0 })) break
                val timeLeft = deadline - System.nanoTime()
                if (timeLeft <= 0) break
                val (uri, links) = completed.poll(timeLeft, TimeUnit.NANOSECONDS)?.get() ?: break
                active.remove(uri)
                if (uri == parent) {
                    fonts = links.filter(::isFont).take(16)
                    links.forEach { enqueue(it, fromIndex = true) }
                } else found.addAll(links)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            pool.shutdownNow()
        }
        return Result(found.take(3), fonts)
    }

    private fun probe(uri: Uri, http: SubtitleHttp): Boolean = runCatching {
        val status = http.request(uri, "HEAD", 1500, 2000) { it.responseCode }
        if (status !in setOf(200, 206, 405, 501)) return false
        // A successful HEAD cannot distinguish a real subtitle from a proxy's generic error document.
        http.request(uri, connectMs = 1500, readMs = 2000, range = true) { connection ->
            if (connection.responseCode !in setOf(200, 206) || connection.contentLengthLong == 0L) return@request false
            val prefix = connection.inputStream.use { SubtitleHttp.read(it, 512, prefix = true) }
            prefix.isNotEmpty() && !SubtitleHttp.isHtml(connection.contentType, prefix)
        }
    }.getOrDefault(false)
}
