package dev.jj.player.player.engine

import java.io.File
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

    fun warm(file: File, range: LongRange) {
        cancel()
        job = worker.launch {
            try {
                readPrefix(file, range)
            } catch (_: IOException) {
                // A prediction is optional and the playback data source handles open errors.
            } catch (_: SecurityException) {
                // Local file access may have been revoked.
            }
        }
    }

    internal suspend fun readPrefix(file: File, range: LongRange): Int {
        val length = file.length()
        if (!file.isFile || length < 8L * 1024 * 1024 || range.first !in 0 until length || range.isEmpty()) return 0
        val size = minOf(range.last - range.first, length - range.first - 1, 512L * 1024 - 1).toInt() + 1
        return file.inputStream().use { input ->
            input.channel.position(range.first)
            val buffer = ByteArray(minOf(64 * 1024, size))
            var total = 0
            while (total < size) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer, 0, minOf(size - total, buffer.size))
                if (read <= 0) break
                total += read
            }
            total
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
