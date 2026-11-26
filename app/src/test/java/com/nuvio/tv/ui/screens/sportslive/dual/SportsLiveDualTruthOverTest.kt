package com.nuvio.tv.ui.screens.sportslive.dual

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameWatch
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * live.29 #581 in dual screen: under the ESPN-first list "Pick another to watch", the panes' Up next and ▲ ▼ pass over only
 * what the truth pass calls over; the probe's no-stream verdict and Live now's classic rules are not read. Classic unchanged.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveDualTruthOverTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val now = 1_800_000_000_000L
    private val a = dualItem("a")
    private val b = dualItem("b")
    // c: the probe found no stream, ESPN serves it in play. d: Live now's classic rules call it over, ESPN serves it in
    // play. e: the truth pass calls it Probably ended.
    private val c = dualItem("c")
    private val d = dualItem("d")
    private val e = dualItem("e")

    @After
    fun tearDown() {
        SportsLiveZapSessions.clear()
        SportsLiveDualSessions.clear()
    }

    private fun game(item: SportsLiveItem, status: TruthStatus) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), null, status, WhyCode.ATTACHED, item.startMs, true)

    private val truth = TruthSnapshot(
        now, 1, SpineState.UP,
        listOf(
            game(a, TruthStatus.Confirmed.Live), game(b, TruthStatus.Confirmed.Live), game(c, TruthStatus.Confirmed.Live),
            game(d, TruthStatus.Confirmed.Live), game(e, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now))
        ).associateBy { it.primaryKey }
    )

    private fun newViewModel(espnFirst: Boolean) = SportsLiveDualViewModel(
        resolve = { item -> dualStream(item.id) },
        endedKeys = { setOf(c.streamKey) },
        session = SportsLiveDualSession(a, b, listOf(a, b, c, d, e), null, SportsLiveTab.LIVE_NOW),
        gameWatch = SportsLiveGameWatch(SportsLiveEndedGames(), nowMs = { now }).also { watch ->
            if (espnFirst) watch.truthNow = { truth }
        },
        overKeys = { _, _ -> setOf(d.streamKey) }
    )

    @Test
    fun `live 29 581 - Pick another to watch offers what ESPN serves in play and skips what the pass calls over`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = newViewModel(espnFirst = true)
        runCurrent()
        viewModel.openPairPicker(Side.LEFT)
        assertEquals(listOf(c, d), viewModel.pairPicker.value)
    }

    @Test
    fun `review 581 M1 - dual screen demands every game its zap and Up next may pick, shown only while it is on`() = runTest(mainDispatcherRule.dispatcher) {
        val demands = mutableListOf<List<SportsLiveItem>>()
        val shown = mutableListOf<Boolean>()
        val f = dualItem("f")
        val live = MutableStateFlow(listOf(a, f))
        val viewModel = SportsLiveDualViewModel(
            resolve = { item -> dualStream(item.id) },
            endedKeys = { emptySet() },
            session = SportsLiveDualSession(a, b, listOf(a, b, c, d, e), null, SportsLiveTab.LIVE_NOW),
            liveGames = live,
            truthDemand = { demands += it },
            truthVisible = { shown += it }
        )
        runCurrent()
        // The ranked live games, then the games played here (b is not ranked: it is played on the right).
        assertEquals(listOf(a, f, b), demands.last())
        // A game that starts later joins the demand; a channel never does.
        val g = dualItem("g")
        live.value = listOf(a, f, g, dualItem("ch").copy(isChannel = true))
        runCurrent()
        assertEquals(listOf(a, f, g, b), demands.last())
        viewModel.onScreenStopped()
        viewModel.onPlayersCreated()
        assertEquals(listOf(false, true), shown)
        assertTrue(demands.all { rows -> rows.none { it.isChannel } })
    }

    @Test
    fun `live 29 581 - classic dual screen keeps the probe's verdicts and Live now's rules`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = newViewModel(espnFirst = false)
        runCurrent()
        viewModel.openPairPicker(Side.LEFT)
        assertEquals(listOf(e), viewModel.pairPicker.value)
    }
}
