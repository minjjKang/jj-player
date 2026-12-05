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
import dev.jj.player.player.engine.VideoOutputMode
import dev.jj.player.subtitle.SubtitleFont
import dev.jj.player.ui.theme.JJDarkColors
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJTheme

@Composable
internal fun DecoderSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit,
    onInspectCodecs: () -> Unit
) {
    ClickableSettingRow(
        title = "기본 디코더",
        summary = DecoderMode.fromNameOrDefault(settings.defaultDecoderMode).label,
        onClick = { onChoice(ActiveChoiceDialog.DECODER_MODE) }
    )
    SwitchSettingRow(
        title = "파일별 디코더·상태 기억",
        summary = "마지막 디코더·화면비·자막 싱크·트랙을 파일마다 저장",
        checked = settings.rememberPerFileState,
        onCheckedChange = { v -> onUpdate { it.copy(rememberPerFileState = v) } }
    )
    SwitchSettingRow(
        title = "HW 실패 시 SW 자동 전환",
        summary = "하드웨어 디코더 오류 시 자동으로 SW 재시도",
        checked = settings.autoSwFallback,
        onCheckedChange = { v -> onUpdate { it.copy(autoSwFallback = v) } }
    )
    ClickableSettingRow(
        title = "디블로킹 필터 생략 (avcodec-skiploopfilter)",
        summary = "단계 ${settings.deblockingLevel} (0=모두 적용, 4=모두 생략, 다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.DEBLOCKING) }
    )
    SwitchSettingRow(
        title = stringResource(R.string.avcodec_frame_skip),
        summary = stringResource(R.string.avcodec_frame_skip_summary),
        checked = settings.frameSkip,
        onCheckedChange = { v -> onUpdate { it.copy(frameSkip = v) } }
    )
    ClickableSettingRow(
        title = stringResource(R.string.dav1d_threads),
        summary = stringResource(R.string.dav1d_threads_summary, dav1dThreadLabel(settings.dav1dThreads)),
        onClick = { onChoice(ActiveChoiceDialog.DAV1D_THREADS) }
    )
    ClickableSettingRow(
        title = "비디오 출력 방식",
        summary = "${VideoOutputMode.fromNameOrDefault(settings.videoOutputMode).label} (다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.VIDEO_OUTPUT) }
    )
    ClickableSettingRow(
        title = stringResource(R.string.codec_inspector_btn),
        summary = "하드웨어/소프트웨어 디코더 지원 목록 조회",
        onClick = onInspectCodecs
    )
}

@Composable
internal fun AudioSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) {
    ClickableSettingRow(
        title = stringResource(R.string.audio_language),
        summary = settingsLanguageLabel(settings.audioLanguage),
        onClick = { onChoice(ActiveChoiceDialog.AUDIO_LANGUAGE) }
    )
    SwitchSettingRow(
        title = "볼륨 부스트 허용",
        summary = "시스템 최대 볼륨 초과 시 소프트웨어 증폭 사용",
        checked = settings.enableVolumeBoost,
        onCheckedChange = { v -> onUpdate { it.copy(enableVolumeBoost = v) } }
    )
    ClickableSettingRow(
        title = "최대 볼륨 부스트",
        summary = "${settings.maxBoostPercent}%",
        onClick = { onChoice(ActiveChoiceDialog.MAX_BOOST) }
    )
    SwitchSettingRow(
        title = "배속 재생 시 음정 유지 (Time-stretch)",
        summary = "다음 재생부터 적용",
        checked = settings.audioTimeStretch,
        onCheckedChange = { v -> onUpdate { it.copy(audioTimeStretch = v) } }
    )
}

