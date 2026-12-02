package dev.jj.player.player.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.mp4.Mp4Extractor

/** Shares the progressive MP4 preview's existing video sample index with the gesture thread. */
@OptIn(UnstableApi::class)
internal class ScrubKeyframes(
    private val delegate: ExtractorsFactory = DefaultExtractorsFactory()
) : ExtractorsFactory by delegate {
    @Volatile
    private var index: SeekMap? = null

    fun nearestMs(positionMs: Long): Long? {
        val timeUs = positionMs * 1_000L
        val points = index?.getSeekPoints(timeUs) ?: return null
        val before = points.first.timeUs
        val after = points.second.timeUs
        val nearest = if (timeUs - before <= after - timeUs) before else after
        // Round up so a millisecond seek never falls just before the chosen sync sample.
        return (nearest + 999L) / 1_000L
    }

    override fun createExtractors(): Array<Extractor> = observe(delegate.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        observe(delegate.createExtractors(uri, responseHeaders))

    private fun observe(extractors: Array<Extractor>): Array<Extractor> = extractors.apply {
        for (i in indices) {
            val extractor = this[i]
            if (extractor is Mp4Extractor) {
                this[i] = object : ForwardingExtractor(extractor) {
                    override fun init(output: ExtractorOutput) {
                        super.init(object : ForwardingExtractorOutput(output) {
                            override fun seekMap(seekMap: SeekMap) {
                                index = seekMap.takeIf { it.isSeekable && !it.isEstimated }
                                super.seekMap(seekMap)
                            }
                        })
                    }
                }
            }
        }
    }
}
