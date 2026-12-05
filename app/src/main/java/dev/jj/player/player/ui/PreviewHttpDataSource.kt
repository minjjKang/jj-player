package dev.jj.player.player.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.EOFException
import java.io.IOException

/** Keeps speculative progressive preview requests small while exposing the whole file to the extractor. */
@OptIn(UnstableApi::class)
internal class PreviewHttpDataSource(private val http: HttpDataSource) : DataSource by http {
    private var request: DataSpec? = null
    private var position = 0L
    private var rangeEnd = 0L
    private var fileEnd = 0L

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.length != C.LENGTH_UNSET.toLong() || dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) {
            return http.open(dataSpec)
        }
        request = dataSpec
        position = dataSpec.position
        return openRange(dataSpec)
    }

    private fun openRange(spec: DataSpec): Long {
        val end = position + 1024 * 1024 - 1
        // Supply the Range header ourselves so a 200 response never skips a large prefix.
        val bounded = spec.buildUpon().setPosition(0).build()
            .withAdditionalHeaders(mapOf("Range" to "bytes=$position-$end"))
        val length = http.open(bounded)
        if (http.responseCode == 200 && position == 0L) {
            request = null
            return length
        }
        val header = http.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
            ?.value?.firstOrNull().orEmpty()
        val match = CONTENT_RANGE.matchEntire(header)
        val start = match?.groupValues?.get(1)?.toLongOrNull()
        val last = match?.groupValues?.get(2)?.toLongOrNull()
        val size = match?.groupValues?.get(3)?.toLongOrNull()
        if (http.responseCode != 206 || start != position || last == null || last !in position..end ||
            size == null || size <= last
        ) throw IOException("Preview requires a valid HTTP byte range")
        fileEnd = size
        rangeEnd = last + 1
        return fileEnd - position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val spec = request ?: return http.read(buffer, offset, length)
        if (length == 0) return 0
        if (position == fileEnd) return C.RESULT_END_OF_INPUT
        if (position == rangeEnd) {
            http.close()
            openRange(spec)
        }
        val count = http.read(buffer, offset, minOf(rangeEnd - position, length.toLong()).toInt())
        if (count == C.RESULT_END_OF_INPUT) throw EOFException("Incomplete preview byte range")
        position += count
        return count
    }

    override fun close() {
        request = null
        http.close()
    }

    private companion object {
        val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    }
}
