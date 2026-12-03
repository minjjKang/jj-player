package dev.jj.player.settings

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.graphics.vector.ImageVector
import dev.jj.player.R

internal const val SETTINGS_SPLIT_PANE_MIN_WIDTH_DP = 600

internal enum class SettingsLayoutMode { SINGLE_PANE, TWO_PANE }

internal fun resolveSettingsLayoutMode(availableWidthDp: Int): SettingsLayoutMode =
    if (availableWidthDp >= SETTINGS_SPLIT_PANE_MIN_WIDTH_DP) {
        SettingsLayoutMode.TWO_PANE
    } else {
        SettingsLayoutMode.SINGLE_PANE
    }

internal fun calculateNavigationPaneWidthDp(availableWidthDp: Int): Int =
    (availableWidthDp * 0.34f).toInt().coerceIn(220, 320)

internal enum class SettingsCategory(
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
    val icon: ImageVector
) {
    DECODER(R.string.settings_category_decoder, R.string.settings_category_decoder_summary, Icons.Outlined.Memory),
    AUDIO(R.string.settings_category_audio, R.string.settings_category_audio_summary, Icons.AutoMirrored.Outlined.VolumeUp),
    GESTURE(R.string.settings_category_gesture, R.string.settings_category_gesture_summary, Icons.Outlined.TouchApp),
    SUBTITLE(R.string.settings_category_subtitle, R.string.settings_category_subtitle_summary, Icons.Outlined.Subtitles),
    PLAYBACK(R.string.settings_category_playback, R.string.settings_category_playback_summary, Icons.Outlined.PlayCircle),
    NETWORK(R.string.settings_category_network, R.string.settings_category_network_summary, Icons.Outlined.Wifi),
    ADVANCED(R.string.settings_category_advanced, R.string.settings_category_advanced_summary, Icons.Outlined.Tune),
    ABOUT(R.string.settings_category_about, R.string.settings_category_about_summary, Icons.Outlined.Info);

    companion object {
        fun fromNameOrDefault(name: String?): SettingsCategory = entries.firstOrNull { it.name == name } ?: DECODER
    }
}

internal sealed interface SettingsBackResult {
    data class Handled(val state: SettingsNavigationState) : SettingsBackResult
    data object ExitSettings : SettingsBackResult
}

internal data class SettingsNavigationState(
    val selectedCategory: SettingsCategory = SettingsCategory.DECODER,
    val isDetailOpenInSinglePane: Boolean = false
) {
    fun selectCategory(category: SettingsCategory): SettingsNavigationState =
        copy(selectedCategory = category, isDetailOpenInSinglePane = true)

    fun navigateBack(layoutMode: SettingsLayoutMode): SettingsBackResult =
        if (isShowingSubPage(layoutMode)) {
            SettingsBackResult.Handled(copy(isDetailOpenInSinglePane = false))
        } else {
            SettingsBackResult.ExitSettings
        }

    fun isShowingSubPage(layoutMode: SettingsLayoutMode): Boolean =
        layoutMode == SettingsLayoutMode.SINGLE_PANE && isDetailOpenInSinglePane

    fun showsCategoryList(layoutMode: SettingsLayoutMode): Boolean = !isShowingSubPage(layoutMode)

    fun showsDetailPane(layoutMode: SettingsLayoutMode): Boolean =
        layoutMode == SettingsLayoutMode.TWO_PANE || isDetailOpenInSinglePane

    companion object {
        fun fromSaved(categoryName: String?, isDetailOpen: Boolean): SettingsNavigationState =
            SettingsNavigationState(SettingsCategory.fromNameOrDefault(categoryName), isDetailOpen)

        val Saver: Saver<SettingsNavigationState, Any> = listSaver(
            save = { listOf<Any>(it.selectedCategory.name, it.isDetailOpenInSinglePane) },
            restore = { fromSaved(it.getOrNull(0) as? String, it.getOrNull(1) as? Boolean ?: false) }
        )
    }
}
