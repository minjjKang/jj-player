package dev.jj.player.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import dev.jj.player.ui.icons.VolumeUp
import dev.jj.player.ui.icons.BrightnessHigh
import dev.jj.player.ui.icons.FastForward
import dev.jj.player.ui.icons.LockOpen
import dev.jj.player.ui.icons.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jj.player.R
import dev.jj.player.player.gesture.DoubleTapZone
import dev.jj.player.player.gesture.GestureHudState
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlayTextShadow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun BoxScope.GestureHudOverlay(
    readHud: () -> GestureHudState?,
    showUnlockButton: Boolean,
    onUnlock: () -> Unit
) {
    when (val hudState = readHud()) {
        // Horizontal swipe seek reuses the bottom seek bar directly without obstructing the video center.
        is GestureHudState.Seek -> Unit

        is GestureHudState.Brightness -> {
            val isAuto = hudState.level < 0f
            val pct = if (isAuto) 0 else (hudState.level * 100f).roundToInt().coerceIn(0, 100)
            VerticalGestureHud(
                icon = Icons.Filled.BrightnessHigh,
                fraction = if (isAuto) 0f else hudState.level.coerceIn(0f, 1f),
                label = if (isAuto) stringResource(R.string.brightness_auto) else "$pct",
                barModifier = Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 18.dp)
            )
        }

        is GestureHudState.Volume -> {
            val pct = (hudState.level * 100f).roundToInt().coerceIn(0, 200)
            VerticalGestureHud(
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                fraction = (hudState.level / 2f).coerceIn(0f, 1f),
                label = "$pct",
                barModifier = Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 18.dp)
            )
        }

        is GestureHudState.DoubleTapSeek -> {
            val align = when (hudState.zone) {
                DoubleTapZone.LEFT -> Alignment.CenterStart
                DoubleTapZone.RIGHT -> Alignment.CenterEnd
                DoubleTapZone.CENTER -> Alignment.Center
            }
            val sign = if (hudState.accumulatedDeltaMs >= 0L) "+" else "-"
            Box(
                modifier = Modifier
                    .align(align)
                    .padding(horizontal = 36.dp)
                    .playerOverlayPill(fillAlpha = 0.45f)
            ) {
                Text(
                    text = "$sign${abs(hudState.accumulatedDeltaMs) / 1000L}s",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge.merge(JJTabularStyle),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
        }

        is GestureHudState.LongPressSpeed -> IconLabelHudPill(
            icon = Icons.Filled.FastForward,
            label = String.format(Locale.US, "%.1fx", hudState.rate),
            textStyle = MaterialTheme.typography.titleSmall.merge(JJTabularStyle),
            horizontalPadding = 16.dp,
            verticalPadding = 8.dp,
            spacing = 6.dp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 52.dp)
        )

        is GestureHudState.Zoom -> IconLabelHudPill(
            icon = Icons.Filled.ZoomIn,
            label = String.format(Locale.US, "%.2fx", hudState.scale),
            textStyle = MaterialTheme.typography.titleMedium.merge(JJTabularStyle),
            horizontalPadding = 18.dp,
            verticalPadding = 10.dp,
            spacing = 8.dp,
            modifier = Modifier.align(Alignment.Center)
        )

        null -> Unit
    }

    if (showUnlockButton) {
        IconLabelHudPill(
            icon = Icons.Filled.LockOpen,
            label = stringResource(R.string.unlock_screen),
            textStyle = MaterialTheme.typography.labelLarge,
            horizontalPadding = 14.dp,
            verticalPadding = 8.dp,
            spacing = 4.dp,
            onClick = onUnlock,
            modifier = Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(start = 24.dp, bottom = 36.dp)
        )
    }
}

@Composable
private fun BoxScope.VerticalGestureHud(
    icon: ImageVector,
    fraction: Float,
    label: String,
    barModifier: Modifier
) {
    Box(
        modifier = barModifier
            .width(42.dp)
            .height(240.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .background(Color.White.copy(alpha = 0.26f))
            .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(fraction)
                .background(Color.White.copy(alpha = 0.92f))
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (fraction >= 0.18f) Color(0xFF1A1A1A).copy(alpha = 0.85f) else Color.White.copy(alpha = 0.92f),
            modifier = Modifier.padding(bottom = 12.dp).size(24.dp)
        )
    }
    Text(
        text = label,
        modifier = Modifier.align(Alignment.Center),
        color = Color.White,
        style = MaterialTheme.typography.displaySmall.merge(JJTabularStyle).copy(shadow = playerOverlayTextShadow),
        fontSize = 38.sp,
        fontWeight = FontWeight.Light
    )
}

@Composable
private fun IconLabelHudPill(
    icon: ImageVector,
    label: String,
    textStyle: TextStyle,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .playerOverlayPill(fillAlpha = 0.45f)
            .then(
                if (onClick != null) Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
                else Modifier
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = Color.White)
        Text(text = label, color = Color.White, style = textStyle)
    }
}
