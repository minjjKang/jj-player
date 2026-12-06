package dev.jj.player.subtitle.ass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MkvFontAttachmentExtractorTest {
    private fun id(value: Int): ByteArray = (3 downTo 0).map { (value ushr (8 * it)).toByte() }
        .dropWhile { it == 0.toByte() }.toByteArray()

    private fun size(value: Int): ByteArray {
        val n = (1..4).first { value < (1 shl (7 * it)) - 1 }
        return ByteArray(n) { (value ushr (8 * (n - 1 - it))).toByte() }.also {
            it[0] = (it[0].toInt() or (1 shl (8 - n))).toByte()
        }
    }

    private fun element(tag: Int, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { bytes, child -> bytes + child }
        return id(tag) + size(body.size) + body
    }

    private fun file(name: String, mime: String, data: ByteArray) = element(0x61a7,
        element(0x465c, data), element(0x4660, mime.encodeToByteArray()), element(0x466e, name.encodeToByteArray()))

    private val fontData = byteArrayOf(7, 0, 9)
    private val attachments = element(0x1941a469, file("Face.TTC", "application/octet-stream", fontData),
        file("unnamed", "application/x-truetype-font", fontData), file("cover.jpg", "image/jpeg", fontData))

    private fun seek(tag: Int, offset: Int) = element(0x114d9b74, element(0x4dbb,
        element(0x53ab, id(tag)), element(0x53ac, ByteArray(4) { (offset ushr (8 * (3 - it))).toByte() })))

    private fun extract(bytes: ByteArray, reads: MutableList<Long> = mutableListOf()): List<String> = buildList {
        MkvFontAttachmentExtractor.extract(bytes.size.toLong(), { position, target, offset, length ->
            reads.add(position)
            val count = minOf(length, bytes.size - position.toInt())
            bytes.copyInto(target, offset, position.toInt(), position.toInt() + count)
            count
        }) { name, data ->
            assertEquals(fontData.toList(), data.toList())
            add(name)
        }
    }

    @Test fun beforeClusterAndDuplicateSeekReference() {
        val head = seek(0x1941a469, seek(0x1941a469, 0).size)
        val segment = element(0x18538067, head, attachments, element(0x1f43b675))
        assertEquals(listOf("Face.TTC", "unnamed"), extract(element(0x1a45dfa3) + segment))
        assertEquals(listOf("Face.TTC", "unnamed"), extract(id(0x18538067) + byteArrayOf(-1) + attachments))
    }

    @Test fun seeksPastClustersDirectlyAndThroughSecondaryHead() {
        val cluster = element(0x1f43b675, ByteArray(256 * 1024))
        for (chained in listOf(false, true)) {
            val targetOffset = seek(0x1941a469, 0).size + cluster.size
            val tail = if (chained) seek(0x1941a469, targetOffset + seek(0x1941a469, 0).size) else byteArrayOf()
            val head = seek(if (chained) 0x114d9b74 else 0x1941a469, targetOffset)
            val reads = mutableListOf<Long>()
            val bytes = element(0x18538067, head, cluster, tail, attachments)
            assertEquals(listOf("Face.TTC", "unnamed"), extract(bytes, reads))
            assertFalse(reads.any { it in 4096L until cluster.size.toLong() })
        }
    }

    @Test fun boundsCountAndTerminatesOnBadVintsOrCircularReferences() {
        val files = Array(80) { file("$it.otf", "", fontData) }
        assertEquals(64, extract(element(0x18538067, element(0x1941a469, *files))).size)
        for (bad in listOf(byteArrayOf(0), id(0x18538067) + byteArrayOf(0), attachments.copyOf(8),
            element(0x18538067, seek(0x114d9b74, 0)), element(0x18538067, seek(0x1941a469, 123456)))) {
            assertEquals(emptyList<String>(), extract(bad))
        }
    }

    @Test fun oversizedAndOverBudgetPayloadsAreSkippedBeforeReading() {
        val limit = MkvFontAttachmentExtractor.MAX_FONT
        // A sparse MKV: real EBML headers and synthetic zero-filled file payloads.
        val headers = mutableMapOf<Long, ByteArray>()
        var end = 0L
        fun header(bytes: ByteArray) {
            headers[end] = bytes
            end += bytes.size
        }
        header(id(0x18538067) + byteArrayOf(-1))
        fun attachedHeader(length: Int): ByteArray {
            val dataHeader = id(0x465c) + size(length)
            val fields = element(0x466e, "font.ttf".encodeToByteArray()) + dataHeader
            return id(0x61a7) + size(fields.size + length) + fields
        }
        val lengths = listOf(limit + 1, limit, limit, limit, limit, 1)
        header(id(0x1941a469) + size(lengths.sumOf { attachedHeader(it).size + it }))
        for (length in lengths) {
            header(attachedHeader(length))
            end += length
        }
        val delivered = mutableListOf<Int>()
        MkvFontAttachmentExtractor.extract(end, { pos, dest, offset, length ->
            dest.fill(0, offset, offset + length)
            for ((at, data) in headers) {
                val start = maxOf(pos, at)
                val stop = minOf(pos + length, at + data.size)
                if (start < stop) data.copyInto(dest, offset + (start - pos).toInt(),
                    (start - at).toInt(), (stop - at).toInt())
            }
            length
        }) { _, bytes -> delivered += bytes.size }
        assertEquals(List(4) { limit }, delivered)
    }
}
