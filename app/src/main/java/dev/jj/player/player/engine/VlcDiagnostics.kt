package dev.jj.player.player.engine

import android.util.Log
import androidx.annotation.Keep
import org.videolan.libvlc.LibVLC

data class ActiveVideoModules(
    val decoder: String? = null,
    val output: String? = null,
    val decodedBitDepth: Int? = null
)

@Keep
internal class VlcDiagnostics(libVlc: LibVLC, options: List<String>) : AutoCloseable {
    private var handle = if (libraryLoaded && options.none { option ->
            option.substringBefore('=') in customLoggerOptions
        }) {
        nativeOpen(libVlc.instance, minimumLogLevel(options))
    } else {
        0L
    }

    fun read(): ActiveVideoModules {
        val values = if (handle == 0L) null else nativeRead(handle)
        return ActiveVideoModules(
            decoder = values?.get(0),
            output = values?.get(1),
            decodedBitDepth = when (values?.get(2)) {
                "GREY", "I420", "I422", "I444", "GBRP" -> 8
                "G0AL", "I0AL", "I2AL", "I4AL", "GB0L" -> 10
                "G0CL", "I0CL", "I2CL", "I4CL" -> 12
                else -> null
            }
        )
    }

    fun reset() {
        if (handle != 0L) nativeReset(handle)
    }

    fun previewGeneration(): Long? = if (handle != 0L) nativePreviewGeneration(handle) else null

    fun decoderReadyCount(): Long? = if (handle != 0L) nativeDecoderReadyCount(handle) else null

    fun hasRecentMp4ReadFailure(maxAgeMs: Long): Boolean =
        handle != 0L && nativeHasRecentMp4ReadFailure(handle, maxAgeMs)

    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    private external fun nativeOpen(instance: Long, minimumLogLevel: Int): Long
    private external fun nativeRead(handle: Long): Array<String?>?
    private external fun nativePreviewGeneration(handle: Long): Long
    private external fun nativeDecoderReadyCount(handle: Long): Long
    private external fun nativeHasRecentMp4ReadFailure(handle: Long, maxAgeMs: Long): Boolean
    private external fun nativeReset(handle: Long)
    private external fun nativeClose(handle: Long)

    companion object {
        private val libraryLoaded = try {
            System.loadLibrary("jj_vlc_diagnostics")
            true
        } catch (error: UnsatisfiedLinkError) {
            Log.w("VlcDiagnostics", "Native VLC diagnostics unavailable", error)
            false
        }
        private val customLoggerOptions = setOf("--logger", "--file-logging", "--logfile", "--quiet", "-q")

        private fun minimumLogLevel(options: List<String>): Int {
            var verbosity = 1
            for ((index, option) in options.withIndex()) {
                verbosity = when {
                    option == "-v" -> 1
                    option.startsWith("-vv") -> 2
                    option == "--verbose" -> options.getOrNull(index + 1)?.toIntOrNull() ?: verbosity
                    option.startsWith("--verbose=") -> option.substringAfter('=').toIntOrNull() ?: verbosity
                    else -> verbosity
                }
            }
            return when {
                verbosity >= 2 -> 0
                verbosity == 1 -> 3
                verbosity == 0 -> 4
                else -> Int.MAX_VALUE
            }
        }
    }
}
