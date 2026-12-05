package dev.jj.player.settings

import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.jj.player.R
import dev.jj.player.data.AppSettings
import dev.jj.player.diagnostics.CrashLogger
import dev.jj.player.player.engine.DeviceCodecInspector
import dev.jj.player.subtitle.SubtitleFont
import dev.jj.player.ui.theme.JJHorizontalDivider
import dev.jj.player.ui.theme.JJTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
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
    val colors = JJTheme.colors
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val categoryListScrollState = rememberScrollState()
    var navState by rememberSaveable(stateSaver = SettingsNavigationState.Saver) {
        mutableStateOf(SettingsNavigationState())
    }
    var choiceDialog by rememberSaveable { mutableStateOf<ActiveChoiceDialog?>(null) }
    var textDialog by rememberSaveable { mutableStateOf<ActiveTextDialog?>(null) }
    var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var codecReportText by remember { mutableStateOf<String?>(null) }
    var crashLogText by remember { mutableStateOf<String?>(null) }
    var hasStoragePermission by remember { mutableStateOf(hasAllFilesPermission()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStoragePermission = hasAllFilesPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    val detailContent: @Composable (SettingsCategory) -> Unit = { category ->
        val onChoice: (ActiveChoiceDialog) -> Unit = { choiceDialog = it }
        val onText: (ActiveTextDialog) -> Unit = { textDialog = it }
        when (category) {
            SettingsCategory.DECODER -> DecoderSettingsContent(settings, onUpdate, onChoice) {
                codecReportText = DeviceCodecInspector.formatReport(DeviceCodecInspector.inspect())
            }
            SettingsCategory.AUDIO -> AudioSettingsContent(settings, onUpdate, onChoice)
            SettingsCategory.GESTURE -> GestureSettingsContent(settings, onUpdate, onChoice)
            SettingsCategory.SUBTITLE -> SubtitleSettingsContent(settings, onUpdate, onChoice) {
                importFont.launch(arrayOf("*/*"))
            }
            SettingsCategory.PLAYBACK -> PlaybackSettingsContent(settings, onUpdate, onChoice)
            SettingsCategory.NETWORK -> NetworkSettingsContent(settings, onChoice, onText)
            SettingsCategory.ADVANCED -> AdvancedSettingsContent(
                settings = settings,
                hasStoragePermission = hasStoragePermission,
                onUpdate = onUpdate,
                onText = onText,
                onOpenCrashLog = {
                    scope.launch {
                        crashLogText = withContext(Dispatchers.IO) {
                            CrashLogger.readCrashLog(CrashLogger.logFile(context))
                        }
                    }
                },
                onOpenStoragePermission = onOpenStoragePermission,
                onExportSettings = { exportLauncher.launch("jj-player-settings.json") },
                onImportSettings = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                onRequestClearHistory = { confirmClearHistory = true },
                onRequestReset = { confirmReset = true }
            )
            SettingsCategory.ABOUT -> AboutSettingsContent()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availableWidthDp = maxWidth.value.toInt()
        val layoutMode = resolveSettingsLayoutMode(availableWidthDp)
        val showingSubPage = navState.isShowingSubPage(layoutMode)
        val handleBack: () -> Unit = {
            when (val result = navState.navigateBack(layoutMode)) {
                is SettingsBackResult.Handled -> navState = result.state
                SettingsBackResult.ExitSettings -> onBack()
            }
        }
        BackHandler(enabled = showingSubPage, onBack = handleBack)

        Scaffold(
            containerColor = colors.canvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = colors.canvas,
                            scrolledContainerColor = colors.canvas,
                            titleContentColor = colors.textPrimary,
                            navigationIconContentColor = colors.textPrimary
                        ),
                        title = {
                            val titleRes = if (showingSubPage) navState.selectedCategory.titleRes else R.string.settings_title
                            Text(stringResource(titleRes))
                        },
                        navigationIcon = {
                            IconButton(onClick = handleBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                        }
                    )
                    JJHorizontalDivider()
                }
            }
        ) { innerPadding ->
            val contentModifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
            val onSelectCategory: (SettingsCategory) -> Unit = { navState = navState.selectCategory(it) }
            when (layoutMode) {
                SettingsLayoutMode.TWO_PANE -> Row(modifier = contentModifier) {
                    SettingsCategoryList(
                        selectedCategory = navState.selectedCategory,
                        scrollState = categoryListScrollState,
                        showSelectionHighlight = true,
                        showTrailingChevron = false,
                        onSelectCategory = onSelectCategory,
                        modifier = Modifier.width(calculateNavigationPaneWidthDp(availableWidthDp).dp).fillMaxHeight()
                    )
                    VerticalDivider(thickness = 1.dp, color = colors.divider)
                    SettingsCategoryDetailPane(
                        category = navState.selectedCategory,
                        showHeader = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        content = detailContent
                    )
                }
                SettingsLayoutMode.SINGLE_PANE -> {
                    val endSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
                    AnimatedContent(
                        targetState = showingSubPage,
                        modifier = contentModifier,
                        transitionSpec = {
                            val direction = if (targetState) endSign else -endSign
                            (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { direction * it / 8 }) togetherWith
                                (fadeOut(tween(120)) + slideOutHorizontally(tween(220)) { -direction * it / 8 })
                        },
                        label = "Settings navigation"
                    ) { isDetail ->
                        if (isDetail) {
                            SettingsCategoryDetailPane(
                                category = navState.selectedCategory,
                                showHeader = false,
                                modifier = Modifier.fillMaxSize(),
                                content = detailContent
                            )
                        } else {
                            SettingsCategoryList(
                                selectedCategory = navState.selectedCategory,
                                scrollState = categoryListScrollState,
                                showSelectionHighlight = false,
                                showTrailingChevron = true,
                                onSelectCategory = onSelectCategory,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }

    SettingsDialogs(
        settings = settings,
        choiceDialog = choiceDialog,
        textDialog = textDialog,
        codecReportText = codecReportText,
        crashLogText = crashLogText,
        confirmClearHistory = confirmClearHistory,
        confirmReset = confirmReset,
        onUpdate = onUpdate,
        onDismissChoice = { choiceDialog = null },
        onDismissText = { textDialog = null },
        onDismissCodecReport = { codecReportText = null },
        onDismissCrashLog = { crashLogText = null },
        onExportCrashLog = { exportCrashLogLauncher.launch("jj-player-crash.log") },
        onDeleteCrashLog = {
            scope.launch {
                withContext(Dispatchers.IO) {
                    CrashLogger.clearCrashLog(CrashLogger.logFile(context))
                }
                crashLogText = ""
                Toast.makeText(context, R.string.crash_log_cleared_toast, Toast.LENGTH_SHORT).show()
            }
        },
        onDismissClearHistory = { confirmClearHistory = false },
        onDismissReset = { confirmReset = false },
        onClearHistory = onClearHistory,
        onResetDefaults = onResetDefaults
    )
}

@Composable
private fun SettingsCategoryList(
    selectedCategory: SettingsCategory,
    scrollState: ScrollState,
    showSelectionHighlight: Boolean,
    showTrailingChevron: Boolean,
    onSelectCategory: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .then(if (showSelectionHighlight) Modifier.selectableGroup() else Modifier)
            .verticalScroll(scrollState)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (category in SettingsCategory.entries) {
            CategoryNavigationItem(
                category = category,
                selected = category == selectedCategory,
                showSelectionHighlight = showSelectionHighlight,
                showTrailingChevron = showTrailingChevron,
                onClick = { onSelectCategory(category) }
            )
        }
    }
}

@Composable
private fun SettingsCategoryDetailPane(
    category: SettingsCategory,
    showHeader: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (SettingsCategory) -> Unit
) {
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        key(category) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                if (showHeader) CategoryDetailHeader(category)
                content(category)
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

private fun hasAllFilesPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
