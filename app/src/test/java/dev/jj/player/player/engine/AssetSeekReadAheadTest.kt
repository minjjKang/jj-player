package dev.jj.player.player.engine

import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AssetSeekReadAheadTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun readsAreRelativeToAssetOffsetAndStopAtAssetEnd() = runBlocking {
        val assetStart = 16_384L
        val length = 8L * 1024 * 1024
        val file = folder.newFile()
        RandomAccessFile(file, "rw").use { it.setLength(assetStart + length + 100) }
        file.inputStream().use { input ->
            val ahead = LocalSeekReadAhead()
            assertEquals(5, ahead.readPrefix(input, assetStart, length, 7L..11))
            assertEquals(assetStart + 12, input.channel.position())
            assertEquals(2, ahead.readPrefix(input, assetStart, length, length - 2..Long.MAX_VALUE))
            assertEquals(assetStart + length, input.channel.position())
            assertEquals(0, ahead.readPrefix(input, Long.MAX_VALUE, length, 1L..10))
        }
    }
}
