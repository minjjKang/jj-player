package dev.jj.player.subtitle.ass

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.jj.player.media.HttpPageCache
import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Reads element headers by position. Cluster payloads are never traversed. */
internal object MkvFontAttachmentExtractor {
    const val MAX_FONT = 16 * 1024 * 1024
    const val MAX_TOTAL = 64 * 1024 * 1024
    const val MAX_COUNT = 64
    private const val SEGMENT = 0x18538067
    private const val SEEK_HEAD = 0x114d9b74
    private const val ATTACHMENTS = 0x1941a469
    private const val CLUSTER = 0x1f43b675

    fun interface Reader {
        fun read(position: Long, target: ByteArray, offset: Int, count: Int): Int
    }

    fun extract(context: Context, uri: Uri, agent: String?, referer: String?,
                font: (String, ByteArray) -> Unit) {
        fun channel(input: FileChannel) = extract(input.size(), Reader { position, target, offset, count ->
            input.read(ByteBuffer.wrap(target, offset, count), position)
        }, font)
        fun pages(input: HttpPageCache) {
            if (input.length < 0) input.page(0)
            extract(input.length, input::read, font)
        }
        when {
            uri.scheme == "file" -> RandomAccessFile(uri.path ?: return, "r").use { channel(it.channel) }
            uri.scheme == "content" -> context.contentResolver.openFileDescriptor(uri, "r")?.let {
                ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> channel(stream.channel) }
            }
            uri.scheme in setOf("http", "https") ->
                // Independent range requests keep attachment seeks out of the playback queue and LRU.
                HttpPageCache(URL(uri.toString()), agent, referer, windowPages = 8).use(::pages)
        }
    }

    fun extract(length: Long, reader: Reader, font: (String, ByteArray) -> Unit) {
        if (length <= 0) return
        try {
            Parser(length, reader, font).run()
        } catch (_: IOException) {
            // Optional attachments. A truncated EBML tree must not interrupt playback.
        }
    }

    private data class Element(val id: Int, val data: Long, val end: Long) {
        val size get() = end - data
    }

    private class Parser(val length: Long, val reader: Reader, val font: (String, ByteArray) -> Unit) {
        private val window = ByteArray(4096)
        private var windowStart = -1L
        private var windowSize = 0
        private var remainingElements = 8192
        private var remainingWindows = 256
        private var total = 0
        private var count = 0

        private fun readFully(position: Long, bytes: ByteArray, size: Int = bytes.size) {
            var offset = 0
            while (offset < size) {
                if (Thread.currentThread().isInterrupted) throw IOException("Cancelled")
                val n = reader.read(position + offset, bytes, offset, size - offset)
                if (n !in 1..(size - offset)) throw EOFException()
                offset += n
            }
        }

        private fun byte(position: Long): Int {
            if (position !in 0 until length) throw EOFException()
            if (position < windowStart || position - windowStart >= windowSize) {
                if (--remainingWindows < 0) throw IOException("Metadata read limit")
                windowStart = position
                windowSize = minOf(window.size.toLong(), length - position).toInt()
                readFully(position, window, windowSize)
            }
            return window[(position - windowStart).toInt()].toInt() and 255
        }

        private fun element(position: Long, end: Long): Element {
            if (--remainingElements < 0) throw IOException("Too many elements")
            var cursor = position
            fun vint(id: Boolean): Long {
                if (cursor >= end) throw EOFException()
                val first = byte(cursor++)
                val width = Integer.numberOfLeadingZeros(first) - 23
                if (width !in 1..(if (id) 4 else 8) || width - 1 > end - cursor) throw IOException("Invalid VINT")
                var value = (if (id) first else first and (0xff ushr width)).toLong()
                repeat(width - 1) { value = (value shl 8) or byte(cursor++).toLong() }
                return if (!id && value == (1L shl (7 * width)) - 1) -1 else value
            }
            val id = vint(true).toInt()
            val size = vint(false)
            if (size == -1L && (id == SEGMENT || id == CLUSTER)) return Element(id, cursor, end)
            if (size !in 0..(end - cursor)) throw IOException("Invalid element extent")
            return Element(id, cursor, cursor + size)
        }

        private inline fun children(parent: Element, action: (Element) -> Unit) {
            var cursor = parent.data
            while (cursor < parent.end) {
                val child = element(cursor, parent.end)
                action(child)
                cursor = child.end
            }
        }

        fun run() {
            children(Element(0, 0, length)) {
                if (it.id == SEGMENT) {
                    segment(it)
                    return
                }
            }
        }

        private fun segment(segment: Element) {
            val visited = mutableSetOf<Long>()
            fun visit(entry: Element) {
                if (!visited.add(entry.data) || visited.size > 32) return
                if (entry.id == ATTACHMENTS) {
                    children(entry) { if (it.id == 0x61a7 && count < MAX_COUNT) attachment(it) }
                } else if (entry.id == SEEK_HEAD) {
                    children(entry) { seek ->
                        if (seek.id != 0x4dbb) return@children
                        var id = -1L
                        var position = -1L
                        children(seek) { field ->
                            when (field.id) {
                                0x53ab -> id = uint(field)
                                0x53ac -> position = uint(field)
                            }
                        }
                        if ((id == ATTACHMENTS.toLong() || id == SEEK_HEAD.toLong()) &&
                            position in 0 until segment.size && visited.size < 32) {
                            val target = element(segment.data + position, segment.end)
                            if (target.id.toLong() == id) visit(target)
                        }
                    }
                }
            }
            children(segment) {
                if (it.id == CLUSTER) return
                if (it.id == ATTACHMENTS || it.id == SEEK_HEAD) visit(it)
            }
        }

        private fun uint(field: Element): Long {
            if (field.size !in 1..8) return -1
            var value = 0L
            for (pos in field.data until field.end) value = (value shl 8) or byte(pos).toLong()
            return value
        }

        private fun string(field: Element): String {
            if (field.size !in 1..1024) return ""
            return ByteArray(field.size.toInt()) { byte(field.data + it).toByte() }
                .decodeToString().trimEnd('\u0000')
        }

        private fun attachment(entry: Element) {
            var name = ""
            var mime = ""
            var data: Element? = null
            children(entry) {
                when (it.id) {
                    0x466e -> name = string(it)
                    0x4660 -> mime = string(it).lowercase()
                    0x465c -> data = it
                }
            }
            val payload = data ?: return
            if (payload.size !in 1..minOf(MAX_FONT, MAX_TOTAL - total).toLong()) return
            if (name.substringAfterLast('.').lowercase() !in setOf("ttf", "ttc", "otf", "woff") &&
                listOf("font", "truetype", "opentype", "sfnt", "ttf", "otf", "ttc").none(mime::contains)) return
            val bytes = ByteArray(payload.size.toInt())
            readFully(payload.data, bytes)
            count++
            total += bytes.size
            font(name.ifBlank { "attachment-$count" }, bytes)
        }
    }
}
