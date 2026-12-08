package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSwitchGate
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.core.sportslive.alerts.SwitchStep
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #481: an alert's Watch makes before it breaks, on every screen, through one runner. */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveAlertSwitchTest {

    private var clock = 1_000_000L
    private val readiness = SportsLiveGameReadiness(nowMs = { clock })
    private val checked = mutableListOf<SportsLiveItem>()
    private var answer: suspend (SportsLiveItem) -> SwitchCheck = { SwitchCheck.READY }

    private var background = false

    private fun TestScope.switcher(fresh: (SportsLiveItem) -> SportsLiveItem = { it }) = SportsLiveAlertSwitch(
        scope = backgroundScope,
        freshCard = { fresh(it) },
        readiness = readiness,
        check = { item ->
            checked += item
            answer(item)
        },
        backgroundStart = { background }
    )

    @Test
    fun `a game known dead stays, with no check, while something plays`() = runTest {
        readiness.noStream(GAME.streamKey)
        assertEquals(SwitchStep.STAY_DEAD, switcher().await(1L, GAME, protects = true).step)
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `with nothing playing the gate stays out of the way, as before 481, even for a game known dead (Q4)`() = runTest {
        readiness.noStream(GAME.streamKey)
        var loads = 0
        val decision = switcher { loads++; it.copy(addonId = "fresh") }.await(1L, GAME, protects = false)
        assertEquals(SwitchStep.SWITCH, decision.step)
        assertEquals(GAME, decision.card)
        assertEquals(0, loads)
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `a game Ready with a fresh link switches at once, with no check`() = runTest {
        readiness.ready(GAME.streamKey, LINK)
        assertEquals(SwitchStep.SWITCH, switcher().await(1L, GAME, protects = true).step)
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `an unknown game is checked first while something plays, and the check decides`() = runTest {
        val expected = mapOf(
            SwitchCheck.READY to SwitchStep.SWITCH,
            SwitchCheck.DEAD to SwitchStep.STAY_DEAD,
            SwitchCheck.BUSY to SwitchStep.STAY_BUSY,
            SwitchCheck.UNVERIFIABLE to SwitchStep.STAY_UNVERIFIABLE
        )
        expected.forEach { (check, step) ->
            answer = { check }
            assertEquals(step, switcher().await(1L, GAME, protects = true).step)
        }
        assertEquals(expected.size, checked.size)
    }

    @Test
    fun `a Ready game verified over a minute ago is checked again first`() = runTest {
        readiness.ready(GAME.streamKey, LINK)
        clock += SportsLiveAlertSwitchGate.READY_FRESH_MS + 1
        answer = { SwitchCheck.DEAD }
        assertEquals(SwitchStep.STAY_DEAD, switcher().await(1L, GAME, protects = true).step)
        assertEquals(listOf(GAME), checked)
    }

    @Test
    fun `with nothing playing an unknown game opens as today, with no check`() = runTest {
        assertEquals(SwitchStep.SWITCH, switcher().await(1L, GAME, protects = false).step)
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `the check starts at OK, so the decision is ready when the countdown ends`() = runTest {
        answer = {
            delay(2_000)
            SwitchCheck.READY
        }
        val switch = switcher()
        switch.begin(1L, GAME, protects = true)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(switch.done(1L))
        val start = currentTime
        assertEquals(SwitchStep.SWITCH, switch.await(1L, GAME, protects = true).step)
        assertEquals(start, currentTime)
        assertEquals(1, checked.size)
    }

    @Test
    fun `a second OK cancels the first check, and only the newest can switch`() = runTest {
        var firstCancelled = false
        answer = { item ->
            if (item == GAME) {
                try {
                    awaitCancellation()
                } finally {
                    firstCancelled = true
                }
            }
            SwitchCheck.READY
        }
        val switch = switcher()
        switch.begin(1L, GAME, protects = true)
        runCurrent()
        switch.begin(2L, OTHER, protects = true)
        runCurrent()
        assertTrue(firstCancelled)
        val decision = switch.await(2L, OTHER, protects = true)
        assertEquals(OTHER, decision.card)
        assertEquals(SwitchStep.SWITCH, decision.step)
        assertFalse(switch.done(1L))
    }

    @Test
    fun `Back cancels the check and nothing is left running`() = runTest {
        var cancelled = false
        answer = {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val switch = switcher()
        switch.begin(1L, GAME, protects = true)
        runCurrent()
        switch.cancel()
        runCurrent()
        assertTrue(cancelled)
        assertFalse(switch.done(1L))
    }

    @Test
    fun `a check that never answers stays busy at the 10 s cap and runs no further`() = runTest {
        var cancelled = false
        answer = {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val start = currentTime
        val decision = switcher().await(1L, GAME, protects = true)
        assertEquals(SwitchStep.STAY_BUSY, decision.step)
        assertEquals(SportsLiveAlertSwitchGate.CHECK_CAP_MS, currentTime - start)
        assertTrue(cancelled)
        advanceUntilIdle()
        assertEquals(1, checked.size)
    }

    @Test
    fun `a fresh card not loaded in time stays busy while something plays, and is not waited for when nothing plays (481 fix-checks)`() = runTest {
        var freshCancelled = false
        listOf(true).forEach { protects ->
            val switch = SportsLiveAlertSwitch(
                scope = backgroundScope,
                freshCard = {
                    try {
                        awaitCancellation()
                    } finally {
                        freshCancelled = true
                    }
                },
                readiness = readiness,
                check = { item ->
                    checked += item
                    SwitchCheck.READY
                }
            )
            val start = currentTime
            val decision = switch.await(1L, GAME, protects)
            assertEquals(SwitchStep.STAY_BUSY, decision.step)
            assertEquals(SportsLiveAlertSwitchGate.FRESH_CARD_MS, currentTime - start)
            assertTrue(freshCancelled)
        }
        assertTrue(checked.isEmpty())

        // Nothing plays: no load, no limit, no busy message; Watch goes the way it went before #481.
        val browsing = SportsLiveAlertSwitch(backgroundScope, freshCard = { awaitCancellation() }, readiness = readiness, check = { SwitchCheck.BUSY })
        val start = currentTime
        assertEquals(SportsLiveAlertSwitch.Decision(GAME, SwitchStep.SWITCH), browsing.await(2L, GAME, protects = false))
        assertEquals(start, currentTime)
    }

    @Test
    fun `a fresh card that fails to load stays busy, even for a game the alert's card says is Ready`() = runTest {
        readiness.ready(GAME.streamKey, LINK)
        val switch = SportsLiveAlertSwitch(
            scope = backgroundScope,
            freshCard = { error("load broke") },
            readiness = readiness,
            check = { SwitchCheck.READY }
        )
        assertEquals(SwitchStep.STAY_BUSY, switch.await(1L, GAME, protects = true).step)
        assertEquals(SwitchStep.SWITCH, switch.await(2L, GAME, protects = false).step)
    }

    @Test
    fun `a check that fails stays busy, never switching blind`() = runTest {
        answer = { error("probe broke") }
        assertEquals(SwitchStep.STAY_BUSY, switcher().await(1L, GAME, protects = true).step)
    }

    @Test
    fun `the fresh card is what is read, checked and played, for every alert kind`() = runTest {
        val fresh = GAME.copy(isLive = true, addonName = "b", addonId = "b")
        readiness.noStream(fresh.streamKey)
        val dead = switcher { fresh }.await(1L, GAME, protects = true)
        assertEquals(fresh, dead.card)
        assertEquals(SwitchStep.STAY_DEAD, dead.step)

        readiness.clear()
        val checkedFresh = switcher { fresh }.await(2L, GAME, protects = true)
        assertEquals(fresh, checkedFresh.card)
        assertEquals(listOf(fresh), checked)
    }

    @Test
    fun `with a background start allowed, Ready and untestable games go at their first frame, a fresh Ready one with no check (804)`() =
        runTest {
            background = true
            answer = { SwitchCheck.UNVERIFIABLE }
            assertEquals(SwitchStep.SWITCH_ON_FIRST_FRAME, switcher().await(1L, GAME, protects = true).step)
            answer = { SwitchCheck.READY }
            assertEquals(SwitchStep.SWITCH_ON_FIRST_FRAME, switcher().await(2L, GAME, protects = true).step)
            assertEquals(2, checked.size)
            readiness.ready(GAME.streamKey, LINK)
            assertEquals(SwitchStep.SWITCH_ON_FIRST_FRAME, switcher().await(3L, GAME, protects = true).step)
            assertEquals("a fresh Ready game is not checked again", 2, checked.size)
        }

    @Test
    fun `background_start_refused_in_dual_falls_back_to_stay`() = runTest {
        // Dual screen on: no background start (a third decoder), so links no probe can test stay (824).
        background = false
        answer = { SwitchCheck.UNVERIFIABLE }
        assertEquals(SwitchStep.STAY_UNVERIFIABLE, switcher().await(1L, GAME, protects = true).step)
    }

    // The switch itself: one place for Watch and Watch both on every screen.

    @Test
    fun `only a plain switch is proven, a game cleared at its first frame is not (892)`() {
        val proven = mutableMapOf<SwitchStep, Boolean>()
        listOf(SwitchStep.SWITCH, SwitchStep.SWITCH_ON_FIRST_FRAME).forEach { step ->
            sportsLiveAlertSwitchTo(
                SportsLiveAlertSwitch.Decision(GAME, step), both = false,
                watchBoth = { error("not both") }, watch = { _, isProven -> proven[step] = isProven }
            ) { _, _ -> error("nothing to say") }
        }
        assertEquals(mapOf(SwitchStep.SWITCH to true, SwitchStep.SWITCH_ON_FIRST_FRAME to false), proven)
    }

    @Test
    fun `a game cleared to switch at its first frame goes to the screen's own switch, as a plain switch does (804)`() {
        val watched = mutableListOf<SportsLiveItem>()
        val paired = mutableListOf<SportsLiveItem>()
        sportsLiveAlertSwitchTo(
            SportsLiveAlertSwitch.Decision(GAME, SwitchStep.SWITCH_ON_FIRST_FRAME), both = false,
            watchBoth = { error("not both") }, watch = { item, _ -> watched += item }
        ) { _, _ -> error("nothing to say") }
        assertEquals(listOf(GAME), watched)
        sportsLiveAlertSwitchTo(
            SportsLiveAlertSwitch.Decision(GAME, SwitchStep.SWITCH_ON_FIRST_FRAME), both = true,
            watchBoth = { paired += it; true }, watch = { item, _ -> watched += item }
        ) { _, _ -> error("nothing to say") }
        assertEquals(listOf(GAME), paired)
    }

    @Test
    fun `an untestable game never replaces what plays, but Watch both still opens it beside the game (804 T3)`() {
        val said = mutableListOf<SwitchStep>()
        var watched = false
        val paired = mutableListOf<SportsLiveItem>()
        sportsLiveAlertSwitchTo(
            SportsLiveAlertSwitch.Decision(GAME, SwitchStep.STAY_UNVERIFIABLE), both = false,
            watchBoth = { error("not both") }, watch = { _, _ -> watched = true }
        ) { step, _ -> said += step }
        assertFalse(watched)
        assertEquals(listOf(SwitchStep.STAY_UNVERIFIABLE), said)

        sportsLiveAlertSwitchTo(
            SportsLiveAlertSwitch.Decision(GAME, SwitchStep.STAY_UNVERIFIABLE), both = true,
            watchBoth = { paired += it; true }, watch = { _, _ -> watched = true }
        ) { step, _ -> said += step }
        assertEquals(listOf(GAME), paired)
        assertFalse(watched)
        assertEquals("nothing more said", 1, said.size)

        // Dual screen cannot open: it stays, and says so.
        sportsLiveAlertSwitchTo(
            SportsLiveAlertSwitch.Decision(GAME, SwitchStep.STAY_UNVERIFIABLE), both = true,
            watchBoth = { false }, watch = { _, _ -> watched = true }
        ) { step, _ -> said += step }
        assertFalse(watched)
        assertEquals(2, said.size)
    }

    @Test
    fun `Watch both puts the fresh card beside the game, and falls back to Watch when dual screen cannot open`() {
        val fresh = GAME.copy(isLive = true)
        val paired = mutableListOf<SportsLiveItem>()
        val watched = mutableListOf<SportsLiveItem>()
        sportsLiveAlertSwitchTo(SportsLiveAlertSwitch.Decision(fresh, SwitchStep.SWITCH), both = true, watchBoth = { paired += it; true }, watch = { item, _ -> watched += item }) { _, _ -> }
        assertEquals(listOf(fresh), paired)
        assertTrue(watched.isEmpty())

        sportsLiveAlertSwitchTo(SportsLiveAlertSwitch.Decision(fresh, SwitchStep.SWITCH), both = true, watchBoth = { false }, watch = { item, _ -> watched += item }) { _, _ -> }
        assertEquals(listOf(fresh), watched)
    }

    @Test
    fun `a game that stays never reaches any screen's switch, and the viewer is told why`() {
        listOf(SwitchStep.STAY_DEAD, SwitchStep.STAY_BUSY).forEach { step ->
            listOf(true, false).forEach { both ->
                val said = mutableListOf<Pair<SwitchStep, SportsLiveItem>>()
                var switched = false
                sportsLiveAlertSwitchTo(
                    SportsLiveAlertSwitch.Decision(GAME, step), both = both,
                    watchBoth = { switched = true; true }, watch = { _, _ -> switched = true }
                ) { s, item -> said += s to item }
                assertFalse(switched)
                assertEquals(listOf(step to GAME), said)
            }
        }
    }

    @Test
    fun `Watch on a game cleared to switch plays it once`() {
        val watched = mutableListOf<SportsLiveItem>()
        sportsLiveAlertSwitchTo(SportsLiveAlertSwitch.Decision(GAME, SwitchStep.SWITCH), both = false, watchBoth = { error("not both") }, watch = { item, _ -> watched += item }) { _, _ -> }
        assertEquals(listOf(GAME), watched)
    }

    private companion object {
        val LINK = Stream(
            name = "Live", title = null, description = null, url = "https://cdn.example.invalid/live.m3u8", ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "a", addonLogo = null
        )

        fun game(id: String) = SportsLiveItem(
            meta = MetaPreview(
                id = id, type = ContentType.UNKNOWN, rawType = "sport", name = "A vs B", poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
                releaseInfo = "LIVE", imdbRating = null, genres = emptyList()
            ),
            addonId = "a", addonName = "a", addonBaseUrl = "https://a.example.invalid", catalogKey = "a_sport_live",
            catalogName = "Live", kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = null
        )

        val GAME = game("game")
        val OTHER = game("other")
    }
}
