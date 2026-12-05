package dev.jj.player.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

@OptIn(UnstableApi::class)
internal class CachedVideoDataSource(private val cache: HttpPageCache) : BaseDataSource(true) {
    private var resource: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var pageIndex = -1L
    private var activePage = ByteArray(0)

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        position = dataSpec.position
        if (cache.length < 0) cache.page(0)
        if (position > cache.length) throw IOException("Position past end of media")
        remaining = cache.length - position
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining, dataSpec.length)
        resource = dataSpec.uri
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val index = position / HttpPageCache.PAGE_SIZE
        if (pageIndex != index) {
            activePage = cache.page(index)
            pageIndex = index
        }
        val start = (position % HttpPageCache.PAGE_SIZE).toInt()
        val size = minOf(remaining, length.toLong(), (activePage.size - start).toLong()).toInt()
        activePage.copyInto(buffer, offset, start, start + size)
        position += size
        remaining -= size
        bytesTransferred(size)
        return size
    }

    override fun getUri(): Uri? = resource

    override fun close() {
        if (resource != null) {
            resource = null
            transferEnded()
        }
    }
}
