package dev.jj.player.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import dev.jj.player.player.gesture.DoubleTapZone
import dev.jj.player.player.gesture.GestureHudState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun BoxScope.GestureHudOverlay(
    hudState: GestureHudState?,
    showUnlockButton: Boolean,
    onUnlock: () -> Unit
) {
    when (hudState) {
        // Horizontal swipe seek reuses the bottom seek bar directly without obstructing the video center.
        is GestureHudState.Seek -> Unit

        is GestureHudState.Brightness -> {
            val isAuto = hudState.level < 0f
            val pct = if (isAuto) 0 else (hudState.level * 100f).roundToInt().coerceIn(0, 100)
            VerticalGestureBar(
                icon = Icons.Filled.BrightnessHigh,
                fraction = if (isAuto) 0f else hudState.level.coerceIn(0f, 1f),
                label = if (isAuto) stringResource(R.string.brightness_auto) else "$pct%",
                accentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .safeDrawingPadding()
                    .padding(end = 24.dp)
            )
        }

        is GestureHudState.Volume -> {
            val pct = (hudState.level * 100f).roundToInt().coerceIn(0, 200)
            val isBoost = pct > 100
            val accent = if (isBoost) Color(0xFFFF9800) else MaterialTheme.colorScheme.primary
            VerticalGestureBar(
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                fraction = (hudState.level / 2f).coerceIn(0f, 1f),
                label = "$pct%",
                accentColor = accent,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .safeDrawingPadding()
                    .padding(start = 24.dp)
            )
        }

        is GestureHudState.DoubleTapSeek -> {
            val align = when (hudState.zone) {
                DoubleTapZone.LEFT -> Alignment.CenterStart
                DoubleTapZone.RIGHT -> Alignment.CenterEnd
                DoubleTapZone.CENTER -> Alignment.Center
            }
            val sign = if (hudState.accumulatedDeltaMs >= 0L) "+" else "-"
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .align(align)
                    .padding(horizontal = 36.dp)
            ) {
                Text(
                    text = "$sign${abs(hudState.accumulatedDeltaMs) / 1000L}s",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
        }

        is GestureHudState.LongPressSpeed -> {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 52.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FastForward,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx", hudState.rate),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        is GestureHudState.Zoom -> {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ZoomIn,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Text(
                        text = String.format(Locale.US, "%.2fx", hudState.scale),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        null -> Unit
    }

    if (showUnlockButton) {
        Button(
            onClick = onUnlock,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Black.copy(alpha = 0.78f),
                contentColor = Color.White
            ),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 24.dp, bottom = 36.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.LockOpen,
                contentDescription = stringResource(R.string.unlock_screen)
            )
            Text(
                text = " ${stringResource(R.string.unlock_screen)}",
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

@Composable
private fun VerticalGestureBar(
    icon: ImageVector,
    fraction: Float,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.68f),
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.width(56.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(140.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.25f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction.coerceIn(0f, 1f))
                        .clip(RoundedCornerShape(3.dp))
                        .background(accentColor)
                )
            }
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
