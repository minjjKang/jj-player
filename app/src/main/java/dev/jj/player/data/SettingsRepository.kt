package dev.jj.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "jj_player_settings")

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        decode(prefs[SETTINGS_JSON_KEY])
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val updated = transform(decode(prefs[SETTINGS_JSON_KEY])).sanitized()
            prefs[SETTINGS_JSON_KEY] = json.encodeToString(updated)
        }
    }

    suspend fun resetToDefaults() {
        dataStore.edit { prefs ->
            prefs[SETTINGS_JSON_KEY] = json.encodeToString(AppSettings())
        }
    }

    suspend fun exportJson(): String {
        return prettyJson.encodeToString(current().sanitized())
    }

    suspend fun importJson(rawJson: String): Result<AppSettings> {
        return runCatching {
            val parsed = json.decodeFromString<AppSettings>(rawJson).sanitized()
            dataStore.edit { prefs ->
                prefs[SETTINGS_JSON_KEY] = json.encodeToString(parsed)
            }
            parsed
        }
    }

    private fun decode(raw: String?): AppSettings {
        if (raw.isNullOrBlank()) return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw).sanitized() }
            .getOrElse { AppSettings() }
    }

    companion object {
        private val SETTINGS_JSON_KEY = stringPreferencesKey("settings_json")

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val prettyJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext.settingsDataStore)
                    .also { instance = it }
            }
        }
    }
}
