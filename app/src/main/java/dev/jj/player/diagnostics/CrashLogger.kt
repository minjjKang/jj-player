package dev.jj.player.diagnostics

import android.content.Context
import android.os.Build
import dev.jj.player.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local uncaught-exception logger storing trimmed crash reports in app-private storage.
 */
object CrashLogger {

    const val MAX_LOG_BYTES: Int = 256 * 1024

    @Volatile
    private var installed: Boolean = false

    /** Returns the app-private crash log file path. */
    fun logFile(context: Context): File = File(File(context.filesDir, "logs"), "crash.log")

    /**
     * Installs a default [Thread.UncaughtExceptionHandler] that records crashes locally
     * before delegating to the previous handler.
     */
    @Synchronized
    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        val targetFile = logFile(appContext)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
                val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})"
                val report = formatCrashReport(
                    timestamp = timestamp,
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    deviceInfo = deviceInfo,
                    threadName = thread.name,
                    throwable = throwable
                )
                runCatching { appendCrashReport(targetFile, report) }
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        installed = true
    }

    /** Formats a human-readable crash report block with metadata and stack trace. */
    fun formatCrashReport(
        timestamp: String,
        versionName: String,
        versionCode: Int,
        deviceInfo: String,
        threadName: String,
        throwable: Throwable
    ): String {
        val stack = StringWriter().also { sw ->
            PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
        }.toString()
        return buildString {
            appendLine("=== JJ Player Crash Report ===")
            appendLine("Time: $timestamp")
            appendLine("Version: $versionName ($versionCode)")
            appendLine("Device: $deviceInfo")
            appendLine("Thread: $threadName")
            append(stack.trimEnd())
            appendLine()
            appendLine()
        }
    }

    /** Appends [report] to [file] and trims older bytes from the start if exceeding [maxBytes]. */
    fun appendCrashReport(file: File, report: String, maxBytes: Int = MAX_LOG_BYTES) {
        require(maxBytes > 0) { "maxBytes must be positive" }
        file.parentFile?.mkdirs()
        file.appendText(report, Charsets.UTF_8)
        val bytes = file.readBytes()
        if (bytes.size > maxBytes) {
            val startOffset = bytes.size - maxBytes
            val slice = bytes.copyOfRange(startOffset, bytes.size)
            // Skip any partial UTF-8 leading continuation bytes after trimming.
            var validStart = 0
            while (validStart < slice.size && (slice[validStart].toInt() and 0xC0) == 0x80) {
                validStart++
            }
            file.writeBytes(if (validStart > 0) slice.copyOfRange(validStart, slice.size) else slice)
        }
    }

    /** Reads the stored crash log text, or returns an empty string if missing. */
    fun readCrashLog(file: File): String {
        if (!file.exists()) return ""
        return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    /** Deletes the stored crash log file if present. */
    fun clearCrashLog(file: File) {
        if (file.exists()) {
            runCatching { file.delete() }
        }
    }
}
