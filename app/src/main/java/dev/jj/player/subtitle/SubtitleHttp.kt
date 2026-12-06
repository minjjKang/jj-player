package dev.jj.player.subtitle

import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal class SubtitleHttp(private val agent: String?, private val referer: String?) {
    fun <T> request(
        uri: Uri, method: String = "GET", connectMs: Int = 3000, readMs: Int = 5000,
        range: Boolean = false, response: (HttpURLConnection) -> T
    ): T {
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectMs
            connection.readTimeout = readMs
            connection.instanceFollowRedirects = true
            agent?.let { connection.setRequestProperty("User-Agent", it) }
            referer?.let { connection.setRequestProperty("Referer", it) }
            if (range) connection.setRequestProperty("Range", "bytes=0-511")
            return response(connection)
        } finally {
            connection.disconnect()
        }
    }

    fun download(uri: Uri, limit: Int, prefix: Boolean = false): ByteArray? = request(uri, range = prefix) { http ->
        if (http.responseCode !in 200..299 || (!prefix && http.contentLengthLong > limit)) return@request null
        val bytes = http.inputStream.use { read(it, limit, prefix) }
        bytes.takeIf { it.isNotEmpty() && !isHtml(http.contentType, it) }
    }

    companion object {
        fun read(input: InputStream, limit: Int, prefix: Boolean = false): ByteArray {
            val out = ByteArrayOutputStream(minOf(limit, 8192))
            val buffer = ByteArray(minOf(limit, 8192))
            while (out.size() < limit) {
                if (Thread.currentThread().isInterrupted) throw IOException("Read cancelled")
                val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            if (!prefix && out.size() == limit && input.read() != -1) throw IOException("Subtitle resource too large")
            return out.toByteArray()
        }

        fun isHtml(contentType: String?, bytes: ByteArray): Boolean {
            val utf16 = bytes.size >= 2 && (bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte() ||
                bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte())
            val start = String(bytes, 0, minOf(bytes.size, 512), if (utf16) Charsets.UTF_16 else Charsets.UTF_8)
                .removePrefix("\uFEFF").trimStart()
            if (start.startsWith("<sami", true) || start.startsWith("<!doctype sami", true)) return false
            return contentType.orEmpty().substringBefore(';').trim().equals("text/html", true) ||
                start.startsWith("<!doctype", true) || start.startsWith("<html", true)
        }
    }
}
