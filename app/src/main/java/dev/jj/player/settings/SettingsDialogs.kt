package dev.jj.player.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import dev.jj.player.player.engine.VideoOutputMode
import dev.jj.player.player.engine.VlcOptionsBuilder
import dev.jj.player.player.gesture.SwipeSeekRatio
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJChoiceRow
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.jjOutlinedTextFieldColors
import java.util.Locale

internal enum class ActiveChoiceDialog {
    DECODER_MODE,
    DEBLOCKING,
    DAV1D_THREADS,
    VIDEO_OUTPUT,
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
    NETWORK_CACHING
}

internal enum class ActiveTextDialog {
    USER_AGENT,
    EXTRA_VLC_OPTIONS
}

@Composable
internal fun SettingsDialogs(
    settings: AppSettings,
    choiceDialog: ActiveChoiceDialog?,
    textDialog: ActiveTextDialog?,
    codecReportText: String?,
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
    when (choiceDialog) {
        ActiveChoiceDialog.DECODER_MODE -> SingleChoiceDialog(
            title = "기본 디코더",
            options = DecoderMode.entries.map { it.name to it.label },
            selected = settings.defaultDecoderMode,
            onSelect = { v -> onUpdate { it.copy(defaultDecoderMode = v) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.DEBLOCKING -> SingleChoiceDialog(
            title = "디블로킹 필터 생략",
            options = listOf(
                "0" to "0 — 모두 적용 (기본)",
                "1" to "1 — 비참조 프레임 생략",
                "2" to "2 — 양방향 프레임 생략",
                "3" to "3 — 비키프레임 생략",
                "4" to "4 — 모두 생략 (최고 속도)"
            ),
            selected = settings.deblockingLevel.toString(),
            onSelect = { v -> onUpdate { it.copy(deblockingLevel = v.toIntOrNull() ?: 0) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.DAV1D_THREADS -> SingleChoiceDialog(
            title = stringResource(R.string.dav1d_threads),
            options = (0..16).map { it.toString() to dav1dThreadLabel(it) },
            selected = settings.dav1dThreads.toString(),
            onSelect = { value -> onUpdate { it.copy(dav1dThreads = value.toIntOrNull() ?: 0) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.VIDEO_OUTPUT -> SingleChoiceDialog(
            title = "비디오 출력 방식",
            options = VideoOutputMode.entries.map { it.name to it.label },
            selected = settings.videoOutputMode,
            onSelect = { v -> onUpdate { it.copy(videoOutputMode = v) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.MAX_BOOST -> SingleChoiceDialog(
            title = "최대 볼륨 부스트",
            options = listOf(100, 125, 150, 175, 200).map { it.toString() to "$it%" },
            selected = settings.maxBoostPercent.toString(),
            onSelect = { v -> onUpdate { it.copy(maxBoostPercent = v.toIntOrNull() ?: 200) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SWIPE_SEEK_RATIO -> SingleChoiceDialog(
            title = stringResource(R.string.swipe_seek_ratio),
            options = SwipeSeekRatio.entries.map {
                it.name to stringResource(R.string.swipe_seek_ratio_value, it.numerator, it.denominator)
            },
            selected = settings.swipeSeekRatio.name,
            onSelect = { value -> onUpdate { it.copy(swipeSeekRatio = SwipeSeekRatio.valueOf(value)) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.DOUBLE_TAP_SEC -> SingleChoiceDialog(
            title = "더블탭 점프 간격",
            options = listOf(5, 10, 15, 20, 30).map { it.toString() to "${it}초" },
            selected = settings.doubleTapSeekSeconds.toString(),
            onSelect = { v -> onUpdate { it.copy(doubleTapSeekSeconds = v.toIntOrNull() ?: 10) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.LONG_PRESS_SPEED -> SingleChoiceDialog(
            title = "길게 누르기 배속",
            options = listOf("1.25", "1.5", "2.0", "2.5", "3.0").map { it to "${it}x" },
            selected = settings.longPressSpeed.toString(),
            onSelect = { v -> onUpdate { it.copy(longPressSpeed = v.toFloatOrNull() ?: 2.0f) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_ENCODING -> SingleChoiceDialog(
            title = "기본 자막 인코딩",
            options = listOf("MS949" to "CP949 / EUC-KR (한국어)", "UTF-8" to "UTF-8", "UTF-16LE" to "UTF-16LE", "Shift_JIS" to "Shift_JIS (일본어)"),
            selected = settings.fallbackEncoding,
            onSelect = { v -> onUpdate { it.copy(fallbackEncoding = v) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.AUDIO_LANGUAGE -> SingleChoiceDialog(
            title = stringResource(R.string.audio_language),
            options = settingsLanguageOptions(),
            selected = settings.audioLanguage,
            onSelect = { value -> onUpdate { it.copy(audioLanguage = value) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_LANGUAGE -> SingleChoiceDialog(
            title = stringResource(R.string.subtitle_language),
            options = settingsLanguageOptions(),
            selected = settings.subtitleLanguage,
            onSelect = { value -> onUpdate { it.copy(subtitleLanguage = value) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SMI_CLASS -> SingleChoiceDialog(
            title = "기본 SMI 언어 클래스",
            options = listOf("KRCC" to "KRCC (한국어)", "ENCC" to "ENCC (영어)", "JPCC" to "JPCC (일본어)"),
            selected = settings.preferredSmiClass,
            onSelect = { v -> onUpdate { it.copy(preferredSmiClass = v) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_COLOR -> SingleChoiceDialog(
            title = stringResource(R.string.subtitle_color),
            options = listOf(0xffffff, 0xffff00, 0x80ffff).map { it.toString() to settingsSubtitleColorLabel(it) },
            selected = settings.subtitleColor.toString(),
            onSelect = { value -> onUpdate { it.copy(subtitleColor = value.toInt()) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_FONT_SIZE -> SingleChoiceDialog(
            title = "자막 상대 크기 (작을수록 큼)",
            options = listOf(12 to "매우 크게 (12)", 14 to "크게 (14)", 16 to "보통 (16)", 19 to "작게 (19)", 22 to "매우 작게 (22)")
                .map { it.first.toString() to it.second },
            selected = settings.subtitleRelFontSize.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleRelFontSize = v.toIntOrNull() ?: 16) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_OUTLINE -> SingleChoiceDialog(
            title = "외곽선 두께",
            options = listOf(0, 2, 4, 6, 8).map { it.toString() to "$it" },
            selected = settings.subtitleOutlineThickness.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleOutlineThickness = v.toIntOrNull() ?: 4) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.SUB_BG_OPACITY -> SingleChoiceDialog(
            title = "배경 박스 불투명도",
            options = listOf(0 to "투명 (0)", 64 to "약하게 (64)", 128 to "반투명 (128)", 192 to "진하게 (192)", 255 to "불투명 (255)")
                .map { it.first.toString() to it.second },
            selected = settings.subtitleBackgroundOpacity.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleBackgroundOpacity = v.toIntOrNull() ?: 0) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.APP_THEME -> SingleChoiceDialog(
            title = stringResource(R.string.app_theme),
            options = AppThemeMode.entries.map { it.name to it.label },
            selected = settings.appTheme.name,
            onSelect = { value -> onUpdate { it.copy(appTheme = AppThemeMode.valueOf(value)) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.RESUME_MODE -> SingleChoiceDialog(
            title = "이어서 보기 동작",
            options = ResumeMode.entries.map { it.name to it.label },
            selected = settings.resumeMode.name,
            onSelect = { v ->
                val mode = ResumeMode.entries.firstOrNull { it.name == v } ?: ResumeMode.ASK
                onUpdate { it.copy(resumeMode = mode) }
            },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.END_BEHAVIOR -> SingleChoiceDialog(
            title = "재생 완료 시 동작",
            options = EndBehavior.entries.map { it.name to it.label },
            selected = settings.endBehavior.name,
            onSelect = { v ->
                val mode = EndBehavior.entries.firstOrNull { it.name == v } ?: EndBehavior.CLOSE
                onUpdate { it.copy(endBehavior = mode) }
            },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.ASPECT_MODE -> SingleChoiceDialog(
            title = "기본 화면비",
            options = AspectMode.entries.map { it.name to it.label },
            selected = settings.defaultAspectMode,
            onSelect = { v -> onUpdate { it.copy(defaultAspectMode = v) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.AUTO_HIDE_SEC -> SingleChoiceDialog(
            title = "컨트롤 자동 숨김",
            options = listOf(2, 3, 5, 8).map { it.toString() to "${it}초" },
            selected = settings.overlayAutoHideSeconds.toString(),
            onSelect = { v -> onUpdate { it.copy(overlayAutoHideSeconds = v.toIntOrNull() ?: 3) } },
            onDismiss = onDismissChoice
        )

        ActiveChoiceDialog.NETWORK_CACHING -> SingleChoiceDialog(
            title = "네트워크 캐싱",
            options = listOf(500, 1000, 1500, 3000, 5000).map { it.toString() to "${it}ms" },
            selected = settings.networkCachingMs.toString(),
            onSelect = { v -> onUpdate { it.copy(networkCachingMs = v.toIntOrNull() ?: 1500) } },
            onDismiss = onDismissChoice
        )

        null -> Unit
    }

    when (textDialog) {
        ActiveTextDialog.USER_AGENT -> TextInputDialog(
            title = "HTTP User-Agent",
            initialValue = settings.userAgent,
            placeholder = "비워두면 기본값 사용",
            onSave = { v -> onUpdate { it.copy(userAgent = v.trim()) } },
            onDismiss = onDismissText
        )

        ActiveTextDialog.EXTRA_VLC_OPTIONS -> TextInputDialog(
            title = "추가 libVLC 옵션",
            initialValue = settings.extraLibVlcOptions,
            placeholder = "예: --rtsp-tcp",
            onSave = { v -> onUpdate { it.copy(extraLibVlcOptions = v.trim()) } },
            onDismiss = onDismissText
        )

        null -> Unit
    }

    if (codecReportText != null) {
        CodecReportDialog(codecReportText, onDismissCodecReport)
    }
    if (crashLogText != null) {
        CrashLogDialog(crashLogText, onDismissCrashLog, onExportCrashLog, onDeleteCrashLog)
    }
    if (confirmClearHistory) {
        JJAlertDialog(
            onDismissRequest = onDismissClearHistory,
            title = { Text("재생 기록 전체 삭제") },
            text = { Text("저장된 이어보기 위치와 파일별 설정이 모두 삭제됩니다.") },
            confirmButton = {
                JJPrimaryButton(onClick = {
                    onDismissClearHistory()
                    onClearHistory()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                JJSecondaryButton(onClick = onDismissClearHistory) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    if (confirmReset) {
        JJAlertDialog(
            onDismissRequest = onDismissReset,
            title = { Text("설정 초기화") },
            text = { Text("모든 앱 설정을 기본값으로 되돌릴까요?") },
            confirmButton = {
                JJPrimaryButton(onClick = {
                    onDismissReset()
                    onResetDefaults()
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                JJSecondaryButton(onClick = onDismissReset) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun CodecReportDialog(report: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.codec_inspector_dialog_title)) },
        text = { ReportText(report) },
        dismissButton = {
            JJSecondaryButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("JJPlayer Codec Report", report))
                Toast.makeText(context, R.string.copied_toast, Toast.LENGTH_SHORT).show()
            }) {
                Text(stringResource(R.string.copy_report))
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
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("JJPlayer Crash Log", logContent))
                    Toast.makeText(context, R.string.crash_log_copied_toast, Toast.LENGTH_SHORT).show()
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
    for (tag in VlcOptionsBuilder.trackLanguages) {
        add(tag to Locale.forLanguageTag(tag).displayLanguage)
    }
}

@Composable
internal fun settingsLanguageLabel(tag: String): String =
    if (tag in VlcOptionsBuilder.trackLanguages) {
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
