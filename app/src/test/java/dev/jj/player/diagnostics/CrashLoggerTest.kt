package dev.jj.player.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class CrashLoggerTest {

    @Test
    fun formatCrashReport_includesMetadataAndStackTrace() {
        val error = IllegalStateException("boom-test-error")
        val report = CrashLogger.formatCrashReport(
            timestamp = "2026-11-30 23:30:00.000 +0900",
            versionName = "1.0.0",
            versionCode = 7,
            deviceInfo = "Galaxy S25 Ultra (Android 16, SDK 36)",
            threadName = "main",
            throwable = error
        )

        assertTrue(report.contains("2026-11-30 23:30:00.000 +0900"))
        assertTrue(report.contains("1.0.0 (7)"))
        assertTrue(report.contains("Galaxy S25 Ultra"))
        assertTrue(report.contains("Thread: main"))
        assertTrue(report.contains("IllegalStateException: boom-test-error"))
    }

    @Test
    fun appendReadTrimAndClear_workWithinMaxBytes() {
        val dir = createTempDirectory("jjplayer-crash-test").toFile()
        try {
            val file = File(File(dir, "logs"), "crash.log")
            assertEquals("", CrashLogger.readCrashLog(file))

            CrashLogger.appendCrashReport(file, "FIRST-" + "A".repeat(80) + "\n", maxBytes = 100)
            CrashLogger.appendCrashReport(file, "SECOND-" + "B".repeat(50) + "\n", maxBytes = 100)

            assertTrue(file.length() <= 100L)
            val content = CrashLogger.readCrashLog(file)
            assertFalse(content.contains("FIRST-"))
            assertTrue(content.contains("SECOND-"))

            CrashLogger.clearCrashLog(file)
            assertFalse(file.exists())
            assertEquals("", CrashLogger.readCrashLog(file))
        } finally {
            dir.deleteRecursively()
        }
    }
}
