package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.EndedInputs
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveCalmOpen
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveListCache
import com.nuvio.tv.core.sportslive.SportsLiveListSnapshot
import com.nuvio.tv.core.sportslive.SportsLiveSharedBuckets
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnIndividualResults
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.EspnScoreboardDto
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * #954: the section left for Settings and come back to. What it kept (Live now's board, Results' list) was made under the
 * old score settings; once Settings hides more, none of it is drawn, not for a frame, and nothing else ever blanks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveKeptSpoilersTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val pacersEvent = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
    private val inPlay = pacersEvent.copy(
        state = ScoreState.IN, isFinal = false, clockText = "Q3 4:12",
        home = pacersEvent.home.copy(score = 80), away = pacersEvent.away.copy(score = 88)
    )
    private val now = pacersEvent.startMs!! + HOUR

    // The switches as read from the profile (a read stamps its time); both off.
    private val read = SpoilerProtection(nowMs = now)

    private fun item(name: String, sport: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = CLAIMED.addon.id, addonName = CLAIMED.addon.name, addonBaseUrl = CLAIMED.addon.baseUrl,
        catalogKey = CLAIMED.key, catalogName = CLAIMED.catalog.name,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = now - HOUR, sport = sport, startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private val pacers = item("Indiana Pacers at Philadelphia 76ers", "Basketball")

    // ---- The Scores setting ----

    @Test
    fun `954 - the Scores setting is current before anyone watches it again`() = runTest(mainDispatcherRule.dispatcher) {
        val settings = MutableStateFlow(ScoreSettings(mode = ScoresMode.SHOW))
        val repo = LiveScoresRepository(
            provider = object : ScoreProvider {
                override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
            },
            settings = settings, scope = backgroundScope, now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC },
            jitter = { 0L }, espnStarts = SportsLiveEspnStarts()
        )
        val viewModel = SportsLiveScoresViewModel(repo, mockk(relaxed = true))
        val screen = backgroundScope.launch { viewModel.mode.collect {} }
        runCurrent()
        assertEquals(ScoresMode.SHOW, viewModel.mode.value)
        screen.cancel()
        advanceTimeBy(6_000); runCurrent()
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        runCurrent()

        assertEquals(ScoresMode.HIDE_UNTIL_FOCUSED, viewModel.mode.value)
        viewModel.viewModelScope.cancel()
    }

    // ---- Live now's board ----

    private val latest = MutableStateFlow<SportsLiveLoad?>(null)
    private val sportsLive = mockk<SportsLiveRepository> {
        every { claimedCatalogs } returns MutableStateFlow(listOf(CLAIMED))
        every { latest } returns this@SportsLiveKeptSpoilersTest.latest
        every { endedKeys } returns MutableStateFlow(emptySet())
        every { followedTeams } returns MutableStateFlow<List<FollowedTeam>>(emptyList())
        every { reprobeIfStale(any()) } just runs
        every { hasRecentLinks(any()) } returns false
        every { clearEnded() } just runs
        coEvery { load(any(), any(), any()) } coAnswers { this@SportsLiveKeptSpoilersTest.latest.value!! }
    }

    private fun pushed(mode: ScoresMode?, protection: SpoilerProtection = read, revealed: Set<String> = emptySet()) =
        SportsLiveBoardScores(
            scores = if (mode == null) emptyMap() else mapOf(pacers.streamKey to protection.stamp(inPlay)),
            mode = mode, revealed = revealed, protection = protection
        )

    /** The board as the screen draws it under [shown]. */
    private fun SportsLiveBoard?.drawnUnder(shown: SportsLiveBoardScores): SportsLiveBoard? =
        this?.takeIf { it.spoilerStamp.mayDrawUnder(SpoilerStamp.of(shown.mode, shown.protection)) }

    private fun SportsLiveBoard.showsScore() = rows.orEmpty().any { it.chip is ScoreChip.Live || it.chip is ScoreChip.Final }

    private fun TestScope.section(built: SportsLiveBoardScores): Pair<SportsLiveViewModel, Job> {
        latest.value = SportsLiveLoad(items = listOf(pacers), failures = emptyList(), loadedAtMs = now, claimedKeys = setOf(CLAIMED.key))
        val viewModel = SportsLiveViewModel(
            sportsLive, refreshClock = { testScheduler.currentTime }, sharedBuckets = SportsLiveSharedBuckets(),
            computeDispatcher = mainDispatcherRule.dispatcher
        )
        viewModel.nowMs = { now + testScheduler.currentTime }
        viewModel.setBoardScores(built)
        val screen = backgroundScope.launch { viewModel.board.collect {} }
        advanceTimeBy(SportsLiveCalmOpen.HOLD_MS + 1); runCurrent()
        return viewModel to screen
    }

    private fun keptBoardIsNotDrawn(hidden: SportsLiveBoardScores, awayMs: Long) = runTest(mainDispatcherRule.dispatcher) {
        val (viewModel, screen) = section(pushed(ScoresMode.SHOW))
        assertTrue("precondition: the score shows", viewModel.board.value.drawnUnder(pushed(ScoresMode.SHOW))!!.showsScore())
        screen.cancel()
        advanceTimeBy(awayMs); runCurrent()
        assertNotNull("precondition: the board is kept", viewModel.board.value)

        assertNull("drawn after $awayMs ms", viewModel.board.value.drawnUnder(hidden))

        // Back: the screen pushes what it shows now; whatever may be drawn from here on holds no score, and a list comes.
        val drawn = mutableListOf<SportsLiveBoard>()
        val back = backgroundScope.launch { viewModel.board.collect { board -> board.drawnUnder(hidden)?.let { drawn += it } } }
        viewModel.setBoardScores(hidden)
        advanceTimeBy(3_000); runCurrent()
        assertTrue("the list comes back", drawn.any { it.items.isNotEmpty() })
        assertTrue(drawn.none { it.showsScore() })
        back.cancel()
        viewModel.viewModelScope.cancel()
    }

    private val myTeams = read.copy(
        myTeams = true,
        // The game itself is protected too, so its rebuilt row must hide it.
        games = listOf(ProtectedGame(pacersEvent.eventId, null, null, pacersEvent.startMs, savedAtMs = now))
    )

    @Test
    fun `954 - Show to Hide, back after 2 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.HIDE_UNTIL_FOCUSED), 2_000)

    @Test
    fun `954 - Show to Hide, back after 60 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.HIDE_UNTIL_FOCUSED), 60_000)

    @Test
    fun `954 - Show to my teams only, back after 2 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.SHOW, myTeams), 2_000)

    @Test
    fun `954 - Show to my teams only, back after 60 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.SHOW, myTeams), 60_000)

    @Test
    fun `954 - Show to Off, back after 2 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.OFF).copy(scores = emptyMap()), 2_000)

    @Test
    fun `954 - Show to Off, back after 60 s`() = keptBoardIsNotDrawn(pushed(ScoresMode.OFF).copy(scores = emptyMap()), 60_000)

    @Test
    fun `954 - nothing blanks when no more was hidden`() = runTest(mainDispatcherRule.dispatcher) {
        fun kept(built: SportsLiveBoardScores, now: SportsLiveBoardScores) = runCase(built, now)
        val later = read.copy(nowMs = read.nowMs + 60_000)
        val saved = myTeams.copy(myTeams = false)
        assertNotNull("same setting", kept(pushed(ScoresMode.SHOW), pushed(ScoresMode.SHOW, later)))
        assertNotNull("same Hide", kept(pushed(ScoresMode.HIDE_UNTIL_FOCUSED), pushed(ScoresMode.HIDE_UNTIL_FOCUSED, later)))
        assertNotNull("setting not read", kept(pushed(null), pushed(ScoresMode.HIDE_UNTIL_FOCUSED)))
        assertNotNull("Hide to Show", kept(pushed(ScoresMode.HIDE_UNTIL_FOCUSED), pushed(ScoresMode.SHOW)))
        assertNotNull("my teams only to Show", kept(pushed(ScoresMode.SHOW, myTeams), pushed(ScoresMode.SHOW)))
        assertNotNull("Reveal result", kept(pushed(ScoresMode.SHOW, saved), pushed(ScoresMode.SHOW)))
        assertNotNull("Watch later", kept(pushed(ScoresMode.SHOW), pushed(ScoresMode.SHOW, saved)))
        assertNotNull(
            "a card revealed under Hide",
            kept(pushed(ScoresMode.HIDE_UNTIL_FOCUSED), pushed(ScoresMode.HIDE_UNTIL_FOCUSED, revealed = setOf(pacers.streamKey)))
        )
        // A cold open: the mode is read a moment before the my-teams switches ("Hide my teams' results" is on by default).
        val defaults = read.copy(myTeamsResults = true)
        assertNotNull("switches not read yet", kept(pushed(ScoresMode.SHOW, SpoilerProtection()).copy(scores = emptyMap()), pushed(ScoresMode.SHOW, defaults)))
        // ... which never excuses a change of the mode.
        assertNull(kept(pushed(ScoresMode.SHOW, SpoilerProtection()), pushed(ScoresMode.HIDE_UNTIL_FOCUSED, defaults)))
    }

    private fun runCase(built: SportsLiveBoardScores, now: SportsLiveBoardScores): SportsLiveBoard? = SportsLiveBoard.build(
        SportsLiveBoardInputs(
            tab = SportsLiveTab.LIVE_NOW, filter = null, items = listOf(pacers), scores = built, ended = emptyMap(),
            excitement = emptyMap(), followed = emptyList(), clockMs = this.now, logoRevision = 0
        )
    ).drawnUnder(now)

    @Test
    fun `954 - the rule, every pair of settings`() {
        val modes = listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)
        val switches = listOf(false, true)
        fun stamps(mode: ScoresMode?) = switches.flatMap { a -> switches.map { b -> SpoilerStamp(mode, a, b) } }
        for (now in (modes + null).flatMap(::stamps)) {
            stamps(null).forEach { assertTrue("$it under $now", it.mayDrawUnder(now)) }
            for (built in modes.flatMap(::stamps)) {
                val sameOrLooserMode = built.mode == now.mode || now.mode == ScoresMode.SHOW
                val switchWentOn = (now.myTeams && !built.myTeams) || (now.myTeamsResults && !built.myTeamsResults)
                assertEquals("$built under $now", sameOrLooserMode && !switchWentOn, built.mayDrawUnder(now))
            }
        }
    }

    // ---- Results ----

    @Test
    fun `954 - Results' finals from before are not listed until built again`() = runTest(mainDispatcherRule.dispatcher) {
        val today = LocalDate.of(2026, 11, 16)
        val settings = MutableStateFlow(ScoreSettings())
        val follows = MutableStateFlow<List<FollowedTeam>>(emptyList())
        val sports = MutableStateFlow(MySports.decode(setOf("basketball")))
        val protection = MutableStateFlow(read)
        val prefs = mockk<SportsLivePreferencesDataStore> {
            every { scoreSettings } returns settings
            every { followedTeams } returns follows
            every { mySports } returns sports
            every { spoilerProtection } returns protection
        }
        val base = java.time.Instant.parse("2026-11-16T22:00:00Z").toEpochMilli()
        val final = pacersEvent.copy(eventId = "final", startMs = base - 20 * HOUR)
        val repo = ResultsRepository(
            provider = object : ScoreProvider {
                override suspend fun scoreboard(league: EspnLeague, date: LocalDate) =
                    ScoreboardResult(if (league == EspnLeagueMap.NBA && date == today) listOf(final) else emptyList())
            },
            settings = settings, followedTeams = follows, mySports = sports,
            now = { base + testScheduler.currentTime }, zone = { ZoneOffset.UTC }
        )
        val viewModel = SportsLiveResultsViewModel(repo, prefs, mainDispatcherRule.dispatcher)
        val screen = backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.setActive(true)
        advanceTimeBy(2_000); runCurrent()
        fun shownUnder(mode: ScoresMode, switches: SpoilerProtection = read) = viewModel.uiState.value.drawableUnder(SpoilerStamp.of(mode, switches))
        val row = shownUnder(ScoresMode.SHOW).items.filterIsInstance<ResultListItem.Row>().single().row
        assertTrue("precondition: the final shows", viewModel.uiState.value.showsScore(row))
        viewModel.setActive(false)
        screen.cancel()
        advanceTimeBy(6_000); runCurrent()
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        runCurrent()

        assertTrue("same setting: still listed", shownUnder(ScoresMode.SHOW).items.isNotEmpty())
        for (refused in listOf(
            shownUnder(ScoresMode.HIDE_UNTIL_FOCUSED), shownUnder(ScoresMode.OFF),
            shownUnder(ScoresMode.SHOW, read.copy(myTeams = true)), shownUnder(ScoresMode.SHOW, read.copy(myTeamsResults = true))
        )) {
            assertTrue(refused.items.isEmpty())
            assertEquals(ResultsStatus.LOADING, refused.status)
        }

        val back = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()
        val rebuilt = shownUnder(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertTrue("listed again", rebuilt.items.any { it is ResultListItem.Row })
        assertFalse("with its score hidden", rebuilt.showsScore(row))
        back.cancel()
        viewModel.viewModelScope.cancel()
    }

    // ---- #975: tennis ----

    @Test
    fun `975 - a protected live tennis match draws no set columns under Show`() {
        val match = EspnIndividualResults.tennisLive(
            EspnFixtures.moshi.adapter(EspnScoreboardDto::class.java).fromJson(EspnFixtures.json(TENNIS_FIXTURE))!!,
            EspnLeagueMap.ATP, LocalDate.of(2026, 11, 15)
        ).single { it.eventId == "tennis-live:187505" }.copy(state = ScoreState.IN, isFinal = false)
        val card = item("Alexander Zverev vs Rafael Jodar", "Tennis").copy(startMs = match.startMs)
        val at = (match.startMs ?: now) + HOUR
        fun rowOf(event: ScoreSnapshot) =
            scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to event), ScoresMode.SHOW, emptySet(), at).single()
        assertNotNull("precondition: unprotected, the columns show", rowOf(match).tennis)

        val saved = SpoilerProtection(games = listOf(ProtectedGame(match.eventId, null, null, match.startMs, savedAtMs = at)), nowMs = at)
        val hidden = rowOf(saved.stamp(match))
        assertEquals(ScoreChip.Hidden, hidden.chip)
        assertNull(hidden.tennis)
    }

    @Test
    fun `I2 B1 back after 2 minutes the board drawn over the stale state holds no old LIVE mark, score or clock`() = runTest(mainDispatcherRule.dispatcher) {
        // #1265 r2 (review B1): the stale state's board is built with every row unanswered; the ESPN copy it reads first is
        // the one from before the absence (the screen pushes the current one later), so it must keep none of it.
        val (viewModel, screen) = section(pushed(ScoresMode.SHOW))
        assertTrue("precondition: the score shows", viewModel.board.value!!.showsScore())
        screen.cancel()
        advanceTimeBy(2 * 60_000L); runCurrent()
        val unanswered = mutableListOf<SportsLiveBoard>()
        val boards = mutableListOf<SportsLiveBoard>()
        val back = backgroundScope.launch {
            viewModel.board.collect { board -> board?.let { boards += it; if (it.unansweredAll) unanswered += it } }
        }
        runCurrent()
        assertTrue("precondition: a board drawn over the stale state", unanswered.isNotEmpty())
        unanswered.forEach { board ->
            assertFalse("no old score or clock", board.showsScore())
            board.rows.orEmpty().forEach { row -> assertTrue("never live: ${row.status}", row.status is GameStatus.Checking) }
        }
        // The state built now reads the current scores again (still in play here).
        advanceTimeBy(3_000); runCurrent()
        assertTrue("answered again", boards.last().showsScore())
        back.cancel()
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `I2 r4 B-b under Scores Off a saved row with an ESPN answer in play reads Checking and counts as no live game`() = runTest(mainDispatcherRule.dispatcher) {
        // #1265 r4 (review r2 B-b): the count reads the board's status, which reads no ESPN snapshot under Scores Off.
        val pending = mockk<SportsLiveRepository> {
            every { claimedCatalogs } returns MutableStateFlow(listOf(CLAIMED))
            every { latest } returns MutableStateFlow<SportsLiveLoad?>(null)
            every { endedKeys } returns MutableStateFlow(emptySet())
            every { followedTeams } returns MutableStateFlow<List<FollowedTeam>>(emptyList())
            every { reprobeIfStale(any()) } just runs
            every { hasRecentLinks(any()) } returns false
            every { clearEnded() } just runs
            coEvery { load(any(), any(), any()) } coAnswers { awaitCancellation() }
        }
        val saved = object : SportsLiveListCache {
            val snapshot = SportsLiveListSnapshot(now - 5 * 60_000L, mapOf(SportsLiveTab.LIVE_NOW to listOf(pacers)))
            override fun peek() = snapshot
            override suspend fun read() = snapshot
            override fun save(snapshot: SportsLiveListSnapshot) = Unit
        }
        val viewModel = SportsLiveViewModel(
            pending, refreshClock = { testScheduler.currentTime }, listCache = saved, sharedBuckets = SportsLiveSharedBuckets(),
            computeDispatcher = mainDispatcherRule.dispatcher,
            endedInputs = flowOf(EndedInputs(scores = mapOf(pacers.streamKey to inPlay))), scoresMode = flowOf(ScoresMode.OFF)
        )
        viewModel.nowMs = { now + testScheduler.currentTime }
        viewModel.setBoardScores(pushed(ScoresMode.OFF).copy(scores = emptyMap()))
        val screen = backgroundScope.launch { viewModel.board.collect {} }
        backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()
        val state = viewModel.uiState.value
        assertTrue("precondition: unanswered", state.liveNowUnanswered)
        val row = viewModel.board.value!!.rows.orEmpty().single()
        assertTrue("the board reads ${row.status}", row.status is GameStatus.Checking)
        assertEquals(0, state.liveGameCount)
        assertEquals(0, state.countOf(SportsLiveTab.LIVE_NOW))
        assertEquals(0, state.filterCounts[null] ?: 0)
        screen.cancel()
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `I2 r4 B-c back after 2 minutes the counts the screen reads over the all-Checking board are 0`() = runTest(mainDispatcherRule.dispatcher) {
        // #1265 r4 (review r2 B-c): the stale state's counts read the same gate as the board drawn over it.
        // ESPN answers it in play for the state's own build too, so it counts before the absence and after it.
        latest.value = SportsLiveLoad(items = listOf(pacers), failures = emptyList(), loadedAtMs = now, claimedKeys = setOf(CLAIMED.key))
        val viewModel = SportsLiveViewModel(
            sportsLive, refreshClock = { testScheduler.currentTime }, sharedBuckets = SportsLiveSharedBuckets(),
            computeDispatcher = mainDispatcherRule.dispatcher,
            endedInputs = flowOf(EndedInputs(scores = mapOf(pacers.streamKey to inPlay))), scoresMode = flowOf(ScoresMode.SHOW)
        )
        viewModel.nowMs = { now + testScheduler.currentTime }
        viewModel.setBoardScores(pushed(ScoresMode.SHOW))
        val screen = backgroundScope.launch { viewModel.board.collect {} }
        val shown = backgroundScope.launch { viewModel.screenState.collect {} }
        advanceTimeBy(SportsLiveCalmOpen.HOLD_MS + 1); runCurrent()
        assertEquals("precondition: counted", 1, viewModel.screenState.value.countOf(SportsLiveTab.LIVE_NOW))
        screen.cancel()
        shown.cancel()
        advanceTimeBy(2 * 60_000L); runCurrent()
        val unanswered = mutableListOf<SportsLiveBoard>()
        val back = backgroundScope.launch {
            viewModel.board.collect { board -> board?.let { if (it.unansweredAll) unanswered += it } }
        }
        // Every state the screen reads while the state kept from before the absence is the one shown (the build of the
        // current state replaces it a moment later; on the TV seconds later).
        val staleReads = mutableListOf<SportsLiveUiState>()
        val backShown = backgroundScope.launch {
            viewModel.screenState.collect { if (sportsLiveStaleLiveNow(it, viewModel.nowMs())) staleReads += it }
        }
        runCurrent()
        assertTrue("precondition: a board drawn over the stale state", unanswered.isNotEmpty())
        assertTrue("precondition: the screen read the stale state", staleReads.isNotEmpty())
        staleReads.forEach { read ->
            assertEquals("stale tab count", 0, read.countOf(SportsLiveTab.LIVE_NOW))
            assertEquals("stale Results line", 0, read.liveGameCount)
            assertEquals("stale chip", 0, read.filterCounts[null] ?: 0)
        }
        // The state built now counts it again.
        advanceTimeBy(3_000); runCurrent()
        assertEquals("counted again", 1, viewModel.screenState.value.countOf(SportsLiveTab.LIVE_NOW))
        back.cancel()
        backShown.cancel()
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun `I2 r5 while Updating shows no live count is drawn`() {
        // #1265 r5 (Q2): while unanswered rows show and a load runs, no live count until the answered build lands.
        val state = SportsLiveUiState(selectedTab = SportsLiveTab.LIVE_NOW, nowMs = now, tabs = mapOf(SportsLiveTab.LIVE_NOW to listOf(pacers)))
        assertEquals("precondition: counted", 1, sportsLiveCountedAt(state, now).countOf(SportsLiveTab.LIVE_NOW))
        val updating = sportsLiveCountedAt(state.copy(liveNowUpdating = true), now)
        assertEquals("tab count", 0, updating.countOf(SportsLiveTab.LIVE_NOW))
        assertEquals("Results line", 0, updating.liveGameCount)
    }

    @Test
    fun `I2 r6 back after 2 minutes on Results the Live now count and the Results line are 0`() {
        // #1265 r6 (Gemini r5 BLOCK): the age of the state, not the selected tab, gates the live counts.
        val state = SportsLiveUiState(selectedTab = SportsLiveTab.RESULTS, nowMs = now, tabs = mapOf(SportsLiveTab.LIVE_NOW to listOf(pacers)))
        assertEquals("precondition: counted", 1, sportsLiveCountedAt(state, now).countOf(SportsLiveTab.LIVE_NOW))
        val stale = sportsLiveCountedAt(state, now + 2 * 60_000L)
        assertEquals("tab count", 0, stale.countOf(SportsLiveTab.LIVE_NOW))
        assertEquals("Results line", 0, stale.liveGameCount)
    }

    private companion object {
        const val HOUR = 60 * 60_000L
        const val TENNIS_FIXTURE = "espn_tennis_atp_live_20261115.json"

        val CLAIMED: ClaimedCatalog = run {
            val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "events", name = "Events")
            val addon = Addon(
                id = "source.a", name = "Source A", version = "1.0.0", description = null, logo = null,
                baseUrl = "https://a.example.invalid", catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
            )
            ClaimedCatalog(addon, catalog, "source.a_tv_events", SportsLiveKind.EVENTS)
        }
    }
}
