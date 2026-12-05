package dev.jj.player.entry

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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jj.player.BuildConfig
import dev.jj.player.R
import dev.jj.player.data.AppDatabase
import dev.jj.player.data.AppSettings
import dev.jj.player.data.MediaStateEntity
import dev.jj.player.data.MediaStateRepository
import dev.jj.player.data.SettingsRepository
import dev.jj.player.player.engine.DeviceCodecInspector
import dev.jj.player.player.ui.PlayerActivity
import dev.jj.player.settings.SettingsActivity
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJAppEmblem
import dev.jj.player.ui.theme.JJCard
import dev.jj.player.ui.theme.JJErrorInfoBar
import dev.jj.player.ui.theme.JJHorizontalDivider
import dev.jj.player.ui.theme.JJPlayerTheme
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJSectionHeader
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJSystemBars
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.JJTheme
import dev.jj.player.ui.theme.applyJJSystemBars
import dev.jj.player.ui.theme.jjOutlinedTextFieldColors
import kotlinx.coroutines.launch
import java.util.Locale

class LauncherActivity : ComponentActivity() {

    private lateinit var repository: MediaStateRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyJJSystemBars()
        repository = MediaStateRepository(AppDatabase.getInstance(this).mediaStateDao())
        val settingsRepository = SettingsRepository.getInstance(this)

        setContent {
            val recentItems = repository.observeRecent()
                .collectAsStateWithLifecycle(initialValue = emptyList())
                .value
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val scope = rememberCoroutineScope()

            JJPlayerTheme(themeMode = settings.appTheme) {
                JJSystemBars(this@LauncherActivity)
                LauncherScreen(
                    recentItems = recentItems,
                    onOpenUri = ::launchPlayer,
                    onDeleteRecent = { mediaKey ->
                        scope.launch { repository.delete(mediaKey) }
                    },
                    onOpenSettings = {
                        startActivity(Intent(this@LauncherActivity, SettingsActivity::class.java))
                    },
                    onRequestAllFilesPermission = ::openAllFilesPermissionSettings
                )
            }
        }
    }

    private fun launchPlayer(uri: Uri, title: String? = null) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = uri
            if (!title.isNullOrBlank()) putExtra("title", title)
        }
        startActivity(intent)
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

private fun hasAllFilesPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}

