package dev.jj.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "jj_player_settings")

class SettingsRepository private constructor(
    store: () -> DataStore<Preferences>,
    private val snapshot: android.content.SharedPreferences?,
    private val hasSavedSettings: () -> Boolean
) {
    constructor(dataStore: DataStore<Preferences>) : this({ dataStore }, null, { true })

    private val dataStore by lazy(store)

    // Keep one flow identity across recompositions and do snapshot/JSON work off the UI thread.
    val settings: Flow<AppSettings> by lazy {
        flow { emitAll(dataStore.data) }.map { prefs ->
            cache(prefs)
            decode(prefs[SETTINGS_JSON_KEY])
        }.flowOn(Dispatchers.IO)
    }

    suspend fun startupSettings(): AppSettings {
        snapshot?.getString("settings", null)?.let { return decode(it) }
        // A pre-snapshot installation may already have settings that affect decoder selection.
        return if (hasSavedSettings()) current() else AppSettings()
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        save { transform(decode(it)).sanitized() }
    }

    suspend fun resetToDefaults() {
        save { AppSettings() }
    }

    suspend fun exportJson(): String {
        return prettyJson.encodeToString(current().sanitized())
    }

    suspend fun importJson(rawJson: String): Result<AppSettings> {
        return runCatching {
            val parsed = json.decodeFromString<AppSettings>(rawJson).sanitized()
            save { parsed }
            parsed
        }
    }

    private suspend fun save(build: (String?) -> AppSettings) {
        dataStore.edit { prefs ->
            prefs[SETTINGS_JSON_KEY] = json.encodeToString(build(prefs[SETTINGS_JSON_KEY]))
        }.also(::cache)
    }

    private fun cache(prefs: Preferences) {
        val raw = prefs[SETTINGS_JSON_KEY] ?: "{}"
        if (snapshot?.getString("settings", null) != raw) snapshot?.edit()?.putString("settings", raw)?.apply()
    }

    private fun decode(raw: String?): AppSettings {
        if (raw.isNullOrBlank() || raw == "{}") return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw).sanitized() }
            .getOrElse { AppSettings() }
    }

    companion object {
        private val SETTINGS_JSON_KEY = stringPreferencesKey("settings_json")

        private val json by lazy {
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
        }

        private val prettyJson by lazy {
            Json(json) { prettyPrint = true }
        }

        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                val app = context.applicationContext
                instance ?: SettingsRepository(
                    { app.settingsDataStore },
                    app.getSharedPreferences("playback_snapshot", Context.MODE_PRIVATE),
                    { app.preferencesDataStoreFile("jj_player_settings").exists() }
                ).also { instance = it }
            }
        }
    }
}
