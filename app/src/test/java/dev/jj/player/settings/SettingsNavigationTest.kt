package dev.jj.player.settings

import androidx.compose.runtime.saveable.SaverScope
import dev.jj.player.settings.SettingsLayoutMode.SINGLE_PANE
import dev.jj.player.settings.SettingsLayoutMode.TWO_PANE
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsNavigationTest {
    @Test
    fun `settings split at 600 dp`() {
        for (width in listOf(0, 360, 599)) {
            assertEquals("Width $width", SINGLE_PANE, resolveSettingsLayoutMode(width))
        }
        for (width in listOf(600, 840, 1280)) {
            assertEquals("Width $width", TWO_PANE, resolveSettingsLayoutMode(width))
        }
    }

    @Test
    fun `navigation width is proportional within its clamps`() {
        assertEquals(220, calculateNavigationPaneWidthDp(600))
        assertEquals(285, calculateNavigationPaneWidthDp(840))
        assertEquals(320, calculateNavigationPaneWidthDp(1200))
    }

    @Test
    fun `single pane back closes detail before exiting and keeps the selection`() {
        val list = SettingsNavigationState()
        assertPanes(list, SINGLE_PANE, listVisible = true, detailVisible = false)

        val detail = list.selectCategory(SettingsCategory.AUDIO)
        assertEquals(SettingsCategory.AUDIO, detail.selectedCategory)
        assertPanes(detail, SINGLE_PANE, listVisible = false, detailVisible = true)

        val returned = (detail.navigateBack(SINGLE_PANE) as SettingsBackResult.Handled).state
        assertEquals(SettingsCategory.AUDIO, returned.selectedCategory)
        assertPanes(returned, SINGLE_PANE, listVisible = true, detailVisible = false)
        assertEquals(SettingsBackResult.ExitSettings, returned.navigateBack(SINGLE_PANE))
    }

    @Test
    fun `two pane shows both panes and back exits even after selecting a category`() {
        val initial = SettingsNavigationState()
        assertEquals(SettingsCategory.DECODER, initial.selectedCategory)
        assertPanes(initial, TWO_PANE, listVisible = true, detailVisible = true)
        assertEquals(SettingsBackResult.ExitSettings, initial.navigateBack(TWO_PANE))

        val selected = initial.selectCategory(SettingsCategory.ADVANCED)
        assertEquals(SettingsCategory.ADVANCED, selected.selectedCategory)
        assertPanes(selected, TWO_PANE, listVisible = true, detailVisible = true)
        assertEquals(SettingsBackResult.ExitSettings, selected.navigateBack(TWO_PANE))
    }

    @Test
    fun `widening the list and narrowing again returns to the list`() {
        val state = SettingsNavigationState()
        assertPanes(state, resolveSettingsLayoutMode(599), listVisible = true, detailVisible = false)
        assertPanes(state, resolveSettingsLayoutMode(600), listVisible = true, detailVisible = true)
        assertPanes(state, resolveSettingsLayoutMode(599), listVisible = true, detailVisible = false)
    }

    @Test
    fun `widening a sub-page and narrowing again returns to the selected sub-page`() {
        val state = SettingsNavigationState().selectCategory(SettingsCategory.SUBTITLE)
        assertPanes(state, resolveSettingsLayoutMode(360), listVisible = false, detailVisible = true)
        assertPanes(state, resolveSettingsLayoutMode(840), listVisible = true, detailVisible = true)
        assertPanes(state, resolveSettingsLayoutMode(360), listVisible = false, detailVisible = true)
        assertEquals(SettingsCategory.SUBTITLE, state.selectedCategory)
    }

    @Test
    fun `narrowing after a split pane selection opens that sub-page`() {
        val wide = resolveSettingsLayoutMode(840)
        val narrow = resolveSettingsLayoutMode(360)
        val selected = SettingsNavigationState().selectCategory(SettingsCategory.NETWORK)
        assertPanes(selected, wide, listVisible = true, detailVisible = true)
        assertPanes(selected, narrow, listVisible = false, detailVisible = true)
        assertEquals(SettingsCategory.NETWORK, selected.selectedCategory)

        val returned = (selected.navigateBack(narrow) as SettingsBackResult.Handled).state
        assertPanes(returned, narrow, listVisible = true, detailVisible = false)
        assertEquals(SettingsCategory.NETWORK, returned.selectedCategory)
    }

    @Test
    fun `saved navigation restores both the category and the compact page`() {
        val saver = SettingsNavigationState.Saver
        val scope = SaverScope { it is String || it is Boolean }
        for (category in SettingsCategory.entries) {
            for (detailOpen in listOf(false, true)) {
                val state = SettingsNavigationState(category, detailOpen)
                val saved = with(saver) { requireNotNull(scope.save(state)) }
                assertEquals(state, saver.restore(saved))
                assertEquals(state, SettingsNavigationState.fromSaved(category.name, detailOpen))
            }
        }
    }

    @Test
    fun `restoring a malformed list keeps valid fields and defaults missing or invalid ones`() {
        val saver = SettingsNavigationState.Saver
        val audio = SettingsNavigationState(SettingsCategory.AUDIO)
        assertEquals(SettingsNavigationState(), saver.restore(emptyList<Any>()))
        assertEquals(audio, saver.restore(listOf("AUDIO")))
        assertEquals(audio, saver.restore(listOf("AUDIO", "true")))
        assertEquals(SettingsNavigationState(SettingsCategory.DECODER, true), saver.restore(listOf(7, true)))
    }

    @Test
    fun `missing or unknown saved category falls back to decoder without closing detail`() {
        for (categoryName in listOf(null, "REMOVED_CATEGORY")) {
            val restored = SettingsNavigationState.fromSaved(categoryName, isDetailOpen = true)
            assertEquals(SettingsCategory.DECODER, restored.selectedCategory)
            assertPanes(restored, SINGLE_PANE, listVisible = false, detailVisible = true)
        }
    }

    @Test
    fun `categories appear in the expected order`() {
        assertEquals(
            listOf(
                SettingsCategory.DECODER,
                SettingsCategory.AUDIO,
                SettingsCategory.GESTURE,
                SettingsCategory.SUBTITLE,
                SettingsCategory.PLAYBACK,
                SettingsCategory.NETWORK,
                SettingsCategory.ADVANCED,
                SettingsCategory.ABOUT
            ),
            SettingsCategory.entries.toList()
        )
    }

    private fun assertPanes(
        state: SettingsNavigationState,
        mode: SettingsLayoutMode,
        listVisible: Boolean,
        detailVisible: Boolean
    ) {
        assertEquals("Category list visibility in $mode", listVisible, state.showsCategoryList(mode))
        assertEquals("Detail visibility in $mode", detailVisible, state.showsDetailPane(mode))
        assertEquals("Sub-page visibility in $mode", detailVisible && !listVisible, state.isShowingSubPage(mode))
    }
}
