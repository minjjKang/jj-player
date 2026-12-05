package dev.jj.player.player.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(UnstableApi::class)
class PreviewHttpDataSourceTest {
    @Test
    fun `extractor sees the whole remaining file across bounded range responses`() {
        val bytes = ByteArray(1_100_000) { (it % 251).toByte() }
        val requests = mutableListOf<String>()
        val body = ByteArrayDataSource(bytes)
        val http = object : HttpDataSource, DataSource by body {
            private var contentRange = ""
            override fun open(dataSpec: DataSpec): Long {
                val range = dataSpec.httpRequestHeaders.getValue("Range")
                requests += range
                val (start, end) = range.removePrefix("bytes=").split('-').map(String::toInt)
                val last = minOf(bytes.lastIndex, end)
                contentRange = "bytes $start-$last/${bytes.size}"
                return body.open(dataSpec.subrange(start.toLong(), (last - start + 1).toLong()))
            }

            override fun getResponseCode() = 206
            override fun getResponseHeaders() = mapOf("Content-Range" to listOf(contentRange))
            override fun read(buffer: ByteArray, offset: Int, length: Int) = body.read(buffer, offset, length)
            override fun close() = body.close()
            override fun setRequestProperty(name: String, value: String) = Unit
            override fun clearRequestProperty(name: String) = Unit
            override fun clearAllRequestProperties() = Unit
        }
        val source = PreviewHttpDataSource(http)
        try {
            val start = 17
            val spec = DataSpec.Builder().setUri(Uri.parse("https://example.test/video")).setPosition(start.toLong()).build()
            assertEquals((bytes.size - start).toLong(), source.open(spec))
            val received = ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            while (true) {
                val read = source.read(buffer, 0, buffer.size)
                if (read < 0) break
                received.write(buffer, 0, read)
            }
            assertArrayEquals(bytes.copyOfRange(start, bytes.size), received.toByteArray())
            assertEquals(listOf("bytes=17-1048592", "bytes=1048593-2097168"), requests.toList())
        } finally {
            source.close()
        }
    }
}