@Composable
internal fun GestureSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) {
    SwitchSettingRow(
        title = stringResource(R.string.swipe_seek),
        summary = stringResource(R.string.swipe_seek_summary),
        checked = settings.enableSwipeSeek,
        onCheckedChange = { v -> onUpdate { it.copy(enableSwipeSeek = v) } }
    )
    ClickableSettingRow(
        title = stringResource(R.string.swipe_seek_ratio),
        summary = stringResource(
            R.string.swipe_seek_ratio_value,
            settings.swipeSeekRatio.numerator,
            settings.swipeSeekRatio.denominator
        ),
        onClick = { onChoice(ActiveChoiceDialog.SWIPE_SEEK_RATIO) }
    )
    SwitchSettingRow(
        title = stringResource(R.string.fast_scrub_playback),
        summary = stringResource(R.string.fast_scrub_playback_summary),
        checked = settings.fastScrubPlayback,
        onCheckedChange = { v -> onUpdate { it.copy(fastScrubPlayback = v) } }
    )
    SwitchSettingRow(
        title = "좌측 상하 밝기 조절",
        checked = settings.enableBrightnessGesture,
        onCheckedChange = { v -> onUpdate { it.copy(enableBrightnessGesture = v) } }
    )
    SwitchSettingRow(
        title = "우측 상하 볼륨 조절",
        checked = settings.enableVolumeGesture,
        onCheckedChange = { v -> onUpdate { it.copy(enableVolumeGesture = v) } }
    )
    SwitchSettingRow(
        title = "더블탭 탐색 / 재생·일시정지",
        checked = settings.enableDoubleTapGesture,
        onCheckedChange = { v -> onUpdate { it.copy(enableDoubleTapGesture = v) } }
    )
    ClickableSettingRow(
        title = "더블탭 점프 간격",
        summary = "${settings.doubleTapSeekSeconds}초",
        onClick = { onChoice(ActiveChoiceDialog.DOUBLE_TAP_SEC) }
    )
    SwitchSettingRow(
        title = "길게 눌러 일시 배속",
        checked = settings.enableLongPressSpeed,
        onCheckedChange = { v -> onUpdate { it.copy(enableLongPressSpeed = v) } }
    )
    ClickableSettingRow(
        title = "길게 누르기 배속 값",
        summary = "${settings.longPressSpeed}x",
        onClick = { onChoice(ActiveChoiceDialog.LONG_PRESS_SPEED) }
    )
    SwitchSettingRow(
        title = "핀치 줌 및 팬",
        checked = settings.enablePinchZoom,
        onCheckedChange = { v -> onUpdate { it.copy(enablePinchZoom = v) } }
    )
    SwitchSettingRow(
        title = "제스처 햅틱 피드백",
        checked = settings.enableHaptics,
        onCheckedChange = { v -> onUpdate { it.copy(enableHaptics = v) } }
    )
}

@Composable
internal fun SubtitleSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit,
    onImportFont: () -> Unit
) {
    val filesDir = LocalContext.current.filesDir
    val fontFile = remember(filesDir, settings.subtitleFontKey) { SubtitleFont.file(filesDir, settings.subtitleFontKey) }
    val previewFont = remember(fontFile) {
        fontFile?.let { Typeface.Builder(it).build() }?.let { FontFamily(it) }
    }
    val colors = JJTheme.colors
    val previewShape = RoundedCornerShape(8.dp)
    ClickableSettingRow(
        title = stringResource(R.string.subtitle_color),
        summary = settingsSubtitleColorLabel(settings.subtitleColor),
        onClick = { onChoice(ActiveChoiceDialog.SUB_COLOR) }
    )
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
    ClickableSettingRow(
        title = stringResource(R.string.subtitle_language),
        summary = settingsLanguageLabel(settings.subtitleLanguage),
        onClick = { onChoice(ActiveChoiceDialog.SUB_LANGUAGE) }
    )
    SwitchSettingRow(
        title = "같은 폴더 자막 자동 로드",
        summary = "동일 폴더 및 Subs/ 하위 폴더 자막 자동 탐색",
        checked = settings.autoLoadSubtitles,
        onCheckedChange = { v -> onUpdate { it.copy(autoLoadSubtitles = v) } }
    )
    ClickableSettingRow(
        title = "기본 인코딩 (자동 감지 실패 시)",
        summary = settings.fallbackEncoding,
        onClick = { onChoice(ActiveChoiceDialog.SUB_ENCODING) }
    )
    ClickableSettingRow(
        title = "기본 SMI 언어 클래스",
        summary = settings.preferredSmiClass,
        onClick = { onChoice(ActiveChoiceDialog.SMI_CLASS) }
    )
    ClickableSettingRow(
        title = "자막 상대 크기 (SRT/FreeType)",
        summary = "${settings.subtitleRelFontSize} (작을수록 큼, 다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.SUB_FONT_SIZE) }
    )
    SwitchSettingRow(
        title = "굵은 자막 (SRT/FreeType)",
        summary = "다음 재생부터 적용",
        checked = settings.subtitleBold,
        onCheckedChange = { v -> onUpdate { it.copy(subtitleBold = v) } }
    )
    ClickableSettingRow(
        title = "외곽선 두께",
        summary = "${settings.subtitleOutlineThickness} (다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.SUB_OUTLINE) }
    )
    ClickableSettingRow(
        title = "배경 박스 불투명도",
        summary = "${settings.subtitleBackgroundOpacity} / 255 (다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.SUB_BG_OPACITY) }
    )
}

