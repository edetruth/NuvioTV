package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.SportsLiveStreamThresholds
import com.nuvio.tv.core.sportslive.alerts.SportsLiveWatching
import com.nuvio.tv.data.repository.SportsLiveKickoffProbe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #516: make before break: an alert's Watch never leaves what plays before the new game has a working stream. */
class SportsLiveAlertStreamGateTest {

    private val playing = listOf(
        SportsLiveWatching(inPlayer = true, sportsPlayback = true),
        SportsLiveWatching(inPlayer = true, sportsPlayback = false),
        SportsLiveWatching(dual = true),
        SportsLiveWatching(miniPlaying = true)
    )

    @Test
    fun `over what plays a ready game switches at once and a known dead one stays, neither probed`() = runTest {
        var probes = 0
        for (watching in playing) {
            assertEquals(AlertSwitch.SWITCH, sportsLiveAlertSwitch(watching, SportsLiveReadyMark.READY, { probes++; true }))
            assertEquals(AlertSwitch.STAY, sportsLiveAlertSwitch(watching, SportsLiveReadyMark.NO_STREAM, { probes++; true }))
        }
        assertEquals(0, probes)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `not known yet - what plays keeps playing, and it switches as soon as a stream is verified`() = runTest {
        val decision = async { sportsLiveAlertSwitch(playing.first(), null, { delay(3_000); true }) }
        advanceTimeBy(2_999)
        runCurrent()
        assertFalse(decision.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlertSwitch.SWITCH, decision.await())
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun `not known and no stream within the lookup cap - it stays, and nothing is left running`() = runTest {
        val decision = async { sportsLiveAlertSwitch(playing.first(), null, { awaitCancellation() }) }
        advanceTimeBy(SportsLiveStreamThresholds.LOOKUP_HARD_CAP_MS - 1)
        runCurrent()
        assertFalse(decision.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlertSwitch.STAY, decision.await())
        advanceUntilIdle()
        assertEquals(SportsLiveStreamThresholds.LOOKUP_HARD_CAP_MS, currentTime)
        // A probe that finds nothing answers early: it stays then.
        assertEquals(AlertSwitch.STAY, sportsLiveAlertSwitch(playing.first(), null, { false }))
    }

    @Test
    fun `with nothing playing an alert's Watch goes ahead as before, there is nothing to lose`() = runTest {
        var probed = false
        assertEquals(AlertSwitch.SWITCH, sportsLiveAlertSwitch(SportsLiveWatching(sportsLiveScreen = true), null, { probed = true; false }))
        assertEquals(AlertSwitch.SWITCH, sportsLiveAlertSwitch(SportsLiveWatching(), SportsLiveReadyMark.NO_STREAM, { probed = true; false }))
        assertTrue(!probed)
    }

    @Test
    fun `G4 - a playable link the manifest check cannot judge lets Watch switch, only nothing to play stays`() {
        assertEquals(SportsLiveKickoffProbe.WatchProbe.LIVE, SportsLiveKickoffProbe.watchProbeOf(live = true, checkable = true, unreadable = false))
        // Not HLS (a TS or MP4 link, a debrid one): nothing the check could judge.
        assertEquals(SportsLiveKickoffProbe.WatchProbe.PLAYABLE, SportsLiveKickoffProbe.watchProbeOf(live = false, checkable = false, unreadable = false))
        // A torrent or prepared link beside HLS links found not live.
        assertEquals(SportsLiveKickoffProbe.WatchProbe.PLAYABLE, SportsLiveKickoffProbe.watchProbeOf(live = false, checkable = true, unreadable = true))
        assertEquals(SportsLiveKickoffProbe.WatchProbe.NONE, SportsLiveKickoffProbe.watchProbeOf(live = false, checkable = true, unreadable = false))
    }

    @Test
    fun `G5 - a checked switch goes ahead only while the viewer is still where Watch was pressed`() {
        val game = SportsLiveWatching(playingIds = setOf("game"), inPlayer = true, sportsPlayback = true)
        assertTrue(sportsLiveAlertSwitchStillWanted(game, game.copy(streamStartedAtMs = 5L)))
        // Zapped to another game, left the player, opened dual screen.
        assertFalse(sportsLiveAlertSwitchStillWanted(game, game.copy(playingIds = setOf("other"))))
        assertFalse(sportsLiveAlertSwitchStillWanted(game, game.copy(inPlayer = false)))
        assertFalse(sportsLiveAlertSwitchStillWanted(game, game.copy(dual = true)))
        // A paused movie resumed: the viewer chose the movie.
        val paused = SportsLiveWatching(playingIds = setOf("movie"), inPlayer = true, moviePaused = true)
        assertFalse(sportsLiveAlertSwitchStillWanted(paused, paused.copy(moviePaused = false)))
        assertTrue(sportsLiveAlertSwitchStillWanted(paused, paused))
    }
}
