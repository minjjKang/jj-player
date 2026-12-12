package dev.jj.player.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import dev.jj.player.R
import dev.jj.player.data.AppThemeMode
import dev.jj.player.data.AppSettings
import dev.jj.player.data.EndBehavior
import dev.jj.player.data.ResumeMode
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.DeviceCodecInspector
import dev.jj.player.media.trackLanguages
import dev.jj.player.player.gesture.SwipeSeekRatio
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJChoiceRow
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.jjOutlinedTextFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

internal enum class ActiveChoiceDialog {
    DECODER_MODE,
    MAX_BOOST,
    SWIPE_SEEK_RATIO,
    DOUBLE_TAP_SEC,
    LONG_PRESS_SPEED,
    SUB_ENCODING,
    AUDIO_LANGUAGE,
    SUB_LANGUAGE,
    SMI_CLASS,
    SUB_COLOR,
    SUB_FONT_SIZE,
    SUB_OUTLINE,
    SUB_BG_OPACITY,
    APP_THEME,
    RESUME_MODE,
    END_BEHAVIOR,
    ASPECT_MODE,
    AUTO_HIDE_SEC,
}

internal enum class ActiveTextDialog {
    USER_AGENT,
}

@Composable
internal fun SettingsDialogs(
    settings: AppSettings,
    choiceDialog: ActiveChoiceDialog?,
    textDialog: ActiveTextDialog?,
    showCodecReport: Boolean,
    crashLogText: String?,
    confirmClearHistory: Boolean,
    confirmReset: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismissChoice: () -> Unit,
    onDismissText: () -> Unit,
    onDismissCodecReport: () -> Unit,
    onDismissCrashLog: () -> Unit,
    onExportCrashLog: () -> Unit,
    onDeleteCrashLog: () -> Unit,
    onDismissClearHistory: () -> Unit,
    onDismissReset: () -> Unit,
    onClearHistory: () -> Unit,
    onResetDefaults: () -> Unit
) {
    choiceDialog?.spec(settings)?.let { spec ->
        SingleChoiceDialog(
            title = spec.title,
            options = spec.options,
            selected = spec.selected,
            onSelect = { value -> onUpdate { spec.apply(it, value) } },
            onDismiss = onDismissChoice
        )
    }

    if (textDialog == ActiveTextDialog.USER_AGENT) {
        TextInputDialog(
            title = "HTTP User-Agent",
            initialValue = settings.userAgent,
            placeholder = "비워두면 기본값 사용",
            onSave = { v -> onUpdate { it.copy(userAgent = v.trim()) } },
            onDismiss = onDismissText
        )
    }

    if (showCodecReport) CodecReportDialog(onDismissCodecReport)
    if (crashLogText != null) CrashLogDialog(crashLogText, onDismissCrashLog, onExportCrashLog, onDeleteCrashLog)
    if (confirmClearHistory) {
        ConfirmDialog(
            title = "재생 기록 전체 삭제",
            message = "저장된 이어보기 위치와 파일별 설정이 모두 삭제됩니다.",
            confirmLabelRes = R.string.delete,
            onConfirm = onClearHistory,
            onDismiss = onDismissClearHistory
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "설정 초기화",
            message = "모든 앱 설정을 기본값으로 되돌릴까요?",
            confirmLabelRes = R.string.confirm,
            onConfirm = onResetDefaults,
            onDismiss = onDismissReset
        )
    }
}

private data class ChoiceDialogSpec(
    val title: String,
    val options: List<Pair<String, String>>,
    val selected: String,
    val apply: (AppSettings, String) -> AppSettings
)

