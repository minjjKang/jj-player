package dev.jj.player.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import dev.jj.player.ui.icons.PhotoCamera
import dev.jj.player.ui.theme.playerOverlayBorder
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerToolsContent(
    audioDelayUs: Long,
    abStartMs: Long?,
    abEndMs: Long?,
    sleepTimerRemainingSec: Int?,
    onAdjustAudioDelayUs: (Long) -> Unit,
    onSetAbStart: () -> Unit,
    onSetAbEnd: () -> Unit,
    onClearAb: () -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit,
    onTakeScreenshot: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val offLabel = stringResource(R.string.player_tool_status_off)
    val abStatus = when {
        abStartMs != null && abEndMs != null -> stringResource(
            R.string.ab_repeat_range,
            formatToolMs(abStartMs),
            formatToolMs(abEndMs)
        )
        abStartMs != null -> stringResource(R.string.ab_repeat_start_only, formatToolMs(abStartMs))
        else -> offLabel
    }
    val sleepStatus = sleepTimerRemainingSec?.let {
        stringResource(R.string.sleep_minutes_remaining, (it + 59) / 60)
    } ?: offLabel

    PlaybackPanelSection(stringResource(R.string.audio_delay), playbackDelayLabel(audioDelayUs)) {
        PlaybackDelayButtons(audioDelayUs, onAdjustAudioDelayUs)
    }
    PlaybackPanelSection(stringResource(R.string.ab_repeat), abStatus) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PlaybackPanelButton(stringResource(R.string.ab_repeat_set_start), onSetAbStart)
            PlaybackPanelButton(stringResource(R.string.ab_repeat_set_end), onSetAbEnd)
            PlaybackPanelButton(stringResource(R.string.ab_repeat_clear), onClearAb)
        }
    }
    PlaybackPanelSection(stringResource(R.string.sleep_timer), sleepStatus) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PlaybackPanelButton(
                label = stringResource(R.string.sleep_timer_off),
                onClick = { onSetSleepTimerMinutes(null) },
                selected = sleepTimerRemainingSec == null
            )
            for (minutes in listOf(15, 30, 45, 60)) {
                PlaybackPanelButton(stringResource(R.string.sleep_timer_minutes, minutes), {
                    onSetSleepTimerMinutes(minutes)
                })
            }
        }
    }
    HorizontalDivider(color = playerOverlayBorder)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PlaybackPanelButton(
            label = stringResource(R.string.screenshot),
            icon = Icons.Filled.PhotoCamera,
            onClick = {
                onDismiss()
                onTakeScreenshot()
            }
        )
        PlaybackPanelButton(
            label = stringResource(R.string.settings_title),
            icon = Icons.Filled.Settings,
            onClick = {
                onDismiss()
                onOpenSettings()
            }
        )
    }
}

private fun formatToolMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
