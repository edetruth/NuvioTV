package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamLogoBook
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.launch
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class ZapPanelScoresTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Before
    fun setUp() = SportsLiveZapSessions.clear()

    @After
    fun tearDown() = SportsLiveZapSessions.clear()

    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val pacersEvent = nba.first { it.eventId == "401909985" } // IND @ PHI
    private val lakersEvent = nba.first { it.eventId == "401909986" } // LAL @ PHX
    private val hornetsEvent = nba.first { it.eventId == "401909987" } // CHA @ LAC

    private fun item(name: String, startMs: Long?, isChannel: Boolean = false, followed: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = "LIVE", imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = CATALOG, catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = isChannel,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = if (isChannel) null else SportsLiveTeams.parse(name), followed = followed
    )

    @Test
    fun `a crunch-time game never moves up in the panel, guide or CH under any Scores setting (live 25)`() {
        // Two scored games: the early one (ESPN 18:00) is not close; the later one (ESPN 21:00) is in crunch time
        // (Q4 2:00, 100-98). Neither is big by its stakes (no records in the fixture), so only the crunch can lift.
        val at = lakersEvent.startMs!! + HOUR
        val calm = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs!!)
        val crunch = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs!!)
        val scores = mapOf(
            calm.streamKey to live(pacersEvent, "Q3 9:00", 60, 40),
            crunch.streamKey to live(lakersEvent, "Q4 2:00", 100, 98)
        )
        fun order(mode: ScoresMode) = panelLineup(groupPanelRows(listOf(calm, crunch), scores, mode, emptySet(), at)).map { it.item.id }
        // Show: no lift any more (Fable sorting audit): the close game keeps its place; excitement is a badge, not a key.
        assertEquals(listOf(calm.id, crunch.id), order(ScoresMode.SHOW))
        // Hide until focused: the order never tells a hidden score is close; start order.
        assertEquals(listOf(calm.id, crunch.id), order(ScoresMode.HIDE_UNTIL_FOCUSED))
        // Off: no score at all; start order.
        assertEquals(listOf(calm.id, crunch.id), order(ScoresMode.OFF))
    }

    private fun live(event: ScoreSnapshot, clock: String, home: Int, away: Int) = event.copy(
        state = ScoreState.IN, isFinal = false, clockText = clock,
        home = event.home.copy(score = home), away = event.away.copy(score = away)
    )

    private val now = pacersEvent.startMs!! + HOUR

    @Test
    fun `live games come first, furthest in on top, then starting soon soonest first, then the rest`() {
        val early = item("Indiana Pacers at Philadelphia 76ers", now - 2 * HOUR)
        val late = item("Los Angeles Lakers at Phoenix Suns", now - HOUR / 2)
        val noStart = item("Mystery Match", null)
        val soonLater = item("Team A vs Team B", now + 2 * HOUR)
        val soonFirst = item("Team C vs Team D", now + HOUR / 4)
        val channel = item("Sports Channel 1", null, isChannel = true)
        val tonight = item("Team E vs Team F", now + 5 * HOUR)
        val finished = item("Charlotte Hornets at LA Clippers", now - 3 * HOUR)
        val scores = mapOf(
            early.streamKey to live(pacersEvent, "Q4 2:00", 100, 98),
            late.streamKey to live(lakersEvent, "Q1 9:00", 4, 2),
            finished.streamKey to hornetsEvent
        )
        val rows = groupPanelRows(
            listOf(channel, soonLater, late, finished, tonight, noStart, soonFirst, early), scores, ScoresMode.SHOW, emptySet(), now
        )

        assertEquals(
            listOf(early, late, noStart, soonFirst, soonLater, channel, finished, tonight).map { it.id },
            rows.map { it.item.id }
        )
        assertEquals(
            listOf(ZapPanelGroup.LIVE_NOW, ZapPanelGroup.LIVE_NOW, ZapPanelGroup.LIVE_NOW, ZapPanelGroup.STARTING_SOON,
                ZapPanelGroup.STARTING_SOON, ZapPanelGroup.OTHER, ZapPanelGroup.OTHER, ZapPanelGroup.OTHER),
            rows.map { it.group }
        )
        // Chips on the matched rows only: the title's order (away team first in "at").
        assertEquals(ScoreChip.Live("Q4 2:00", com.nuvio.tv.core.sportslive.scores.ChipScore(98, 100)), rows[0].chip)
        assertTrue(rows.first { it.item == finished }.chip is ScoreChip.Final)
        assertNull(rows.first { it.item == noStart }.chip)
        // Starting soon rows carry their kickoff.
        assertEquals(now + HOUR / 4, rows.first { it.item == soonFirst }.art?.startMs)
    }

    @Test
    fun `inside a group followed games lead, then games with a live score, then the rest, each in its own order`() {
        // Earliest start first would put the unscored games on top.
        val unscoredEarly = item("Team A vs Team B", now - 3 * HOUR)
        val followedUnscored = item("Team C vs Team D", now - HOUR / 4, followed = true)
        val scoredLate = item("Los Angeles Lakers at Phoenix Suns", now - HOUR / 2)
        val scoredEarly = item("Indiana Pacers at Philadelphia 76ers", now - 2 * HOUR)
        val unscoredLate = item("Team E vs Team F", now - HOUR / 3)
        val scores = mapOf(
            scoredEarly.streamKey to live(pacersEvent, "Q4 2:00", 100, 98),
            scoredLate.streamKey to live(lakersEvent, "Q1 9:00", 4, 2)
        )
        val items = listOf(unscoredLate, scoredLate, unscoredEarly, followedUnscored, scoredEarly)
        val rows = groupPanelRows(items, scores, ScoresMode.SHOW, emptySet(), now)
        // MD3 (#1219, owner Q2): inside Live now the games ESPN has in play come first, then the Probably live ones (the
        // followed one leading those), as Live now's LIVE and PROBABLY LIVE lanes.
        assertEquals(
            listOf(scoredEarly, scoredLate, followedUnscored, unscoredEarly, unscoredLate).map { it.id },
            rows.map { it.item.id }
        )
        // panelLineup keeps it; no big-game rank any more (live.25).
        assertEquals(rows.map { it.item.id }, panelLineup(rows).map { it.item.id })
        assertTrue(LINEUP_RANK_FOLLOWED < LINEUP_RANK_SCORED && LINEUP_RANK_SCORED < LINEUP_RANK_REST)
        // Under Scores Off no game has a live score: start order again, followed first.
        val off = groupPanelRows(items, scores, ScoresMode.OFF, emptySet(), now)
        assertEquals(
            listOf(followedUnscored, unscoredEarly, scoredEarly, scoredLate, unscoredLate).map { it.id },
            off.map { it.item.id }
        )
    }

    @Test
    fun `under hide until focused a finished game is grouped as a final, its score hidden`() {
        // Both games have begun by ESPN's starts (the Hornets tip off last).
        val at = hornetsEvent.startMs!! + HOUR
        val finished = item("Charlotte Hornets at LA Clippers", at - 3 * HOUR)
        val live = item("Indiana Pacers at Philadelphia 76ers", at - 2 * HOUR)
        val scores = mapOf(finished.streamKey to hornetsEvent, live.streamKey to live(pacersEvent, "Q4 2:00", 100, 98))
        val hidden = groupPanelRows(listOf(live, finished), scores, ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), at)
        // As the cards label it final (C3): the live game in Live now, the final with the rest.
        assertEquals(listOf(live, finished), hidden.map { it.item })
        assertEquals(listOf(ZapPanelGroup.LIVE_NOW, ZapPanelGroup.OTHER), hidden.map { it.group })
        assertEquals(ScoreChip.Hidden, hidden.first { it.item == finished }.chip)
        // Shown, the final drops to the rest.
        assertEquals(ZapPanelGroup.OTHER, groupPanelRows(listOf(finished), scores, ScoresMode.SHOW, emptySet(), at).single().group)
    }

    @Test
    fun `games more than three hours away are not starting soon`() {
        val later = item("Indiana Pacers at Philadelphia 76ers", now + 4 * HOUR)
        val pre = pacersEvent.copy(state = ScoreState.PRE, isFinal = false, startMs = now + 4 * HOUR)
        assertEquals(ZapPanelGroup.OTHER, groupPanelRows(listOf(later), mapOf(later.streamKey to pre), ScoresMode.SHOW, emptySet(), now).single().group)
        assertEquals(ZapPanelGroup.OTHER, groupPanelRows(listOf(later), emptyMap(), ScoresMode.SHOW, emptySet(), now).single().group)
        val edge = item("Team A vs Team B", now + 3 * HOUR)
        assertEquals(ZapPanelGroup.STARTING_SOON, groupPanelRows(listOf(edge), emptyMap(), ScoresMode.SHOW, emptySet(), now).single().group)
    }

    @Test
    fun `followed teams stay first inside their group`() {
        val a = item("Team A vs Team B", now - 2 * HOUR)
        val b = item("Team C vs Team D", now - HOUR, followed = true)
        val rows = groupPanelRows(listOf(a, b), emptyMap(), ScoresMode.SHOW, emptySet(), now)
        assertEquals(listOf(b, a), rows.map { it.item })
    }

    @Test
    fun `the score state beats the addon's start, and an upcoming event is starting soon`() {
        // The addon says it started an hour ago; ESPN says it has not begun.
        val delayed = item("Indiana Pacers at Philadelphia 76ers", now - HOUR)
        val pre = pacersEvent.copy(state = ScoreState.PRE, isFinal = false, clockText = "7:00 PM")
        val rows = groupPanelRows(listOf(delayed), mapOf(delayed.streamKey to pre), ScoresMode.SHOW, emptySet(), now)
        assertEquals(ZapPanelGroup.STARTING_SOON, rows.single().group)
        assertNull(rows.single().chip)
    }

    @Test
    fun `an event that does not fit the card's sides gives no chip and no state`() {
        val card = item("Boston Celtics vs New York Knicks", now - HOUR)
        val rows = groupPanelRows(listOf(card), mapOf(card.streamKey to hornetsEvent), ScoresMode.SHOW, emptySet(), now)
        assertNull(rows.single().chip)
        assertEquals(ZapPanelGroup.LIVE_NOW, rows.single().group)
    }

    @Test
    fun `spoiler setting applies to panel chips`() {
        val card = item("Indiana Pacers at Philadelphia 76ers", now - HOUR)
        val scores = mapOf(card.streamKey to live(pacersEvent, "Q3 4:12", 88, 80))
        assertEquals(ScoreChip.Hidden, groupPanelRows(listOf(card), scores, ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), now).single().chip)
        assertTrue(groupPanelRows(listOf(card), scores, ScoresMode.HIDE_UNTIL_FOCUSED, setOf(card.streamKey), now).single().chip is ScoreChip.Live)
        val off = groupPanelRows(listOf(card), scores, ScoresMode.OFF, setOf(card.streamKey), now).single()
        assertNull(off.chip)
        assertEquals(ZapPanelGroup.LIVE_NOW, off.group)
        assertNull(groupPanelRows(listOf(card), scores, null, emptySet(), now).single().chip)
    }

    @Test
    fun `the player panel polls scores only while it is open`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val requests = mutableListOf<LocalDate>()
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
                requests += date
                return ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80)) else emptyList())
            }
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, playing) = panelViewModel(scores)

        // Closed: nothing is tracked or fetched.
        runCurrent()
        advanceTimeBy(30 * 60_000L); runCurrent()
        assertTrue(requests.isEmpty())

        // Open: the panel's games are tracked and the live score reaches the playing game's row.
        PanelTests.open(viewModel)
        val state = viewModel.panel.first { panel -> panel?.rows?.any { it.chip != null } == true }!!
        assertTrue(requests.isNotEmpty())
        assertEquals(ScoreChip.Live("Q3 4:12", com.nuvio.tv.core.sportslive.scores.ChipScore(80, 88)), state.rows.first { it.item == playing }.chip)
        assertEquals(ZapPanelGroup.LIVE_NOW, state.rows.first().group)

        // Closed again: no more requests, however long it stays closed.
        viewModel.closePanel()
        runCurrent()
        val fetched = requests.size
        advanceTimeBy(30 * 60_000L); runCurrent()
        assertEquals(fetched, requests.size)
        assertNull(viewModel.panel.value)
    }

    @Test
    fun `the game playing is scored in the open panel even when its chip hides it`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80)) else emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val hockey = item("Boston Bruins at Toronto Maple Leafs", pacersEvent.startMs).copy(sport = "Hockey")
        val (viewModel, playing) = panelViewModel(scores, extra = listOf(hockey))
        PanelTests.open(viewModel)
        runCurrent()
        // The Hockey chip lists the hockey game only: the basketball game playing is pinned above it, still scored.
        viewModel.onPanelChip(com.nuvio.tv.core.sportslive.SportsLiveSportKind.filterKeyOf(hockey))
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        // Read the state, never wait on it: the open panel ticks forever, so a wait that is never met would hang the suite.
        val state = viewModel.panel.value!!
        viewModel.closePanel()
        assertTrue(state.rows.none { it.item.streamKey == playing.streamKey })
        assertEquals(playing.streamKey, state.nowPlayingRow!!.item.streamKey)
        assertEquals(ScoreChip.Live("Q3 4:12", com.nuvio.tv.core.sportslive.scores.ChipScore(80, 88)), state.nowPlayingRow!!.chip)
    }

    @Test
    fun `the panel tracks the game playing once, beside the games it lists`() {
        val playing = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val other = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        assertEquals(listOf(other, playing), panelTrackedCards(listOf(other), playing))
        assertEquals(listOf(playing, other), panelTrackedCards(listOf(playing, other), playing))
        assertEquals(listOf(other), panelTrackedCards(listOf(other), null))
    }

    // The game playing is polled for its full-time toast (#60)

    /** Requests [scores]' provider makes while the player of [panelViewModel]'s game runs for 30 minutes. */
    private fun kotlinx.coroutines.test.TestScope.playerNowRequests(mode: ScoresMode, alsoTrackedElsewhere: Boolean): Pair<Int, SportsLiveZapViewModel> {
        val requests = mutableListOf<LocalDate>()
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
                requests += date
                return ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80)) else emptyList())
            }
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings(mode = mode)), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, playing) = panelViewModel(scores)
        // The section (or Home) tracks the same game: the feed is one poller, whoever asks.
        if (alsoTrackedElsewhere) scores.track(LiveScoresRepository.SCREEN_SECTION, listOf(playing))
        viewModel.onPlayerStarted(true)
        runCurrent()
        advanceTimeBy(30 * 60_000L); runCurrent()
        return requests.size to viewModel
    }

    @Test
    fun `the game playing is polled under Scores, never under Off, through the shared feeds`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // Off: no request at all, and no toast.
        val (offRequests, offViewModel) = playerNowRequests(ScoresMode.OFF, alsoTrackedElsewhere = false)
        assertEquals(0, offRequests)
        assertNull(offViewModel.endCard.value)
        offViewModel.onPlayerStarted(false)

        // Show: its league is polled while the player runs.
        val (alone, aloneViewModel) = playerNowRequests(ScoresMode.SHOW, alsoTrackedElsewhere = false)
        assertTrue(alone > 0)
        aloneViewModel.onPlayerStarted(false)

        // Tracked by the section too: still one poller per league and date, so no more requests.
        val (shared, sharedViewModel) = playerNowRequests(ScoresMode.SHOW, alsoTrackedElsewhere = true)
        assertEquals(alone, shared)
        sharedViewModel.onPlayerStarted(false)
    }

    @Test
    fun `the game playing stops being polled when the player stops`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val requests = mutableListOf<LocalDate>()
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
                requests += date
                return ScoreboardResult(emptyList())
            }
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, _) = panelViewModel(scores)
        // Not started (or stopped): nothing.
        runCurrent()
        advanceTimeBy(10 * 60_000L); runCurrent()
        assertTrue(requests.isEmpty())

        viewModel.onPlayerStarted(true)
        runCurrent()
        advanceTimeBy(10 * 60_000L); runCurrent()
        assertTrue(requests.isNotEmpty())

        // The player closed (ON_STOP, or the overlay gone): no more requests, however long.
        viewModel.onPlayerStarted(false)
        runCurrent()
        val fetched = requests.size
        advanceTimeBy(60 * 60_000L); runCurrent()
        assertEquals(fetched, requests.size)
    }

    private fun panelViewModel(
        scores: LiveScoresRepository,
        logos: TeamLogoBook = TeamLogoBook.shared,
        extra: List<SportsLiveItem> = emptyList(),
        panelTruth: kotlinx.coroutines.flow.Flow<TruthSnapshot?> = flowOf(null),
        recentLinks: Boolean = false
    ): Pair<SportsLiveZapViewModel, SportsLiveItem> {
        val playing = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val other = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        SportsLiveZapSessions.start(
            SportsLiveZapSession.of(listOf(playing, other), playing.streamKey, SportsLiveTab.LIVE_NOW, null, returnToHomeOnBack = false)!!
        )
        val claimed = mockk<ClaimedCatalog>(relaxed = true)
        every { claimed.key } returns CATALOG
        val repo = mockk<SportsLiveRepository>(relaxed = true)
        every { repo.latest } returns MutableStateFlow(SportsLiveLoad(listOf(playing, other) + extra, emptyList(), 0L, setOf(CATALOG)))
        every { repo.claimedCatalogs } returns flowOf(listOf(claimed))
        every { repo.endedKeys } returns MutableStateFlow(emptySet())
        every { repo.hasRecentLinks(any()) } returns recentLinks
        every { repo.followedTeams } returns flowOf(emptyList())
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        val viewModel = SportsLiveZapViewModel(
            SavedStateHandle(mapOf("contentId" to playing.id)), mockk(relaxed = true), mockk<DirectDebridResolver>(relaxed = true),
            profiles, repo, scores, mainDispatcherRule.dispatcher, logos = logos,
            // The snapshot as built: the tests pin its statuses (the hub's `at` is tested with the truth pass).
            panelTruth = panelTruth, truthAt = { snapshot, _ -> snapshot }
        )
        return viewModel to playing
    }

    @Test
    fun `739 B3 pausing never changes a game's status, no snapshot past its length reads the same paused as playing`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // ESPN unreachable: the covered game has no snapshot. Hiding scores while behind live must not make the panel estimate
        // it ended (the estimate gate read the player's "Never show" mode); its status stays what it is while playing.
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList(), failed = true)
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val old = item("Boston Celtics at New York Knicks", now - 6 * HOUR)
        val (viewModel, _) = panelViewModel(scores, extra = listOf(old), recentLinks = true)
        PanelTests.open(viewModel)
        try {
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            viewModel.onPlayerStarted(true)
            runCurrent()
            val playingGroup = viewModel.panel.value!!.rows.first { it.item.streamKey == old.streamKey }.group
            viewModel.onPaused(true)
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            assertTrue(viewModel.scoresHidden.value)
            assertEquals(playingGroup, viewModel.panel.value!!.rows.first { it.item.streamKey == old.streamKey }.group)
        } finally {
            viewModel.closePanel()
            viewModel.onPlayerStarted(false)
        }
    }

    @Test
    fun `1063 pausing never turns a not started or postponed game LIVE in the panel (classic list)`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // Listed live by its source, but ESPN has it not started (PRE) or postponed (OFF): Scores Show, the classic list.
        val pre = lakersEvent.copy(state = ScoreState.PRE, isFinal = false, clockText = "8:00 PM")
        val off = hornetsEvent.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed")
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(pre, off) else emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val postponed = item("Charlotte Hornets at LA Clippers", hornetsEvent.startMs)
        val (viewModel, _) = panelViewModel(scores, extra = listOf(postponed), recentLinks = true)
        val lakers = "Los Angeles Lakers at Phoenix Suns"
        PanelTests.open(viewModel)
        try {
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            viewModel.onPlayerStarted(true)
            runCurrent()
            fun read() = viewModel.panel.value!!.let { panel ->
                listOf(lakers, postponed.meta.name).map { name ->
                    val row = panel.rows.first { it.item.meta.name == name }
                    val board = panel.boards.getValue(row.item.streamKey).board
                    listOf(row.status::class, row.group, row.section, board.status::class, board.group)
                }
            }
            val playing = read()
            assertEquals(GameStatus.StartingSoon::class, playing[0][0])
            assertEquals(GameStatus.Postponed::class, playing[1][0])
            viewModel.onPaused(true)
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            assertTrue(viewModel.scoresHidden.value)
            assertEquals(playing, read())
        } finally {
            viewModel.closePanel()
            viewModel.onPlayerStarted(false)
        }
    }

    @Test
    fun `1063 behind live a row keeps its real status but draws no score, clock or clock-read progress`() {
        val card = item("Indiana Pacers at Philadelphia 76ers", now - HOUR)
        val scores = mapOf(card.streamKey to live(pacersEvent, "Q3 4:12", 88, 80))
        for (real in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED)) {
            val row = groupPanelRows(listOf(card), scores, real, setOf(card.streamKey), now, shown = ScoresMode.OFF).single()
            assertTrue((row.status as GameStatus.Live).event != null)
            assertNull(row.chip)
            val board = panelBoards(listOf(row), scores, real, setOf(card.streamKey), now, shown = ScoresMode.OFF).single()
            assertNull(board.situation)
            assertNull(board.event)
            assertNull(board.board.tennis)
            assertEquals(com.nuvio.tv.core.sportslive.SportsLiveProgress.share(card, null, now), board.board.progress)
        }
        // An ESPN final with no Just ended verdict (in its grace) reads as the final behind live too, never LIVE.
        val finished = item("Charlotte Hornets at LA Clippers", now - 3 * HOUR)
        val finalRow = groupPanelRows(listOf(finished), mapOf(finished.streamKey to hornetsEvent), ScoresMode.SHOW, emptySet(), now, shown = ScoresMode.OFF).single()
        assertTrue(finalRow.status is GameStatus.Final)
        assertNull(finalRow.chip)
        // Drawn as set: the clock reads through, as before.
        val shownRow = groupPanelRows(listOf(card), scores, ScoresMode.SHOW, emptySet(), now).single()
        val shownBoard = panelBoards(listOf(shownRow), scores, ScoresMode.SHOW, emptySet(), now).single()
        assertTrue(shownRow.chip is ScoreChip.Live)
        assertEquals(com.nuvio.tv.core.sportslive.SportsLiveProgress.share(card, scores.getValue(card.streamKey), now), shownBoard.board.progress)
    }

    @Test
    fun `1077 paused or lagging behind live, Now playing and every row draw no score or clock, status unchanged`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // Scores Show, the classic list: both games in play. Paused (#739 a) the panel draws as lagging does: no score anywhere.
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(
                if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80), live(lakersEvent, "Q2 7:01", 50, 47)) else emptyList()
            )
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, playing) = panelViewModel(scores, recentLinks = true)
        val lakers = "Los Angeles Lakers at Phoenix Suns"
        PanelTests.open(viewModel)
        try {
            runCurrent()
            viewModel.onPlayerStarted(true)
            runCurrent()
            // Past the playing delay (at least a minute): the other game's score shows.
            advanceTimeBy(3 * 60_000L); runCurrent()
            fun state() = viewModel.panel.value!!
            fun lakersRow() = state().rows.first { it.item.meta.name == lakers }
            assertTrue(lakersRow().chip is ScoreChip.Live)
            val status = lakersRow().status::class to lakersRow().group
            fun assertNothingDrawn(case: String) {
                assertTrue(case, viewModel.scoresHidden.value)
                val panel = state()
                assertEquals(case, status, lakersRow().status::class to lakersRow().group)
                assertTrue(case, panel.rows.all { it.chip == null })
                assertNull(case, panel.nowPlayingRow!!.chip)
                assertEquals(case, playing.streamKey, panel.nowPlayingRow!!.item.streamKey)
                assertTrue(case, panel.boards.values.all { it.board.chip == null && it.event == null && it.situation == null })
            }
            viewModel.onPaused(true)
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            assertNothingDrawn("paused")
            viewModel.onPaused(false)
            viewModel.onBehindLive(60_000L)
            runCurrent()
            advanceTimeBy(5_000); runCurrent()
            assertNothingDrawn("playing a minute behind live")
        } finally {
            viewModel.closePanel()
            viewModel.onPlayerStarted(false)
        }
    }

    @Test
    fun `logos learned while the panel is open appear on its rows`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val book = TeamLogoBook(active = true)
        val (viewModel, playing) = panelViewModel(scores, book)

        PanelTests.open(viewModel)
        // Closed whatever happens: an open panel ticks for ever and the run would never end (the l28 hang).
        try {
            val before = viewModel.panel.first { it != null }!!
            assertNull(before.rows.first { it.item == playing }.teams!!.first.logo)

            // The map learns the teams (a feed answering elsewhere): the open panel redraws with them.
            book.learn(EspnLeagueMap.NBA, pacersEvent.away)
            book.learn(EspnLeagueMap.NBA, pacersEvent.home)
            val after = viewModel.panel.first { panel -> panel?.rows?.firstOrNull { it.item == playing }?.teams?.first?.logo != null }!!
            assertEquals(pacersEvent.away.logo, after.rows.first { it.item == playing }.teams!!.first.logo)
        } finally {
            viewModel.closePanel()
        }
    }

    @Test
    fun `the game playing is never dropped from its own panel as overdue, however old its listed start`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // Its start is the fixture's (days before the wall clock the panel reads), no ESPN answer, no recent links on the
        // mock: the overdue rule would drop it. It is playing, so it stays; the other old game goes.
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, playing) = panelViewModel(scores)
        PanelTests.open(viewModel)
        try {
            val shown = viewModel.panel.first { it != null }!!
            assertTrue(shown.rows.any { it.item == playing })
        } finally {
            viewModel.closePanel()
        }
    }

    @Test
    fun `hide until focused reveals no row until a key is pressed in the panel`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80)) else emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val (viewModel, playing) = panelViewModel(scores)
        PanelTests.open(viewModel)
        val state = viewModel.panel.first { panel -> panel?.rows?.any { it.chip != null } == true }!!
        assertEquals(ScoreChip.Hidden, state.rows.first { it.item == playing }.chip)

        // Opening focuses the game playing: it stays hidden however long it sits there.
        viewModel.onPanelRowFocus(playing.streamKey)
        advanceTimeBy(5_000L); runCurrent()
        assertTrue(viewModel.revealedRows.isEmpty())

        // After a key press in the panel, a focused row reveals after a second.
        viewModel.onPanelKey()
        advanceTimeBy(1_100L); runCurrent()
        assertEquals(setOf(playing.streamKey), viewModel.revealedRows)
        val revealed = viewModel.panel.first { panel -> panel?.rows?.first { it.item == playing }?.chip is ScoreChip.Live }!!
        assertTrue(revealed.rows.first { it.item == playing }.chip is ScoreChip.Live)

        // Reopened: the gate is back until the next key.
        viewModel.closePanel()
        PanelTests.open(viewModel)
        viewModel.onPanelRowFocus("a|other")
        advanceTimeBy(5_000L); runCurrent()
        assertEquals(setOf(playing.streamKey), viewModel.revealedRows)

        // An open panel ticks forever on the test scheduler; closed, the test can finish.
        viewModel.closePanel()
    }

    @Test
    fun `a score revealed on Live now still reads hidden in the panel until rested on there (921)`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // One repository, two view models: the section and the player each keep their own reveal set (decision on #921).
        val scores = hiddenScores { live(pacersEvent, "Q3 4:12", 88, 80) }
        val (viewModel, playing) = panelViewModel(scores)
        val section = SportsLiveScoresViewModel(scores, mockk<SpoilerProtectionStore>(relaxed = true))
        backgroundScope.launch { section.scores.collect {} }
        backgroundScope.launch { section.mode.collect {} }
        PanelTests.open(viewModel)
        try {
            scores.scores.first { it[playing.streamKey]?.state == ScoreState.IN }
            val row = scoreboardRows(listOf(playing), SportsLiveTab.LIVE_NOW, scores.scores.value, ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), now).single()
            section.onCardFocus(row, SportsLiveTab.LIVE_NOW)
            advanceTimeBy(5_000L); runCurrent()
            assertEquals(setOf(playing.streamKey), section.revealed.value)

            // Revealed on Live now, still hidden in the panel: opening it never reveals.
            val opened = viewModel.panel.first { panel -> panel?.rows?.any { it.chip != null } == true }!!
            assertEquals(ScoreChip.Hidden, opened.rows.first { it.item == playing }.chip)
            assertTrue(viewModel.revealedRows.isEmpty())

            // One key press and a one second rest in the panel shows it.
            viewModel.onPanelKey()
            viewModel.onPanelRowFocus(playing.streamKey)
            advanceTimeBy(1_100L); runCurrent()
            val shown = viewModel.panel.first { panel -> panel?.rows?.first { it.item == playing }?.chip is ScoreChip.Live }!!
            assertTrue(shown.rows.first { it.item == playing }.chip is ScoreChip.Live)
        } finally {
            viewModel.closePanel()
        }
    }

    // #888 B1/B2: a rest on a game with no score to reveal (upcoming, delayed) reveals nothing, so its score stays hidden
    // once it starts; a live game still reveals (the existing test above).
    private fun TestScope.hiddenScores(event: () -> ScoreSnapshot) = LiveScoresRepository(
        provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(event()) else emptyList())
        },
        settings = MutableStateFlow(ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)), scope = backgroundScope,
        now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
        espnStarts = SportsLiveEspnStarts()
    )

    @Test
    fun `a panel row rested on before its game starts reveals nothing (888 B2)`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val scores = hiddenScores { pacersEvent.copy(state = ScoreState.PRE, isFinal = false, clockText = "7:00 PM") }
        val (viewModel, playing) = panelViewModel(scores)
        PanelTests.open(viewModel)
        scores.scores.first { it[playing.streamKey] != null }
        viewModel.onPanelKey()
        viewModel.onPanelRowFocus(playing.streamKey)
        advanceTimeBy(5_000L); runCurrent()
        assertTrue(viewModel.revealedRows.isEmpty())
        viewModel.closePanel()
    }

    @Test
    fun `a section card rested on while upcoming or delayed reveals nothing, a live one does (888 B1)`() = runPanelTest(mainDispatcherRule.dispatcher) {
        var event = pacersEvent.copy(state = ScoreState.PRE, isFinal = false, clockText = "7:00 PM")
        val scores = hiddenScores { event }
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val viewModel = SportsLiveScoresViewModel(scores, mockk<SpoilerProtectionStore>(relaxed = true))
        backgroundScope.launch { viewModel.scores.collect {} }
        fun row() = scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, scores.scores.value, ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), now).single()
        backgroundScope.launch { viewModel.mode.collect {} }
        scores.track("t", listOf(card))
        scores.scores.first { it[card.streamKey]?.state == ScoreState.PRE }
        viewModel.onCardFocus(row(), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()
        assertTrue(viewModel.revealed.value.isEmpty())
        viewModel.onCardFocus(null, SportsLiveTab.LIVE_NOW)

        // Delayed before the start (OFF): no score shows, none is revealed.
        event = pacersEvent.copy(state = ScoreState.OFF, isFinal = false, clockText = "Delayed")
        scores.untrack("t"); scores.track("t", listOf(card))
        scores.scores.first { it[card.streamKey]?.state == ScoreState.OFF }
        viewModel.onCardFocus(row(), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()
        assertTrue(viewModel.revealed.value.isEmpty())
        viewModel.onCardFocus(null, SportsLiveTab.LIVE_NOW)
        scores.untrack("t")
    }

    @Test
    fun `panel rows carry both teams' logos with no score snapshot, channels none (#66)`() {
        val book = TeamLogoBook(active = true)
        book.learn(EspnLeagueMap.NBA, pacersEvent.away)
        book.learn(EspnLeagueMap.NBA, pacersEvent.home)
        val game = item("Indiana Pacers at Philadelphia 76ers", now - HOUR)
        val unknown = item("Team A vs Team B", now - HOUR)
        val channel = item("Sports Channel 1", null, isChannel = true)
        val rows = groupPanelRows(listOf(game, unknown, channel), emptyMap(), ScoresMode.SHOW, emptySet(), now, known = book)
        val teams = rows.first { it.item == game }.teams!!
        assertEquals(pacersEvent.away.logo, teams.first.logo)
        assertEquals("IND", teams.first.short)
        assertEquals(pacersEvent.home.logo, teams.second.logo)
        assertNull(rows.first { it.item == game }.chip)
        // Two teams but none known: no logos at all, only the names (#130).
        assertNull(rows.first { it.item == unknown }.teams!!.first.logo)
        assertFalse(rows.first { it.item == unknown }.teams!!.hasLogos)
        assertNull(rows.first { it.item == channel }.teams)
        // Scores Off: no learned logo either.
        book.active = false
        assertNull(groupPanelRows(listOf(game), emptyMap(), ScoresMode.OFF, emptySet(), now, known = book).single().teams!!.first.logo)
    }

    @Test
    fun `live 29 step 7b - under the ESPN-first list the panel reads the truth pass, the chips count confirmed games only`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(live(pacersEvent, "Q3 4:12", 88, 80), live(lakersEvent, "Q1 9:00", 10, 8)) else emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val playing = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val other = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        fun game(item: SportsLiveItem, status: TruthStatus, event: SpineEvent?) =
            TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, WhyCode.ATTACHED, item.startMs, true)
        val spine = SpineEvent(pacersEvent.eventId, EspnLeagueMap.NBA, ScoreState.IN, pacersEvent.startMs, null, null)
        // ESPN serves the playing game in play; the other one the truth pass only thinks live (its live score is stale).
        val truth = MutableStateFlow<TruthSnapshot?>(
            TruthSnapshot(
                now, 1, SpineState.UP,
                listOf(game(playing, TruthStatus.Confirmed.Live, spine), game(other, TruthStatus.Probably.Live(), null)).associateBy { it.primaryKey }
            )
        )
        val (viewModel, _) = panelViewModel(scores, panelTruth = truth)
        PanelTests.open(viewModel)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        // Read the state, never wait on it: the open panel ticks forever.
        val state = viewModel.panel.value!!
        assertTrue(state.rows.first { it.item == playing }.status is GameStatus.Live)
        val probably = state.rows.first { it.item == other }
        assertTrue(probably.status is GameStatus.ProbablyLive)
        // Its stale live score is never drawn; it stays in the list and CH± stops on it.
        assertNull(probably.chip)
        assertTrue(probably.zappable)
        // The chips count Live now's games only: one confirmed.
        assertEquals(1, state.counts[null])

        // Classic (the list turned back): the panel's own rules, both games live.
        truth.value = null
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        val classic = viewModel.panel.value!!
        assertTrue(classic.rows.first { it.item == other }.status is GameStatus.Live)
        assertEquals(2, classic.counts[null])
        viewModel.closePanel()
    }

    @Test
    fun `live 29 step 7b - with no confirmed game the chips show no count, never 0`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
        }
        val scores = LiveScoresRepository(
            provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val playing = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val other = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        val probably = listOf(playing, other).map { item ->
            TruthGame(item.streamKey, GameKey.of(item), emptySet(), null, TruthStatus.Probably.Live(), WhyCode.UNCOVERED, item.startMs, true)
        }
        val truth = MutableStateFlow<TruthSnapshot?>(TruthSnapshot(now, 1, SpineState.UP, probably.associateBy { it.primaryKey }))
        val (viewModel, _) = panelViewModel(scores, panelTruth = truth)
        PanelTests.open(viewModel)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        val state = viewModel.panel.value!!
        assertTrue(state.rows.all { it.status is GameStatus.ProbablyLive })
        assertNull(state.counts[null])
        viewModel.closePanel()
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val CATALOG = "a:sport:live"
    }
}
