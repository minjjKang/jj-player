package dev.jj.player.subtitle.ass

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AssFontConfigTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun writesEscapedFontconfigPathsAndFallbackFamilies() {
        val custom = temp.newFolder("imported & fonts")
        val file = AssFontConfig.write(temp.root, custom)
        assertEquals("ass-fonts.conf", file.name)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        assertEquals("fontconfig", doc.documentElement.tagName)
        val dirs = doc.getElementsByTagName("dir")
        assertEquals(setOf("/system/fonts", "/vendor/fonts", "/product/fonts", "/system_ext/fonts", custom.path),
            (0 until dirs.length).map { dirs.item(it).textContent }.toSet())
        assertTrue(File(doc.getElementsByTagName("cachedir").item(0).textContent).isDirectory)
        val entries = doc.getElementsByTagName("alias")
        val aliases = (0 until entries.length).associate {
            val children = (entries.item(it) as Element).getElementsByTagName("family")
            children.item(0).textContent to (1 until children.length).map { i -> children.item(i).textContent }
        }
        assertTrue("Noto Sans CJK KR" in aliases.getValue("맑은 고딕"))
        assertTrue("serif" in aliases.getValue("바탕"))
        assertTrue("Roboto" in aliases.getValue("Arial"))
        assertTrue("Noto Serif" in aliases.getValue("Georgia"))
        assertTrue("Droid Sans Mono" in aliases.getValue("Consolas"))
    }

    @Test fun prefersImportedThenExistingKoreanThenLatinFont() {
        val dir = temp.newFolder()
        val latin = File(dir, "Roboto-Regular.ttf").apply { createNewFile() }
        assertEquals(latin, AssFontConfig.defaultFont(null, listOf(dir)))
        val korean = File(dir, "NotoSansCJK-Regular.ttc").apply { createNewFile() }
        val imported = File(temp.root, "font.ttf")
        assertEquals(korean, AssFontConfig.defaultFont(imported, listOf(dir)))
        imported.createNewFile()
        assertEquals(imported, AssFontConfig.defaultFont(imported, listOf(dir)))
    }
}
