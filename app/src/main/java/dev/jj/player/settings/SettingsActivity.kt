package dev.jj.player.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jj.player.R
import dev.jj.player.data.AppDatabase
import dev.jj.player.data.AppSettings
import dev.jj.player.data.MediaStateRepository
import dev.jj.player.data.SettingsRepository
import dev.jj.player.ui.theme.JJPlayerTheme
import dev.jj.player.ui.theme.JJSystemBars
import dev.jj.player.ui.theme.applyJJSystemBars
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var mediaRepo: MediaStateRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyJJSystemBars()
        settingsRepo = SettingsRepository.getInstance(this)
        mediaRepo = MediaStateRepository(AppDatabase.getInstance(this).mediaStateDao())

        setContent {
            val settings = settingsRepo.settings
                .collectAsStateWithLifecycle(initialValue = AppSettings())
                .value
            val scope = rememberCoroutineScope()

            JJPlayerTheme(themeMode = settings.appTheme) {
                JJSystemBars(this@SettingsActivity)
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
