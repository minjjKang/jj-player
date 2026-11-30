package dev.jj.player.player.engine

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

data class CodecEntry(
    val name: String,
    val mimeType: String,
    val isHardware: Boolean,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val maxFps: Int?,
    val supportsHdrOr10Bit: Boolean
)

data class DeviceCodecReport(
    val manufacturer: String,
    val model: String,
    val sdkInt: Int,
    val entriesByMime: Map<String, List<CodecEntry>>
)

object DeviceCodecInspector {

    val targetMimes = listOf(
        "video/avc",
        "video/hevc",
        "video/av01",
        "video/x-vnd.on2.vp9",
        "video/mpeg2",
        "audio/mp4a-latm",
        "audio/ac3",
        "audio/eac3"
    )

    private val hdrProfilesByMime: Map<String, Set<Int>> by lazy {
        buildMap {
            put("video/avc", setOf(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10))
            put(
                "video/hevc",
                buildSet {
                    add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
                    add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
                    }
                }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    "video/av01",
                    setOf(
                        MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10,
                        MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10,
                        MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
                    )
                )
                put(
                    "video/x-vnd.on2.vp9",
                    setOf(
                        MediaCodecInfo.CodecProfileLevel.VP9Profile2,
                        MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR,
                        MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR10Plus
                    )
                )
            }
        }
    }

    fun inspect(): DeviceCodecReport {
        val grouped = linkedMapOf<String, MutableList<CodecEntry>>()
        targetMimes.forEach { grouped[it] = mutableListOf() }

        val codecInfos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        for (info in codecInfos) {
            if (info.isEncoder) continue
            val isHw = detectHardwareAccelerated(info)

            for (mime in info.supportedTypes) {
                val normalizedMime = mime.lowercase()
                if (normalizedMime !in grouped) continue

                val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
                val videoCaps = caps?.videoCapabilities
                val maxW = videoCaps?.supportedWidths?.upper
                val maxH = videoCaps?.supportedHeights?.upper
                val maxFps = videoCaps?.supportedFrameRates?.upper?.toInt()
                val hdrProfiles = hdrProfilesByMime[normalizedMime].orEmpty()
                val has10Bit = hdrProfiles.isNotEmpty() &&
                    caps?.profileLevels?.any { it.profile in hdrProfiles } == true

                grouped.getValue(normalizedMime).add(
                    CodecEntry(
                        name = info.name,
                        mimeType = normalizedMime,
                        isHardware = isHw,
                        maxWidth = maxW,
                        maxHeight = maxH,
                        maxFps = maxFps,
                        supportsHdrOr10Bit = has10Bit
                    )
                )
            }
        }

        return DeviceCodecReport(
            manufacturer = Build.MANUFACTURER ?: "unknown",
            model = Build.MODEL ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            entriesByMime = grouped
        )
    }

    private fun detectHardwareAccelerated(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isHardwareAccelerated
        } else {
            val lower = info.name.lowercase()
            !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.")
        }
    }

    fun formatReport(report: DeviceCodecReport): String = buildString {
        appendLine("Device: ${report.manufacturer} ${report.model} (Android SDK ${report.sdkInt})")
        appendLine("========================================")
        for ((mime, entries) in report.entriesByMime) {
            val hwCount = entries.count { it.isHardware }
            appendLine()
            appendLine("[$mime] HW=${hwCount}, Total=${entries.size}")
            if (entries.isEmpty()) {
                appendLine("  (none)")
                continue
            }
            for (entry in entries.sortedByDescending { it.isHardware }) {
                val typeTag = if (entry.isHardware) "HW" else "SW"
                val res = if (entry.maxWidth != null && entry.maxHeight != null) {
                    " | max ${entry.maxWidth}x${entry.maxHeight}" + (entry.maxFps?.let { "@${it}fps" } ?: "")
                } else {
                    ""
                }
                val hdrTag = if (entry.supportsHdrOr10Bit) " | 10bit/HDR" else ""
                appendLine("  - [$typeTag] ${entry.name}$res$hdrTag")
            }
        }
    }.trimEnd()
}
