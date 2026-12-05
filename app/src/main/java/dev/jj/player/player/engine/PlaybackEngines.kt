package dev.jj.player.player.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Accessed by the activity and service on the main looper. */
internal object PlaybackEngines {
    private val current = MutableStateFlow<PlayerEngine?>(null)
    val engine = current.asStateFlow()
    private var configuration: VlcEngineConfig? = null

    fun acquire(context: Context, config: VlcEngineConfig, useExo: Boolean, cachedProgressive: Boolean = false): PlayerEngine {
        val existing = current.value
        if (existing != null && config == configuration && (existing is ExoPlayerEngine) == useExo &&
            (existing !is ExoPlayerEngine || existing.cachedProgressive == cachedProgressive)
        ) return existing
        val volume = existing?.getSoftwareVolume() ?: 100
        existing?.release()
        val app = context.applicationContext
        val next = if (useExo) ExoPlayerEngine(app, config, cachedProgressive) else {
            val keystore = config.keystorePath ?: app.getDir("keystore", Context.MODE_PRIVATE).resolve("file").absolutePath
            VlcPlayerEngine(app, config.copy(keystorePath = keystore))
        }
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
