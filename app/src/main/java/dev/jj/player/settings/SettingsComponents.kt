package dev.jj.player.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jj.player.R
import dev.jj.player.ui.theme.JJHorizontalDivider
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJSwitch
import dev.jj.player.ui.theme.JJTheme

@Composable
internal fun CategoryNavigationItem(
    category: SettingsCategory,
    selected: Boolean,
    showSelectionHighlight: Boolean,
    showTrailingChevron: Boolean,
    onClick: () -> Unit
) {
    val highlighted = showSelectionHighlight && selected
    val colors = JJTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(JJShapes.small)
            .background(if (highlighted) colors.accentSubtle else Color.Transparent)
            .then(
                if (showSelectionHighlight) {
                    Modifier.selectable(selected = selected, onClick = onClick, role = Role.Tab)
                } else {
                    Modifier.clickable(onClick = onClick, role = Role.Button)
                }
            )
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (highlighted) {
            Box(Modifier.size(3.dp, 18.dp).background(colors.accent, JJShapes.small))
        } else {
            Spacer(Modifier.width(3.dp))
        }
        Icon(
            imageVector = category.icon,
            contentDescription = null,
            tint = if (highlighted) colors.accent else colors.textSecondary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(category.titleRes),
                style = MaterialTheme.typography.bodyLarge,
                color = if (highlighted) colors.accent else colors.textPrimary,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                text = stringResource(category.summaryRes),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showTrailingChevron) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textTertiary)
        }
    }
}

@Composable
internal fun CategoryDetailHeader(category: SettingsCategory) {
    val colors = JJTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = category.icon, contentDescription = null, tint = colors.accent)
        Column {
            Text(
                text = stringResource(category.titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Text(
                text = stringResource(category.summaryRes),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
    }
    JJHorizontalDivider()
}

@Composable
internal fun SwitchSettingRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = JJTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            if (!summary.isNullOrBlank()) {
                Text(text = summary, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
        }
        JJSwitch(checked = checked, onCheckedChange = null)
    }
    JJHorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun ClickableSettingRow(title: String, summary: String, onClick: (() -> Unit)? = null) {
    val colors = JJTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick, role = Role.Button) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            Text(text = summary, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textTertiary)
        }
    }
    JJHorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun dav1dThreadLabel(count: Int): String = if (count == 0) {
    stringResource(R.string.dav1d_threads_auto)
} else {
    stringResource(R.string.dav1d_threads_count, count)
}
