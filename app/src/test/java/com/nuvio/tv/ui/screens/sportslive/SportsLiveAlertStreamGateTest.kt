package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.alerts.SportsLiveWatching
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #516: interim make-before-break: an alert's Watch never leaves what plays for a game with no verified link. */
class SportsLiveAlertStreamGateTest {

    @Test
    fun `over a game, a movie, dual screen or the mini player an alert switches only to a game whose stream is ready`() {
        val playing = listOf(
            SportsLiveWatching(inPlayer = true, sportsPlayback = true),
            SportsLiveWatching(inPlayer = true, sportsPlayback = false),
            SportsLiveWatching(dual = true),
            SportsLiveWatching(miniPlaying = true)
        )
        for (watching in playing) {
            assertFalse(sportsLiveAlertHoldsSwitch(watching, SportsLiveReadyMark.READY))
            // Known dead, or not checked yet: stay and say so.
            assertTrue(sportsLiveAlertHoldsSwitch(watching, SportsLiveReadyMark.NO_STREAM))
            assertTrue(sportsLiveAlertHoldsSwitch(watching, null))
        }
    }

    @Test
    fun `with nothing playing an alert's Watch goes ahead as before, there is nothing to lose`() {
        assertFalse(sportsLiveAlertHoldsSwitch(SportsLiveWatching(sportsLiveScreen = true), null))
        assertFalse(sportsLiveAlertHoldsSwitch(SportsLiveWatching(), SportsLiveReadyMark.NO_STREAM))
    }
}
