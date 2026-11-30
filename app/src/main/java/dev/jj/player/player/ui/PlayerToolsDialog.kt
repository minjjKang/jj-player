package dev.jj.player.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerToolsDialog(
    playbackRate: Float,
    audioDelayUs: Long,
    abStartMs: Long?,
    abEndMs: Long?,
    sleepTimerRemainingSec: Int?,
    onSetRate: (Float) -> Unit,
    onAdjustAudioDelayUs: (Long) -> Unit,
    onSetAbStart: () -> Unit,
    onSetAbEnd: () -> Unit,
    onClearAb: () -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit,
    onTakeScreenshot: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val audioDelayMs = audioDelayUs / 1000L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${stringResource(R.string.playback_speed)}: ${String.format(Locale.US, "%.2fx", playbackRate)}",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = playbackRate.coerceIn(0.25f, 4.0f),
                    valueRange = 0.25f..4.0f,
                    onValueChange = { raw ->
                        val snapped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.25f, 4.0f)
                        onSetRate(snapped)
                    }
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(playbackRate - preset) < 0.02f,
                            onClick = { onSetRate(preset) },
                            label = { Text("${preset}x") }
                        )
                    }
                }

                HorizontalDivider()
                Text(
                    text = "${stringResource(R.string.audio_delay)}: ${if (audioDelayMs > 0) "+$audioDelayMs" else "$audioDelayMs"}ms",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { onAdjustAudioDelayUs(audioDelayUs - 500_000L) }) { Text("-0.5s") }
                    TextButton(onClick = { onAdjustAudioDelayUs(audioDelayUs - 50_000L) }) { Text("-50ms") }
                    TextButton(onClick = { onAdjustAudioDelayUs(0L) }) { Text(stringResource(R.string.subtitle_sync_reset)) }
                    TextButton(onClick = { onAdjustAudioDelayUs(audioDelayUs + 50_000L) }) { Text("+50ms") }
                    TextButton(onClick = { onAdjustAudioDelayUs(audioDelayUs + 500_000L) }) { Text("+0.5s") }
                }

                HorizontalDivider()
                val abStatus = when {
                    abStartMs != null && abEndMs != null ->
                        "A=${formatToolMs(abStartMs)} → B=${formatToolMs(abEndMs)}"
                    abStartMs != null -> "A=${formatToolMs(abStartMs)} (B 미설정)"
                    else -> "꺼짐"
                }
                Text(
                    text = "${stringResource(R.string.ab_repeat)}: $abStatus",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSetAbStart) { Text("A 지정") }
                    OutlinedButton(onClick = onSetAbEnd) { Text("B 지정") }
                    TextButton(onClick = onClearAb) { Text("해제") }
                }

                HorizontalDivider()
                val sleepLabel = sleepTimerRemainingSec?.let { "${(it + 59) / 60}분 남음" } ?: "꺼짐"
                Text(
                    text = "${stringResource(R.string.sleep_timer)}: $sleepLabel",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = sleepTimerRemainingSec == null,
                        onClick = { onSetSleepTimerMinutes(null) },
                        label = { Text("끔") }
                    )
                    listOf(15, 30, 45, 60).forEach { mins ->
                        FilterChip(
                            selected = false,
                            onClick = { onSetSleepTimerMinutes(mins) },
                            label = { Text("${mins}분") }
                        )
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onTakeScreenshot()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.screenshot))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenSettings()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_title))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

private fun formatToolMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
