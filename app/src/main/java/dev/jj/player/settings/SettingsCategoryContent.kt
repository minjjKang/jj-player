package dev.jj.player.settings

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.jj.player.BuildConfig
import dev.jj.player.R
import dev.jj.player.data.AppSettings
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.subtitle.SubtitleFont
import dev.jj.player.ui.theme.JJDarkColors
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJTheme

private class SettingsRowsScope(
    private val onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    private val onChoice: (ActiveChoiceDialog) -> Unit
) {
    @Composable
    fun choice(title: String, summary: String, dialog: ActiveChoiceDialog) {
        ClickableSettingRow(title = title, summary = summary, onClick = { onChoice(dialog) })
    }

    @Composable
    fun toggle(
        title: String,
        checked: Boolean,
        summary: String? = null,
        update: AppSettings.(Boolean) -> AppSettings
    ) {
        SwitchSettingRow(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = { v -> onUpdate { it.update(v) } }
        )
    }
}

@Composable
private inline fun settingsRows(
    noinline onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    noinline onChoice: (ActiveChoiceDialog) -> Unit,
    content: @Composable SettingsRowsScope.() -> Unit
) {
    SettingsRowsScope(onUpdate, onChoice).content()
}

@Composable
internal fun DecoderSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit,
    onInspectCodecs: () -> Unit
) = settingsRows(onUpdate, onChoice) {
    choice("기본 디코더", DecoderMode.fromNameOrDefault(settings.defaultDecoderMode).label, ActiveChoiceDialog.DECODER_MODE)
    toggle("파일별 디코더·상태 기억", settings.rememberPerFileState, "마지막 디코더·화면비·자막 싱크·트랙을 파일마다 저장") {
        copy(rememberPerFileState = it)
    }
    toggle("HW 실패 시 SW 자동 전환", settings.autoSwFallback, "하드웨어 디코더 오류 시 자동으로 SW 재시도") {
        copy(autoSwFallback = it)
    }
    ClickableSettingRow(stringResource(R.string.codec_inspector_btn), "하드웨어/소프트웨어 디코더 지원 목록 조회", onClick = onInspectCodecs)
}

@Composable
internal fun AudioSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) = settingsRows(onUpdate, onChoice) {
    choice(stringResource(R.string.audio_language), settingsLanguageLabel(settings.audioLanguage), ActiveChoiceDialog.AUDIO_LANGUAGE)
    toggle("볼륨 부스트 허용", settings.enableVolumeBoost, "시스템 최대 볼륨 초과 시 소프트웨어 증폭 사용") {
        copy(enableVolumeBoost = it)
    }
    choice("최대 볼륨 부스트", "${settings.maxBoostPercent}%", ActiveChoiceDialog.MAX_BOOST)
}

@Composable
internal fun GestureSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) = settingsRows(onUpdate, onChoice) {
    toggle(stringResource(R.string.swipe_seek), settings.enableSwipeSeek, stringResource(R.string.swipe_seek_summary)) {
        copy(enableSwipeSeek = it)
    }
    choice(
        stringResource(R.string.swipe_seek_ratio),
        stringResource(R.string.swipe_seek_ratio_value, settings.swipeSeekRatio.numerator, settings.swipeSeekRatio.denominator),
        ActiveChoiceDialog.SWIPE_SEEK_RATIO
    )
    toggle(stringResource(R.string.fast_scrub_playback), settings.fastScrubPlayback, stringResource(R.string.fast_scrub_playback_summary)) {
        copy(fastScrubPlayback = it)
    }
    toggle("좌측 상하 밝기 조절", settings.enableBrightnessGesture) { copy(enableBrightnessGesture = it) }
    toggle("우측 상하 볼륨 조절", settings.enableVolumeGesture) { copy(enableVolumeGesture = it) }
    toggle("더블탭 탐색 / 재생·일시정지", settings.enableDoubleTapGesture) { copy(enableDoubleTapGesture = it) }
    choice("더블탭 점프 간격", "${settings.doubleTapSeekSeconds}초", ActiveChoiceDialog.DOUBLE_TAP_SEC)
    toggle("길게 눌러 일시 배속", settings.enableLongPressSpeed) { copy(enableLongPressSpeed = it) }
    choice("길게 누르기 배속 값", "${settings.longPressSpeed}x", ActiveChoiceDialog.LONG_PRESS_SPEED)
    toggle("핀치 줌 및 팬", settings.enablePinchZoom) { copy(enablePinchZoom = it) }
    toggle("제스처 햅틱 피드백", settings.enableHaptics) { copy(enableHaptics = it) }
}

