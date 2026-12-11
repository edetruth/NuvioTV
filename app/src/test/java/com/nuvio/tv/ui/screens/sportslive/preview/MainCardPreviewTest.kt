package com.nuvio.tv.ui.screens.sportslive.preview

import com.nuvio.tv.ui.screens.sportslive.dual.dualItem
import com.nuvio.tv.ui.screens.sportslive.dual.dualStream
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

    private val card = dualItem("main")
    private val other = dualItem("other")
    private val stream = dualStream("main")

    @Test
    fun `r2 case 1 the video box is mounted under the poster before the first frame`() {
        // Gemini BLOCK 1: with no surface the first frame never comes, so sound played with no video.
        assertEquals(MainCardVideo.COVERED, mainCardVideoOf(SportsLivePreviewState.Playing(card, stream, rendering = false), card))
    }

    @Test
    fun `r2 case 2 the video shows from the first frame and goes when the preview stops`() {
        assertEquals(MainCardVideo.SHOWING, mainCardVideoOf(SportsLivePreviewState.Playing(card, stream, rendering = true), card))
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.Idle, card))
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.Resolving(card), card))
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.NoStream(card), card))
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.Playing(card, stream, rendering = true), null))
    }

    @Test
    fun `r2 case 3 another card's preview is never drawn on the main card`() {
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.Playing(other, stream, rendering = false), card))
        assertEquals(MainCardVideo.NONE, mainCardVideoOf(SportsLivePreviewState.Playing(other, stream, rendering = true), card))
    }

    @Test
    fun `r2 case 4 the video box takes the stage's height, never the width`() {
        // Gemini BLOCK 2 and Opus 1: in a LazyColumn item fillMaxHeight is unbounded, so 16 by 9 from the width grew the card.
        val root = java.io.File("src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday")
        val video = root.resolve("MatchdayStagePreview.kt").readText()
        assertTrue("16 by 9 solved from the height", Regex("""aspectRatio\(16f / 9f, matchHeightConstraintsFirst = true\)""").containsMatchIn(video))
        val screen = root.resolve("MatchdayScreen.kt").readText()
        assertTrue("the video sits in a box the stage's own size", Regex("""Box\(Modifier\.matchParentSize\(\)\)\s*\{\s*MatchdayStageVideo\(""").containsMatchIn(screen))
    }

    private fun free(
        stageFocused: Boolean = true,
        gridOpen: Boolean = false,
        windowFocused: Boolean = true,
        playHostIdle: Boolean = true,
        holdOkSheet: Boolean = false
    ) = mainCardStageFree(stageFocused, gridOpen, windowFocused, playHostIdle, holdOkSheet)

    @Test
    fun `r2 case 5 the focused main card with nothing over it may preview`() {
        assertTrue(free())
    }

    @Test
    fun `r2 case 6 a dialog window over Matchday stops the preview`() {
        // Stream picker, Resolving dialog, menus and sheets are Dialog windows: the screen's window loses focus, the card keeps it.
        assertFalse(free(windowFocused = false))
    }

    @Test
    fun `r2 case 7 OK on the card stops the preview while the play host works`() {
        // OK before the first frame or with Let me choose: no hand-over, so the preview must not keep playing behind the dialog.
        assertFalse(free(playHostIdle = false))
    }

    @Test
    fun `r2 case 8 the Hold OK sheet stops the preview`() {
        assertFalse(free(holdOkSheet = true))
    }

    @Test
    fun `r2 case 9 focus off the card or the grid open stops it, and it may play again once everything closes`() {
        assertFalse(free(stageFocused = false))
        assertFalse(free(gridOpen = true))
        // After each overlay closes, with the card still focused: free again (the controller settles afresh).
        assertTrue(free(windowFocused = true, playHostIdle = true, holdOkSheet = false, gridOpen = false))
    }

    @Test
    fun `r2 case 10 an obscured stage releases the player, a settling card only stops it`() {
        assertEquals(MainCardPlayer.PLAY, mainCardPlayerAction(playing = true, stageFree = true))
        assertEquals(MainCardPlayer.STOP, mainCardPlayerAction(playing = false, stageFree = true))
        assertEquals(MainCardPlayer.RELEASE, mainCardPlayerAction(playing = false, stageFree = false))
        // Obscured wins even if a Playing state has not caught up yet.
        assertEquals(MainCardPlayer.RELEASE, mainCardPlayerAction(playing = true, stageFree = false))
    }
}
