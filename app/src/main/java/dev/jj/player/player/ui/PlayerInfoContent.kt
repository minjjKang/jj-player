package dev.jj.player.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import dev.jj.player.R
import dev.jj.player.player.engine.PlayerState
import dev.jj.player.subtitle.PreparedSubtitle
import dev.jj.player.ui.theme.JJTabularStyle
import java.util.Locale

@Composable
internal fun PlayerInfoContent(
    state: PlayerState,
    displayTitle: String,
    zoomScale: Float,
    preparedSubtitles: List<PreparedSubtitle>
) {
    val unavailable = stringResource(R.string.diagnostics_unavailable)
    val meta = state.videoMeta
    val diagnostics = state.diagnostics
    val modules = diagnostics.modules
    val metaText = meta?.takeIf { it.width > 0 && it.height > 0 }?.let {
        "${it.codec.orEmpty()} ${it.width}x${it.height}".trim()
    } ?: meta?.codec ?: unavailable
    val requested = stringResource(R.string.diagnostics_requested_decoder, state.requestedDecoderMode.label)
    val active = stringResource(R.string.diagnostics_active_decoder, modules.decoder ?: unavailable)
    val output = stringResource(R.string.diagnostics_video_output, modules.output ?: unavailable)
    val depth = modules.decodedBitDepth?.let { stringResource(R.string.diagnostics_bits, it) }
    val bitDepth = stringResource(R.string.diagnostics_bit_depth, depth ?: unavailable)
    val sourceFps = stringResource(
        R.string.diagnostics_source_fps, diagnosticNumber(meta?.sourceFps, unavailable)
    )
    val displayedFps = stringResource(
        R.string.diagnostics_displayed_fps,
        diagnosticNumber(diagnostics.displayedFps, unavailable)
    )
    val decodeRate = stringResource(
        R.string.diagnostics_decode_rate,
        diagnosticNumber(diagnostics.decodedCountPerSecond, unavailable)
    )
    val counts = diagnostics.frameCounts
    val frameCounts = if (counts != null) {
        stringResource(R.string.diagnostics_frame_counts, counts.decoded, counts.displayed, counts.lost)
    } else {
        stringResource(R.string.diagnostics_frame_counts_missing, unavailable)
    }
    val loss = counts?.lossPercent?.let { stringResource(R.string.diagnostics_percent, it) }
    val lossPercent = stringResource(R.string.diagnostics_loss, loss ?: unavailable)
    val cpu = diagnostics.processCpuPercent?.let { stringResource(R.string.diagnostics_percent, it) }
    val cpuPercent = stringResource(R.string.diagnostics_cpu, cpu ?: unavailable)
    val thermal = stringResource(
        R.string.diagnostics_thermal, diagnostics.thermalStatus?.toString() ?: unavailable
    )
    val warning = if (diagnostics.sustainedFrameLoss) {
        stringResource(R.string.diagnostics_sustained_loss)
    } else {
        null
    }
    val lowOutput = if (diagnostics.sustainedLowOutput) {
        stringResource(R.string.diagnostics_low_output)
    } else {
        null
    }
    val subSummary = preparedSubtitles.firstOrNull()?.let {
        "${it.displayName} (${it.detectedCharset ?: "raw"})"
    } ?: "없음"
    Text(
        text = buildString {
            appendLine("제목: $displayTitle")
            appendLine(requested)
            appendLine(active)
            appendLine(output)
            appendLine("비디오: $metaText")
            appendLine(bitDepth)
            appendLine(sourceFps)
            appendLine(displayedFps)
            appendLine(decodeRate)
            appendLine(frameCounts)
            appendLine(lossPercent)
            appendLine(cpuPercent)
            appendLine(thermal)
            if (warning != null) appendLine(warning)
            if (lowOutput != null) appendLine(lowOutput)
            appendLine("화면비: ${state.aspectMode.label}")
            appendLine("배속: ${state.playbackRate}x")
            appendLine("줌: ${String.format(Locale.US, "%.2fx", zoomScale)}")
            appendLine("오디오 트랙: ${state.audioTracks.size}")
            appendLine("자막 트랙: ${state.subtitleTracks.size} (싱크 ${state.spuDelayUs / 1000L}ms)")
            appendLine("외부 자막: $subSummary")
            appendLine("최근 fast-seek: ${if (state.fastSeekLatencyMs >= 0) "${state.fastSeekLatencyMs}ms" else "측정 전"}")
        },
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.bodySmall.merge(JJTabularStyle)
    )
}

private fun diagnosticNumber(value: Double?, unavailable: String): String =
    value?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: unavailable
