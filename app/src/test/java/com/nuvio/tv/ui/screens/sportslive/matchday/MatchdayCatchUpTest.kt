package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayEntry
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #263 MD1 part B: Matchday's Catch Up pane rules (cases B1-B6 of the plan comment on the issue). */
class MatchdayCatchUpTest {

    private val replayItem = SportsLiveItem(
        meta = MetaPreview(
            id = "a:Team A vs Team B", type = ContentType.UNKNOWN, rawType = "sport", name = "Team A vs Team B", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Replays",
        kind = SportsLiveKind.REPLAY, isLive = false, isChannel = false, startMs = null, sport = null
    )

    private fun entry(kind: CatchUpTodayKind, replays: List<SportsLiveItem> = if (kind == CatchUpTodayKind.REPLAY) listOf(replayItem) else emptyList()) =
        CatchUpTodayEntry(
            key = "e|1", kind = kind, title = "Team A at Team B", league = "NBA", startMs = 1L, logoArt = null,
            followed = false, saved = false, replays = replays
        )

    private val word: (CatchUpTodayEntry, Long?) -> String = { e, resume ->
        matchdayCatchUpWord(e, resume, replay = "Replay", noReplay = "Final \u00B7 No replay yet", resumeAt = { "Resume $it" })
    }

    // B1
    @Test
    fun `B1 - OK on a final with no replay says its word and never plays`() {
        assertEquals(MatchdayCatchUpOk.INFO, matchdayCatchUpOk(entry(CatchUpTodayKind.FINAL_NO_REPLAY)))
    }

    @Test
    fun `B1 - OK on a replay plays, a replay entry with nothing to play only informs`() {
        assertEquals(MatchdayCatchUpOk.PLAY, matchdayCatchUpOk(entry(CatchUpTodayKind.REPLAY)))
        assertEquals(MatchdayCatchUpOk.INFO, matchdayCatchUpOk(entry(CatchUpTodayKind.REPLAY, replays = emptyList())))
    }

    // B2
    @Test
    fun `B2 - the card word is Replay, Resume or Final with no replay yet, never a status`() {
        assertEquals("Final \u00B7 No replay yet", word(entry(CatchUpTodayKind.FINAL_NO_REPLAY), null))
        assertEquals("Final \u00B7 No replay yet", word(entry(CatchUpTodayKind.FINAL_NO_REPLAY), 754_000L))
        assertEquals("Replay", word(entry(CatchUpTodayKind.REPLAY), null))
        assertEquals("Resume 754000", word(entry(CatchUpTodayKind.REPLAY), 754_000L))
    }

    // B3
    @Test
    fun `B3 - Catch Up stays across the player and goes back to Live now for another profile`() {
        val state = MatchdayPaneState()
        state.forProfile(1)
        assertEquals(MatchdayPane.LIVE_NOW, state.shown())
        state.select(MatchdayPane.CATCH_UP)
        assertEquals(MatchdayPane.CATCH_UP, state.shown())
        // Back from the player: the profile reads null first, then the same profile again.
        state.forProfile(null)
        assertEquals(MatchdayPane.CATCH_UP, state.shown())
        state.forProfile(1)
        assertEquals(MatchdayPane.CATCH_UP, state.shown())
        // Another profile: Live now, and it stays there.
        state.forProfile(2)
        assertEquals(MatchdayPane.LIVE_NOW, state.shown())
        state.forProfile(2)
        assertEquals(MatchdayPane.LIVE_NOW, state.shown())
    }

    @Test
    fun `B3 - a saved pane comes back with its profile`() {
        val state = MatchdayPaneState()
        state.forProfile(3)
        state.select(MatchdayPane.CATCH_UP)
        val restored = MatchdayPaneState.restore(state.save())
        assertEquals(MatchdayPane.CATCH_UP, restored.shown())
        restored.forProfile(4)
        assertEquals(MatchdayPane.LIVE_NOW, restored.shown())
    }

    // B4
    @Test
    fun `B4 - Back on Catch Up goes to Live now and is used, Back on Live now is the screen's`() {
        val state = MatchdayPaneState()
        state.select(MatchdayPane.CATCH_UP)
        assertTrue(state.back())
        assertEquals(MatchdayPane.LIVE_NOW, state.shown())
        assertFalse(state.back())
        assertEquals(MatchdayPane.LIVE_NOW, state.shown())
    }

    // B5
    @Test
    fun `B5 - with the rollback flag off the screen is Live now only`() {
        val state = MatchdayPaneState()
        state.select(MatchdayPane.CATCH_UP)
        assertEquals(MatchdayPane.LIVE_NOW, state.shown(catchUpOn = false))
        assertFalse(state.back(catchUpOn = false))
    }

    // B6
    @Test
    fun `B6 - Catch Up loads only while it is shown and the screen resumed`() {
        val state = MatchdayPaneState()
        assertFalse(matchdayCatchUpActive(state.shown(), resumed = true))
        state.select(MatchdayPane.CATCH_UP)
        assertTrue(matchdayCatchUpActive(state.shown(), resumed = true))
        // Paused behind the player.
        assertFalse(matchdayCatchUpActive(state.shown(), resumed = false))
        assertTrue(matchdayCatchUpActive(state.shown(), resumed = true))
        state.back()
        assertFalse(matchdayCatchUpActive(state.shown(), resumed = true))
        state.select(MatchdayPane.CATCH_UP)
        state.forProfile(1)
        state.forProfile(2)
        assertFalse(matchdayCatchUpActive(state.shown(), resumed = true))
    }
}