@Composable
private fun ActiveChoiceDialog.spec(settings: AppSettings): ChoiceDialogSpec = when (this) {
    ActiveChoiceDialog.DECODER_MODE -> ChoiceDialogSpec(
        "기본 디코더",
        DecoderMode.entries.map { it.name to it.label },
        settings.defaultDecoderMode
    ) { s, v -> s.copy(defaultDecoderMode = v) }

    ActiveChoiceDialog.MAX_BOOST -> ChoiceDialogSpec(
        "최대 볼륨 부스트",
        listOf(100, 125, 150, 175, 200).map { "$it" to "$it%" },
        settings.maxBoostPercent.toString()
    ) { s, v -> s.copy(maxBoostPercent = v.toIntOrNull() ?: 200) }

    ActiveChoiceDialog.SWIPE_SEEK_RATIO -> ChoiceDialogSpec(
        stringResource(R.string.swipe_seek_ratio),
        SwipeSeekRatio.entries.map { it.name to stringResource(R.string.swipe_seek_ratio_value, it.numerator, it.denominator) },
        settings.swipeSeekRatio.name
    ) { s, v -> s.copy(swipeSeekRatio = SwipeSeekRatio.valueOf(v)) }

    ActiveChoiceDialog.DOUBLE_TAP_SEC -> ChoiceDialogSpec(
        "더블탭 점프 간격",
        listOf(5, 10, 15, 20, 30).map { "$it" to "${it}초" },
        settings.doubleTapSeekSeconds.toString()
    ) { s, v -> s.copy(doubleTapSeekSeconds = v.toIntOrNull() ?: 10) }

    ActiveChoiceDialog.LONG_PRESS_SPEED -> ChoiceDialogSpec(
        "길게 누르기 배속",
        listOf("1.25", "1.5", "2.0", "2.5", "3.0").map { it to "${it}x" },
        settings.longPressSpeed.toString()
    ) { s, v -> s.copy(longPressSpeed = v.toFloatOrNull() ?: 2.0f) }

    ActiveChoiceDialog.SUB_ENCODING -> ChoiceDialogSpec(
        "기본 자막 인코딩",
        listOf("MS949" to "CP949 / EUC-KR (한국어)", "UTF-8" to "UTF-8", "UTF-16LE" to "UTF-16LE", "Shift_JIS" to "Shift_JIS (일본어)"),
        settings.fallbackEncoding
    ) { s, v -> s.copy(fallbackEncoding = v) }

    ActiveChoiceDialog.AUDIO_LANGUAGE -> ChoiceDialogSpec(
        stringResource(R.string.audio_language),
        settingsLanguageOptions(),
        settings.audioLanguage
    ) { s, v -> s.copy(audioLanguage = v) }

    ActiveChoiceDialog.SUB_LANGUAGE -> ChoiceDialogSpec(
        stringResource(R.string.subtitle_language),
        settingsLanguageOptions(),
        settings.subtitleLanguage
    ) { s, v -> s.copy(subtitleLanguage = v) }

    ActiveChoiceDialog.SMI_CLASS -> ChoiceDialogSpec(
        "기본 SMI 언어 클래스",
        listOf("KRCC" to "KRCC (한국어)", "ENCC" to "ENCC (영어)", "JPCC" to "JPCC (일본어)"),
        settings.preferredSmiClass
    ) { s, v -> s.copy(preferredSmiClass = v) }

    ActiveChoiceDialog.SUB_COLOR -> ChoiceDialogSpec(
        stringResource(R.string.subtitle_color),
        listOf(0xffffff, 0xffff00, 0x80ffff).map { "$it" to settingsSubtitleColorLabel(it) },
        settings.subtitleColor.toString()
    ) { s, v -> s.copy(subtitleColor = v.toInt()) }

    ActiveChoiceDialog.SUB_FONT_SIZE -> ChoiceDialogSpec(
        "자막 상대 크기 (작을수록 큼)",
        listOf(12 to "매우 크게 (12)", 14 to "크게 (14)", 16 to "보통 (16)", 19 to "작게 (19)", 22 to "매우 작게 (22)")
            .map { "${it.first}" to it.second },
        settings.subtitleRelFontSize.toString()
    ) { s, v -> s.copy(subtitleRelFontSize = v.toIntOrNull() ?: 16) }

    ActiveChoiceDialog.SUB_OUTLINE -> ChoiceDialogSpec(
        "외곽선 두께",
        listOf(0, 2, 4, 6, 8).map { "$it" to "$it" },
        settings.subtitleOutlineThickness.toString()
    ) { s, v -> s.copy(subtitleOutlineThickness = v.toIntOrNull() ?: 4) }

    ActiveChoiceDialog.SUB_BG_OPACITY -> ChoiceDialogSpec(
        "배경 박스 불투명도",
        listOf(0 to "투명 (0)", 64 to "약하게 (64)", 128 to "반투명 (128)", 192 to "진하게 (192)", 255 to "불투명 (255)")
            .map { "${it.first}" to it.second },
        settings.subtitleBackgroundOpacity.toString()
    ) { s, v -> s.copy(subtitleBackgroundOpacity = v.toIntOrNull() ?: 0) }

    ActiveChoiceDialog.APP_THEME -> ChoiceDialogSpec(
        stringResource(R.string.app_theme),
        AppThemeMode.entries.map { it.name to it.label },
        settings.appTheme.name
    ) { s, v -> s.copy(appTheme = AppThemeMode.valueOf(v)) }

    ActiveChoiceDialog.RESUME_MODE -> ChoiceDialogSpec(
        "이어서 보기 동작",
        ResumeMode.entries.map { it.name to it.label },
        settings.resumeMode.name
    ) { s, v -> s.copy(resumeMode = ResumeMode.entries.firstOrNull { it.name == v } ?: ResumeMode.ASK) }

    ActiveChoiceDialog.END_BEHAVIOR -> ChoiceDialogSpec(
        "재생 완료 시 동작",
        EndBehavior.entries.map { it.name to it.label },
        settings.endBehavior.name
    ) { s, v -> s.copy(endBehavior = EndBehavior.entries.firstOrNull { it.name == v } ?: EndBehavior.CLOSE) }

    ActiveChoiceDialog.ASPECT_MODE -> ChoiceDialogSpec(
        "기본 화면비",
        AspectMode.entries.map { it.name to it.label },
        settings.defaultAspectMode
    ) { s, v -> s.copy(defaultAspectMode = v) }

    ActiveChoiceDialog.AUTO_HIDE_SEC -> ChoiceDialogSpec(
        "컨트롤 자동 숨김",
        listOf(2, 3, 5, 8).map { "$it" to "${it}초" },
        settings.overlayAutoHideSeconds.toString()
    ) { s, v -> s.copy(overlayAutoHideSeconds = v.toIntOrNull() ?: 3) }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    @StringRes confirmLabelRes: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            JJPrimaryButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(confirmLabelRes)) }
        },
        dismissButton = {
            JJSecondaryButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun Context.copyTextWithToast(label: String, text: String, @StringRes toastRes: Int) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
}

