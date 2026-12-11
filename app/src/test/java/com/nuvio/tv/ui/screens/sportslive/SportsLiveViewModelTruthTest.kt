package com.nuvio.tv.ui.screens.sportslive

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.EndedInputs
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveListSnapshot
import com.nuvio.tv.core.sportslive.SportsLiveListCache
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** live.29 step 6 (#528): Live now's view model under the ESPN-first list (spec live-now, "ESPN-first list"). */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveViewModelTruthTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val compute get() = mainDispatcherRule.dispatcher

    private val latestFlow = MutableStateFlow<SportsLiveLoad?>(null)
    private var nextLoad = load(emptyList())

    private val repo = mockk<SportsLiveRepository> {
        every { claimedCatalogs } returns MutableStateFlow(listOf(CLAIMED))
        every { latest } returns latestFlow
        every { endedKeys } returns MutableStateFlow(emptySet())
        every { followedTeams } returns MutableStateFlow<List<FollowedTeam>>(emptyList())
        every { reprobeIfStale(any()) } just runs
        every { hasRecentLinks(any()) } returns false
        every { clearEnded() } just runs
        coEvery { load(any(), any(), any()) } coAnswers {
            latestFlow.value = nextLoad
            nextLoad
        }
    }

    private val nba = item("nba", "Lakers @ Suns", "Basketball", NOW - HOUR)
    private val cricket = item("cricket", "India vs Australia", "Cricket", NOW - HOUR)
    private val over = item("over", "Bulls @ Knicks", "Basketball", NOW - 2 * HOUR)

    private val inPlay: ScoreSnapshot = AlertFixtures.live(55, 48)
    private val spine = SpineEvent(inPlay.eventId, EspnLeagueMap.NBA, ScoreState.IN, NOW - HOUR, "Los Angeles Lakers" to "Phoenix Suns", null)

    private fun game(item: SportsLiveItem, status: TruthStatus, why: WhyCode = WhyCode.UNCOVERED, event: SpineEvent? = null) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, why, item.startMs, startKnown = true)

    private fun snapshot(vararg games: TruthGame) = TruthSnapshot(NOW, 1, SpineState.UP, games.associateBy { it.primaryKey })

    /** Every row answered: one red, one probably live, one probably over. */
    private val answered = snapshot(
        game(nba, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine),
        game(cricket, TruthStatus.Probably.Live(), WhyCode.UNCOVERED),
        game(over, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, NOW - 10 * MINUTE))
    )

    /** A list cache in memory holding [stored] (the profile's saved list, live.20 B1). */
    private class MemoryCache(var stored: SportsLiveListSnapshot? = null) : SportsLiveListCache {
        override fun peek(): SportsLiveListSnapshot? = stored
        override suspend fun read(): SportsLiveListSnapshot? = stored
        override fun save(snapshot: SportsLiveListSnapshot) {
            stored = snapshot
        }
    }

    private fun TestScope.newViewModel(
        truth: Flow<TruthSnapshot?>,
        mySports: Flow<MySports> = flowOf(MySports.DEFAULT),
        listCache: SportsLiveListCache = SportsLiveListCache.NONE
    ): SportsLiveViewModel {
        val viewModel = SportsLiveViewModel(
            repo,
            endedInputs = flowOf(EndedInputs(mapOf(nba.streamKey to inPlay))),
            endedGames = SportsLiveEndedGames(),
            computeDispatcher = compute,
            truth = truth,
            mySports = mySports,
            listCache = listCache
        )
        viewModel.nowMs = { NOW + testScheduler.currentTime }
        backgroundScope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun `under ESPN-first the statuses come from the truth pass - red, probably live, probably ended`() = runTest {
        nextLoad = load(listOf(nba, cricket, over))
        val viewModel = newViewModel(flowOf(answered))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        val statuses = state.truthStatuses!!
        assertEquals(GameStatus.Live(inPlay), statuses[nba.streamKey])
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), statuses[cricket.streamKey])
        assertEquals(setOf(cricket.streamKey), state.probablyLive)
        assertEquals(EndedSignal.ESTIMATE, state.justEnded.getValue(over.streamKey).signal)
        // The Just ended strip comes last; the games on now first.
        assertEquals("over", state.visibleItems.last().id)
        assertEquals(setOf("nba", "cricket"), state.visibleItems.take(2).map { it.id }.toSet())
        // §1.7: the Live count counts confirmed games only.
        assertEquals(1, state.liveGameCount)
        assertEquals(1, state.countOf(SportsLiveTab.LIVE_NOW))
        assertEquals(WhyCode.UNCOVERED, state.truthWhy[cricket.streamKey])
        assertFalse(state.firstLoadPending)
    }

    @Test
    fun `605 review F2 F3 - a browsed row the pass now calls an Other stream leaves Live now at once, More live lists it once`() = runTest {
        val blind = item("blind", "Alpha United vs Beta City", "Other", null)
        nextLoad = load(listOf(nba, cricket, blind))
        val live = game(nba, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine)
        val before = snapshot(live, game(cricket, TruthStatus.Probably.Live()), game(blind, TruthStatus.Probably.Live()))
        val after = snapshot(live, game(cricket, TruthStatus.Probably.Live())).copy(otherStreams = setOf(blind.streamKey))

        // Nothing picked in My sports: Live now lists every row.
        val truth = MutableStateFlow<TruthSnapshot?>(before)
        val allRows = newViewModel(truth)
        advanceUntilIdle()
        assertTrue("blind" in allRows.uiState.value.tabs[SportsLiveTab.LIVE_NOW].orEmpty().map { it.id })
        // Browsing Live now (its rows frozen), the pass now calls the row an Other stream.
        allRows.setBrowsing(true)
        advanceUntilIdle()
        truth.value = after
        advanceUntilIdle()
        // Never held in a Live now lane ("Starting soon" with a blank status), as a confirmed final is not.
        assertEquals(setOf("nba", "cricket"), allRows.uiState.value.tabs[SportsLiveTab.LIVE_NOW].orEmpty().map { it.id }.toSet())

        // Basketball picked: cricket and the row of no sport are More live's (the review's duplicate-key path).
        val picked = MutableStateFlow<TruthSnapshot?>(before)
        val viewModel = newViewModel(picked, flowOf(MySports(mapOf(MySport.BASKETBALL to emptySet()))))
        advanceUntilIdle()
        viewModel.setBrowsing(true)
        advanceUntilIdle()
        picked.value = after
        advanceUntilIdle()
        // More live lists it once, under Other streams: every row key unique (a duplicate crashes the list).
        viewModel.openMoreLive()
        advanceUntilIdle()
        val more = viewModel.uiState.value
        assertTrue(more.moreLiveOpen)
        assertEquals(1, more.visibleItems.count { it.id == "blind" })
        val keys = more.visibleItems.map { it.listKey }
        assertEquals(keys.size, keys.toSet().size)
        // "Watch with another game" passes it over, as the dual screen's own picks do; a live game stays offered.
        val finished = more.finishedKeys(emptyMap())
        assertTrue(blind.streamKey in finished)
        assertFalse(cricket.streamKey in finished)
    }

    @Test
    fun `605 review F2 - a browsed row ESPN's no-game verdict makes an Other stream leaves Live now, More live lists it once`() = runTest {
        val channel = item("channel", "Alpha United vs Beta City", "Soccer", null)
        nextLoad = load(listOf(nba, cricket, channel))
        val live = game(nba, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine)
        val before = snapshot(live, game(cricket, TruthStatus.Probably.Live()), game(channel, TruthStatus.Probably.Live()))
        val teams = ScoreCard.from(channel)!!.teams
        try {
            // Nothing picked in My sports: Live now lists every row; browsed (frozen), ESPN answers without it. The list
            // split moves it to Other streams before the pass's own rows are taken, so the pass need not name it.
            val truth = MutableStateFlow<TruthSnapshot?>(before)
            val allRows = newViewModel(truth)
            advanceUntilIdle()
            assertTrue("channel" in allRows.uiState.value.tabs[SportsLiveTab.LIVE_NOW].orEmpty().map { it.id })
            allRows.setBrowsing(true)
            advanceUntilIdle()
            SportsLiveNoEspnGames.shared.record(listOf(channel.streamKey), teams, NOW)
            truth.value = before.copy(builtAtMs = before.builtAtMs + 1)
            advanceUntilIdle()
            assertFalse("channel" in allRows.uiState.value.tabs[SportsLiveTab.LIVE_NOW].orEmpty().map { it.id })
            SportsLiveNoEspnGames.shared.clear()

            // Basketball picked: the row is More live's; the verdict lands while browsed, then More live opens.
            val picked = MutableStateFlow<TruthSnapshot?>(before)
            val viewModel = newViewModel(picked, flowOf(MySports(mapOf(MySport.BASKETBALL to emptySet()))))
            advanceUntilIdle()
            viewModel.setBrowsing(true)
            advanceUntilIdle()
            SportsLiveNoEspnGames.shared.record(listOf(channel.streamKey), teams, NOW)
            picked.value = before.copy(builtAtMs = before.builtAtMs + 1)
            advanceUntilIdle()
            viewModel.openMoreLive()
            advanceUntilIdle()
            val more = viewModel.uiState.value
            assertTrue(more.moreLiveOpen)
            assertEquals(1, more.visibleItems.count { it.id == "channel" })
            val keys = more.visibleItems.map { it.listKey }
            assertEquals(keys.size, keys.toSet().size)
        } finally {
            SportsLiveNoEspnGames.shared.clear()
        }
    }

    @Test
    fun `zero confirmed - no live count at all, the probably rows still listed`() = runTest {
        nextLoad = load(listOf(cricket))
        val viewModel = newViewModel(flowOf(snapshot(game(cricket, TruthStatus.Probably.Live()))))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("cricket"), state.visibleItems.map { it.id })
        assertEquals(0, state.liveGameCount)
    }

    @Test
    fun `the classic list keeps its own producers`() = runTest {
        nextLoad = load(listOf(nba, cricket))
        val viewModel = newViewModel(flowOf(null))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.truthStatuses)
        assertTrue(state.probablyLive.isEmpty())
        assertEquals(setOf("nba", "cricket"), state.visibleItems.map { it.id }.toSet())
    }

    @Test
    fun `first cold open - the loading rows stay while rows wait for ESPN, then the list shows once`() = runTest {
        nextLoad = load(listOf(nba, cricket))
        // Nothing judged yet: every row waits (Checking).
        val truth = MutableStateFlow<TruthSnapshot?>(TruthSnapshot.warming(NOW, 1))
        val viewModel = newViewModel(truth)
        advanceTimeBy(500)
        runCurrent()

        val holding = viewModel.uiState.value
        assertTrue(holding.firstLoadPending)
        assertTrue(holding.tabs[SportsLiveTab.LIVE_NOW].orEmpty().isEmpty())

        truth.value = answered
        runCurrent()

        val shown = viewModel.uiState.value
        assertFalse(shown.firstLoadPending)
        assertEquals(setOf("nba", "cricket"), shown.visibleItems.map { it.id }.toSet())
    }

    @Test
    fun `first cold open waits at most about one second`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(TruthSnapshot.warming(NOW, 1)))
        advanceTimeBy(500)
        runCurrent()
        assertTrue(viewModel.uiState.value.firstLoadPending)

        advanceTimeBy(SportsLiveTruthLiveNow.SETTLE_MAX_MS)
        runCurrent()

        val state = viewModel.uiState.value
        assertFalse(state.firstLoadPending)
        assertEquals(listOf("nba"), state.visibleItems.map { it.id })
        // Still waiting for ESPN: shown by its start, never red, never counted.
        assertEquals(GameStatus.Checking(NOW - HOUR), state.truthStatuses!![nba.streamKey])
        assertEquals(0, state.liveGameCount)
    }

    @Test
    fun `#628 - the first cold open waits about 1 s from the section's first build, not from the rows' first build`() = runTest {
        // I2 (#1265): the saved list shows at once (no J1 hold), its rows waiting; this visit's load lands 800 ms later.
        val saved = SportsLiveListSnapshot(NOW - 5 * MINUTE, mapOf(SportsLiveTab.LIVE_NOW to listOf(nba.copy(addonBaseUrl = ""))))
        val gate = CompletableDeferred<SportsLiveLoad>()
        coEvery { repo.load(any(), any(), any()) } coAnswers { gate.await().also { latestFlow.value = it } }
        val viewModel = newViewModel(flowOf(TruthSnapshot.warming(NOW, 1)), listCache = MemoryCache(saved))
        runCurrent()
        // The ESPN-first settle (debug only) holds the saved rows behind the loading rows from the first build; never counted.
        assertTrue(viewModel.uiState.value.firstLoadPending)
        assertEquals(0, viewModel.uiState.value.liveGameCount)

        advanceTimeBy(800)
        gate.complete(load(listOf(nba)))
        runCurrent()
        // Within 1 s of the first build: still settling for ESPN's first answers.
        assertTrue(viewModel.uiState.value.firstLoadPending)
        assertEquals(0, viewModel.uiState.value.liveGameCount)

        // The settle's own wake, 1 s + 1 ms after the first build (before I2 the removed 1 s J1 ready timer rebuilt at 1 s).
        advanceTimeBy(201)
        runCurrent()
        // 1 s after the first build (before #628: 3 s after the load's): the list, every row still waiting for ESPN.
        val state = viewModel.uiState.value
        assertFalse(state.firstLoadPending)
        assertEquals(listOf("nba"), state.visibleItems.map { it.id })
        // Never red, never counted, no score before ESPN answers.
        assertEquals(GameStatus.Checking(NOW - HOUR), state.truthStatuses!![nba.streamKey])
        assertEquals(0, state.liveGameCount)
    }

    @Test
    fun `#628 A2 - the settle counts from the section's open - a first build after 1 s shows at once`() = runTest {
        nextLoad = load(listOf(nba))
        // The ESPN-first list's first build only comes 1.2 s after the open (the open's inference and sorting on the onn).
        val truth = flow {
            delay(1_200)
            emit(TruthSnapshot.warming(NOW, 1))
        }
        val viewModel = newViewModel(truth)
        advanceTimeBy(1_200)
        runCurrent()
        // Past 1 s from the open: no further wait (before A2: 1 s more from this first build).
        val state = viewModel.uiState.value
        assertFalse(state.firstLoadPending)
        assertEquals(listOf("nba"), state.visibleItems.map { it.id })
        assertEquals(GameStatus.Checking(NOW - HOUR), state.truthStatuses!![nba.streamKey])
        assertEquals(0, state.liveGameCount)
    }

    @Test
    fun `#628 A2 review B1 - a wall clock stepped back during the settle never keeps the loading rows`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(TruthSnapshot.warming(NOW, 1)))
        advanceTimeBy(500)
        runCurrent()
        assertTrue(viewModel.uiState.value.firstLoadPending)

        // The box's clock steps back 10 min (NTP at boot); the settle's wake still comes 1 s after the open.
        viewModel.nowMs = { NOW - 600_000 + testScheduler.currentTime }
        advanceTimeBy(600)
        runCurrent()
        val state = viewModel.uiState.value
        assertFalse(state.firstLoadPending)
        assertEquals(listOf("nba"), state.visibleItems.map { it.id })
    }

    @Test
    fun `first cold open - a key press shows the list at once`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(TruthSnapshot.warming(NOW, 1)))
        advanceTimeBy(500)
        runCurrent()
        assertTrue(viewModel.uiState.value.firstLoadPending)

        viewModel.onPreviewKey()
        runCurrent()

        assertFalse(viewModel.uiState.value.firstLoadPending)
        assertEquals(listOf("nba"), viewModel.uiState.value.visibleItems.map { it.id })
    }

    @Test
    fun `turning the classic list off lays Live now out afresh`() = runTest {
        nextLoad = load(listOf(nba, cricket))
        val truth = MutableStateFlow<TruthSnapshot?>(null)
        val viewModel = newViewModel(truth)
        advanceUntilIdle()
        val before = viewModel.uiState.value.liveNowEpoch

        truth.value = answered
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.liveNowEpoch > before)
        assertEquals(setOf(cricket.streamKey), viewModel.uiState.value.probablyLive)
    }

    @Test
    fun `review M1 - an ESPN final leaves Live now 30 minutes after it was first seen final`() = runTest {
        nextLoad = load(listOf(nba, cricket))
        val finalSnapshot = snapshot(
            game(nba, TruthStatus.Confirmed.Final, WhyCode.ATTACHED, spine.copy(state = ScoreState.POST)),
            game(cricket, TruthStatus.Probably.Live())
        )
        val truth = MutableStateFlow<TruthSnapshot?>(finalSnapshot)
        val viewModel = newViewModel(truth)
        advanceUntilIdle()
        assertTrue(nba.streamKey in viewModel.uiState.value.justEnded)
        assertTrue("nba" in viewModel.uiState.value.visibleItems.map { it.id })

        advanceTimeBy(31 * MINUTE)
        truth.value = finalSnapshot.copy(builtAtMs = NOW + 31 * MINUTE)
        runCurrent()

        val state = viewModel.uiState.value
        assertFalse(nba.streamKey in state.justEnded)
        assertEquals(listOf("cricket"), state.visibleItems.map { it.id })
    }

    @Test
    fun `review M3 - a game listed live early is not counted live`() = runTest {
        val early = item("early", "Bulls @ Knicks", "Basketball", NOW - MINUTE)
        nextLoad = load(listOf(nba, early))
        val viewModel = newViewModel(
            flowOf(
                snapshot(
                    game(nba, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine),
                    game(early, TruthStatus.Probably.NotStarted(NOW + 10 * MINUTE))
                )
            )
        )
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.liveGameCount)
        assertEquals(1, viewModel.uiState.value.countOf(SportsLiveTab.LIVE_NOW))
    }

    @Test
    fun `issue 562 - the rows read the scores the statuses were built from, never the screen's fresher copy`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(answered))
        var built: SportsLiveBoardInputs? = null
        viewModel.buildBoard = { inputs ->
            if (inputs.tab == SportsLiveTab.LIVE_NOW) built = inputs
            SportsLiveBoard.build(inputs)
        }
        backgroundScope.launch { viewModel.board.collect {} }
        // The screen's copy is one answer ahead: the game is final there, still in play in the state's.
        viewModel.setBoardScores(SportsLiveBoardScores(mapOf(nba.streamKey to AlertFixtures.final(60, 53)), ScoresMode.SHOW))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(mapOf(nba.streamKey to inPlay), state.truthScores)
        val inputs = built!!
        // Status, lane, count and score from one answer: the red row's score is the in-play one, never the final.
        assertEquals(GameStatus.Live(inPlay), inputs.truth[nba.streamKey])
        assertEquals(inPlay, inputs.scores.scores[nba.streamKey])
        // The screen's other inputs stay.
        assertEquals(ScoresMode.SHOW, inputs.scores.mode)
        assertEquals(1, state.liveGameCount)
    }

    @Test
    fun `issue 562 review M1 - a game saved for later hides its row score at once, before the next build`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(answered))
        var built: SportsLiveBoardInputs? = null
        viewModel.buildBoard = { inputs ->
            if (inputs.tab == SportsLiveTab.LIVE_NOW) built = inputs
            SportsLiveBoard.build(inputs)
        }
        backgroundScope.launch { viewModel.board.collect {} }
        viewModel.setBoardScores(SportsLiveBoardScores(mapOf(nba.streamKey to inPlay), ScoresMode.SHOW))
        advanceUntilIdle()
        val builds = viewModel.stateBuilds
        assertFalse(built!!.scores.scores.getValue(nba.streamKey).spoilerProtected)

        // Watch later (no spoilers): only the protection changes, no new state build.
        val saved = SpoilerProtection(
            games = listOf(ProtectedGame(inPlay.eventId, null, null, inPlay.startMs, savedAtMs = NOW)),
            nowMs = NOW + MINUTE
        )
        viewModel.setBoardScores(SportsLiveBoardScores(mapOf(nba.streamKey to inPlay), ScoresMode.SHOW, protection = saved))
        advanceUntilIdle()

        assertEquals(builds, viewModel.stateBuilds)
        assertTrue(built!!.scores.scores.getValue(nba.streamKey).spoilerProtected)
        // The protection now never unstamps a score the build already hid.
        assertTrue(sportsLiveProtectedNow(mapOf("k" to inPlay.copy(spoilerProtected = true)), SpoilerProtection()).getValue("k").spoilerProtected)
    }

    @Test
    fun `issue 562 - the classic list keeps the screen's copy for its rows`() = runTest {
        nextLoad = load(listOf(nba))
        val viewModel = newViewModel(flowOf(null))
        var built: SportsLiveBoardInputs? = null
        viewModel.buildBoard = { inputs ->
            if (inputs.tab == SportsLiveTab.LIVE_NOW) built = inputs
            SportsLiveBoard.build(inputs)
        }
        backgroundScope.launch { viewModel.board.collect {} }
        val screens = AlertFixtures.live(60, 48)
        viewModel.setBoardScores(SportsLiveBoardScores(mapOf(nba.streamKey to screens), ScoresMode.SHOW))
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.truthScores)
        assertEquals(screens, built!!.scores.scores[nba.streamKey])
    }

    @Test
    fun `issue 579 - a build hands its rows for the profile it took its inputs under`() = runTest {
        nextLoad = load(listOf(nba, cricket))
        var active: Int? = 1
        // Each rows handed: for which profile, and the profile active by then.
        val handed = mutableListOf<Pair<Int?, Int?>>()
        val seam = mockk<SportsLiveTruthHub.Seam>(relaxed = true)
        every { seam.profile() } answers { active }
        every { seam.invoke(any<List<SportsLiveItem>>(), any<Int>()) } answers {
            if (firstArg<List<SportsLiveItem>>().isNotEmpty()) handed += secondArg<Int?>() to active
        }
        val viewModel = SportsLiveViewModel(
            repo,
            endedInputs = flowOf(EndedInputs(mapOf(nba.streamKey to inPlay))),
            endedGames = SportsLiveEndedGames(),
            computeDispatcher = compute,
            truthSeam = seam,
            truth = flowOf(answered)
        )
        viewModel.nowMs = { NOW + testScheduler.currentTime }
        // A profile switch lands while each build runs, after it took its inputs.
        viewModel.beforeStateBuild = { active = (active ?: 0) + 1 }
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(handed.isNotEmpty())
        handed.forEach { (forProfile, activeThen) ->
            assertEquals("handed for the profile it was built under", activeThen!! - 1, forProfile)
        }
    }

    private fun load(items: List<SportsLiveItem>) =
        SportsLiveLoad(items = items, failures = emptyList(), loadedAtMs = NOW, claimedKeys = setOf(CLAIMED.key))

    private fun item(id: String, name: String, sport: String, startMs: Long?) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = listOf(sport)
        ),
        addonId = CLAIMED.addon.id,
        addonName = CLAIMED.addon.name,
        addonBaseUrl = CLAIMED.addon.baseUrl,
        catalogKey = CLAIMED.key,
        catalogName = CLAIMED.catalog.name,
        kind = SportsLiveKind.EVENTS,
        isLive = true,
        isChannel = false,
        startMs = startMs,
        sport = sport,
        startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse(name)
    )

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE

        val CLAIMED: ClaimedCatalog = run {
            val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "events", name = "Events")
            val addon = Addon(
                id = "sports.addon",
                name = "Sports",
                version = "1.0.0",
                description = null,
                logo = null,
                baseUrl = "https://example.invalid",
                catalogs = listOf(catalog),
                types = listOf(catalog.type),
                resources = emptyList()
            )
            ClaimedCatalog(addon, catalog, "sports.addon_tv_events", SportsLiveKind.EVENTS)
        }
    }
}
