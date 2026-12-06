package dev.jj.player.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlaySelection

internal val playerActionButtonSize = 46.dp
private val playbackSpeedPresets = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@Composable
internal fun PlaybackSpeedButton(playbackRate: Float, onClick: () -> Unit) {
    val label = stringResource(R.string.playback_rate_value, playbackRate.toString())
    val description = stringResource(R.string.playback_speed_current, label)
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle),
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSpeedPicker(
    playbackRate: Float,
    onSelect: (Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = stringResource(R.string.playback_speed)
    BackHandler(onBack = onDismiss)

    BoxWithConstraints(
        modifier = modifier
            .playerOverlayPill(shape = JJShapes.medium)
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics {
                paneTitle = title
                dismiss {
                    onDismiss()
                    true
                }
            }
            .padding(4.dp)
    ) {
        val optionsPerRow = when {
            maxWidth >= playerActionButtonSize * 8 -> 8
            maxWidth >= playerActionButtonSize * 4 -> 4
            else -> 2
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
            FlowRow(
                modifier = Modifier.selectableGroup(),
                maxItemsInEachRow = optionsPerRow,
                horizontalArrangement = Arrangement.Center
            ) {
                for (rate in playbackSpeedPresets) {
                    val selected = playbackRate == rate
                    val label = if (selected) {
                        stringResource(R.string.playback_rate_value, rate.toString())
                    } else {
                        rate.toString()
                    }
                    Box(
                        modifier = Modifier
                            .size(playerActionButtonSize)
                            .clip(CircleShape)
                            .background(if (selected) playerOverlaySelection else Color.Transparent)
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(rate) }),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