@Composable
private fun LauncherScreen(
    recentItems: List<MediaStateEntity>,
    onOpenUri: (Uri, String?) -> Unit,
    onDeleteRecent: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onRequestAllFilesPermission: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = JJTheme.colors

    var hasStoragePermission by remember { mutableStateOf(hasAllFilesPermission()) }
    var streamUrl by remember { mutableStateOf("") }
    var codecReportText by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStoragePermission = hasAllFilesPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onOpenUri(uri, null)
        }
    }

    Scaffold(
        containerColor = colors.canvas,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { LauncherTopBar(onOpenSettings) }
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!hasStoragePermission) {
                    JJErrorInfoBar(
                        title = stringResource(R.string.storage_permission_title),
                        message = stringResource(R.string.storage_permission_denied),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        JJSecondaryButton(onClick = onRequestAllFilesPermission) {
                            Text(stringResource(R.string.storage_permission_grant_btn))
                        }
                    }
                }

                MediaHeroCard(
                    streamUrl = streamUrl,
                    onUrlChange = { streamUrl = it },
                    onOpenFile = { openDocumentLauncher.launch(arrayOf("video/*")) },
                    onPlayStream = {
                        val parsed = runCatching { Uri.parse(streamUrl.trim()) }.getOrNull()
                        if (parsed == null || parsed.scheme.isNullOrBlank()) {
                            Toast.makeText(context, R.string.invalid_url_toast, Toast.LENGTH_SHORT).show()
                        } else {
                            onOpenUri(parsed, null)
                        }
                    }
                )

                RecentPlaybackCard(recentItems, onOpenUri, onDeleteRecent)

                JJCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        JJSectionHeader(stringResource(R.string.diagnostics_title))
                        if (hasStoragePermission) {
                            Text(
                                text = "${stringResource(R.string.storage_permission_title)} · ${stringResource(R.string.storage_permission_granted)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = stringResource(R.string.device_info_caption, Build.MANUFACTURER, Build.MODEL, Build.VERSION.SDK_INT),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        JJSecondaryButton(
                            onClick = { codecReportText = DeviceCodecInspector.formatReport(DeviceCodecInspector.inspect()) }
                        ) {
                            Text(stringResource(R.string.codec_inspector_btn))
                        }
                    }
                }
            }
        }
    }

    codecReportText?.let { report ->
        JJAlertDialog(
            onDismissRequest = { codecReportText = null },
            title = { Text(stringResource(R.string.codec_inspector_dialog_title)) },
            text = {
                Text(text = report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            },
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
                JJPrimaryButton(onClick = { codecReportText = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun LauncherTopBar(onOpenSettings: () -> Unit) {
    val colors = JJTheme.colors
    Column(Modifier.fillMaxWidth().background(colors.canvas)) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            JJAppEmblem(26.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(
                stringResource(R.string.app_version_caption, BuildConfig.VERSION_NAME),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall.merge(JJTabularStyle),
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title), tint = colors.textPrimary)
            }
        }
        JJHorizontalDivider()
    }
}

@Composable
private fun MediaHeroCard(
    streamUrl: String,
    onUrlChange: (String) -> Unit,
    onOpenFile: () -> Unit,
    onPlayStream: () -> Unit
) {
    val colors = JJTheme.colors
    JJCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            JJAppEmblem(52.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            Text(
                text = stringResource(R.string.welcome_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
            JJPrimaryButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.open_file))
            }
            JJHorizontalDivider(Modifier.padding(vertical = 4.dp))
            JJSectionHeader(stringResource(R.string.stream_section_label), modifier = Modifier.align(Alignment.Start))
            OutlinedTextField(
                value = streamUrl,
                onValueChange = onUrlChange,
                label = { Text(stringResource(R.string.stream_url_label)) },
                placeholder = { Text(stringResource(R.string.stream_url_placeholder)) },
                singleLine = true,
                shape = JJShapes.small,
                colors = jjOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            JJSecondaryButton(onClick = onPlayStream, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.play_stream))
            }
        }
    }
}

@Composable
private fun RecentPlaybackCard(
    items: List<MediaStateEntity>,
    onOpenUri: (Uri, String?) -> Unit,
    onDelete: (String) -> Unit
) {
    val colors = JJTheme.colors
    JJCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                JJSectionHeader(stringResource(R.string.recent_playback_title))
                Text(
                    stringResource(R.string.recent_items_count, items.size),
                    style = MaterialTheme.typography.bodySmall.merge(JJTabularStyle),
                    color = colors.textSecondary
                )
            }
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.recent_playback_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
            items.forEachIndexed { index, item ->
                if (index > 0) JJHorizontalDivider()
                RecentPlaybackRow(
                    item = item,
                    onOpen = {
                        val uri = runCatching { Uri.parse(item.uriString) }.getOrNull()
                        if (uri != null) onOpenUri(uri, item.title)
                    },
                    onDelete = { onDelete(item.mediaKey) }
                )
            }
        }
    }
}

@Composable
private fun RecentPlaybackRow(item: MediaStateEntity, onOpen: () -> Unit, onDelete: () -> Unit) {
    val colors = JJTheme.colors
    val progress = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).clip(JJShapes.small).clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(30.dp).background(colors.accentSubtle, JJShapes.small),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.textPrimary)
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                        .background(colors.trackBg).progressSemantics(progress)
                ) {
                    Box(Modifier.fillMaxWidth(progress).height(4.dp).background(colors.accent, CircleShape))
                }
                Text(
                    text = "${formatLauncherDuration(item.positionMs)} / ${formatLauncherDuration(item.durationMs)} · ${item.decoderMode}",
                    style = MaterialTheme.typography.bodySmall.merge(JJTabularStyle),
                    color = colors.textSecondary
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = colors.textTertiary)
        }
    }
}

private fun formatLauncherDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
