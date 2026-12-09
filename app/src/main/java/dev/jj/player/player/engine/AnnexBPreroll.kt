package dev.jj.player.player.engine

import java.nio.ByteBuffer

/** Classifies complete, clear access units in the decoder's unflipped input buffer. */
internal object AnnexBPreroll {
    // The last three bytes of either Annex-B prefix are 00 00 01.
    private fun prefix(data: ByteBuffer, from: Int, end: Int): Int {
        var i = from + 2
        while (i < end) {
            val b = data.get(i).toInt()
            if (b == 1 && data.get(i - 1).toInt() == 0 && data.get(i - 2).toInt() == 0) return i - 2
            i += if (b == 0 || b == 1) 1 else 3
        }
        return end
    }

    // Inspect the header first. Zero rejects immediately, otherwise the NAL must
    // contain at least the returned number of bytes before trailing zero padding.
    private inline fun walk(data: ByteBuffer, end: Int, requiredBytes: (Int) -> Int): Boolean {
        var start = prefix(data, 0, end)
        if (start == end) return false
        for (i in 0 until start) if (data.get(i).toInt() != 0) return false
        while (start < end) {
            val header = start + 3
            if (header >= end) return false
            val required = requiredBytes(header)
            if (required == 0) return false
            val next = prefix(data, header, end)
            var limit = next
            while (limit > header && data.get(limit - 1).toInt() == 0) limit--
            if (limit - header < required) return false
            start = next
        }
        return true
    }

    fun disposable(data: ByteBuffer, hevc: Boolean, highestTemporalId: Int): Boolean {
        if (hevc && highestTemporalId !in 0..6) return false
        var sawSlice = false
        val end = data.position()
        return walk(data, end) { i ->
            val h = data.get(i).toInt() and 0xff
            if (hevc) {
                if (end - i < 3 || h and 0x81 != 0) return@walk 0
                val second = data.get(i + 1).toInt() and 0xff
                if (second !in 1..7) return@walk 0 // base layer and non-zero temporal_id_plus1
                when (h ushr 1) {
                    35 -> 3
                    0, 2, 4, 6, 8 -> {
                        sawSlice = true
                        if (second - 1 == highestTemporalId) 3 else 0
                    }
                    else -> 0
                }
            } else {
                // Exact header values also enforce forbidden_zero_bit and nal_ref_idc == 0.
                if (h == 1) sawSlice = true
                if (h == 1 || h == 9) 2 else 0
            }
        } && sawSlice
    }

    fun highestTemporalId(maxSubLayers: Int, initializationData: List<ByteArray>): Int {
        if (maxSubLayers in 1..7) return maxSubLayers - 1
        var highest = -1
        for (bytes in initializationData) {
            val data = ByteBuffer.wrap(bytes)
            val valid = walk(data, bytes.size) { i ->
                if (bytes.size - i < 3) return@walk 0
                val h = data.get(i).toInt() and 0xff
                if (h and 0x81 != 0 || (data.get(i + 1).toInt() and 0xff) !in 1..7) return@walk 0
                val field = when (h ushr 1) {
                    32 -> i + 3 // VPS has 12 bits before vps_max_sub_layers_minus1.
                    33 -> i + 2 // SPS has four bits before sps_max_sub_layers_minus1.
                    else -> return@walk 3
                }
                if (field >= bytes.size) return@walk 0
                val value = (data.get(field).toInt() ushr 1) and 7
                if (value > 6 || (highest >= 0 && highest != value)) return@walk 0
                highest = value
                field - i + 1
            }
            if (!valid) return -1
        }
        return highest
    }
}
