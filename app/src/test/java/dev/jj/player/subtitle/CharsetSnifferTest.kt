package dev.jj.player.subtitle

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class CharsetSnifferTest {

    @Test
    fun `detects UTF-8 BOM and strips BOM`() {
        val payload = "한글 자막".toByteArray(Charsets.UTF_8)
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + payload

        val decoded = CharsetSniffer.decode(withBom)
        assertEquals("UTF-8-BOM", decoded.charsetName)
        assertEquals("한글 자막", decoded.text)
    }

    @Test
    fun `detects plain UTF-8 without BOM`() {
        val bytes = "안녕하세요 UTF-8".toByteArray(Charsets.UTF_8)
        val decoded = CharsetSniffer.decode(bytes)
        assertEquals("UTF-8", decoded.charsetName)
        assertEquals("안녕하세요 UTF-8", decoded.text)
    }

    @Test
    fun `falls back to MS949 for CP949 Korean bytes`() {
        val cp949 = Charset.forName("MS949")
        val sample = "쀍믁 CP949 한글 테스트"
        val bytes = sample.toByteArray(cp949)

        val decoded = CharsetSniffer.decode(bytes)
        assertEquals(sample, decoded.text)
    }
}
