package dev.jj.player.settings

import android.os.Bundle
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
import dev.jj.player.media.openAllFilesPermissionSettings
import dev.jj.player.ui.theme.JJPlayerTheme
import dev.jj.player.ui.theme.JJSystemBars
import dev.jj.player.ui.theme.applyJJSystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : ComponentActivity() {

    private lateinit var settingsRepo: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyJJSystemBars()
        settingsRepo = SettingsRepository.getInstance(this)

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
                            withContext(Dispatchers.IO) {
                                MediaStateRepository(AppDatabase.getInstance(applicationContext).mediaStateDao()).deleteAll()
                            }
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
}
