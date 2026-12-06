package dev.jj.player.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.playerOverlayPill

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
