package com.nuvio.tv.ui.screens.sportslive.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #714 M4-C: what Matchday's main card plays (spec-first cases 9, 10 and 13 on the issue). */
class MainCardPreviewTest {

    private fun play(
        setting: MainCardPreviewSetting? = MainCardPreviewSetting.WITH_SOUND,
        dataSaver: Boolean? = false,
        lowClassBox: Boolean = false,
        screenReader: Boolean = false,
        testMute: Boolean = false
    ) = mainCardPreviewPlay(setting, dataSaver, lowClassBox, screenReader, testMute)

    @Test
    fun `case 10 each setting value plays as chosen`() {
        assertEquals(MainCardPreviewPlay.SOUND, play(MainCardPreviewSetting.WITH_SOUND))
        assertEquals(MainCardPreviewPlay.MUTED, play(MainCardPreviewSetting.MUTED))
        assertEquals(MainCardPreviewPlay.POSTER, play(MainCardPreviewSetting.OFF))
    }

    @Test
    fun `case 10 a screen reader turns With sound into Muted`() {
        assertEquals(MainCardPreviewPlay.MUTED, play(screenReader = true))
        assertEquals(MainCardPreviewPlay.POSTER, play(MainCardPreviewSetting.OFF, screenReader = true))
    }

    @Test
    fun `case 10 the debug test mute never lets the audio track on`() {
        for (setting in MainCardPreviewSetting.values()) {
            assertTrue(setting.name, play(setting, testMute = true) != MainCardPreviewPlay.SOUND)
        }
    }

    @Test
    fun `case 10 a low class box keeps the poster until the weak box check passed`() {
        for (setting in MainCardPreviewSetting.values()) {
            assertEquals(setting.name, MainCardPreviewPlay.POSTER, play(setting, lowClassBox = true))
        }
    }

    @Test
    fun `case 9 setting or Data saver not read yet, or Data saver on, keeps the poster`() {
        assertEquals("setting unread", MainCardPreviewPlay.POSTER, play(setting = null))
        assertEquals("data saver unread", MainCardPreviewPlay.POSTER, play(dataSaver = null))
        assertEquals("data saver on", MainCardPreviewPlay.POSTER, play(dataSaver = true))
    }

    @Test
    fun `case 10 low class is a low ram flag or at most 2 GB`() {
        val gb = 1024L * 1024L * 1024L
        assertTrue(isLowClassBox(lowRamDevice = true, totalMemBytes = 4 * gb))
        assertTrue(isLowClassBox(lowRamDevice = false, totalMemBytes = 2 * gb))
        assertTrue(isLowClassBox(lowRamDevice = false, totalMemBytes = 1_900L * 1024L * 1024L))
        // The onn 4K Pro test box: MemTotal 2,998,840 kB, low_ram off (#714 TV pass 2026-12-11).
        assertFalse(isLowClassBox(lowRamDevice = false, totalMemBytes = 2_998_840L * 1024L))
    }

    @Test
    fun `case 13 the stored setting reads back, With sound when absent or unknown`() {
        for (setting in MainCardPreviewSetting.values()) {
            assertEquals(setting, MainCardPreviewSetting.fromStored(setting.name))
        }
        assertEquals(MainCardPreviewSetting.WITH_SOUND, MainCardPreviewSetting.fromStored(null))
        assertEquals(MainCardPreviewSetting.WITH_SOUND, MainCardPreviewSetting.fromStored("LOUD"))
    }

    @Test
    fun `1364 the sound hint shows on the first 3 opens with sound only`() {
        for (opens in 0..2) assertTrue("opens $opens", mainCardPreviewHint(MainCardPreviewPlay.SOUND, opens))
        assertFalse(mainCardPreviewHint(MainCardPreviewPlay.SOUND, MAIN_CARD_HINT_OPENS))
        assertFalse(mainCardPreviewHint(MainCardPreviewPlay.SOUND, 40))
        assertFalse(mainCardPreviewHint(MainCardPreviewPlay.MUTED, 0))
        assertFalse(mainCardPreviewHint(MainCardPreviewPlay.POSTER, 0))
    }

    @Test
    fun `1364 a screen reader never gets the sound hint and a muted choice neither`() {
        assertFalse(mainCardPreviewHint(play(screenReader = true), 0))
        assertFalse(mainCardPreviewHint(play(MainCardPreviewSetting.MUTED), 0))
        assertTrue(mainCardPreviewHint(play(), 0))
    }

    @Test
    fun `1364 the card is described as sound only while it plays with sound`() {
        assertTrue(mainCardPreviewSpokenWithSound(MainCardPreviewPlay.SOUND))
        assertFalse(mainCardPreviewSpokenWithSound(MainCardPreviewPlay.MUTED))
        assertFalse(mainCardPreviewSpokenWithSound(MainCardPreviewPlay.POSTER))
    }
}
