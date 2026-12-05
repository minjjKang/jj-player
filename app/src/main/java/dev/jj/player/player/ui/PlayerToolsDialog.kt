package dev.jj.player.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJChip
import dev.jj.player.ui.theme.JJHorizontalDivider
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJSectionHeader
import dev.jj.player.ui.theme.JJTabularStyle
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

    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                JJSectionHeader("${stringResource(R.string.playback_speed)}: ${String.format(Locale.US, "%.2fx", playbackRate)}")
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
                        JJChip(
                            selected = kotlin.math.abs(playbackRate - preset) < 0.02f,
                            onClick = { onSetRate(preset) },
                            label = "${preset}x"
                        )
                    }
                }

                JJHorizontalDivider()
                JJSectionHeader("${stringResource(R.string.audio_delay)}: ${if (audioDelayMs > 0) "+$audioDelayMs" else "$audioDelayMs"}ms")
                PlayerDelayButtons(audioDelayUs, onAdjustAudioDelayUs)

                JJHorizontalDivider()
                val abStatus = when {
                    abStartMs != null && abEndMs != null ->
                        "A=${formatToolMs(abStartMs)} → B=${formatToolMs(abEndMs)}"
                    abStartMs != null -> "A=${formatToolMs(abStartMs)} (B 미설정)"
                    else -> "꺼짐"
                }
                JJSectionHeader("${stringResource(R.string.ab_repeat)}: $abStatus")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    JJSecondaryButton(onClick = onSetAbStart) { Text("A 지정") }
                    JJSecondaryButton(onClick = onSetAbEnd) { Text("B 지정") }
                    JJSecondaryButton(onClick = onClearAb) { Text("해제") }
                }

                JJHorizontalDivider()
                val sleepLabel = sleepTimerRemainingSec?.let { "${(it + 59) / 60}분 남음" } ?: "꺼짐"
                JJSectionHeader("${stringResource(R.string.sleep_timer)}: $sleepLabel")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    JJChip(
                        selected = sleepTimerRemainingSec == null,
                        onClick = { onSetSleepTimerMinutes(null) },
                        label = "끔"
                    )
                    listOf(15, 30, 45, 60).forEach { mins ->
                        JJChip(
                            selected = false,
                            onClick = { onSetSleepTimerMinutes(mins) },
                            label = "${mins}분"
                        )
                    }
                }

                JJHorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JJSecondaryButton(
                        onClick = {
                            onDismiss()
                            onTakeScreenshot()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.screenshot))
                    }
                    JJSecondaryButton(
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
            JJPrimaryButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerDelayButtons(delayUs: Long, onAdjust: (Long) -> Unit) {
    val padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    val tabularStyle = MaterialTheme.typography.labelLarge.merge(JJTabularStyle)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        JJSecondaryButton(onClick = { onAdjust(delayUs - 500_000L) }, contentPadding = padding) {
            Text("-0.5s", style = tabularStyle)
        }
        JJSecondaryButton(onClick = { onAdjust(delayUs - 50_000L) }, contentPadding = padding) {
            Text("-50ms", style = tabularStyle)
        }
        JJSecondaryButton(onClick = { onAdjust(0L) }, contentPadding = padding) {
            Text(stringResource(R.string.subtitle_sync_reset))
        }
        JJSecondaryButton(onClick = { onAdjust(delayUs + 50_000L) }, contentPadding = padding) {
            Text("+50ms", style = tabularStyle)
        }
        JJSecondaryButton(onClick = { onAdjust(delayUs + 500_000L) }, contentPadding = padding) {
            Text("+0.5s", style = tabularStyle)
        }
    }
}

private fun formatToolMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
