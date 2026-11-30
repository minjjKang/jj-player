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
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jj.player.BuildConfig
import dev.jj.player.R
import dev.jj.player.data.AppDatabase
import dev.jj.player.data.MediaStateEntity
import dev.jj.player.data.MediaStateRepository
import dev.jj.player.player.engine.DeviceCodecInspector
import dev.jj.player.player.ui.PlayerActivity
import dev.jj.player.settings.SettingsActivity
import kotlinx.coroutines.launch
import java.util.Locale

class LauncherActivity : ComponentActivity() {

    private lateinit var repository: MediaStateRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository = MediaStateRepository(AppDatabase.getInstance(this).mediaStateDao())

        setContent {
            val recentItems = repository.observeRecent()
                .collectAsStateWithLifecycle(initialValue = emptyList())
                .value
            val scope = rememberCoroutineScope()

            MaterialTheme(colorScheme = darkColorScheme()) {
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

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.poc_header),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} | ${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.settings_title)
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.storage_permission_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (hasStoragePermission) {
                            stringResource(R.string.storage_permission_granted)
                        } else {
                            stringResource(R.string.storage_permission_denied)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (hasStoragePermission) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    if (!hasStoragePermission) {
                        Button(onClick = onRequestAllFilesPermission) {
                            Text(stringResource(R.string.storage_permission_grant_btn))
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.open_media_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Button(
                        onClick = { openDocumentLauncher.launch(arrayOf("video/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.open_file_picker))
                    }
                    OutlinedTextField(
                        value = streamUrl,
                        onValueChange = { streamUrl = it },
                        label = { Text(stringResource(R.string.stream_url_label)) },
                        placeholder = { Text(stringResource(R.string.stream_url_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            val trimmed = streamUrl.trim()
                            val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
                            if (parsed == null || parsed.scheme.isNullOrBlank()) {
                                Toast.makeText(context, R.string.invalid_url_toast, Toast.LENGTH_SHORT).show()
                            } else {
                                onOpenUri(parsed, null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.play_stream))
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.recent_playback_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (recentItems.isEmpty()) {
                        Text(
                            text = stringResource(R.string.recent_playback_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        recentItems.forEachIndexed { idx, item ->
                            if (idx > 0) HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val uri = runCatching { Uri.parse(item.uriString) }.getOrNull()
                                        if (uri != null) onOpenUri(uri, item.title)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = item.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    val progress = if (item.durationMs > 0L) {
                                        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = "${formatLauncherDuration(item.positionMs)} / ${formatLauncherDuration(item.durationMs)} · ${item.decoderMode}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteRecent(item.mediaKey) }) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.delete)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.diagnostics_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedButton(
                        onClick = {
                            codecReportText = DeviceCodecInspector.formatReport(DeviceCodecInspector.inspect())
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.codec_inspector_btn))
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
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
