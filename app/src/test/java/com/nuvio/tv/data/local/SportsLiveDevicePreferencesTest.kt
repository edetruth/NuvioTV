package com.nuvio.tv.data.local

import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewSetting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** #1364: the main card preview setting and the sound hint's count live on this TV, not in a profile. */
class SportsLiveDevicePreferencesTest {

    @Test
    fun `the main card preview defaults to With sound`() = runTest {
        assertEquals(MainCardPreviewSetting.WITH_SOUND, SportsLiveDevicePreferences(TestPreferencesStore()).mainCardPreview.first())
    }

    @Test
    fun `each chosen value is stored and read back`() = runTest {
        val prefs = SportsLiveDevicePreferences(TestPreferencesStore())
        for (setting in MainCardPreviewSetting.values()) {
            prefs.setMainCardPreview(setting)
            assertEquals(setting, prefs.mainCardPreview.first())
        }
    }

    @Test
    fun `a new reader of the same store sees the stored value`() = runTest {
        val store = TestPreferencesStore()
        SportsLiveDevicePreferences(store).setMainCardPreview(MainCardPreviewSetting.OFF)
        assertEquals(MainCardPreviewSetting.OFF, SportsLiveDevicePreferences(store).mainCardPreview.first())
    }

    @Test
    fun `the sound hint count starts at zero and counts each noted open`() = runTest {
        val prefs = SportsLiveDevicePreferences(TestPreferencesStore())
        assertEquals(0, prefs.mainCardHintOpens.first())
        prefs.noteMainCardHintOpen()
        prefs.noteMainCardHintOpen()
        assertEquals(2, prefs.mainCardHintOpens.first())
    }
}