@Composable
internal fun SubtitleSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit,
    onImportFont: () -> Unit
) = settingsRows(onUpdate, onChoice) {
    val filesDir = LocalContext.current.filesDir
    val fontFile = remember(filesDir, settings.subtitleFontKey) { SubtitleFont.file(filesDir, settings.subtitleFontKey) }
    val previewFont = remember(fontFile) {
        fontFile?.let { Typeface.Builder(it).build() }?.let { FontFamily(it) }
    }
    val colors = JJTheme.colors
    val previewShape = RoundedCornerShape(8.dp)
    choice(stringResource(R.string.subtitle_color), settingsSubtitleColorLabel(settings.subtitleColor), ActiveChoiceDialog.SUB_COLOR)
    ClickableSettingRow(
        title = stringResource(R.string.subtitle_font_import),
        summary = if (fontFile != null) settings.subtitleFontFamily else stringResource(R.string.media_default),
        onClick = onImportFont
    )
    if (settings.subtitleFontKey.isNotEmpty()) {
        JJSecondaryButton(
            onClick = { onUpdate { it.copy(subtitleFontKey = "", subtitleFontFamily = "") } },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(stringResource(R.string.subtitle_font_default))
        }
    }
    Text(
        text = stringResource(R.string.subtitle_sample),
        fontFamily = previewFont,
        color = Color(settings.subtitleColor or 0xff000000.toInt()),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(JJDarkColors.canvas, previewShape)
            .border(1.dp, colors.cardBorder, previewShape)
            .padding(16.dp)
    )
    Text(
        stringResource(R.string.subtitle_style_scope),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
    choice(stringResource(R.string.subtitle_language), settingsLanguageLabel(settings.subtitleLanguage), ActiveChoiceDialog.SUB_LANGUAGE)
    toggle("같은 폴더 자막 자동 로드", settings.autoLoadSubtitles, "동일 폴더 및 Subs/ 하위 폴더 자막 자동 탐색") {
        copy(autoLoadSubtitles = it)
    }
    choice("기본 인코딩 (자동 감지 실패 시)", settings.fallbackEncoding, ActiveChoiceDialog.SUB_ENCODING)
    choice("기본 SMI 언어 클래스", settings.preferredSmiClass, ActiveChoiceDialog.SMI_CLASS)
    choice("자막 상대 크기 (SRT/FreeType)", "${settings.subtitleRelFontSize} (작을수록 큼, 다음 재생부터 적용)", ActiveChoiceDialog.SUB_FONT_SIZE)
    toggle("굵은 자막 (SRT/FreeType)", settings.subtitleBold, "다음 재생부터 적용") { copy(subtitleBold = it) }
    choice("외곽선 두께", "${settings.subtitleOutlineThickness} (다음 재생부터 적용)", ActiveChoiceDialog.SUB_OUTLINE)
    choice("배경 박스 불투명도", "${settings.subtitleBackgroundOpacity} / 255 (다음 재생부터 적용)", ActiveChoiceDialog.SUB_BG_OPACITY)
}

@Composable
internal fun PlaybackSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) = settingsRows(onUpdate, onChoice) {
    choice(stringResource(R.string.app_theme), settings.appTheme.label, ActiveChoiceDialog.APP_THEME)
    choice("이어서 보기 동작", settings.resumeMode.label, ActiveChoiceDialog.RESUME_MODE)
    choice("재생 완료 시 동작", settings.endBehavior.label, ActiveChoiceDialog.END_BEHAVIOR)
    toggle("백그라운드 재생 (오디오 유지)", settings.backgroundPlayback, "화면 꺼짐 또는 앱 전환 시 일시정지하지 않고 계속 재생") {
        copy(backgroundPlayback = it)
    }
    toggle("홈 버튼 시 PiP 자동 진입", settings.autoEnterPip, "재생 중 홈으로 나갈 때 작은 창(PiP)으로 전환") {
        copy(autoEnterPip = it, pipPromptAnswered = true)
    }
    choice("기본 화면비", AspectMode.fromNameOrDefault(settings.defaultAspectMode).label, ActiveChoiceDialog.ASPECT_MODE)
    choice("컨트롤 오버레이 자동 숨김", "${settings.overlayAutoHideSeconds}초", ActiveChoiceDialog.AUTO_HIDE_SEC)
    toggle("재생 화면 켜짐 유지", settings.keepScreenOn) { copy(keepScreenOn = it) }
    toggle("노치(Cutout) 영역 사용", settings.useCutoutArea) { copy(useCutoutArea = it) }
}

@Composable
internal fun NetworkSettingsContent(
    settings: AppSettings,
    onText: (ActiveTextDialog) -> Unit
) {
    ClickableSettingRow("HTTP User-Agent", settings.userAgent.ifBlank { "기본값" }) { onText(ActiveTextDialog.USER_AGENT) }
}

@Composable
internal fun AdvancedSettingsContent(
    hasStoragePermission: Boolean,
    onOpenCrashLog: () -> Unit,
    onOpenStoragePermission: () -> Unit,
    onExportSettings: () -> Unit,
    onImportSettings: () -> Unit,
    onRequestClearHistory: () -> Unit,
    onRequestReset: () -> Unit
) {
    ClickableSettingRow(stringResource(R.string.crash_log_title), "비정상 종료 기록 확인, 내보내기 및 삭제", onClick = onOpenCrashLog)
    ClickableSettingRow(
        "모든 파일 접근 권한 상태",
        if (hasStoragePermission) "허용됨 (탭하여 설정 열기)" else "미허용 (탭하여 허용)",
        onClick = onOpenStoragePermission
    )
    ClickableSettingRow("설정 내보내기 (JSON)", "현재 설정을 파일로 백업", onClick = onExportSettings)
    ClickableSettingRow("설정 가져오기 (JSON)", "백업한 JSON 설정 불러오기", onClick = onImportSettings)
    ClickableSettingRow("재생 기록 전체 삭제", "저장된 이어보기 위치 및 파일별 상태 초기화", onClick = onRequestClearHistory)
    ClickableSettingRow("모든 설정 기본값으로 초기화", "앱 설정을 초기 상태로 되돌림", onClick = onRequestReset)
}

@Composable
internal fun AboutSettingsContent() {
    ClickableSettingRow("앱 버전", "${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
    ClickableSettingRow("미디어 엔진", stringResource(R.string.media_engine_description))
}
