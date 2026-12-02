package dev.jj.player.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import dev.jj.player.subtitle.SubtitleFont
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jj.player.BuildConfig
import dev.jj.player.R
import dev.jj.player.data.AppDatabase
import dev.jj.player.data.AppSettings
import dev.jj.player.data.EndBehavior
import dev.jj.player.data.MediaStateRepository
import dev.jj.player.data.ResumeMode
import dev.jj.player.data.SeekPreviewMode
import dev.jj.player.data.SettingsRepository
import dev.jj.player.diagnostics.CrashLogger
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.DeviceCodecInspector
import dev.jj.player.player.engine.VideoOutputMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : ComponentActivity() {

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var mediaRepo: MediaStateRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        settingsRepo = SettingsRepository.getInstance(this)
        mediaRepo = MediaStateRepository(AppDatabase.getInstance(this).mediaStateDao())

        setContent {
            val settings = settingsRepo.settings
                .collectAsStateWithLifecycle(initialValue = AppSettings())
                .value
            val scope = rememberCoroutineScope()

            MaterialTheme(colorScheme = darkColorScheme()) {
                SettingsScreen(
                    settings = settings,
                    onUpdate = { transform ->
                        scope.launch { settingsRepo.update(transform) }
                    },
                    onExportJson = { settingsRepo.exportJson() },
                    onImportJson = { raw -> settingsRepo.importJson(raw) },
                    onClearHistory = {
                        scope.launch {
                            mediaRepo.deleteAll()
                            Toast.makeText(this@SettingsActivity, R.string.history_cleared_toast, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onResetDefaults = {
                        scope.launch {
                            settingsRepo.resetToDefaults()
                            Toast.makeText(this@SettingsActivity, R.string.settings_reset_toast, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenStoragePermission = ::openAllFilesPermissionSettings,
                    onBack = ::finish
                )
            }
        }
    }

    private fun openAllFilesPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching { startActivity(intent) }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }
}

private enum class ActiveChoiceDialog {
    DECODER_MODE,
    DEBLOCKING,
    DAV1D_THREADS,
    VIDEO_OUTPUT,
    MAX_BOOST,
    SEEK_PREVIEW_MODE,
    SEEK_RANGE,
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
    RESUME_MODE,
    END_BEHAVIOR,
    ASPECT_MODE,
    AUTO_HIDE_SEC,
    NETWORK_CACHING
}

private enum class ActiveTextDialog {
    USER_AGENT,
    EXTRA_VLC_OPTIONS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onExportJson: suspend () -> String,
    onImportJson: suspend (String) -> Result<AppSettings>,
    onClearHistory: () -> Unit,
    onResetDefaults: () -> Unit,
    onOpenStoragePermission: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var choiceDialog by remember { mutableStateOf<ActiveChoiceDialog?>(null) }
    val languageOptions = listOf("" to stringResource(R.string.media_default)) +
        dev.jj.player.player.engine.VlcOptionsBuilder.trackLanguages.map { tag ->
            tag to java.util.Locale.forLanguageTag(tag).displayLanguage
        }
    var textDialog by remember { mutableStateOf<ActiveTextDialog?>(null) }
    var codecReportText by remember { mutableStateOf<String?>(null) }
    var crashLogText by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    val colors = listOf(
        0xffffff to stringResource(R.string.color_white),
        0xffff00 to stringResource(R.string.color_yellow),
        0x80ffff to stringResource(R.string.color_cyan)
    )
    val fontFile = remember(settings.subtitleFontKey) { SubtitleFont.file(context.filesDir, settings.subtitleFontKey) }
    val previewFont = remember(fontFile) {
        fontFile?.let { android.graphics.Typeface.Builder(it).build() }?.let { FontFamily(it) }
    }
    val importFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val font = withContext(Dispatchers.IO) { runCatching { SubtitleFont.importFont(context, uri) }.getOrNull() }
            if (font == null) Toast.makeText(context, R.string.subtitle_font_error, Toast.LENGTH_LONG).show()
            else onUpdate { it.copy(subtitleFontKey = font.first, subtitleFontFamily = font.second) }
        }
    }
    val exportCrashLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = withContext(Dispatchers.IO) {
                    CrashLogger.readCrashLog(CrashLogger.logFile(context))
                }.ifBlank { context.getString(R.string.crash_log_empty) }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                Toast.makeText(context, R.string.crash_log_exported_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val jsonText = onExportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonText.toByteArray(Charsets.UTF_8))
                    }
                }
                Toast.makeText(context, R.string.settings_exported_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                if (raw != null && onImportJson(raw).isSuccess) {
                    Toast.makeText(context, R.string.settings_imported_toast, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, R.string.settings_import_failed_toast, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader("디코더")
            ClickableSettingRow(
                title = "기본 디코더",
                summary = DecoderMode.fromNameOrDefault(settings.defaultDecoderMode).label,
                onClick = { choiceDialog = ActiveChoiceDialog.DECODER_MODE }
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
                onClick = { choiceDialog = ActiveChoiceDialog.DEBLOCKING }
            )
            SwitchSettingRow(
                title = stringResource(R.string.avcodec_frame_skip),
                summary = stringResource(R.string.avcodec_frame_skip_summary),
                checked = settings.frameSkip,
                onCheckedChange = { v -> onUpdate { it.copy(frameSkip = v) } }
            )
            ClickableSettingRow(
                title = stringResource(R.string.dav1d_threads),
                summary = stringResource(
                    R.string.dav1d_threads_summary, dav1dThreadLabel(settings.dav1dThreads)
                ),
                onClick = { choiceDialog = ActiveChoiceDialog.DAV1D_THREADS }
            )
            ClickableSettingRow(
                title = "비디오 출력 방식",
                summary = "${VideoOutputMode.fromNameOrDefault(settings.videoOutputMode).label} (다음 재생부터 적용)",
                onClick = { choiceDialog = ActiveChoiceDialog.VIDEO_OUTPUT }
            )
            ClickableSettingRow(
                title = "기기 코덱 지원 현황 (MediaCodecList)",
                summary = "하드웨어/소프트웨어 디코더 지원 목록 조회",
                onClick = { codecReportText = DeviceCodecInspector.formatReport(DeviceCodecInspector.inspect()) }
            )

            HorizontalDivider()
            SectionHeader("오디오")
            ClickableSettingRow(
                title = stringResource(R.string.audio_language),
                summary = languageOptions.firstOrNull { it.first == settings.audioLanguage }?.second ?: stringResource(R.string.media_default),
                onClick = { choiceDialog = ActiveChoiceDialog.AUDIO_LANGUAGE }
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
                onClick = { choiceDialog = ActiveChoiceDialog.MAX_BOOST }
            )
            SwitchSettingRow(
                title = "배속 재생 시 음정 유지 (Time-stretch)",
                summary = "다음 재생부터 적용",
                checked = settings.audioTimeStretch,
                onCheckedChange = { v -> onUpdate { it.copy(audioTimeStretch = v) } }
            )

            HorizontalDivider()
            SectionHeader("제스처")
            SwitchSettingRow(
                title = "좌우 스와이프 탐색",
                summary = "화면 좌우 드래그로 탐색 (정밀 탐색은 재생바에서 위로 드래그)",
                checked = settings.enableSwipeSeek,
                onCheckedChange = { v -> onUpdate { it.copy(enableSwipeSeek = v) } }
            )
            ClickableSettingRow(
                title = stringResource(R.string.seek_preview_mode),
                summary = seekPreviewModeLabel(settings.seekPreviewMode),
                onClick = { choiceDialog = ActiveChoiceDialog.SEEK_PREVIEW_MODE }
            )
            ClickableSettingRow(
                title = stringResource(R.string.swipe_seek_range),
                summary = stringResource(R.string.swipe_seek_range_summary, settings.seekRangeSeconds),
                onClick = { choiceDialog = ActiveChoiceDialog.SEEK_RANGE }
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
                onClick = { choiceDialog = ActiveChoiceDialog.DOUBLE_TAP_SEC }
            )
            SwitchSettingRow(
                title = "길게 눌러 일시 배속",
                checked = settings.enableLongPressSpeed,
                onCheckedChange = { v -> onUpdate { it.copy(enableLongPressSpeed = v) } }
            )
            ClickableSettingRow(
                title = "길게 누르기 배속 값",
                summary = "${settings.longPressSpeed}x",
                onClick = { choiceDialog = ActiveChoiceDialog.LONG_PRESS_SPEED }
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

            HorizontalDivider()
            SectionHeader("자막")
            ClickableSettingRow(
                title = stringResource(R.string.subtitle_color),
                summary = colors.firstOrNull { it.first == settings.subtitleColor }?.second ?: "#%06X".format(settings.subtitleColor),
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_COLOR }
            )
            ClickableSettingRow(
                title = stringResource(R.string.subtitle_font_import),
                summary = if (fontFile != null) settings.subtitleFontFamily else stringResource(R.string.media_default),
                onClick = { importFont.launch(arrayOf("*/*")) }
            )
            if (settings.subtitleFontKey.isNotEmpty()) {
                TextButton(onClick = { onUpdate { it.copy(subtitleFontKey = "", subtitleFontFamily = "") } }) {
                    Text(stringResource(R.string.subtitle_font_default))
                }
            }
            Text(
                text = stringResource(R.string.subtitle_sample),
                fontFamily = previewFont,
                color = Color(settings.subtitleColor or 0xff000000.toInt()),
                modifier = Modifier.fillMaxWidth().background(Color.Black).padding(16.dp)
            )
            Text(
                stringResource(R.string.subtitle_style_scope),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ClickableSettingRow(
                title = stringResource(R.string.subtitle_language),
                summary = languageOptions.firstOrNull { it.first == settings.subtitleLanguage }?.second ?: stringResource(R.string.media_default),
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_LANGUAGE }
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
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_ENCODING }
            )
            ClickableSettingRow(
                title = "기본 SMI 언어 클래스",
                summary = settings.preferredSmiClass,
                onClick = { choiceDialog = ActiveChoiceDialog.SMI_CLASS }
            )
            ClickableSettingRow(
                title = "자막 상대 크기 (SRT/FreeType)",
                summary = "${settings.subtitleRelFontSize} (작을수록 큼, 다음 재생부터 적용)",
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_FONT_SIZE }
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
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_OUTLINE }
            )
            ClickableSettingRow(
                title = "배경 박스 불투명도",
                summary = "${settings.subtitleBackgroundOpacity} / 255 (다음 재생부터 적용)",
                onClick = { choiceDialog = ActiveChoiceDialog.SUB_BG_OPACITY }
            )

            HorizontalDivider()
            SectionHeader("재생")
            ClickableSettingRow(
                title = "이어서 보기 동작",
                summary = settings.resumeMode.label,
                onClick = { choiceDialog = ActiveChoiceDialog.RESUME_MODE }
            )
            ClickableSettingRow(
                title = "재생 완료 시 동작",
                summary = settings.endBehavior.label,
                onClick = { choiceDialog = ActiveChoiceDialog.END_BEHAVIOR }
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
                onClick = { choiceDialog = ActiveChoiceDialog.ASPECT_MODE }
            )
            ClickableSettingRow(
                title = "컨트롤 오버레이 자동 숨김",
                summary = "${settings.overlayAutoHideSeconds}초",
                onClick = { choiceDialog = ActiveChoiceDialog.AUTO_HIDE_SEC }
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

            HorizontalDivider()
            SectionHeader("네트워크")
            ClickableSettingRow(
                title = "네트워크 캐싱",
                summary = "${settings.networkCachingMs}ms (다음 재생부터 적용)",
                onClick = { choiceDialog = ActiveChoiceDialog.NETWORK_CACHING }
            )
            ClickableSettingRow(
                title = "HTTP User-Agent",
                summary = settings.userAgent.ifBlank { "기본값" },
                onClick = { textDialog = ActiveTextDialog.USER_AGENT }
            )

            HorizontalDivider()
            SectionHeader("고급")
            ClickableSettingRow(
                title = "추가 libVLC 옵션",
                summary = settings.extraLibVlcOptions.ifBlank { "없음 (공백 구분 플래그)" },
                onClick = { textDialog = ActiveTextDialog.EXTRA_VLC_OPTIONS }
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
                onClick = {
                    scope.launch {
                        crashLogText = withContext(Dispatchers.IO) {
                            CrashLogger.readCrashLog(CrashLogger.logFile(context))
                        }
                    }
                }
            )
            val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                true
            }
            ClickableSettingRow(
                title = "모든 파일 접근 권한 상태",
                summary = if (storageGranted) "허용됨 (탭하여 설정 열기)" else "미허용 (탭하여 허용)",
                onClick = onOpenStoragePermission
            )
            ClickableSettingRow(
                title = "설정 내보내기 (JSON)",
                summary = "현재 설정을 파일로 백업",
                onClick = { exportLauncher.launch("jj-player-settings.json") }
            )
            ClickableSettingRow(
                title = "설정 가져오기 (JSON)",
                summary = "백업한 JSON 설정 불러오기",
                onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) }
            )
            ClickableSettingRow(
                title = "재생 기록 전체 삭제",
                summary = "저장된 이어보기 위치 및 파일별 상태 초기화",
                onClick = { confirmClearHistory = true }
            )
            ClickableSettingRow(
                title = "모든 설정 기본값으로 초기화",
                summary = "앱 설정을 초기 상태로 되돌림",
                onClick = { confirmReset = true }
            )

            HorizontalDivider()
            SectionHeader("정보")
            ClickableSettingRow(
                title = "앱 버전",
                summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})",
                onClick = {}
            )
            ClickableSettingRow(
                title = "미디어 엔진",
                summary = "libVLC 3.7.8 (LGPL 2.1+) · FFmpeg · libass · dav1d",
                onClick = {}
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    when (choiceDialog) {
        ActiveChoiceDialog.DECODER_MODE -> SingleChoiceDialog(
            title = "기본 디코더",
            options = DecoderMode.entries.map { it.name to it.label },
            selected = settings.defaultDecoderMode,
            onSelect = { v -> onUpdate { it.copy(defaultDecoderMode = v) } },
            onDismiss = { choiceDialog = null }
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
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.DAV1D_THREADS -> SingleChoiceDialog(
            title = stringResource(R.string.dav1d_threads),
            options = (0..16).map { it.toString() to dav1dThreadLabel(it) },
            selected = settings.dav1dThreads.toString(),
            onSelect = { value -> onUpdate { it.copy(dav1dThreads = value.toIntOrNull() ?: 0) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.VIDEO_OUTPUT -> SingleChoiceDialog(
            title = "비디오 출력 방식",
            options = VideoOutputMode.entries.map { it.name to it.label },
            selected = settings.videoOutputMode,
            onSelect = { v -> onUpdate { it.copy(videoOutputMode = v) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.MAX_BOOST -> SingleChoiceDialog(
            title = "최대 볼륨 부스트",
            options = listOf(100, 125, 150, 175, 200).map { it.toString() to "$it%" },
            selected = settings.maxBoostPercent.toString(),
            onSelect = { v -> onUpdate { it.copy(maxBoostPercent = v.toIntOrNull() ?: 200) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SEEK_PREVIEW_MODE -> SingleChoiceDialog(
            title = stringResource(R.string.seek_preview_mode),
            options = SeekPreviewMode.entries.map { it.name to seekPreviewModeLabel(it) },
            selected = settings.seekPreviewMode.name,
            onSelect = { v -> onUpdate { it.copy(seekPreviewMode = SeekPreviewMode.valueOf(v)) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SEEK_RANGE -> SingleChoiceDialog(
            title = stringResource(R.string.swipe_seek_range),
            options = listOf(30, 60, 120, 180, 300, 600).map {
                it.toString() to stringResource(R.string.swipe_seek_range_seconds, it)
            },
            selected = settings.seekRangeSeconds.toString(),
            onSelect = { v -> onUpdate { it.copy(seekRangeSeconds = v.toIntOrNull() ?: 120) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.DOUBLE_TAP_SEC -> SingleChoiceDialog(
            title = "더블탭 점프 간격",
            options = listOf(5, 10, 15, 20, 30).map { it.toString() to "${it}초" },
            selected = settings.doubleTapSeekSeconds.toString(),
            onSelect = { v -> onUpdate { it.copy(doubleTapSeekSeconds = v.toIntOrNull() ?: 10) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.LONG_PRESS_SPEED -> SingleChoiceDialog(
            title = "길게 누르기 배속",
            options = listOf("1.25", "1.5", "2.0", "2.5", "3.0").map { it to "${it}x" },
            selected = settings.longPressSpeed.toString(),
            onSelect = { v -> onUpdate { it.copy(longPressSpeed = v.toFloatOrNull() ?: 2.0f) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_ENCODING -> SingleChoiceDialog(
            title = "기본 자막 인코딩",
            options = listOf("MS949" to "CP949 / EUC-KR (한국어)", "UTF-8" to "UTF-8", "UTF-16LE" to "UTF-16LE", "Shift_JIS" to "Shift_JIS (일본어)"),
            selected = settings.fallbackEncoding,
            onSelect = { v -> onUpdate { it.copy(fallbackEncoding = v) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.AUDIO_LANGUAGE -> SingleChoiceDialog(
            title = stringResource(R.string.audio_language),
            options = languageOptions,
            selected = settings.audioLanguage,
            onSelect = { value -> onUpdate { it.copy(audioLanguage = value) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_LANGUAGE -> SingleChoiceDialog(
            title = stringResource(R.string.subtitle_language),
            options = languageOptions,
            selected = settings.subtitleLanguage,
            onSelect = { value -> onUpdate { it.copy(subtitleLanguage = value) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SMI_CLASS -> SingleChoiceDialog(
            title = "기본 SMI 언어 클래스",
            options = listOf("KRCC" to "KRCC (한국어)", "ENCC" to "ENCC (영어)", "JPCC" to "JPCC (일본어)"),
            selected = settings.preferredSmiClass,
            onSelect = { v -> onUpdate { it.copy(preferredSmiClass = v) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_COLOR -> SingleChoiceDialog(
            title = stringResource(R.string.subtitle_color),
            options = colors.map { it.first.toString() to it.second },
            selected = settings.subtitleColor.toString(),
            onSelect = { value -> onUpdate { it.copy(subtitleColor = value.toInt()) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_FONT_SIZE -> SingleChoiceDialog(
            title = "자막 상대 크기 (작을수록 큼)",
            options = listOf(12 to "매우 크게 (12)", 14 to "크게 (14)", 16 to "보통 (16)", 19 to "작게 (19)", 22 to "매우 작게 (22)")
                .map { it.first.toString() to it.second },
            selected = settings.subtitleRelFontSize.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleRelFontSize = v.toIntOrNull() ?: 16) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_OUTLINE -> SingleChoiceDialog(
            title = "외곽선 두께",
            options = listOf(0, 2, 4, 6, 8).map { it.toString() to "$it" },
            selected = settings.subtitleOutlineThickness.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleOutlineThickness = v.toIntOrNull() ?: 4) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.SUB_BG_OPACITY -> SingleChoiceDialog(
            title = "배경 박스 불투명도",
            options = listOf(0 to "투명 (0)", 64 to "약하게 (64)", 128 to "반투명 (128)", 192 to "진하게 (192)", 255 to "불투명 (255)")
                .map { it.first.toString() to it.second },
            selected = settings.subtitleBackgroundOpacity.toString(),
            onSelect = { v -> onUpdate { it.copy(subtitleBackgroundOpacity = v.toIntOrNull() ?: 0) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.RESUME_MODE -> SingleChoiceDialog(
            title = "이어서 보기 동작",
            options = ResumeMode.entries.map { it.name to it.label },
            selected = settings.resumeMode.name,
            onSelect = { v ->
                val mode = ResumeMode.entries.firstOrNull { it.name == v } ?: ResumeMode.ASK
                onUpdate { it.copy(resumeMode = mode) }
            },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.END_BEHAVIOR -> SingleChoiceDialog(
            title = "재생 완료 시 동작",
            options = EndBehavior.entries.map { it.name to it.label },
            selected = settings.endBehavior.name,
            onSelect = { v ->
                val mode = EndBehavior.entries.firstOrNull { it.name == v } ?: EndBehavior.CLOSE
                onUpdate { it.copy(endBehavior = mode) }
            },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.ASPECT_MODE -> SingleChoiceDialog(
            title = "기본 화면비",
            options = AspectMode.entries.map { it.name to it.label },
            selected = settings.defaultAspectMode,
            onSelect = { v -> onUpdate { it.copy(defaultAspectMode = v) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.AUTO_HIDE_SEC -> SingleChoiceDialog(
            title = "컨트롤 자동 숨김",
            options = listOf(2, 3, 5, 8).map { it.toString() to "${it}초" },
            selected = settings.overlayAutoHideSeconds.toString(),
            onSelect = { v -> onUpdate { it.copy(overlayAutoHideSeconds = v.toIntOrNull() ?: 3) } },
            onDismiss = { choiceDialog = null }
        )

        ActiveChoiceDialog.NETWORK_CACHING -> SingleChoiceDialog(
            title = "네트워크 캐싱",
            options = listOf(500, 1000, 1500, 3000, 5000).map { it.toString() to "${it}ms" },
            selected = settings.networkCachingMs.toString(),
            onSelect = { v -> onUpdate { it.copy(networkCachingMs = v.toIntOrNull() ?: 1500) } },
            onDismiss = { choiceDialog = null }
        )

        null -> Unit
    }

    when (textDialog) {
        ActiveTextDialog.USER_AGENT -> TextInputDialog(
            title = "HTTP User-Agent",
            initialValue = settings.userAgent,
            placeholder = "비워두면 기본값 사용",
            onSave = { v -> onUpdate { it.copy(userAgent = v.trim()) } },
            onDismiss = { textDialog = null }
        )

        ActiveTextDialog.EXTRA_VLC_OPTIONS -> TextInputDialog(
            title = "추가 libVLC 옵션",
            initialValue = settings.extraLibVlcOptions,
            placeholder = "예: --rtsp-tcp",
            onSave = { v -> onUpdate { it.copy(extraLibVlcOptions = v.trim()) } },
            onDismiss = { textDialog = null }
        )

        null -> Unit
    }

    codecReportText?.let { report ->
        AlertDialog(
            onDismissRequest = { codecReportText = null },
            title = { Text(stringResource(R.string.codec_inspector_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = report,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("JJPlayer Codec Report", report))
                        Toast.makeText(context, R.string.copied_toast, Toast.LENGTH_SHORT).show()
                    }) {
                        Text(stringResource(R.string.copy_report))
                    }
                    TextButton(onClick = { codecReportText = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }

    crashLogText?.let { logContent ->
        val hasLog = logContent.isNotBlank()
        AlertDialog(
            onDismissRequest = { crashLogText = null },
            title = { Text(stringResource(R.string.crash_log_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (hasLog) logContent else stringResource(R.string.crash_log_empty),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasLog) {
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("JJPlayer Crash Log", logContent))
                            Toast.makeText(context, R.string.crash_log_copied_toast, Toast.LENGTH_SHORT).show()
                        }) {
                            Text(stringResource(R.string.copy_report))
                        }
                        TextButton(onClick = { exportCrashLogLauncher.launch("jj-player-crash.log") }) {
                            Text(stringResource(R.string.export_log))
                        }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    CrashLogger.clearCrashLog(CrashLogger.logFile(context))
                                }
                                crashLogText = ""
                                Toast.makeText(context, R.string.crash_log_cleared_toast, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text(stringResource(R.string.delete))
                        }
                    }
                    TextButton(onClick = { crashLogText = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("재생 기록 전체 삭제") },
            text = { Text("저장된 이어보기 위치와 파일별 설정이 모두 삭제됩니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearHistory = false
                    onClearHistory()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("설정 초기화") },
            text = { Text("모든 앱 설정을 기본값으로 되돌릴까요?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onResetDefaults()
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun seekPreviewModeLabel(mode: SeekPreviewMode): String = stringResource(
    when (mode) {
        SeekPreviewMode.THUMBNAIL -> R.string.seek_preview_thumbnail
        SeekPreviewMode.REAL_TIME -> R.string.seek_preview_real_time
    }
)

@Composable
private fun dav1dThreadLabel(count: Int): String = if (count == 0) {
    stringResource(R.string.dav1d_threads_auto)
} else {
    stringResource(R.string.dav1d_threads_count, count)
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SwitchSettingRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    summary: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SingleChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    val marker = if (value == selected) "● " else "○ "
                    TextButton(
                        onClick = {
                            onSelect(value)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = "$marker$label", modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(value)
                onDismiss()
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
