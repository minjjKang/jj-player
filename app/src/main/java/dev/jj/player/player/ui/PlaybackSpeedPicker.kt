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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
import dev.jj.player.ui.theme.JJTabularStyle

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
internal fun PlaybackSpeedPicker(playbackRate: Float, onSelect: (Float) -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.playback_speed)
    val optionSize = 48.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    BackHandler(onBack = onDismiss)

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f))
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
        )
        Box(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(0.90f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF323232))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .semantics {
                        paneTitle = title
                        dismiss {
                            onDismiss()
                            true
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                val optionsPerRow = when {
                    maxWidth >= optionSize * 8 -> 8
                    maxWidth >= optionSize * 4 -> 4
                    else -> 2
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        maxItemsInEachRow = optionsPerRow,
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (rate in playbackSpeedPresets) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                val selected = playbackRate == rate
                                val label = if (selected) {
                                    stringResource(R.string.playback_rate_value, rate.toString())
                                } else {
                                    rate.toString()
                                }
                                Box(
                                    modifier = Modifier
                                        .sizeIn(minWidth = optionSize, minHeight = optionSize)
                                        .clip(CircleShape)
                                        .background(if (selected) Color(0xFF737373) else Color.Transparent)
                                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(rate) }),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium.merge(JJTabularStyle),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
