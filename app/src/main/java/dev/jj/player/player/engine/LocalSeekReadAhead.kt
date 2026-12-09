package dev.jj.player.player.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Touch prediction only. Prime the extractor's next reads without opening another decoder. */
internal class LocalSeekReadAhead {
    private val worker = CoroutineScope(Dispatchers.IO.limitedParallelism(1))
    private var job: Job? = null

    fun warm(file: File, range: LongRange) = schedule { readPrefix(file, range) }

    fun warm(resolver: ContentResolver, uri: Uri, range: LongRange) = schedule {
        resolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
            val length = asset.length
            if (length < MIN_LENGTH) return@use
            // Use an absolute file channel. AssetFileDescriptor streams can expose a slice-relative channel.
            ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(asset.fileDescriptor)).use { input ->
                readPrefix(input, asset.startOffset, length, range)
            }
        }
    }

    private fun schedule(read: suspend () -> Unit) {
        cancel()
        job = worker.launch {
            try {
                read()
            } catch (_: IOException) {
                // A prediction is optional and the playback data source handles open errors.
            } catch (_: SecurityException) {
                // Local file access may have been revoked.
            }
        }
    }

    internal suspend fun readPrefix(file: File, range: LongRange): Int {
        if (!file.isFile || file.length() < MIN_LENGTH) return 0
        return file.inputStream().use { readPrefix(it, 0, file.length(), range) }
    }

    internal suspend fun readPrefix(input: FileInputStream, start: Long, length: Long, range: LongRange): Int {
        if (length < MIN_LENGTH || range.isEmpty() || range.first !in 0 until length ||
            start !in 0..Long.MAX_VALUE - range.first) return 0
        val size = minOf(range.last - range.first, length - range.first - 1, 512L * 1024 - 1).toInt() + 1
        input.channel.position(start + range.first)
        val buffer = ByteArray(minOf(64 * 1024, size))
        var total = 0
        while (total < size) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer, 0, minOf(size - total, buffer.size))
            if (read <= 0) break
            total += read
        }
        return total
    }

    private companion object {
        const val MIN_LENGTH = 8L * 1024 * 1024
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