@Composable
internal fun PlaybackSettingsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onChoice: (ActiveChoiceDialog) -> Unit
) {
    ClickableSettingRow(
        title = stringResource(R.string.app_theme),
        summary = settings.appTheme.label,
        onClick = { onChoice(ActiveChoiceDialog.APP_THEME) }
    )
    ClickableSettingRow(
        title = "이어서 보기 동작",
        summary = settings.resumeMode.label,
        onClick = { onChoice(ActiveChoiceDialog.RESUME_MODE) }
    )
    ClickableSettingRow(
        title = "재생 완료 시 동작",
        summary = settings.endBehavior.label,
        onClick = { onChoice(ActiveChoiceDialog.END_BEHAVIOR) }
    )
    SwitchSettingRow(
        title = "백그라운드 재생 (오디오 유지)",
        summary = "화면 꺼짐 또는 앱 전환 시 일시정지하지 않고 계속 재생",
        checked = settings.backgroundPlayback,
        onCheckedChange = { v -> onUpdate { it.copy(backgroundPlayback = v) } }
    )
    SwitchSettingRow(
        title = "홈 버튼 시 PiP 자동 진입",
        summary = "재생 중 홈으로 나갈 때 작은 창(PiP)으로 전환",
        checked = settings.autoEnterPip,
        onCheckedChange = { v -> onUpdate { it.copy(autoEnterPip = v, pipPromptAnswered = true) } }
    )
    ClickableSettingRow(
        title = "기본 화면비",
        summary = AspectMode.fromNameOrDefault(settings.defaultAspectMode).label,
        onClick = { onChoice(ActiveChoiceDialog.ASPECT_MODE) }
    )
    ClickableSettingRow(
        title = "컨트롤 오버레이 자동 숨김",
        summary = "${settings.overlayAutoHideSeconds}초",
        onClick = { onChoice(ActiveChoiceDialog.AUTO_HIDE_SEC) }
    )
    SwitchSettingRow(
        title = "재생 화면 켜짐 유지",
        checked = settings.keepScreenOn,
        onCheckedChange = { v -> onUpdate { it.copy(keepScreenOn = v) } }
    )
    SwitchSettingRow(
        title = "노치(Cutout) 영역 사용",
        checked = settings.useCutoutArea,
        onCheckedChange = { v -> onUpdate { it.copy(useCutoutArea = v) } }
    )
}

@Composable
internal fun NetworkSettingsContent(
    settings: AppSettings,
    onChoice: (ActiveChoiceDialog) -> Unit,
    onText: (ActiveTextDialog) -> Unit
) {
    ClickableSettingRow(
        title = "네트워크 캐싱",
        summary = "${settings.networkCachingMs}ms (다음 재생부터 적용)",
        onClick = { onChoice(ActiveChoiceDialog.NETWORK_CACHING) }
    )
    ClickableSettingRow(
        title = "HTTP User-Agent",
        summary = settings.userAgent.ifBlank { "기본값" },
        onClick = { onText(ActiveTextDialog.USER_AGENT) }
    )
}

@Composable
internal fun AdvancedSettingsContent(
    settings: AppSettings,
    hasStoragePermission: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onText: (ActiveTextDialog) -> Unit,
    onOpenCrashLog: () -> Unit,
    onOpenStoragePermission: () -> Unit,
    onExportSettings: () -> Unit,
    onImportSettings: () -> Unit,
    onRequestClearHistory: () -> Unit,
    onRequestReset: () -> Unit
) {
    ClickableSettingRow(
        title = "추가 libVLC 옵션",
        summary = settings.extraLibVlcOptions.ifBlank { "없음 (공백 구분 플래그)" },
        onClick = { onText(ActiveTextDialog.EXTRA_VLC_OPTIONS) }
    )
    SwitchSettingRow(
        title = "상세 로그 (-vv)",
        summary = "문제 분석용 libVLC 상세 로깅 활성화",
        checked = settings.verboseLogs,
        onCheckedChange = { v -> onUpdate { it.copy(verboseLogs = v) } }
    )
    ClickableSettingRow(
        title = stringResource(R.string.crash_log_title),
        summary = "비정상 종료 기록 확인, 내보내기 및 삭제",
        onClick = onOpenCrashLog
    )
    ClickableSettingRow(
        title = "모든 파일 접근 권한 상태",
        summary = if (hasStoragePermission) "허용됨 (탭하여 설정 열기)" else "미허용 (탭하여 허용)",
        onClick = onOpenStoragePermission
    )
    ClickableSettingRow(
        title = "설정 내보내기 (JSON)",
        summary = "현재 설정을 파일로 백업",
        onClick = onExportSettings
    )
    ClickableSettingRow(
        title = "설정 가져오기 (JSON)",
        summary = "백업한 JSON 설정 불러오기",
        onClick = onImportSettings
    )
    ClickableSettingRow(
        title = "재생 기록 전체 삭제",
        summary = "저장된 이어보기 위치 및 파일별 상태 초기화",
        onClick = onRequestClearHistory
    )
    ClickableSettingRow(
        title = "모든 설정 기본값으로 초기화",
        summary = "앱 설정을 초기 상태로 되돌림",
        onClick = onRequestReset
    )
}

@Composable
internal fun AboutSettingsContent() {
    ClickableSettingRow(
        title = "앱 버전",
        summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"
    )
    ClickableSettingRow(
        title = "미디어 엔진",
        summary = "libVLC 3.7.8 (LGPL 2.1+) · FFmpeg · libass · dav1d"
    )
}
