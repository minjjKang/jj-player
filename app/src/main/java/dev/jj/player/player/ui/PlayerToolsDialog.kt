package dev.jj.player.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jj.player.R
import dev.jj.player.ui.icons.PhotoCamera
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.playerOverlayBorder
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlaySelection
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerToolsDialog(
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
    val audioDelayMs = audioDelayUs / 1000L
    val audioDelayLabel = stringResource(
        R.string.delay_milliseconds,
        if (audioDelayMs > 0) "+$audioDelayMs" else audioDelayMs.toString()
    )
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
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .playerOverlayPill(shape = JJShapes.medium)
                    .padding(horizontal = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.tools_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() }
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                HorizontalDivider(color = playerOverlayBorder)
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PlayerToolSection(stringResource(R.string.audio_delay), audioDelayLabel) {
                        PlayerDelayButtons(audioDelayUs, onAdjustAudioDelayUs) { label, onClick ->
                            PlayerToolButton(label, onClick)
                        }
                    }
                    PlayerToolSection(stringResource(R.string.ab_repeat), abStatus) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PlayerToolButton(stringResource(R.string.ab_repeat_set_start), onSetAbStart)
                            PlayerToolButton(stringResource(R.string.ab_repeat_set_end), onSetAbEnd)
                            PlayerToolButton(stringResource(R.string.ab_repeat_clear), onClearAb)
                        }
                    }
                    PlayerToolSection(stringResource(R.string.sleep_timer), sleepStatus) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PlayerToolButton(
                                label = stringResource(R.string.sleep_timer_off),
                                onClick = { onSetSleepTimerMinutes(null) },
                                highlighted = sleepTimerRemainingSec == null,
                                modifier = Modifier.semantics { selected = sleepTimerRemainingSec == null }
                            )
                            for (minutes in listOf(15, 30, 45, 60)) {
                                PlayerToolButton(stringResource(R.string.sleep_timer_minutes, minutes), {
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
                        PlayerToolButton(
                            label = stringResource(R.string.screenshot),
                            icon = Icons.Filled.PhotoCamera,
                            onClick = {
                                onDismiss()
                                onTakeScreenshot()
                            }
                        )
                        PlayerToolButton(
                            label = stringResource(R.string.settings_title),
                            icon = Icons.Filled.Settings,
                            onClick = {
                                onDismiss()
                                onOpenSettings()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerToolSection(title: String, status: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.player_tool_status, title, status),
            style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle),
            modifier = Modifier.semantics { heading() }
        )
        content()
    }
}

@Composable
private fun PlayerToolButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    highlighted: Boolean = false
) {
    Row(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(if (highlighted) playerOverlaySelection else Color.Transparent)
            .playerOverlayPill(fillAlpha = 0f)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerDelayButtons(
    delayUs: Long,
    onAdjust: (Long) -> Unit,
    button: @Composable (label: String, onClick: () -> Unit) -> Unit = { label, onClick ->
        JJSecondaryButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle))
        }
    }
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        button(stringResource(R.string.delay_seconds, "-0.5")) { onAdjust(delayUs - 500_000L) }
        button(stringResource(R.string.delay_milliseconds, "-50")) { onAdjust(delayUs - 50_000L) }
        button(stringResource(R.string.subtitle_sync_reset)) { onAdjust(0L) }
        button(stringResource(R.string.delay_milliseconds, "+50")) { onAdjust(delayUs + 50_000L) }
        button(stringResource(R.string.delay_seconds, "+0.5")) { onAdjust(delayUs + 500_000L) }
    }
}

private fun formatToolMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
