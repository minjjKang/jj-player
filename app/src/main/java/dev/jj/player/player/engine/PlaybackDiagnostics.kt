package dev.jj.player.player.engine

data class ActiveVideoModules(
    val decoder: String? = null,
    val output: String? = null,
    val decodedBitDepth: Int? = null
)

data class VideoFrameCounts(val decoded: Int, val displayed: Int, val lost: Int) {
    val lossPercent: Double?
        get() {
            val total = displayed.toLong() + lost
            return if (total > 0) 100.0 * lost / total else null
        }
}

data class PlaybackDiagnostics(
    val modules: ActiveVideoModules = ActiveVideoModules(),
    val frameCounts: VideoFrameCounts? = null,
    val decodedCountPerSecond: Double? = null,
    val displayedFps: Double? = null,
    val processCpuPercent: Double? = null,
    val thermalStatus: Int? = null,
    val sustainedFrameLoss: Boolean = false,
    val sustainedLowOutput: Boolean = false
)

internal class PlaybackDiagnosticsSampler {
    private data class Reading(val timeMs: Long, val cpuMs: Long, val frames: VideoFrameCounts?)

    private var previous: Reading? = null
    private var consecutiveLossWindows = 0
    private var consecutiveLowOutputWindows = 0

    fun reset() {
        previous = null
        consecutiveLossWindows = 0
        consecutiveLowOutputWindows = 0
    }

    fun sample(
        timeMs: Long,
        cpuMs: Long,
        frames: VideoFrameCounts?,
        modules: ActiveVideoModules,
        thermalStatus: Int?,
        stablePlayback: Boolean,
        expectedOutputFps: Double?
    ): PlaybackDiagnostics {
        val prior = previous
        previous = if (stablePlayback) Reading(timeMs, cpuMs, frames) else null
        val elapsedMs = prior?.let { timeMs - it.timeMs }
            ?.takeIf { stablePlayback && it in 1..2_500 }
        val elapsedSeconds = elapsedMs?.div(1_000.0)
        val previousFrames = prior?.frames
        val delta = if (elapsedSeconds != null && frames != null && previousFrames != null) {
            VideoFrameCounts(
                decoded = frames.decoded - previousFrames.decoded,
                displayed = frames.displayed - previousFrames.displayed,
                lost = frames.lost - previousFrames.lost
            ).takeIf { it.decoded >= 0 && it.displayed >= 0 && it.lost >= 0 }
        } else {
            null
        }
        consecutiveLossWindows = if (delta?.lossPercent?.let { it >= MINIMUM_LOSS_PERCENT } == true) {
            (consecutiveLossWindows + 1).coerceAtMost(REQUIRED_WINDOWS)
        } else {
            0
        }
        val displayedFps = elapsedSeconds?.let { seconds -> delta?.displayed?.div(seconds) }
        consecutiveLowOutputWindows = if (displayedFps != null && expectedOutputFps != null &&
            displayedFps < expectedOutputFps * MINIMUM_OUTPUT_FRACTION
        ) {
            (consecutiveLowOutputWindows + 1).coerceAtMost(REQUIRED_WINDOWS)
        } else {
            0
        }
        return PlaybackDiagnostics(
            modules = modules,
            frameCounts = frames,
            decodedCountPerSecond = elapsedSeconds?.let { seconds -> delta?.decoded?.div(seconds) },
            displayedFps = displayedFps,
            processCpuPercent = if (prior != null && elapsedMs != null && cpuMs >= prior.cpuMs) {
                100.0 * (cpuMs - prior.cpuMs) / elapsedMs
            } else {
                null
            },
            thermalStatus = thermalStatus,
            sustainedFrameLoss = consecutiveLossWindows >= REQUIRED_WINDOWS,
            sustainedLowOutput = consecutiveLowOutputWindows >= REQUIRED_WINDOWS
        )
    }

    private companion object {
        const val REQUIRED_WINDOWS = 3
        const val MINIMUM_LOSS_PERCENT = 5.0
        const val MINIMUM_OUTPUT_FRACTION = 0.8
    }
}
