package dev.jj.player.player.engine

data class TrackInfo(
    val id: Int,
    val name: String,
    val isSelected: Boolean
)

data class VideoTrackMeta(
    val codec: String?,
    val width: Int,
    val height: Int,
    val frameRateNum: Int,
    val frameRateDen: Int
) {
    val sourceFps: Double?
        get() = if (frameRateNum > 0 && frameRateDen > 0) {
            frameRateNum.toDouble() / frameRateDen
        } else {
            null
        }
}
