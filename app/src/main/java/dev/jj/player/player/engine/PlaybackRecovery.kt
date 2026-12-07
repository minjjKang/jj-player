package dev.jj.player.player.engine

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

internal object PlaybackRecovery {
    fun canSwitchToSoftware(enabled: Boolean, mode: DecoderMode, attempted: Boolean) =
        enabled && mode != DecoderMode.SW && !attempted

    fun isDecoderError(code: Int) = code in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
    )

    fun isTransientIo(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> true
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val status = generateSequence(error.cause) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            status == 408 || status == 429 || status in 500..599
        }
        else -> false
    }
}
