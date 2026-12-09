package dev.jj.player.player.engine

import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSeekReadAheadTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun prefixIsBoundedByPredictionFileAndIoBudget() = runBlocking {
        val file = folder.newFile()
        val warm = LocalSeekReadAhead()
        assertEquals(0, warm.readPrefix(file, 0L..100))
        val size = 16L * 1024 * 1024
        RandomAccessFile(file, "rw").use { it.setLength(size) }
        assertEquals(0, warm.readPrefix(file, -1L..100))
        assertEquals(0, warm.readPrefix(file, size..Long.MAX_VALUE))
        assertEquals(17, warm.readPrefix(file, 32L..48))
        assertEquals(23, warm.readPrefix(file, size - 23..Long.MAX_VALUE))
        assertEquals(512 * 1024, warm.readPrefix(file, 1000L..Long.MAX_VALUE))
    }
}
