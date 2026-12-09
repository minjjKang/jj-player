package dev.jj.player.player.engine

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class AnnexBPrerollTest {
    @Test fun incompleteHevcNalCannotBorrowPayloadFromTheNextNal() {
        val valid = short + bytes(0, 3, 0x80)
        assertFalse(disposable(short + bytes(0, 3) + long + bytes(0, 3, 0x80), true, 2))
        assertFalse(disposable(short + bytes(0, 3, 0, 0) + valid, true, 2))
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private val short = bytes(0, 0, 1)
    private val long = bytes(0, 0, 0, 1)
    private fun disposable(sample: ByteArray, hevc: Boolean = false, highest: Int = -1): Boolean {
        val buffer = ByteBuffer.allocateDirect(sample.size + 12)
        buffer.put(sample)
        val result = AnnexBPreroll.disposable(buffer, hevc, highest)
        assertEquals(sample.size, buffer.position())
        assertEquals(buffer.capacity(), buffer.limit())
        return result
    }

    @Test fun avcRequiresAllHeadersAndAtLeastOneNonReferenceSlice() {
        val slice = short + bytes(1, 0x80, 0, 0, 3, 1, 0x88)
        assertTrue(disposable(long + bytes(9, 0xf0) + slice + slice))
        for (header in 0..255) {
            val mixed = slice + long + bytes(header, 0x80)
            assertEquals("header $header", header == 1 || header == 9, disposable(mixed))
        }
        assertFalse(disposable(short + bytes(9, 0xf0)))
    }

    @Test fun malformedPrefixesAndIncompleteNalsFailClosed() {
        val slice = short + bytes(1, 0x80)
        for (bad in listOf(byteArrayOf(), bytes(0), short, bytes(1, 0x80), bytes(7) + slice,
                slice + long, slice + short + bytes(1), short + bytes(1) + long + bytes(1, 0x80))) {
            assertFalse(disposable(bad))
        }
    }

    @Test fun hevcRequiresTopLayerSlnrSlicesThroughoutTheAccessUnit() {
        val aud = long + bytes(70, 1, 0x50)
        val valid = short + bytes(0, 3, 0x80)
        for (type in 0..63) {
            assertEquals("type $type", type in listOf(0, 2, 4, 6, 8, 35),
                disposable(aud + valid + short + bytes(type * 2, 3, 0x80), true, 2))
        }
        assertFalse(disposable(aud, true, 2))
        for (header in listOf(bytes(0x80, 3), bytes(1, 3), bytes(0, 11), bytes(0, 0), bytes(0, 2))) {
            assertFalse(disposable(valid + long + header + bytes(0x80), true, 2))
        }
        assertFalse(disposable(valid, true, -1))
        assertFalse(disposable(short + bytes(0, 3), true, 2))
        assertTrue(disposable(short + bytes(0, 1, 0x80), true, 0))
    }

    @Test fun formatOrConsistentAnnexBParameterSetsEstablishTheTemporalLimit() {
        fun vps(id: Int) = short + bytes(64, 1, 0x0c, 0x01 or (id shl 1), 0xff, 0xff)
        fun sps(id: Int) = long + bytes(66, 1, 0x01 or (id shl 1), 0x81)
        fun parse(vararg csd: ByteArray) = AnnexBPreroll.highestTemporalId(-1, csd.toList())
        for (id in 0..6) {
            assertEquals(id, parse(vps(id), sps(id)))
            assertEquals(id, parse(sps(id)))
            assertEquals(id, parse(vps(id) + sps(id)))
            assertEquals(id, AnnexBPreroll.highestTemporalId(id + 1, emptyList()))
        }
        assertEquals(-1, parse())
        assertEquals(-1, parse(vps(7)))
        assertEquals(-1, parse(vps(0) + sps(2)))
        assertEquals(-1, parse(short + bytes(64, 1, 0x0c)))
        assertEquals(-1, parse(short + bytes(68, 1, 0x80)))
    }
}
