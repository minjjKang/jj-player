package dev.jj.player.subtitle.ass

import android.graphics.Typeface
import android.graphics.fonts.SystemFonts
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

internal class AssFontResolver(
    private val imported: File?,
    private val videoUri: Uri?,
    private val onFontAvailable: () -> Unit = {}
) {
    data class ResolvedFont(val typeface: Typeface, val fakeBold: Boolean = false, val skew: Float = 0f)
    private data class Request(val family: String, val weight: Int, val italic: Boolean, val source: String?)

    private val main = Handler(Looper.getMainLooper())
    private val cached = ConcurrentHashMap<Request, ResolvedFont>()
    private val pending = ConcurrentHashMap.newKeySet<Request>()
    private val directories = mutableMapOf<File, List<FontFace>>()
    private val importedFaces by lazy { imported?.let(::readFaces).orEmpty() }
    @Volatile private var closed = false

    fun resolve(style: AssStyle, source: String?): ResolvedFont {
        val request = Request(normalize(style.font), style.weight, style.italic, source)
        cached[request]?.let { return it }
        if (!closed && cached.size + pending.size < maxRequests && pending.add(request)) {
            worker.execute {
                try {
                    if (!closed) {
                        cached[request] = resolveOnWorker(request)
                        main.post { if (!closed) onFontAvailable() }
                    }
                } finally {
                    pending.remove(request)
                }
            }
        }
        return ResolvedFont(defaultTypeface(request.weight, request.italic, request.family))
    }

    fun close() {
        closed = true
    }

    // Called by the background resolver and by tests which exercise real font lookup.
    internal fun resolveOnWorker(family: String, weight: Int = 400, italic: Boolean = false, source: String? = null) =
        resolveOnWorker(Request(normalize(family), weight, italic, source))

    private fun resolveOnWorker(request: Request): ResolvedFont {
        val roots = listOfNotNull(localDirectory(request.source?.let(Uri::parse)), localDirectory(videoUri)).distinct()
        val names = aliases[request.family] ?: listOf(request.family)
        fun find(faces: List<FontFace>, families: List<String> = names) = faces.asSequence()
            .mapNotNull { face -> families.indexOfFirst { it in face.names }.takeIf { it >= 0 }?.let { it to face } }
            .sortedWith(compareBy({ it.first }, {
                abs(it.second.weight - request.weight) + if (it.second.italic == request.italic) 0 else 1000
            }))
            .map { it.second }
            .firstNotNullOfOrNull { it.load(request.weight, request.italic) }

        find(importedFaces, listOf(request.family))?.let { return it }
        for (root in roots) {
            find(directories.getOrPut(root) { scanDirectory(root) })?.let { return it }
        }
        // Generic aliases use Android's fallback chains, including locale-dependent CJK glyphs.
        val generic = names.lastOrNull()?.takeIf { it in genericFamilies }
        if (generic != null) {
            find(systemFaces)?.let { return it }
            return ResolvedFont(defaultTypeface(request.weight, request.italic, generic))
        }
        find(systemFaces)?.let { return it }
        val named = defaultTypeface(request.weight, request.italic, request.family)
        val default = defaultTypeface(request.weight, request.italic, "")
        if (named != default) return ResolvedFont(named)
        return importedFaces.firstNotNullOfOrNull { it.load(request.weight, request.italic) } ?: ResolvedFont(default)
    }

    private fun FontFace.load(requestedWeight: Int, requestedItalic: Boolean): ResolvedFont? {
        val face = runCatching {
            Typeface.Builder(file).setTtcIndex(index).build()
        }.getOrNull() ?: return null
        return ResolvedFont(
            face,
            fakeBold = requestedWeight >= 600 && weight < 600,
            skew = if (requestedItalic && !italic) -0.25f else 0f
        )
    }

    private fun scanDirectory(root: File): List<FontFace> {
        val candidates = sequenceOf(root, File(root, "Fonts"), File(root, "fonts"))
            .mapNotNull { directory -> runCatching { directory.canonicalFile }.getOrNull() }
            .filter { it == root || it.parentFile == root }
            .distinct()
            .flatMap { directory -> fontFiles(directory, maxCandidates) }
            .filter { file -> runCatching { file.canonicalFile.parentFile == file.parentFile }.getOrDefault(false) }
            .distinctBy(File::getPath)
            .take(maxCandidates)
            .toList()
        return candidates.flatMap(::readFaces)
    }

    companion object {
        private const val maxCandidates = 96
        private const val maxRequests = 512
        private const val maxFontBytes = 32 * 1024 * 1024
        private val fontExtensions = setOf("ttf", "otf", "ttc")
        private val genericFamilies = setOf("sans-serif", "serif", "monospace")
        private val aliases = buildMap<String, List<String>> {
            fun group(vararg names: String) {
                val normalized = names.map(::normalize)
                normalized.dropLast(1).forEach { put(it, listOf(it) + normalized.filter { name -> name != it }) }
            }
            group("맑은 고딕", "Malgun Gothic", "Noto Sans KR", "Noto Sans CJK KR", "sans-serif")
            group("나눔고딕", "NanumGothic", "Noto Sans CJK KR", "sans-serif")
            group("나눔명조", "NanumMyeongjo", "Noto Serif CJK KR", "serif")
            group("굴림", "Gulim", "돋움", "Dotum", "Noto Sans CJK KR", "sans-serif")
            group("바탕", "Batang", "궁서", "Gungsuh", "Noto Serif CJK KR", "serif")
            group("Arial", "Helvetica", "Verdana", "Trebuchet MS", "sans-serif")
            group("Times New Roman", "Georgia", "Cambria", "serif")
            group("Courier New", "Consolas", "Monaco", "monospace")
        }
        private val worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "ASS font lookup").apply { isDaemon = true }
        }
        private val systemFaces by lazy {
            val available = if (Build.VERSION.SDK_INT >= 29) {
                runCatching { SystemFonts.getAvailableFonts().mapNotNull { it.file }.distinct() }.getOrDefault(emptyList())
            } else emptyList()
            (available.asSequence() + fontFiles(File("/system/fonts"), 512))
                .distinct().take(512).flatMap { readFaces(it).asSequence() }.toList()
        }

        internal fun normalize(name: String): String =
            name.trim().trimStart('@').trim().lowercase(Locale.ROOT)

        private fun localDirectory(uri: Uri?): File? {
            if (!uri?.scheme.equals("file", ignoreCase = true)) return null
            return runCatching { uri?.path?.let(::File)?.canonicalFile?.parentFile }.getOrNull()
        }

        private fun fontFiles(directory: File, limit: Int): List<File> = runCatching {
            // Bound entries inspected as well as font files accepted.
            java.nio.file.Files.newDirectoryStream(directory.toPath()).use { entries ->
                entries.asSequence().take(limit * 8).map { it.toFile() }
                    .filter { it.extension.lowercase(Locale.ROOT) in fontExtensions && it.isFile }
                    .take(limit).sortedBy { it.name }.toList()
            }
        }.getOrDefault(emptyList())

        private fun defaultTypeface(weight: Int, italic: Boolean, family: String): Typeface {
            val base = Typeface.create(family.ifEmpty { null }, Typeface.NORMAL)
            return if (Build.VERSION.SDK_INT >= 28) {
                Typeface.create(base, weight.coerceIn(1, 1000), italic)
            } else {
                val style = when {
                    weight >= 600 && italic -> Typeface.BOLD_ITALIC
                    weight >= 600 -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                Typeface.create(base, style)
            }
        }

        private fun readFaces(file: File): List<FontFace> = runCatching {
            RandomAccessFile(file, "r").use { input ->
                val length = input.length()
                if (length !in 12L..maxFontBytes.toLong()) return@use emptyList()
                fun read(offset: Long, size: Int): ByteBuffer? {
                    if (offset < 0 || size < 0 || offset > length - size) return null
                    input.seek(offset)
                    return ByteBuffer.wrap(ByteArray(size).also(input::readFully))
                }
                val header = read(0, 12) ?: return@use emptyList()
                val offsets = if (header.getInt(0) == 0x74746366) {
                    val count = header.getInt(8).takeIf { it in 1..64 } ?: return@use emptyList()
                    val indexes = read(12, count * 4) ?: return@use emptyList()
                    List(count) { indexes.int.toLong() }
                } else listOf(0L)
                offsets.mapIndexedNotNull { index, offset ->
                    val sfnt = read(offset, 12) ?: return@mapIndexedNotNull null
                    if (sfnt.getInt(0) !in listOf(0x00010000, 0x4f54544f, 0x74727565)) return@mapIndexedNotNull null
                    val tableCount = sfnt.u16(4).takeIf { it in 1..256 } ?: return@mapIndexedNotNull null
                    val tables = read(offset + 12, tableCount * 16) ?: return@mapIndexedNotNull null
                    fun table(tag: Int, minSize: Int, maxSize: Int): ByteBuffer? {
                        for (entry in 0 until tableCount) {
                            val base = entry * 16
                            if (tables.getInt(base) != tag) continue
                            val size = tables.getInt(base + 12).takeIf { it >= minSize } ?: return null
                            return read(tables.getInt(base + 8).toLong(), size.coerceAtMost(maxSize))
                        }
                        return null
                    }
                    val names = table(0x6e616d65, 6, 256 * 1024)?.let(::readNames).orEmpty()
                    val os2 = table(0x4f532f32, 64, 64)
                    val weight = os2?.u16(4)?.takeIf { it in 1..1000 } ?: 400
                    val italic = os2?.let { it.u16(62) and 1 != 0 } ?: false
                    FontFace(file, index, names + normalize(file.nameWithoutExtension), weight, italic)
                }
            }
        }.getOrDefault(emptyList())

        private fun readNames(table: ByteBuffer): Set<String> = buildSet {
            val strings = table.u16(4)
            val count = table.u16(2).coerceAtMost((table.limit() - 6) / 12)
            for (index in 0 until count) {
                val record = 6 + index * 12
                val platform = table.u16(record)
                val nameId = table.u16(record + 6)
                if (nameId !in setOf(1, 4, 6, 16, 21) || platform !in 0..3 || platform == 2) continue
                val size = table.u16(record + 8)
                val start = strings + table.u16(record + 10)
                if (size !in 1..512 || start + size > table.limit()) continue
                val charset = if (platform == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE
                normalize(String(table.array(), start, size, charset)).takeIf(String::isNotEmpty)?.let(::add)
            }
        }

        private fun ByteBuffer.u16(offset: Int) = getShort(offset).toInt() and 0xffff
    }

    private data class FontFace(
        val file: File,
        val index: Int,
        val names: Set<String>,
        val weight: Int,
        val italic: Boolean
    )
}
