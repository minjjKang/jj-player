package dev.jj.player.player.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCodecInspectorTest {

    @Test
    fun `formatReport sorts hardware codecs first and formats capabilities`() {
        val report = DeviceCodecReport(
            manufacturer = "Samsung",
            model = "SM-S938N",
            sdkInt = 35,
            entriesByMime = mapOf(
                "video/av01" to listOf(
                    CodecEntry("c2.android.av1.decoder", "video/av01", false, 3840, 2160, 60, true),
                    CodecEntry("c2.qti.av1.decoder", "video/av01", true, 7680, 4320, 120, true)
                ),
                "video/mpeg2" to emptyList()
            )
        )

        val text = DeviceCodecInspector.formatReport(report)
        assertTrue(text.contains("Samsung SM-S938N (Android SDK 35)"))
        assertTrue(text.contains("[video/av01] HW=1, Total=2"))
        assertTrue(text.indexOf("[HW] c2.qti.av1.decoder") < text.indexOf("[SW] c2.android.av1.decoder"))
        assertTrue(text.contains("7680x4320@120fps | 10bit/HDR"))
        assertTrue(text.contains("[video/mpeg2] HW=0, Total=0"))
        assertTrue(text.contains("(none)"))
    }
}
