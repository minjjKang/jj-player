package dev.jj.player.player.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Accessed by the activity and service on the main looper. */
internal object PlaybackEngines {
    private val current = MutableStateFlow<ExoPlayerEngine?>(null)
    val engine = current.asStateFlow()
    private var configuration: PlaybackEngineConfig? = null

    fun acquire(context: Context, config: PlaybackEngineConfig): ExoPlayerEngine {
        val existing = current.value
        if (existing != null && config == configuration) return existing
        val volume = existing?.getSoftwareVolume() ?: 100
        existing?.release()
        val app = context.applicationContext
        val next = ExoPlayerEngine(app, config)
        if (volume != 100) next.setSoftwareVolume(volume)
        configuration = config
        current.value = next
        return next
    }

    fun release() {
        current.value?.release()
        current.value = null
        configuration = null
    }
}
