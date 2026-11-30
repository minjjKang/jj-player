package dev.jj.player.subtitle

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class DecodedText(
    val text: String,
    val charsetName: String
)

object CharsetSniffer {

    fun decode(bytes: ByteArray, fallbackCharset: String = "MS949"): DecodedText {
        if (bytes.isEmpty()) return DecodedText("", "UTF-8")

        // 1. BOM check
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return DecodedText(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8-BOM")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }

        // 2. Strict UTF-8 validation
        tryStrictDecode(bytes, Charsets.UTF_8)?.let { decoded ->
            return DecodedText(decoded, "UTF-8")
        }

        // 3. Android ICU CharsetDetector (via reflection so pure JVM tests also pass cleanly)
        detectWithAndroidIcu(bytes)?.let { detected ->
            val normalized = normalizeKoreanCharset(detected)
            runCatching { Charset.forName(normalized) }.getOrNull()?.let { charset ->
                return DecodedText(String(bytes, charset), normalized)
            }
        }

        // 4. Fallback (default MS949 for Korean SMI/SRT)
        val fallbackName = normalizeKoreanCharset(fallbackCharset)
        val charset = runCatching { Charset.forName(fallbackName) }.getOrDefault(Charsets.UTF_8)
        return DecodedText(String(bytes, charset), charset.name())
    }

    private fun tryStrictDecode(bytes: ByteArray, charset: Charset): String? {
        return runCatching {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
    }

    private fun detectWithAndroidIcu(bytes: ByteArray): String? {
        return runCatching {
            val detectorClass = Class.forName("android.icu.text.CharsetDetector")
            val detector = detectorClass.getDeclaredConstructor().newInstance()
            detectorClass.getMethod("setText", ByteArray::class.java).invoke(detector, bytes)
            val match = detectorClass.getMethod("detect").invoke(detector) ?: return null
            val matchClass = match.javaClass
            val confidence = matchClass.getMethod("getConfidence").invoke(match) as? Int ?: 0
            if (confidence < 50) return null
            matchClass.getMethod("getName").invoke(match) as? String
        }.getOrNull()
    }

    private fun normalizeKoreanCharset(name: String): String {
        val upper = name.trim().uppercase()
        return if (upper == "EUC-KR" || upper == "CP949" || upper == "X-WINDOWS-949") {
            "MS949"
        } else {
            name
        }
    }
}
