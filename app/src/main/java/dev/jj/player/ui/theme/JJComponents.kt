package dev.jj.player.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun JJAppEmblem(size: Dp, modifier: Modifier = Modifier) {
    val colors = JJTheme.colors
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        val corner = side * 0.21f
        val stroke = 1.5.dp.toPx()
        drawRoundRect(colors.accentSubtle, cornerRadius = CornerRadius(corner))
        drawRoundRect(
            color = colors.accent.copy(alpha = 0.38f),
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            cornerRadius = CornerRadius(corner - stroke / 2),
            style = Stroke(stroke)
        )
        val half = side * 0.23f
        val x = center.x + side * 0.07f
        drawPath(Path().apply {
            moveTo(x - half, center.y - half)
            lineTo(x + half, center.y)
            lineTo(x - half, center.y + half)
            close()
        }, colors.accent)
    }
}

internal val playerOverlayTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.65f),
    offset = Offset(0f, 1f),
    blurRadius = 6f
)

internal val playerOverlayBorder = Color.White.copy(alpha = 0.14f)
internal val playerOverlaySelection = Color.White.copy(alpha = 0.22f)

// Draw-only chrome lets gestures in the gaps between controls reach the video.
internal fun Modifier.playerOverlayPill(fillAlpha: Float = 0.42f, shape: Shape = CircleShape): Modifier =
    background(Color.Black.copy(alpha = fillAlpha), shape)
        .border(0.75.dp, playerOverlayBorder, shape)

@Composable
fun JJCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = JJTheme.colors
    Surface(
        modifier = modifier,
        shape = JJShapes.large,
        color = colors.card,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.cardBorder),
        tonalElevation = 0.dp,
        content = content
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JJAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true
) {
    val colors = JJTheme.colors
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = maxHeight),
            shape = JJShapes.medium,
            color = colors.flyout,
            contentColor = colors.textPrimary,
            border = BorderStroke(1.dp, colors.flyoutBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ProvideTextStyle(MaterialTheme.typography.titleMedium, content = title)
                if (showDivider) JJHorizontalDivider()
                Box(modifier = Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium, content = text)
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

@Composable
fun JJChoiceRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val colors = JJTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().clip(JJShapes.small)
            .background(if (selected) colors.accentSubtle else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        } else {
            Spacer(Modifier.size(18.dp))
        }
        Column {
            Text(label, color = if (selected) colors.accent else colors.textPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (subtitle != null) {
                Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun JJSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall.merge(JJTabularStyle),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = JJTheme.colors.textTertiary
    )
}

@Composable
fun JJChip(selected: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = JJTheme.colors
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        shape = JJShapes.small,
        color = if (selected) colors.accentSubtle else colors.controlRest,
        contentColor = if (selected) colors.accent else colors.textPrimary,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.controlBorder)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle), modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

@Composable
fun JJPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val colors = JJTheme.colors
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = JJShapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = colors.onAccent,
            disabledContainerColor = colors.trackDisabled,
            disabledContentColor = colors.textDisabled
        ),
        content = content
    )
}

@Composable
fun JJSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val colors = JJTheme.colors
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = JJShapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.controlRest,
            contentColor = colors.textPrimary,
            disabledContainerColor = colors.trackDisabled,
            disabledContentColor = colors.textDisabled
        ),
        border = BorderStroke(1.dp, colors.controlBorder),
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun JJSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val colors = JJTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            uncheckedThumbColor = colors.textPrimary,
            uncheckedTrackColor = colors.trackBg,
            uncheckedBorderColor = colors.controlBorder
        )
    )
}

@Composable
fun JJErrorInfoBar(title: String, message: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val colors = JJTheme.colors
    Surface(
        modifier = modifier,
        shape = JJShapes.small,
        color = colors.errorBg,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.errorBorder)
    ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.errorIcon, modifier = Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(message, style = MaterialTheme.typography.bodySmall)
                action?.invoke()
            }
        }
    }
}

@Composable
fun JJHorizontalDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier = modifier, thickness = 1.dp, color = JJTheme.colors.divider)
}

@Composable
fun jjOutlinedTextFieldColors(): TextFieldColors {
    val colors = JJTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        focusedContainerColor = colors.controlRest,
        unfocusedContainerColor = colors.controlRest,
        errorContainerColor = colors.controlRest,
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.controlBorder,
        focusedLabelColor = colors.textSecondary,
        unfocusedLabelColor = colors.textSecondary,
        focusedPlaceholderColor = colors.textTertiary,
        unfocusedPlaceholderColor = colors.textTertiary,
        cursorColor = colors.accent
    )
}
