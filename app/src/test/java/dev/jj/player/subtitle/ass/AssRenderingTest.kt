package dev.jj.player.subtitle.ass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.view.View
import dev.jj.player.data.AppSettings
import dev.jj.player.subtitle.SubtitleFont
import dev.jj.player.subtitle.SubtitlePreprocessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AssRenderingTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun resolvesImportedFamilyAndSidecarAliasWithSyntheticBoldAndItalic() {
        val imported = temporaryFolder.newFile("font.ttf").also { copyAndroidFont("Lato-Regular.ttf", it) }
        val importedFamily = requireNotNull(SubtitleFont.readFamily(imported.readBytes()))
        assertEquals(importedFamily.lowercase(Locale.ROOT), AssFontResolver.normalize("  @$importedFamily  "))

        val videoDir = temporaryFolder.newFolder("video")
        val subtitleDir = temporaryFolder.newFolder("subtitles")
        val fonts = File(subtitleDir, "Fonts").apply { check(mkdir()) }
        // Metadata is NanumGothic. Only its filename matches the English Malgun Gothic alias.
        val sidecarFont = File(fonts, "Malgun Gothic.ttf")
        copyAndroidFont("NanumGothic.ttf", sidecarFont)
        val subtitleUri = Uri.fromFile(File(subtitleDir, "episode.ass")).toString()
        val resolver = AssFontResolver(imported, Uri.fromFile(File(videoDir, "episode.mkv")))
        try {
            val exact = resolver.resolveOnWorker("@" + importedFamily.uppercase(Locale.ROOT), weight = 700, italic = true)
            assertTrue(exact.fakeBold)
            assertEquals(-0.25f, exact.skew, 0f)

            val sidecar = resolver.resolveOnWorker("@맑은 고딕", weight = 700, italic = true, source = subtitleUri)
            assertTrue(sidecar.fakeBold)
            assertEquals(-0.25f, sidecar.skew, 0f)
            assertNotEquals(exact.typeface, sidecar.typeface)
        } finally {
            resolver.close()
        }
    }

    @Test
    fun drawsPositionedRotatedStyledAndStackedDialogue() {
        val script = """
            [Script Info]
            PlayResX: 640
            PlayResY: 360
            ScaledBorderAndShadow: yes
            WrapStyle: 0
            [V4+ Styles]
            Format: Name,Fontname,Fontsize,PrimaryColour,OutlineColour,BackColour,BorderStyle,Outline,Shadow,Alignment
            Style: Stroke,Arial,32,&H00FFFFFF,&H0000FF00,&H80000000,1,2,3,2
            Style: Box,Arial,32,&H0000FFFF,&H800000FF,&H80000000,3,3,2,8
            Style: Background,Arial,32,&H00FFFFFF,&H00000000,&H400000FF,4,2,3,2
            [Events]
            Dialogue: 0,0:00:01.00,0:00:07.00,Stroke,,0,0,0,,An outline with {\b1\i1\u1\s1\1c&H00FFFF&}multiple runs\Nand two lines
            Dialogue: 1,0:00:01.00,0:00:07.00,Stroke,,0,0,0,,Another bottom-centered line
            Dialogue: 2,0:00:01.00,0:00:07.00,Box,,0,0,0,,{\pos(320,70)\frz15}An author box
            Dialogue: 3,0:00:01.00,0:00:07.00,Background,,0,0,0,,{\an5\move(140,150,500,195,0,4000)\frz-9}Moving box
        """.trimIndent()
        val cues = AssParser().parseScript(script)
        assertEquals(listOf(1, 1, 3, 4), cues.map { it.runs.first().style.borderStyle })
        val view = AssSubtitleView(RuntimeEnvironment.getApplication())
        view.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(270, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 480, 270)
        view.show(cues.reversed())
        val bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        try {
            fun drawAt(timeUs: Long): IntArray {
                bitmap.eraseColor(Color.TRANSPARENT)
                view.positionUs = { timeUs }
                view.draw(Canvas(bitmap))
                return IntArray(bitmap.width * bitmap.height).also {
                    bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                }
            }
            val start = drawAt(1_000_000L)
            assertTrue(start.any { Color.alpha(it) != 0 })
            assertFalse(start.contentEquals(drawAt(4_000_000L)))
            view.show(emptyList())
            assertEquals(View.INVISIBLE, view.visibility)
            assertTrue(drawAt(4_000_000L).all { it == Color.TRANSPARENT })
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun widescreenKeepsGlyphWidthOutlineAndLineSpacing() {
        val script = """
            [Script Info]
            PlayResX: 384
            PlayResY: 288
            ScaledBorderAndShadow: no
            [V4+ Styles]
            Format: Name,Fontname,Fontsize,PrimaryColour,OutlineColour,Bold,Outline,Shadow,Alignment
            Style: Default,Arial,24,&H00FF0000,&H00000000,-1,2,0,5
            [Events]
            Dialogue: 0,0:00:00.00,0:00:05.00,Default,,0,0,0,,{\xbord2\ybord1}H H H H H H H\NH H H H H H H
        """.trimIndent()
        val view = AssSubtitleView(RuntimeEnvironment.getApplication())
        view.show(AssParser().parseScript(script))
        fun intervals(indices: List<Int>): List<IntRange> {
            val groups = mutableListOf<IntRange>()
            for (i in indices) {
                val previous = groups.lastOrNull()
                if (previous != null && i == previous.last + 1) groups[groups.lastIndex] = previous.first..i
                else groups.add(i..i)
            }
            return groups
        }
        fun render(width: Int): Int {
            view.layout(0, 0, width, 288)
            val bitmap = Bitmap.createBitmap(width, 288, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(width * 288)
            try {
                view.draw(Canvas(bitmap))
                bitmap.getPixels(pixels, 0, width, 0, 0, width, 288)
            } finally {
                bitmap.recycle()
            }
            fun filled(x: Int, y: Int): Boolean {
                val pixel = pixels[y * width + x]
                return Color.blue(pixel) > 192 && Color.alpha(pixel) > 160
            }
            val lines = intervals((0 until 288).filter { y -> (0 until width).any { x -> filled(x, y) } })
            assertEquals(2, lines.size)
            assertEquals("baseline spacing", 24f, (lines.last().first - lines.first().first).toFloat(), 1f)
            val rows = lines.first()
            val fills = intervals((0 until width).filter { x -> rows.any { y -> filled(x, y) } })
            val outlined = intervals((0 until width).filter { x -> rows.any { y -> Color.alpha(pixels[y * width + x]) > 160 } })
            assertEquals(7, fills.size)
            assertEquals(fills.size, outlined.size)
            fills.zip(outlined).forEach { (fill, stroke) ->
                assertTrue("left border $fill / $stroke", fill.first - stroke.first in 1..3)
                assertTrue("right border $fill / $stroke", stroke.last - fill.last in 1..3)
            }
            return fills.last().last - fills.first().first
        }
        assertEquals(render(384), render(512))
    }

    @Test
    fun smiConversionWritesAllSelectedAppearanceSettingsAndIndependentBoxOpacity() {
        val context = RuntimeEnvironment.getApplication()
        val fontKey = "b".repeat(64)
        val font = File(context.filesDir, "subtitle-fonts/$fontKey/font.ttf")
        check(font.parentFile?.mkdirs() == true || font.parentFile?.isDirectory == true)
        copyAndroidFont("Lato-Regular.ttf", font)
        val family = requireNotNull(SubtitleFont.readFamily(font.readBytes()))
        val smi = temporaryFolder.newFile("sample.smi").apply {
            writeText(
                """
                <SAMI><BODY>
                <SYNC Start=500><P Class=KRCC>Sample subtitle
                <SYNC Start=1500><P Class=KRCC>&nbsp;
                </BODY></SAMI>
                """.trimIndent()
            )
        }
        val appearance = AppSettings(
            subtitleFontKey = fontKey,
            subtitleFontFamily = family,
            subtitleRelFontSize = 12,
            subtitleBold = true,
            subtitleOutlineThickness = 7,
            subtitleBackgroundOpacity = 160,
            subtitleColor = 0x123456
        )
        fun prepare(settings: AppSettings) = requireNotNull(
            SubtitlePreprocessor.prepare(context, Uri.fromFile(smi), appearance = settings)
        )
        fun style(uri: Uri): AssStyle = AssParser().parseScript(File(requireNotNull(uri.path)).readText())
            .single().runs.single().style

        val boxed = prepare(appearance)
        val boxedStyle = style(boxed.playbackUri)
        assertEquals("KRCC", boxed.selectedSmiClass)
        assertEquals(family, boxedStyle.font)
        assertEquals(60f, boxedStyle.size, 0f)
        assertEquals(700, boxedStyle.weight)
        assertEquals(7f, boxedStyle.outlineX, 0f)
        assertEquals(0xff123456.toInt(), boxedStyle.primary)
        assertEquals(Color.BLACK, boxedStyle.outlineColor)
        assertEquals(160, Color.alpha(boxedStyle.shadowColor))
        assertEquals(4, boxedStyle.borderStyle)

        val plain = prepare(appearance.copy(subtitleBackgroundOpacity = 0))
        assertNotEquals(boxed.playbackUri, plain.playbackUri)
        val plainStyle = style(plain.playbackUri)
        assertEquals(1, plainStyle.borderStyle)
        assertEquals(boxedStyle.outlineX, plainStyle.outlineX, 0f)
        assertEquals(boxedStyle.outlineColor, plainStyle.outlineColor)
    }

    private fun copyAndroidFont(name: String, destination: File) {
        // The pinned Robolectric native runtime provides these real Android font fixtures.
        val resource = requireNotNull(javaClass.classLoader?.getResourceAsStream("fonts/$name"))
        resource.use { input -> destination.outputStream().use { input.copyTo(it) } }
    }
}
