package dev.jj.player.subtitle.ass

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.jj.player.subtitle.NetworkSubtitleResolver
import dev.jj.player.subtitle.SubtitleHttp
import dev.jj.player.media.UriResolver
import dev.jj.player.subtitle.SubtitleFont
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One media-source generation. Track IDs and extractor callbacks never cross a source rebuild. */
internal class LibassRenderWorker(
    private val context: Context,
    private val video: Uri,
    private val sidecars: List<Uri>,
    private val customDir: File?,
    private val networkFontUris: List<Uri>?,
    private val agent: String?,
    private val referer: String?,
    private val changed: () -> Unit
) : EmbeddedAssSink {
    data class Size(val width: Int, val height: Int, val storageWidth: Int, val storageHeight: Int)

    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "LibassRenderWorker")
    }
    private val fontIo = Executors.newSingleThreadExecutor { Thread(it, "ASS font attachments") }
    private val main = Handler(Looper.getMainLooper())
    private val notification = AtomicBoolean()
    private val ready = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var closed = false
    @Volatile private var unavailable = false
    @Volatile private var selected: String? = null

    // Worker-only state. Keep packets delivered by Media3 before selection for buffered seeks.
    private var session = 0L
    private var lastSize: Size? = null
    private val tracks = mutableMapOf<String, Long>()
    private val pending = mutableListOf<() -> Unit>()

    @Synchronized
    private fun submit(task: () -> Unit) {
        if (!closed && !unavailable) executor.execute { if (!closed && !unavailable) task() }
    }

    private fun whenCreated(task: () -> Unit) = submit {
        if (session == 0L) pending.add(task) else task()
    }

    fun select(key: String?) {
        if (selected == key) return
        selected = key
        if (key == null) return
        submit {
            if (session != 0L || selected == null) return@submit
            try {
                if (NativeLibass.available) {
                    val config = AssFontConfig.write(context.cacheDir, customDir)
                    val imported = customDir?.let { File(it, "font.ttf") }
                    val font = AssFontConfig.defaultFont(imported)
                    val bytes = imported?.let { readFont(it, 32 * 1024 * 1024) }
                    val family = bytes?.let(SubtitleFont::readFamily) ?: "sans-serif"
                    session = NativeLibass.nativeCreate(config.path, font?.path, family, null)
                    if (session != 0L && bytes != null) {
                        NativeLibass.nativeAddFont(session, "font.ttf", bytes)
                        NativeLibass.nativeUpdateFonts(session)
                    }
                }
                if (session != 0L) {
                    pending.forEach { it() }
                    startFontScan()
                }
            } catch (error: Exception) {
                Log.w("JJLibass", "Could not initialize ASS renderer", error)
            } catch (error: LinkageError) {
                Log.w("JJLibass", "Could not bind ASS renderer", error)
            } finally {
                pending.clear()
                unavailable = session == 0L
                notifyChanged()
            }
        }
    }

    fun canRender(key: String?) = key != null && key in ready

    override fun header(key: String, bytes: ByteArray) = register(key, bytes, streaming = true)

    fun script(key: String, bytes: ByteArray) = register(key, bytes, streaming = false)

    private fun register(key: String, bytes: ByteArray, streaming: Boolean) = whenCreated {
        if (key !in tracks) {
            val track = if (streaming) NativeLibass.nativeCreateStreamingTrack(session, bytes)
                else NativeLibass.nativeLoadMemoryTrack(session, bytes)
            tracks[key] = track
            if (track != 0L) {
                if (bytes.decodeToString().contains("[Fonts]", ignoreCase = true)) NativeLibass.nativeUpdateFonts(session)
                ready.add(key)
                notifyChanged()
            }
        }
    }

    override fun chunk(key: String, sample: MatroskaAssChunk) = whenCreated {
        val track = tracks[key] ?: return@whenCreated
        if (track != 0L) {
            NativeLibass.nativeProcessChunk(session, track, sample.bytes, sample.startMs, sample.durationMs)
            if (selected == key) notifyChanged()
        }
    }

    private fun notifyChanged() {
        if (!closed && notification.compareAndSet(false, true)) main.post {
            notification.set(false)
            if (!closed) changed()
        }
    }

    @Synchronized
    private fun startFontScan() {
        if (closed) return
        fontIo.execute {
            var added = false
            fun add(name: String, bytes: ByteArray) {
                if (closed) return
                submit { NativeLibass.nativeAddFont(session, name, bytes) }
                added = true
            }
            fun refresh() {
                if (added) submit {
                    NativeLibass.nativeUpdateFonts(session)
                    notifyChanged()
                }
                added = false
            }
            try {
                loadSidecarFonts(::add)
                refresh()
                // Explicit, manually added and embedded tracks may start without a discovery result.
                val urls = networkFontUris ?: NetworkSubtitleResolver.findFonts(video, agent, referer)
                val http = SubtitleHttp(agent, referer)
                var remaining = MkvFontAttachmentExtractor.MAX_TOTAL
                for (uri in urls.take(16)) {
                    if (closed || remaining <= 0) break
                    val limit = minOf(remaining, MkvFontAttachmentExtractor.MAX_FONT)
                    val bytes = runCatching { http.download(uri, limit) }.getOrNull() ?: continue
                    add(uri.lastPathSegment ?: continue, bytes)
                    remaining -= bytes.size
                    refresh()
                }
                if (!closed) MkvFontAttachmentExtractor.extract(context, video, agent, referer, ::add)
            } catch (error: Exception) {
                if (!closed) Log.w("JJLibass", "Could not read subtitle fonts", error)
            } finally {
                refresh()
            }
        }
    }

    private fun loadSidecarFonts(add: (String, ByteArray) -> Unit) {
        val roots = (listOf(video) + sidecars).distinct().mapNotNull {
            runCatching { UriResolver.resolveLocalFile(context, it)?.canonicalFile?.parentFile }.getOrNull()
        }.distinct()
        var remaining = MkvFontAttachmentExtractor.MAX_TOTAL
        var count = 0
        val visited = mutableSetOf<File>()
        for (root in roots) {
            for (dir in listOf(root, File(root, "Fonts"), File(root, "fonts"))) {
                if (!dir.isDirectory || dir.canonicalFile != dir || !visited.add(dir)) continue
                Files.newDirectoryStream(dir.toPath()).use { entries ->
                    for (path in entries.asSequence().take(1024)) {
                        if (closed || count >= MkvFontAttachmentExtractor.MAX_COUNT || remaining <= 0) return
                        val file = path.toFile()
                        if (file.extension.lowercase() !in setOf("ttf", "ttc", "otf") ||
                            file.canonicalFile.parentFile != dir) continue
                        val bytes = readFont(file, minOf(remaining, MkvFontAttachmentExtractor.MAX_FONT)) ?: continue
                        add(file.name, bytes)
                        count++
                        remaining -= bytes.size
                    }
                }
            }
        }
    }

    private fun readFont(file: File, limit: Int): ByteArray? = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val size = input.length()
            if (size !in 1..limit.toLong()) null else ByteArray(size.toInt()).also(input::readFully)
        }
    }.getOrNull()

    fun render(key: String, size: Size, timeMs: Long, spare: Bitmap?, holdsFrame: Boolean,
               result: (Int, Bitmap?) -> Unit) = submit {
        var target = spare
        val status = try {
            if (size != lastSize) {
                NativeLibass.nativeSetFrameSize(session, size.width, size.height, size.storageWidth, size.storageHeight)
                lastSize = size
            }
            if (target == null || target.width != size.width || target.height != size.height) {
                target = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            }
            NativeLibass.nativeRenderFrame(session, tracks.getValue(key), timeMs, target, holdsFrame)
        } catch (error: OutOfMemoryError) {
            Log.w("JJLibass", "Could not allocate subtitle frame", error)
            -1
        } catch (error: RuntimeException) {
            Log.w("JJLibass", "Could not render subtitle frame", error)
            -1
        }
        if (status < 0) ready.remove(key)
        main.post {
            if (!closed) {
                result(status, target)
                if (status < 0) changed()
            }
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        fontIo.shutdownNow()
        executor.queue.clear()
        if (executor.poolSize > 0) executor.execute {
            pending.clear()
            if (session != 0L) NativeLibass.nativeDestroy(session)
            session = 0L
        }
        executor.shutdown()
    }
}
