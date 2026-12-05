package dev.jj.player.player.engine

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

/** A progressive source has no alternate bitrates to select. Register the real meter
 * and its listeners before preparing the first potentially adaptive source. */
@OptIn(UnstableApi::class)
internal class PlaybackBandwidthMeter(private val context: Context) : BandwidthMeter {
    @Volatile private var meter: BandwidthMeter = BandwidthMeter.NO_OP
    private val pending = mutableMapOf<BandwidthMeter.EventListener, Handler>()

    @Synchronized
    fun enableEstimates() {
        if (meter !== BandwidthMeter.NO_OP) return
        val real = DefaultBandwidthMeter.getSingletonInstance(context)
        pending.forEach { (listener, handler) -> real.addEventListener(handler, listener) }
        pending.clear()
        meter = real
    }

    override fun getBitrateEstimate() = meter.bitrateEstimate
    override fun getTimeToFirstByteEstimateUs() = meter.timeToFirstByteEstimateUs
    override fun getTransferListener() = meter.transferListener

    @Synchronized
    override fun addEventListener(handler: Handler, eventListener: BandwidthMeter.EventListener) {
        if (meter === BandwidthMeter.NO_OP) pending[eventListener] = handler
        else meter.addEventListener(handler, eventListener)
    }

    @Synchronized
    override fun removeEventListener(eventListener: BandwidthMeter.EventListener) {
        pending.remove(eventListener)
        meter.removeEventListener(eventListener)
    }
}
