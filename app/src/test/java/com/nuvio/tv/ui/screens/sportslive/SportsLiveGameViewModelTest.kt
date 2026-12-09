package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.FinalNote
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.core.sportslive.scores.GameSummary
import com.nuvio.tv.core.sportslive.scores.GameSummaryFixtures
import com.nuvio.tv.core.sportslive.scores.GameSummaryLoad
import com.nuvio.tv.core.sportslive.scores.PreviewBlock
import com.nuvio.tv.core.sportslive.scores.ResultRow
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveGameViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    // Crystal Palace (home) 1–3 Liverpool (away), FT: the scoreboard event and its summary.
    private val palaceGame = EspnFixtures.events(EspnFixtures.ENG1_20261108, EspnFixtures.ENG1).first { it.eventId == "401879243" }
    private val palaceSummary = GameSummaryFixtures.summary(GameSummaryFixtures.SOCCER, EspnFixtures.ENG1, "401879243")
    private val nbaSummary = GameSummaryFixtures.summary(GameSummaryFixtures.NBA, EspnLeagueMap.NBA, "401909994")

    private val settings = MutableStateFlow(ScoreSettings())
    private val followed = MutableStateFlow<List<FollowedTeam>>(emptyList())
    private val failedHighlights = MutableStateFlow<Set<String>>(emptySet())
    // NY @ TOR with four playable ESPN clips.
    private val highlightsSummary = GameSummaryFixtures.summary(GameSummaryFixtures.NBA_VIDEOS, EspnLeagueMap.NBA, "401910002")
    private val requests = mutableListOf<String>()
    private var nextLoad: () -> GameSummaryLoad = { GameSummaryLoad.Loaded(palaceSummary, final = true) }

    private val reports = mutableListOf<String>()

    /** #1049: whether this game is being watched while the viewer is behind live (paused or more than 10 s). */
    private val behindWatched = MutableStateFlow(false)

    private fun TestScope.viewModel(request: SportsLiveGameRequest?, behind: kotlinx.coroutines.flow.Flow<Boolean> = behindWatched) = SportsLiveGameViewModel(
        request = request,
        loadSummary = { league: EspnLeague, id: String ->
            requests += "${league.path}/$id"
            nextLoad()
        },
        settings = settings,
        followedTeams = followed,
        follow = { team -> followed.update { it + team } },
        unfollow = { team -> followed.update { list -> list.filterNot { it == team } } },
        now = { testScheduler.currentTime },
        failedHighlights = failedHighlights,
        // Scores Off's read (no feed health, no disk copy) is told apart from the normal one.
        loadSummaryScoresOff = { league: EspnLeague, id: String ->
            requests += "off ${league.path}/$id"
            nextLoad()
        },
        report = { reports += it },
        behindWatched = { behind }
    ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    @Test
    fun `Report a problem in the Game page's More saves one report through the reporter`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = viewModel(null)
        viewModel.reportProblem()
        runCurrent()
        assertEquals(listOf("Hold OK › More… › Report a problem (game page)"), reports)
    }

    @Test
    fun `Watch with another game shows for a live game and pairs only when pressed`() = runTest(mainDispatcherRule.dispatcher) {
        val first = com.nuvio.tv.ui.screens.sportslive.dual.dualItem("a")
        val second = com.nuvio.tv.ui.screens.sportslive.dual.dualItem("b")
        var paired = 0
        val pair = {
            paired++
            com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSession(first, second, listOf(first, second), null, com.nuvio.tv.domain.model.SportsLiveTab.LIVE_NOW)
        }
        val live = palaceGame.copy(state = com.nuvio.tv.core.sportslive.scores.ScoreState.IN, isFinal = false)
        val vm = viewModel(SportsLiveGameRequest(live, watchWith = pair))
        runCurrent()
        assertTrue(vm.uiState.value.offersWatchWith)
        // Nothing is picked until the button is pressed.
        assertEquals(0, paired)
        assertEquals(second, vm.watchWithSession()!!.right)
        assertEquals(1, paired)

        // A final, or a page opened elsewhere (no pairing), offers nothing.
        assertFalse(viewModel(SportsLiveGameRequest(palaceGame, watchWith = pair)).uiState.value.offersWatchWith)
        assertFalse(viewModel(SportsLiveGameRequest(live)).uiState.value.offersWatchWith)
    }

    @Test
    fun `the page tells Results when it comes on screen and leaves it (live20)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val shown = mutableListOf<Boolean>()
        val vm = viewModel(SportsLiveGameRequest(palaceGame, onShown = { shown += it }))
        vm.setVisible(true)
        vm.setVisible(false)
        assertEquals(listOf(true, false), shown)
        // A page opened elsewhere tells no one.
        viewModel(SportsLiveGameRequest(palaceGame)).apply { setVisible(true); setVisible(false) }
        assertEquals(listOf(true, false), shown)
    }

    @Test
    fun `Scores Off - nothing is requested until Reveal, and nothing shows`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        advanceTimeBy(120_000); runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(GameLoadStatus.WAITING_REVEAL, vm.uiState.value.status)
        assertTrue(vm.uiState.value.sections.isEmpty())

        vm.reveal()
        runCurrent()
        // live.20: Reveal under Off reads the summary without feed health or a disk copy.
        assertEquals(listOf("off soccer/eng.1/401879243"), requests)
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        assertTrue(vm.uiState.value.showsScore)
        assertEquals(listOf(GameSection.GAME, GameSection.STANDINGS), vm.uiState.value.sections)
    }

    @Test
    fun `Reveal under Hide until focused reads the summary the normal way`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel(SportsLiveGameRequest(palaceGame, revealed = false))
        vm.setVisible(true)
        vm.reveal()
        runCurrent()
        assertTrue(requests.isNotEmpty())
        assertTrue("$requests", requests.all { it == "soccer/eng.1/401879243" })
        vm.setVisible(false)
    }

    @Test
    fun `hide until focused - a row already revealed opens revealed, otherwise score and sections wait for Reveal`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val hidden = viewModel(SportsLiveGameRequest(palaceGame, revealed = false))
        hidden.setVisible(true)
        runCurrent()
        assertTrue(!hidden.uiState.value.showsScore)
        // Empty and hidden: no section shows before Reveal.
        assertTrue(hidden.uiState.value.sections.isEmpty())
        hidden.reveal()
        runCurrent()
        assertEquals(GameSection.GAME, hidden.uiState.value.section)

        val revealed = viewModel(SportsLiveGameRequest(palaceGame, revealed = true))
        revealed.setVisible(true)
        runCurrent()
        assertTrue(revealed.uiState.value.showsScore)
    }

    @Test
    fun `nothing loads while the page is not visible`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        runCurrent()
        assertTrue(requests.isEmpty())
        vm.setVisible(true)
        runCurrent()
        assertEquals(1, requests.size)
        // A final is never refreshed.
        advanceTimeBy(10 * 60_000L); runCurrent()
        assertEquals(1, requests.size)
    }

    @Test
    fun `a live game refreshes every 30 s while visible, and stops when the page is not`() = runTest(mainDispatcherRule.dispatcher) {
        val live = liveNba()
        nextLoad = { GameSummaryLoad.Loaded(live, final = false) }
        val vm = viewModel(SportsLiveGameRequest(liveEvent()))
        vm.setVisible(true)
        runCurrent()
        assertEquals(1, requests.size)
        advanceTimeBy(SportsLiveGameViewModel.REFRESH_MS); runCurrent()
        assertEquals(2, requests.size)
        vm.setVisible(false)
        advanceTimeBy(5 * SportsLiveGameViewModel.REFRESH_MS); runCurrent()
        assertEquals(2, requests.size)
    }

    @Test
    fun `score delay - a live game shows each summary only once it is the delay old`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        val first = liveNba()
        val second = first.copy(clockText = "Q4 1:00")
        var calls = 0
        nextLoad = { GameSummaryLoad.Loaded(if (calls++ == 0) first else second, final = false) }
        val vm = viewModel(SportsLiveGameRequest(liveEvent()))
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(29_999); runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(1); runCurrent()
        // Due now: the first summary; the second (fetched now) waits its own 30 s.
        assertSame(first, vm.uiState.value.summary)
        advanceTimeBy(30_000); runCurrent()
        assertSame(second, vm.uiState.value.summary)
        // Leaving stops the 30 s refresh (the test then ends with nothing scheduled).
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `opened right after kick-off - the card still says scheduled but the live summary waits out the delay`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 60)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        // The delayed scoreboard still shows the game as scheduled.
        val vm = viewModel(SportsLiveGameRequest(liveEvent().copy(state = ScoreState.PRE)))
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(59_999); runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(1); runCurrent()
        assertEquals(ScoreState.IN, vm.uiState.value.summary?.state)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a game that ends while the page is open holds its final for the delay too`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        var calls = 0
        nextLoad = {
            if (calls++ == 0) GameSummaryLoad.Loaded(liveNba(), final = false) else GameSummaryLoad.Loaded(nbaSummary, final = true)
        }
        val vm = viewModel(SportsLiveGameRequest(liveEvent()))
        vm.setVisible(true)
        runCurrent()
        // At 30 s the live summary is due and the final is fetched; the final waits its own 30 s.
        advanceTimeBy(30_000); runCurrent()
        assertEquals(ScoreState.IN, vm.uiState.value.summary?.state)
        advanceTimeBy(29_999); runCurrent()
        assertEquals(ScoreState.IN, vm.uiState.value.summary?.state)
        advanceTimeBy(1); runCurrent()
        assertSame(nbaSummary, vm.uiState.value.summary)
    }

    @Test
    fun `a final opened with a delay set shows at once - the delay is for live games`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 90)
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertSame(palaceSummary, vm.uiState.value.summary)
    }

    @Test
    fun `a final the score delay still holds shows nothing of its result until due, as on the Team page (632 B1)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        val asked = mutableListOf<String>()
        // A Team page's held Last 5 row opens the page on the final, scores included, not revealed.
        val vm = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(palaceGame, revealed = false),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            heldFinals = { events ->
                asked += events.map { it.eventId }
                if (testScheduler.currentTime < 60_000L) mapOf(palaceGame.eventId to 60_000L) else emptyMap()
            }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertEquals(palaceGame.eventId, asked.first())
        assertTrue(vm.uiState.value.settled)
        assertTrue(vm.uiState.value.heldBack)
        assertFalse(vm.uiState.value.showsScore)
        // Due: it shows.
        advanceTimeBy(60_001L); runCurrent()
        assertFalse(vm.uiState.value.heldBack)
        assertTrue(vm.uiState.value.showsScore)
    }

    @Test
    fun `opened on a game the delay still shows in play, a final summary waits until the cards release it (632 B1, 646)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        fun TestScope.page(due: Long?) = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(liveEvent()),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            heldFinalDue = { due }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        // The live scores served the final 10 s before the page opened: the cards show it 20 s from now, not 30.
        val vm = page(20_000L)
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(20_001L); runCurrent()
        assertSame(nbaSummary, vm.uiState.value.summary)
        // Already released on the cards: at once.
        val released = page(null)
        released.setVisible(true)
        runCurrent()
        assertSame(nbaSummary, released.uiState.value.summary)
    }

    @Test
    fun `a failed held-final read on a page opened in play holds the final the full delay instead of crashing (649 L2 B1)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        val vm = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(liveEvent()),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            heldFinalDue = { error("settings read failed") }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        // B1: not at once (that could run ahead of the cards); the full score delay, the safe side.
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(29_999L); runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(2L); runCurrent()
        assertSame(nbaSummary, vm.uiState.value.summary)
        // #764: a gate that keeps failing keeps the result hidden (asked again every 15 s while the page shows).
        assertFalse(vm.uiState.value.showsScore)
        vm.setVisible(false)
        advanceTimeBy(15_001L); runCurrent()
    }

    @Test
    fun `a page hidden while its held-final read is pending never shows the final at once (649 B1)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        val pending = CompletableDeferred<Long?>()
        // #654 F1: a swallowed cancel would fall back to the delay; the cancel path never asks for it.
        var delayAsked = 0
        val vm = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(liveEvent()),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            heldFinalDue = { pending.await() },
            delayOf = { delayAsked++; it.effectiveDelayMs }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        // The load is cancelled mid-read: the cancel is not taken for "not held".
        vm.setVisible(false)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(1_000L); runCurrent()
        assertNull(vm.uiState.value.summary)
        assertEquals(0, delayAsked)
    }

    @Test
    fun `a held final stays hidden whatever Reveal or Scores Show the page was opened with, until the page's own Reveal (651)`() = runTest(mainDispatcherRule.dispatcher) {
        for (mode in ScoresMode.entries) for (openedRevealed in listOf(false, true)) for (pressReveal in listOf(false, true)) {
            val case = "$mode, opened revealed $openedRevealed, Reveal pressed $pressReveal"
            settings.value = ScoreSettings(mode = mode, delaySeconds = 60)
            val start = testScheduler.currentTime
            // Every Game stats entry under Scores Show opens revealed (Home card menu, Live now, player panel, Info overlay).
            val vm = SportsLiveGameViewModel(
                request = SportsLiveGameRequest(palaceGame, revealed = openedRevealed),
                loadSummary = { _: EspnLeague, _: String -> nextLoad() },
                settings = settings,
                followedTeams = followed,
                follow = {},
                unfollow = {},
                now = { testScheduler.currentTime },
                heldFinals = { if (testScheduler.currentTime < start + 60_000L) mapOf(palaceGame.eventId to start + 60_000L) else emptyMap() }
            ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
            vm.setVisible(true)
            runCurrent()
            assertTrue(case, vm.uiState.value.heldBack)
            if (pressReveal) {
                vm.reveal()
                runCurrent()
            }
            assertEquals(case, pressReveal, vm.uiState.value.showsScore)
            // Due: the page shows as the mode and Reveal say, as for a final never held.
            advanceTimeBy(60_001L); runCurrent()
            assertFalse(case, vm.uiState.value.heldBack)
            val unheld = vm.uiState.value.copy(heldBack = false, revealedHere = false)
            assertEquals(case, unheld.showsScore, vm.uiState.value.showsScore)
            vm.setVisible(false)
            runCurrent()
        }
    }

    @Test
    fun `Reveal shows a final the score delay still holds (646)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        val vm = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(palaceGame, revealed = false),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            heldFinals = { if (testScheduler.currentTime < 60_000L) mapOf(palaceGame.eventId to 60_000L) else emptyMap() }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertFalse(vm.uiState.value.showsScore)
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.heldBack)
        assertTrue(vm.uiState.value.showsScore)
        advanceTimeBy(60_001L); runCurrent()
    }

    /**
     * #764: the held-final gate as the real one answers for a game being watched ([ResultsRepository.heldFinals] with
     * Live now's hold): only a final is held, and only for 15 s more each time it is asked while [watching] says so.
     */
    private fun TestScope.watchedGamePage(watching: () -> Boolean) = SportsLiveGameViewModel(
        request = SportsLiveGameRequest(liveEvent()),
        loadSummary = { _: EspnLeague, _: String -> nextLoad() },
        settings = settings,
        followedTeams = followed,
        follow = {},
        unfollow = {},
        now = { testScheduler.currentTime },
        heldFinals = { events ->
            events.filter { it.state == ScoreState.POST && it.isFinal && watching() }
                .associate { it.eventId to testScheduler.currentTime + 15_000L }
        },
        heldFinalDue = { if (watching()) testScheduler.currentTime + 15_000L else null }
    ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    @Test
    fun `opened while live, a watched game's final stays held while the player plays, then shows when it stops (764)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        var watching = true
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        val vm = watchedGamePage { watching }
        // A failed assert never leaves the gate's re-ask loop running (it would spin virtual time forever).
        try {
            vm.setVisible(true)
            runCurrent()
            // Full time while the page is open: the next refresh brings the final.
            nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
            advanceTimeBy(SportsLiveGameViewModel.REFRESH_MS + 1L); runCurrent()
            // Past the score delay, and minutes on, the player still playing: the final arrives but its result stays held.
            advanceTimeBy(5 * 60_000L); runCurrent()
            assertSame(nbaSummary, vm.uiState.value.summary)
            assertTrue(vm.uiState.value.heldBack)
            assertFalse(vm.uiState.value.showsScore)
            // The player stops: within one re-ask the final shows.
            watching = false
            advanceTimeBy(15_001L); runCurrent()
            assertFalse(vm.uiState.value.heldBack)
            assertTrue(vm.uiState.value.showsScore)
        } finally {
            watching = false
            vm.setVisible(false)
        }
        runCurrent()
    }

    @Test
    fun `the final's hold starts when it shows, never a delay early, as on Live now (764 review B1)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        for (watched in listOf(true, false)) {
            var watching = watched
            nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
            val vm = watchedGamePage { watching }
            try {
                vm.setVisible(true)
                runCurrent()
                // The final is fetched 30 s in; it is due 60 s later (the score delay), as Live now serves it.
                nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
                advanceTimeBy(SportsLiveGameViewModel.REFRESH_MS + 1L); runCurrent()
                // In between, the delayed live score shows, as on Live now: nothing of it is hidden yet.
                advanceTimeBy(45_000L); runCurrent()
                assertEquals("watched $watched", ScoreState.IN, vm.uiState.value.summary?.state)
                assertFalse("watched $watched", vm.uiState.value.heldBack)
                assertTrue("watched $watched", vm.uiState.value.showsScore)
                // Due: the final shows, held only while the game is watched.
                advanceTimeBy(15_001L); runCurrent()
                assertSame("watched $watched", nbaSummary, vm.uiState.value.summary)
                assertEquals("watched $watched", watched, vm.uiState.value.heldBack)
            } finally {
                watching = false
                vm.setVisible(false)
            }
            advanceTimeBy(15_001L); runCurrent()
        }
    }

    @Test
    fun `opened after the final on a watched game's held row, the final stays held until the page's Reveal (764)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        var watching = true
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        val vm = watchedGamePage { watching }
        try {
            vm.setVisible(true)
            runCurrent()
            // Nothing of the final until Live now's hold answers (15 s while watched).
            assertNull(vm.uiState.value.summary)
            // Long past the one 15 s answer, the player still playing: held.
            advanceTimeBy(3 * 60_000L); runCurrent()
            assertSame(nbaSummary, vm.uiState.value.summary)
            assertTrue(vm.uiState.value.heldBack)
            assertFalse(vm.uiState.value.showsScore)
            // Reveal on this page shows it.
            vm.reveal()
            runCurrent()
            assertTrue(vm.uiState.value.showsScore)
            watching = false
            advanceTimeBy(15_001L); runCurrent()
            assertFalse(vm.uiState.value.heldBack)
        } finally {
            watching = false
            vm.setVisible(false)
        }
        runCurrent()
    }

    @Test
    fun `a final fetched, the page left and shown again before it is due, stays held while the game is watched (764 review B2)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        var watching = true
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        val vm = watchedGamePage { watching }
        try {
            vm.setVisible(true)
            runCurrent()
            // The final is fetched 30 s in (due 60 s later); each fetch is a new object, as from the feed.
            nextLoad = { GameSummaryLoad.Loaded(nbaSummary.copy(), final = true) }
            advanceTimeBy(SportsLiveGameViewModel.REFRESH_MS + 1L); runCurrent()
            // The viewer opens the player and comes back before it is due: the page loads afresh.
            vm.setVisible(false); runCurrent()
            advanceTimeBy(10_000L); runCurrent()
            vm.setVisible(true); runCurrent()
            // Past both due times, the player still playing: the final shows held.
            advanceTimeBy(5 * 60_000L); runCurrent()
            assertEquals(ScoreState.POST, vm.uiState.value.summary?.state)
            assertTrue(vm.uiState.value.heldBack)
            assertFalse(vm.uiState.value.showsScore)
            // The player stops: within one re-ask the final shows.
            watching = false
            advanceTimeBy(15_001L); runCurrent()
            assertFalse(vm.uiState.value.heldBack)
            assertTrue(vm.uiState.value.showsScore)
        } finally {
            watching = false
            vm.setVisible(false)
        }
        advanceTimeBy(15_001L); runCurrent()
    }

    @Test
    fun `under Real-time scores a final that arrives while the page is open shows at once (764)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, realTime = true)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        // The gate holds nothing under Real-time (owner 2026-12-03, #650/#651).
        val vm = viewModel(SportsLiveGameRequest(liveEvent()))
        vm.setVisible(true)
        runCurrent()
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        advanceTimeBy(SportsLiveGameViewModel.REFRESH_MS + 1L); runCurrent()
        assertSame(nbaSummary, vm.uiState.value.summary)
        assertFalse(vm.uiState.value.heldBack)
        assertTrue(vm.uiState.value.showsScore)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `while video plays a live summary waits the live scores' longer delay, never only the setting (643)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 30)
        val live = liveNba()
        nextLoad = { GameSummaryLoad.Loaded(live, final = false) }
        val vm = SportsLiveGameViewModel(
            request = SportsLiveGameRequest(liveEvent()),
            loadSummary = { _: EspnLeague, _: String -> nextLoad() },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            now = { testScheduler.currentTime },
            // A stream plays 2 min behind live: the lists hold every score 2 min.
            delayOf = { 120_000L }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        advanceTimeBy(30_001); runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(90_000); runCurrent()
        assertSame(live, vm.uiState.value.summary)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `one failed fetch at kick-off never freezes an upcoming page - it asks again (890)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 0)
        val pre = preNba(startMs = 600_000L)
        val started = liveNba()
        nextLoad = {
            when {
                testScheduler.currentTime < 600_000L -> GameSummaryLoad.Loaded(pre, final = false)
                testScheduler.currentTime < 610_000L -> GameSummaryLoad.Failed
                else -> GameSummaryLoad.Loaded(started, final = false)
            }
        }
        val vm = viewModel(SportsLiveGameRequest(preEvent()))
        vm.setVisible(true)
        runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        advanceTimeBy(600_000L); runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        advanceTimeBy(120_000L); runCurrent()
        assertEquals(ScoreState.IN, vm.uiState.value.summary?.state)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a first failed load that is not live heals on its own once the service answers (890)`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = false) }
        advanceTimeBy(120_000L); runCurrent()
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a failed load says so`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `Follow and Following - writes the My Teams list, OK again unfollows`() = runTest(mainDispatcherRule.dispatcher) {
        followed.value = listOf(FollowedTeam("Arsenal", "Soccer"))
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        runCurrent()
        vm.toggleFollow(ScoreSide.AWAY)
        runCurrent()
        val liverpool = followed.value.last()
        assertEquals("Liverpool", liverpool.name)
        assertEquals("Soccer", liverpool.sport)
        assertEquals(palaceGame.away.id, liverpool.espnId)
        assertTrue(vm.uiState.value.awayFollowed)
        assertTrue(!vm.uiState.value.homeFollowed)

        vm.toggleFollow(ScoreSide.AWAY)
        runCurrent()
        assertEquals(listOf(FollowedTeam("Arsenal", "Soccer")), followed.value)
        assertTrue(!vm.uiState.value.awayFollowed)

        // A name-only follow of the same team shows as Following, and OK removes it.
        followed.value = listOf(FollowedTeam("Crystal Palace", "Football"))
        runCurrent()
        assertTrue(vm.uiState.value.homeFollowed)
        vm.toggleFollow(ScoreSide.HOME)
        runCurrent()
        assertTrue(followed.value.isEmpty())
    }

    @Test
    fun `sections - the chosen one sticks, an empty one is never offered`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        vm.selectSection(GameSection.STANDINGS)
        runCurrent()
        assertEquals(GameSection.STANDINGS, vm.uiState.value.section)
        // Soccer has no box score here: choosing it falls back to the first section shown.
        vm.selectSection(GameSection.BOX_SCORE)
        runCurrent()
        assertEquals(GameSection.GAME, vm.uiState.value.section)
    }

    @Test
    fun `a page opened for its box score opens on the Box Score tab when it has one`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Loaded(nbaSummary, final = true) }
        val vm = viewModel(SportsLiveGameRequest(palaceGame, section = GameSection.BOX_SCORE))
        vm.setVisible(true)
        runCurrent()
        assertTrue(GameSection.BOX_SCORE in vm.uiState.value.sections)
        assertEquals(GameSection.BOX_SCORE, vm.uiState.value.section)

        // A summary with no box score opens on its first section.
        nextLoad = { GameSummaryLoad.Loaded(palaceSummary, final = true) }
        val soccer = viewModel(SportsLiveGameRequest(palaceGame, section = GameSection.BOX_SCORE))
        soccer.setVisible(true)
        runCurrent()
        assertEquals(GameSection.GAME, soccer.uiState.value.section)
    }

    @Test
    fun `Results OK opens the Game page with the row's strict replay and its reveal state`() {
        val row = ResultRow(palaceGame, followed = false, note = FinalNote.FT)
        val replay = replayItem()
        val state = SportsLiveResultsUiState(mode = ScoresMode.HIDE_UNTIL_FOCUSED, revealed = setOf(row.key), replays = mapOf(row.key to replay))
        assertEquals(SportsLiveGameRequest(palaceGame, replay = replay, revealed = true), state.gameRequestFor(row))
        // No replay match and not revealed: the page opens without Watch replay, score hidden.
        val plain = SportsLiveResultsUiState(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        assertEquals(SportsLiveGameRequest(palaceGame, replay = null, revealed = false), plain.gameRequestFor(row))
        assertEquals(true, SportsLiveResultsUiState().gameRequestFor(row).revealed)
    }

    @Test
    fun `highlights - a clip that failed is hidden, and with none left the tab goes`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Loaded(highlightsSummary, final = true) }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        vm.selectSection(GameSection.HIGHLIGHTS)
        runCurrent()
        assertEquals(GameSection.HIGHLIGHTS, vm.uiState.value.section)
        assertEquals(4, vm.uiState.value.summary!!.highlights.size)

        failedHighlights.value = setOf("50516726")
        runCurrent()
        assertEquals(listOf("50515367", "50515447", "50515574"), vm.uiState.value.summary!!.highlights.map { it.id })
        assertEquals(GameSection.HIGHLIGHTS, vm.uiState.value.section)

        failedHighlights.value = highlightsSummary.highlights.map { it.id }.toSet()
        runCurrent()
        assertTrue(vm.uiState.value.summary!!.highlights.isEmpty())
        // This trimmed summary has nothing else: no section is left.
        assertTrue(vm.uiState.value.sections.isEmpty())
        assertNull(vm.uiState.value.section)
    }

    @Test
    fun `highlights wait for Reveal under Hide until focused and Off - clip titles give results away`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Loaded(highlightsSummary, final = true) }
        for (mode in listOf(ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            settings.value = ScoreSettings(mode = mode)
            val vm = viewModel(SportsLiveGameRequest(palaceGame))
            vm.setVisible(true)
            vm.selectSection(GameSection.HIGHLIGHTS)
            runCurrent()
            assertTrue(vm.uiState.value.sections.isEmpty())
            assertNull(vm.uiState.value.section)
            vm.reveal()
            runCurrent()
            assertEquals(GameSection.HIGHLIGHTS, vm.uiState.value.section)
        }
        // Show: there at once.
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        val shown = viewModel(SportsLiveGameRequest(palaceGame))
        shown.setVisible(true)
        runCurrent()
        assertTrue(GameSection.HIGHLIGHTS in shown.uiState.value.sections)
    }

    @Test
    fun `no request at all, the page closes`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(null)
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.event)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `stat bars - shares follow the values, never vanish, even when missing`() {
        assertEquals(41f to 47f, statBarWeights(41.0, 47.0))
        assertEquals(1f to 1f, statBarWeights(null, 3.0))
        assertEquals(1f to 1f, statBarWeights(0.0, 0.0))
        val (zero, three) = statBarWeights(0.0, 3.0)
        assertTrue(zero > 0f && three == 3f)
    }

    private fun preNba(startMs: Long?): GameSummary = nbaSummary.copy(state = ScoreState.PRE, isFinal = false, clockText = null, startMs = startMs)

    private fun preEvent(): ScoreSnapshot = liveEvent().copy(state = ScoreState.PRE)

    @Test
    fun `preview shows at once when pre - no score delay hold (811)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 60)
        val pre = preNba(startMs = 3_600_000L)
        nextLoad = { GameSummaryLoad.Loaded(pre, final = false) }
        val vm = viewModel(SportsLiveGameRequest(preEvent()))
        vm.setVisible(true)
        runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `page switches to held view when game starts while open (826)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 60)
        val pre = preNba(startMs = 600_000L)
        val started = liveNba()
        nextLoad = { GameSummaryLoad.Loaded(if (testScheduler.currentTime < 600_000L) pre else started, final = false) }
        val vm = viewModel(SportsLiveGameRequest(preEvent()))
        vm.setVisible(true)
        runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        // Kick-off: the page asks again and the started summary waits the usual hold; the preview stays meanwhile.
        advanceTimeBy(600_000L); runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        advanceTimeBy(59_999L); runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        advanceTimeBy(1L); runCurrent()
        assertEquals(ScoreState.IN, vm.uiState.value.summary?.state)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `pre past start treated as started - the hold applies (826)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 60)
        advanceTimeBy(20 * 60_000L)
        val pre = preNba(startMs = 5 * 60_000L)
        nextLoad = { GameSummaryLoad.Loaded(pre, final = false) }
        val vm = viewModel(SportsLiveGameRequest(preEvent()))
        vm.setVisible(true)
        runCurrent()
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(60_000L); runCurrent()
        assertSame(pre, vm.uiState.value.summary)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `hidden team stays gated - Scores Off asks for nothing before Reveal even when pre (811)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF, delaySeconds = 60)
        nextLoad = { GameSummaryLoad.Loaded(preNba(startMs = 3_600_000L), final = false) }
        val vm = viewModel(SportsLiveGameRequest(preEvent(), revealed = false))
        vm.setVisible(true)
        runCurrent()
        assertTrue(requests.isEmpty())
        assertNull(vm.uiState.value.summary)
        vm.setVisible(false)
        runCurrent()
    }

    // #888: an upcoming NBA game with form and head-to-head in its Preview.
    private val previewNba = GameSummaryFixtures.summary("espn_summary_nba_preview_401910019.json", EspnLeagueMap.NBA, "401910019")

    @Test
    fun `a rested upcoming card opens hidden under Hide - no form or head-to-head (888)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val pre = previewNba.copy(startMs = 3_600_000L)
        assertTrue(pre.preview!!.blocks.containsAll(listOf(PreviewBlock.FORM, PreviewBlock.HEAD_TO_HEAD)))
        nextLoad = { GameSummaryLoad.Loaded(pre, final = false) }
        // The request the Upcoming card's Game preview builds after a 1 s rest: revealed by focus.
        val vm = viewModel(SportsLiveGameRequest(preEvent(), revealed = true))
        vm.setVisible(true)
        runCurrent()
        val state = vm.uiState.value
        assertFalse(state.showsScore)
        assertEquals(listOf(GameSection.PREVIEW), state.sections)
        val blocks = state.shownSummary!!.preview!!.blocks
        assertFalse(PreviewBlock.FORM in blocks)
        assertFalse(PreviewBlock.HEAD_TO_HEAD in blocks)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a rested upcoming page held across kick-off asks Reveal for the live score (888)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED, delaySeconds = 60)
        val pre = preNba(startMs = 600_000L)
        nextLoad = { GameSummaryLoad.Loaded(if (testScheduler.currentTime < 600_000L) pre else liveNba(), final = false) }
        val vm = viewModel(SportsLiveGameRequest(preEvent(), revealed = true))
        vm.setVisible(true)
        runCurrent()
        // Kick-off, then the hold: the live summary is on the page, its score and stats behind Reveal.
        advanceTimeBy(660_000L); runCurrent()
        val state = vm.uiState.value
        assertEquals(ScoreState.IN, state.summary?.state)
        assertFalse(state.showsScore)
        assertTrue(state.sections.isEmpty())
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a rested live card and Scores Show still open revealed (888)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        val live = viewModel(SportsLiveGameRequest(liveEvent(), revealed = true))
        runCurrent()
        assertTrue(live.uiState.value.showsScore)

        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        nextLoad = { GameSummaryLoad.Loaded(previewNba.copy(startMs = 3_600_000L), final = false) }
        val shown = viewModel(SportsLiveGameRequest(preEvent(), revealed = true))
        shown.setVisible(true)
        runCurrent()
        assertTrue(PreviewBlock.FORM in shown.uiState.value.shownSummary!!.preview!!.blocks)
        shown.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a rested delayed or unknown card opens hidden under Hide (888 B3)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        for (state in listOf(ScoreState.OFF, ScoreState.UNKNOWN)) {
            val vm = viewModel(SportsLiveGameRequest(liveEvent().copy(state = state, clockText = "Delayed"), revealed = true))
            vm.setVisible(true)
            runCurrent()
            assertFalse(vm.uiState.value.showsScore)
            vm.setVisible(false)
            runCurrent()
        }
    }

    @Test
    fun `a spoiler-safe upcoming page shows no records or places, a plain hidden one keeps them (888 B4)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        nextLoad = { GameSummaryLoad.Loaded(previewNba.copy(startMs = 3_600_000L), final = false) }
        val safe = viewModel(SportsLiveGameRequest(preEvent(), spoilerSafe = true))
        safe.setVisible(true)
        runCurrent()
        assertFalse(PreviewBlock.HEADER in safe.uiState.value.shownSummary!!.preview!!.blocks)
        safe.setVisible(false)
        runCurrent()

        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val hidden = viewModel(SportsLiveGameRequest(preEvent()))
        hidden.setVisible(true)
        runCurrent()
        assertTrue(PreviewBlock.HEADER in hidden.uiState.value.shownSummary!!.preview!!.blocks)
        hidden.setVisible(false)
        runCurrent()
    }

    private fun liveNba(): GameSummary = nbaSummary.copy(state = ScoreState.IN, isFinal = false, clockText = "Q3 8:42")

    private fun liveEvent(): ScoreSnapshot = palaceGame.copy(
        eventId = "401909994",
        league = EspnLeagueMap.NBA,
        leagueSlug = "nba",
        state = ScoreState.IN,
        isFinal = false
    )

    private fun replayItem() = SportsLiveItem(
        meta = MetaPreview(
            id = "r", type = ContentType.UNKNOWN, rawType = "sport", name = "Crystal Palace vs Liverpool", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Replays",
        kind = SportsLiveKind.REPLAY, isLive = false, isChannel = false, startMs = null, sport = "Soccer", teams = null
    )

    @Test
    fun `a failed Game load offers Try again - it shows Trying, then the stats once the service answers (#97)`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)
        assertEquals(1, requests.size)

        // A second failure: the card stays, the button is back to Try again.
        vm.retry()
        runCurrent()
        assertEquals(2, requests.size)
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)

        nextLoad = { GameSummaryLoad.Loaded(palaceSummary, final = true) }
        vm.retry()
        runCurrent()
        assertEquals(3, requests.size)
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `the failure card is what the page shows - its Try again takes the header's Down (review R2)`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertTrue(vm.uiState.value.showsFailure)
        // Trying: the card stays, so focus stays on its button.
        nextLoad = { GameSummaryLoad.Loaded(palaceSummary, final = true) }
        vm.retry()
        assertTrue(vm.uiState.value.showsFailure)
        runCurrent()
        assertFalse(vm.uiState.value.showsFailure)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a failed load under hidden scores shows the hidden card, not the failure card (review R2)`() = runTest(mainDispatcherRule.dispatcher) {
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertTrue(vm.uiState.value.showsFailure)
        assertFalse(vm.uiState.value.copy(settled = false).showsFailure)
        assertFalse(vm.uiState.value.copy(spoilerProtected = true).showsFailure)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `a live game's retry that works waits out the score delay on the skeleton, not on Trying (review R5)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(delaySeconds = 60)
        nextLoad = { GameSummaryLoad.Failed }
        val vm = viewModel(SportsLiveGameRequest(liveEvent()))
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)

        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        vm.retry()
        runCurrent()
        assertEquals(GameLoadStatus.LOADING, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)
        assertFalse(vm.uiState.value.showsFailure)
        // Nothing of the score before the delay.
        assertNull(vm.uiState.value.summary)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        vm.setVisible(false)
        runCurrent()
    }

    @Test
    fun `Try again does nothing unless the load failed (#97)`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(SportsLiveGameRequest(palaceGame))
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        vm.retry()
        runCurrent()
        assertEquals(1, requests.size)
    }

    private fun TestScope.livePage(mode: ScoresMode = ScoresMode.SHOW): SportsLiveGameViewModel {
        settings.value = ScoreSettings(mode = mode)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        val vm = viewModel(SportsLiveGameRequest(liveEvent(), revealed = mode == ScoresMode.SHOW))
        vm.setVisible(true)
        advanceTimeBy(60_000); runCurrent()
        return vm
    }

    @Test
    fun `1049 the watched game's page hides its score while paused or behind live and shows it back at live`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = livePage()
        assertTrue(vm.uiState.value.showsScore)
        // Paused, or more than 10 s behind (the player's one rule): the in-play header holds its score.
        behindWatched.value = true; runCurrent()
        assertFalse(vm.uiState.value.showsScore)
        assertTrue(vm.uiState.value.sections.none { it != GameSection.PREVIEW })
        // Resume and catch up to live: it shows again, with no Reveal.
        behindWatched.value = false; runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        vm.setVisible(false); runCurrent()
    }

    @Test
    fun `1049 Reveal pressed while behind shows the score, until the viewer is behind again`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = livePage()
        behindWatched.value = true; runCurrent()
        assertFalse(vm.uiState.value.showsScore)
        vm.reveal(); runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        // Back at live: the normal rule. Behind again: hidden again, the earlier Reveal does not carry over.
        behindWatched.value = false; runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        behindWatched.value = true; runCurrent()
        assertFalse(vm.uiState.value.showsScore)
        vm.setVisible(false); runCurrent()
    }

    @Test
    fun `1049 a Reveal pressed at live does not outlast a later pause`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = livePage(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertFalse(vm.uiState.value.showsScore)
        vm.reveal(); runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        behindWatched.value = true; runCurrent()
        assertFalse(vm.uiState.value.showsScore)
        vm.setVisible(false); runCurrent()
    }

    @Test
    fun `1049 a game not being watched is never held, whatever Scores says`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = livePage()
        // behindWatched is per game: false for a page whose game is not on a player.
        assertFalse(vm.uiState.value.behindLive)
        assertTrue(vm.uiState.value.showsScore)
        vm.setVisible(false); runCurrent()
    }

    @Test
    fun `1049 B2 the page is not settled before it knows whether the viewer is behind live`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        nextLoad = { GameSummaryLoad.Loaded(liveNba(), final = false) }
        val behind = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>()
        val vm = viewModel(SportsLiveGameRequest(liveEvent(), revealed = true), behind)
        vm.setVisible(true)
        advanceTimeBy(60_000); runCurrent()
        // Settings and the held-final gate have answered; the players not yet: nothing of the score shows.
        assertFalse(vm.uiState.value.settled)
        assertFalse(vm.uiState.value.showsScore)
        behind.emit(true); runCurrent()
        assertTrue(vm.uiState.value.settled)
        assertFalse(vm.uiState.value.showsScore)
        behind.emit(false); runCurrent()
        assertTrue(vm.uiState.value.showsScore)
        vm.setVisible(false); runCurrent()
    }

    @Test
    fun `1049 B3 a protected or spoiler-safe page behind live keeps its Reveal result label`() {
        val behind = SportsLiveGameUiState(behindLive = true)
        assertTrue(behind.revealsBehindLive)
        // Its Reveal ends the protection for good, so it never reads as a peek until back at live.
        assertFalse(behind.copy(spoilerProtected = true).revealsBehindLive)
        assertFalse(behind.copy(spoilerSafe = true).revealsBehindLive)
        assertFalse(SportsLiveGameUiState().revealsBehindLive)
    }
}
