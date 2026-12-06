package dev.jj.player.subtitle.ass

import android.graphics.fonts.SystemFonts
import android.os.Build
import android.util.Xml
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.xmlpull.v1.XmlSerializer

internal object AssFontConfig {
    private val systemDirs = listOf("/system/fonts", "/product/fonts", "/system_ext/fonts", "/vendor/fonts")
    val aliases = buildMap<String, List<String>> {
        fun add(names: List<String>, vararg fallback: String) {
            for (name in names) put(name, names.filter { it != name } + fallback)
        }
        fun gothic(vararg names: String) = add(names.toList(), "Noto Sans CJK KR", "sans-serif")
        fun serif(vararg names: String) = add(names.toList(), "Noto Serif CJK KR", "serif")
        gothic("맑은 고딕", "Malgun Gothic")
        gothic("나눔고딕", "NanumGothic")
        gothic("나눔바른고딕", "NanumBarunGothic")
        gothic("굴림", "Gulim")
        gothic("돋움", "Dotum")
        gothic("HY헤드라인M", "HYHeadLine-Medium")
        gothic("HY견고딕", "HYGothic-Extra")
        gothic("휴먼둥근헤드라인")
        gothic("나눔스퀘어", "NanumSquare")
        gothic("나눔스퀘어라운드", "NanumSquareRound")
        for (family in listOf("Pretendard", "Gmarket Sans", "Apple SD Gothic Neo", "Noto Sans KR")) gothic(family)
        add(listOf("Noto Sans CJK KR"), "sans-serif")
        serif("나눔명조", "NanumMyeongjo")
        serif("바탕", "Batang")
        serif("궁서", "Gungsuh")
        add(listOf("Arial", "Helvetica", "Verdana", "Trebuchet MS"), "Roboto", "sans-serif")
        add(listOf("Times New Roman", "Georgia", "Cambria"), "Noto Serif", "serif")
        add(listOf("Courier New", "Consolas", "Monaco"), "Droid Sans Mono", "monospace")
        add(listOf("sans-serif"), "Roboto", "Noto Sans")
        add(listOf("serif"), "Noto Serif")
        add(listOf("monospace"), "Droid Sans Mono", "Noto Sans Mono")
    }

    private fun XmlSerializer.element(tag: String, value: String) {
        startTag(null, tag).text(value).endTag(null, tag)
    }

    @Synchronized
    fun write(cache: File, custom: File?): File {
        val fontCache = File(cache, "fontconfig")
        check(fontCache.isDirectory || fontCache.mkdirs())
        val target = File(cache, "ass-fonts.conf")
        val temp = File.createTempFile("ass-fonts-", ".conf", cache)
        try {
            temp.outputStream().buffered().use { stream ->
                Xml.newSerializer().apply {
                    setOutput(stream, "UTF-8")
                    startDocument("UTF-8", null)
                    startTag(null, "fontconfig")
                    (systemDirs + listOfNotNull(custom?.absolutePath)).distinct().forEach { element("dir", it) }
                    element("cachedir", fontCache.absolutePath)
                    aliases.forEach { (family, fallbacks) ->
                        startTag(null, "alias")
                        element("family", family)
                        // Keep an author's installed or embedded face ahead of its substitutes.
                        startTag(null, "accept")
                        fallbacks.forEach { element("family", it) }
                        endTag(null, "accept")
                        endTag(null, "alias")
                    }
                    endTag(null, "fontconfig")
                    endDocument()
                }
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
        return target
    }

    fun defaultFont(imported: File?, dirs: List<File> = systemDirs.map(::File)): File? {
        fun readable(file: File) = file.isFile && file.canRead()
        imported?.takeIf(::readable)?.let { return it }
        val candidates = listOf("NotoSansCJK-Regular.ttc", "NotoSansKR-Regular.otf", "DroidSansFallback.ttf")
        val files = dirs.asSequence().flatMap { it.listFiles().orEmpty().asSequence() }.filter(::readable).toList()
        for (name in candidates.take(2)) files.firstOrNull { it.name == name }?.let { return it }
        fun korean(file: File) = listOf("SamsungKorean", "NotoSansKR", "NotoSansCJK").any {
            file.name.startsWith(it, ignoreCase = true)
        }
        files.firstOrNull(::korean)?.let { return it }
        files.firstOrNull { it.name == candidates.last() }?.let { return it }
        if (Build.VERSION.SDK_INT >= 29) {
            SystemFonts.getAvailableFonts().asSequence().mapNotNull { it.file }
                .firstOrNull { korean(it) && readable(it) }?.let { return it }
        }
        return files.firstOrNull { it.name == "Roboto-Regular.ttf" } ?: files.firstOrNull {
            it.extension.lowercase() in setOf("otf", "ttc", "ttf")
        }
    }
}