@Composable
internal fun CodecReportDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val result by produceState<Result<String>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { DeviceCodecInspector.formatReport(DeviceCodecInspector.inspect()) }
        }
    }
    val report = result?.getOrNull()
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.codec_inspector_dialog_title)) },
        text = {
            if (result == null) CircularProgressIndicator()
            else ReportText(report ?: stringResource(R.string.diagnostics_unavailable))
        },
        dismissButton = {
            if (report != null) {
                JJSecondaryButton(onClick = {
                    context.copyTextWithToast("JJPlayer Codec Report", report, R.string.copied_toast)
                }) {
                    Text(stringResource(R.string.copy_report))
                }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun CrashLogDialog(logContent: String, onDismiss: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val hasLog = logContent.isNotBlank()
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.crash_log_dialog_title)) },
        text = { ReportText(if (hasLog) logContent else stringResource(R.string.crash_log_empty)) },
        dismissButton = {
            if (hasLog) {
                JJSecondaryButton(onClick = {
                    context.copyTextWithToast("JJPlayer Crash Log", logContent, R.string.crash_log_copied_toast)
                }) {
                    Text(stringResource(R.string.copy_report))
                }
                JJSecondaryButton(onClick = onExport) { Text(stringResource(R.string.export_log)) }
                JJSecondaryButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun ReportText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
}

@Composable
private fun SingleChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                options.forEach { (value, label) ->
                    JJChoiceRow(
                        selected = value == selected,
                        label = label,
                        onClick = {
                            onSelect(value)
                            onDismiss()
                        }
                    )
                }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                shape = JJShapes.small,
                colors = jjOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            JJPrimaryButton(onClick = {
                onSave(value)
                onDismiss()
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            JJSecondaryButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun settingsLanguageOptions(): List<Pair<String, String>> = buildList {
    add("" to stringResource(R.string.media_default))
    for (tag in trackLanguages) {
        add(tag to Locale.forLanguageTag(tag).displayLanguage)
    }
}

@Composable
internal fun settingsLanguageLabel(tag: String): String =
    if (tag in trackLanguages) {
        Locale.forLanguageTag(tag).displayLanguage
    } else {
        stringResource(R.string.media_default)
    }

@Composable
internal fun settingsSubtitleColorLabel(color: Int): String = when (color) {
    0xffffff -> stringResource(R.string.color_white)
    0xffff00 -> stringResource(R.string.color_yellow)
    0x80ffff -> stringResource(R.string.color_cyan)
    else -> "#%06X".format(color)
}
