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

    private inline fun walk(data: ByteBuffer, end: Int, visit: (Int, Int) -> Boolean): Boolean {
        var start = prefix(data, 0, end)
        if (start == end) return false
        for (i in 0 until start) if (data.get(i).toInt() != 0) return false
        while (start < end) {
            val header = start + 3
            val next = prefix(data, header, end)
            var limit = next
            while (limit > header && data.get(limit - 1).toInt() == 0) limit--
            if (limit <= header || !visit(header, limit)) return false
            start = next
        }
        return true
    }

    fun disposable(data: ByteBuffer, hevc: Boolean, highestTemporalId: Int): Boolean {
        if (hevc && highestTemporalId !in 0..6) return false
        var sawSlice = false
        return walk(data, data.position()) { i, end ->
            val h = data.get(i).toInt() and 0xff
            if (hevc) {
                if (end - i < 3 || h and 0x81 != 0) return@walk false
                val second = data.get(i + 1).toInt() and 0xff
                if (second !in 1..7) return@walk false // base layer and non-zero temporal_id_plus1
                when (h ushr 1) {
                    35 -> true
                    0, 2, 4, 6, 8 -> {
                        sawSlice = true
                        second - 1 == highestTemporalId
                    }
                    else -> false
                }
            } else {
                if (end - i < 2) return@walk false
                // Exact header values also enforce forbidden_zero_bit and nal_ref_idc == 0.
                if (h == 1) sawSlice = true
                h == 1 || h == 9
            }
        } && sawSlice
    }

    fun highestTemporalId(maxSubLayers: Int, initializationData: List<ByteArray>): Int {
        if (maxSubLayers in 1..7) return maxSubLayers - 1
        var highest = -1
        for (bytes in initializationData) {
            val data = ByteBuffer.wrap(bytes)
            val valid = walk(data, bytes.size) { i, end ->
                if (end - i < 3) return@walk false
                val h = data.get(i).toInt() and 0xff
                if (h and 0x81 != 0 || (data.get(i + 1).toInt() and 0xff) !in 1..7) return@walk false
                val field = when (h ushr 1) {
                    32 -> i + 3 // VPS has 12 bits before vps_max_sub_layers_minus1.
                    33 -> i + 2 // SPS has four bits before sps_max_sub_layers_minus1.
                    else -> return@walk true
                }
                if (field >= end) return@walk false
                val value = (data.get(field).toInt() ushr 1) and 7
                if (value > 6 || (highest >= 0 && highest != value)) return@walk false
                highest = value
                true
            }
            if (!valid) return -1
        }
        return highest
    }
}
