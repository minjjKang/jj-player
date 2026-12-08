package dev.jj.player.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.jj.player.R
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlaySelection

@Composable
internal fun PlaybackPanelDialog(
    title: String,
    availableWidth: Dp,
    availableHeight: Dp,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val horizontalInset = 12.dp
    val verticalInset = 8.dp
    val offset = with(LocalDensity.current) {
        IntOffset(-horizontalInset.roundToPx(), verticalInset.roundToPx())
    }

    Popup(
        alignment = Alignment.TopEnd,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                modifier = Modifier
                    .width((availableWidth - horizontalInset * 2).coerceIn(0.dp, 400.dp))
                    .heightIn(max = (availableHeight - verticalInset * 2).coerceAtLeast(0.dp))
                    .playerOverlayPill(fillAlpha = 0.82f, shape = JJShapes.medium)
                    .semantics {
                        paneTitle = title
                        dismiss {
                            onDismiss()
                            true
                        }
                    }
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun PlaybackPanelChoice(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(JJShapes.medium)
            .background(if (selected) playerOverlaySelection else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        } else {
            Spacer(Modifier.size(18.dp))
        }
        Column {
            Text(label, style = MaterialTheme.typography.labelLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = LocalContentColor.current.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
internal fun PlaybackPanelButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean? = null
) {
    val interaction = if (selected == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected = selected, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(if (selected == true) playerOverlaySelection else Color.Transparent)
            .playerOverlayPill(fillAlpha = 0f)
            .then(interaction)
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

@Composable
internal fun PlaybackPanelSection(title: String, status: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = if (status == null) title else stringResource(R.string.player_tool_status, title, status),
            style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle),
            modifier = Modifier.semantics { heading() }
        )
        content()
    }
}

@Composable
internal fun playbackDelayLabel(delayUs: Long): String {
    val milliseconds = delayUs / 1_000L
    val signedValue = if (milliseconds > 0L) "+$milliseconds" else milliseconds.toString()
    return stringResource(R.string.delay_milliseconds, signedValue)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackDelayButtons(delayUs: Long, onAdjust: (Long) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PlaybackPanelButton(stringResource(R.string.delay_seconds, "-0.5"), { onAdjust(delayUs - 500_000L) })
        PlaybackPanelButton(stringResource(R.string.delay_milliseconds, "-50"), { onAdjust(delayUs - 50_000L) })
        PlaybackPanelButton(stringResource(R.string.subtitle_sync_reset), { onAdjust(0L) })
        PlaybackPanelButton(stringResource(R.string.delay_milliseconds, "+50"), { onAdjust(delayUs + 50_000L) })
        PlaybackPanelButton(stringResource(R.string.delay_seconds, "+0.5"), { onAdjust(delayUs + 500_000L) })
    }
}
