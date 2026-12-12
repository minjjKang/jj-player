package dev.jj.player.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.gesture.SwipeSeekRatio
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsRepositoryTest {

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            return mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
        }
    }

    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        repo = SettingsRepository(InMemoryPreferencesDataStore())
    }

    @Test
    fun `reuses the settings flow while retaining fresh values`() = runBlocking {
        val observed = repo.settings
        repo.update { it.copy(keepScreenOn = false) }
        assertSame(observed, repo.settings)
        assertFalse(repo.current().keepScreenOn)
    }

    @Test
    fun `updates, clamps out-of-range fields, exports, and imports JSON`() = runBlocking {
        assertEquals(AppThemeMode.DARK, repo.current().appTheme)
        repo.update {
            it.copy(
                defaultDecoderMode = DecoderMode.HW_PLUS.name,
                maxBoostPercent = 250,
                doubleTapSeekSeconds = 15,
                resumeMode = ResumeMode.ALWAYS,
                appTheme = AppThemeMode.LIGHT,
                userAgent = "JJPlayerTest/1.0"
            )
        }

        val current = repo.current()
        assertEquals(DecoderMode.HW_PLUS.name, current.defaultDecoderMode)
        assertEquals(200, current.maxBoostPercent)
        assertEquals(15, current.doubleTapSeekSeconds)
        assertEquals(ResumeMode.ALWAYS, current.resumeMode)
        assertEquals(AppThemeMode.LIGHT, current.appTheme)

        val gestureCfg = current.toGestureConfig()
        assertEquals(15_000L, gestureCfg.doubleTapSeekMs)
        assertEquals(2.0f, gestureCfg.maxBoostLevel, 0.001f)

        val exported = repo.exportJson()
        repo.resetToDefaults()
        assertEquals(ResumeMode.ASK, repo.current().resumeMode)
        assertEquals(AppThemeMode.DARK, repo.current().appTheme)
        assertEquals(false, repo.current().pipPromptAnswered)
        assertEquals(false, repo.current().autoEnterPip)
        assertEquals(listOf("FIT", "FILL", "STRETCH"), AspectMode.entries.map { it.name })
        assertEquals("비율 유지", AspectMode.FIT.label)

        repo.update { it.copy(appTheme = AppThemeMode.SYSTEM) }
        // Old JSON missing newer fields or containing removed AspectMode values still decodes safely
        val legacyImport = repo.importJson(
            """{"defaultAspectMode":"RATIO_16_9","seekRangeSeconds":180,"userAgent":"LegacyUA","localSeekPreview":false,"deblockingLevel":3,"extraLibVlcOptions":"--verbose","videoOutputMode":"OPENGL","defaultDecoderMode":"HW_DECODE_ONLY"}"""
        )
        assertTrue(legacyImport.isSuccess)
        assertEquals(DecoderMode.HW_PLUS.name, repo.current().defaultDecoderMode)
        assertEquals(AspectMode.FIT.name, repo.current().defaultAspectMode)
        assertFalse(repo.exportJson().contains("seekRangeSeconds"))
        assertEquals("LegacyUA", repo.current().userAgent)
        assertEquals(false, repo.current().pipPromptAnswered)
        assertEquals(AppThemeMode.DARK, repo.current().appTheme)

        val imported = repo.importJson(exported)
        assertTrue(imported.isSuccess)
        assertEquals("JJPlayerTest/1.0", repo.current().userAgent)
        assertEquals(ResumeMode.ALWAYS, repo.current().resumeMode)
        assertEquals(AppThemeMode.LIGHT, repo.current().appTheme)
    }

    @Test
    fun `persists swipe seek ratio and defaults to one to one for legacy settings`() = runBlocking {
        repo.update { it.copy(swipeSeekRatio = SwipeSeekRatio.ONE_TO_FOUR) }
        val exported = repo.exportJson()
        assertEquals(SwipeSeekRatio.ONE_TO_FOUR, repo.current().toGestureConfig().swipeSeekRatio)

        repo.resetToDefaults()
        assertEquals(SwipeSeekRatio.ONE_TO_ONE, repo.current().swipeSeekRatio)
        assertTrue(repo.importJson(exported).isSuccess)
        assertEquals(SwipeSeekRatio.ONE_TO_FOUR, repo.current().swipeSeekRatio)

        assertTrue(repo.importJson("""{"doubleTapSeekSeconds":20}""").isSuccess)
        assertEquals(SwipeSeekRatio.ONE_TO_ONE, repo.current().swipeSeekRatio)
        assertEquals(20, repo.current().doubleTapSeekSeconds)
    }

    @Test
    fun `imports backups with retired preview modes and retains their other settings`() = runBlocking {
        for (mode in listOf("THUMBNAIL", "REAL_TIME")) {
            val imported = repo.importJson("""{"seekPreviewMode":"$mode","doubleTapSeekSeconds":20}""")
            assertTrue(imported.isSuccess)
            assertEquals(20, repo.current().doubleTapSeekSeconds)
            assertFalse(repo.exportJson().contains("seekPreviewMode"))
        }
    }

    @Test
    fun `rejects invalid JSON without overwriting existing settings`() = runBlocking {
        repo.update { it.copy(doubleTapSeekSeconds = 20) }
        val res = repo.importJson("{ not valid json")
        assertTrue(res.isFailure)
        assertEquals(20, repo.current().doubleTapSeekSeconds)
    }
}
