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
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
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
import com.nuvio.tv.ui.screens.sportslive.dual.dualPickerBoards
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * live.35 (#915, #916): a rest reveals a game only if the row under focus reads "Score hidden", its game is under way or
 * over, and it is not protected. The tests drive the real entry points (the Scores view model's focus calls with a row as
 * the board builds it, the player panel's key and row-focus calls) and pin what a viewer sees afterwards.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Live35RevealClaimsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Before
    fun setUp() = SportsLiveZapSessions.clear()

    @After
    fun tearDown() = SportsLiveZapSessions.clear()

    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val pacersEvent = nba.first { it.eventId == "401909985" }
    private val lakersEvent = nba.first { it.eventId == "401909986" }
    private val now = pacersEvent.startMs!! + HOUR

    private fun item(name: String, startMs: Long?) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = "LIVE", imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = CATALOG, catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse(name), followed = false
    )

    private fun live(event: ScoreSnapshot, clock: String, home: Int, away: Int) = event.copy(
        state = ScoreState.IN, isFinal = false, clockText = clock,
        home = event.home.copy(score = home), away = event.away.copy(score = away)
    )

    private fun TestScope.repository(
        event: () -> ScoreSnapshot,
        protection: MutableStateFlow<SpoilerProtection> = MutableStateFlow(SpoilerProtection())
    ) = LiveScoresRepository(
        provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
                ScoreboardResult(if (league == EspnLeagueMap.NBA) listOf(event()) else emptyList())
        },
        settings = MutableStateFlow(ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)), scope = backgroundScope,
        now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
        protectionSource = protection, espnStarts = SportsLiveEspnStarts()
    )

    private fun TestScope.scoresViewModel(scores: LiveScoresRepository) =
        SportsLiveScoresViewModel(scores, mockk<SpoilerProtectionStore>(relaxed = true)).also {
            backgroundScope.launch { it.scores.collect {} }
            backgroundScope.launch { it.mode.collect {} }
        }

    /** What a card shows for [snapshot] under Hide, given the set the Scores view model holds. */
    private fun chipOf(card: SportsLiveItem, snapshot: ScoreSnapshot, revealed: Set<String>) =
        ScoreChips.of(card, snapshot, ScoresMode.HIDE_UNTIL_FOCUSED, card.streamKey in revealed)

    /** [card]'s row as the section's board builds it on [tab] under Hide. */
    private fun rowOf(card: SportsLiveItem, snapshot: ScoreSnapshot, tab: SportsLiveTab = SportsLiveTab.LIVE_NOW) =
        scoreboardRows(listOf(card), tab, mapOf(card.streamKey to snapshot), ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), now).single()

    private fun game(item: SportsLiveItem, status: TruthStatus, event: SpineEvent?) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, WhyCode.ATTACHED, item.startMs, true)

    private fun spine(event: ScoreSnapshot) = SpineEvent(event.eventId, EspnLeagueMap.NBA, ScoreState.IN, event.startMs, null, null)

    // #915: a game already IN on its Upcoming row, rested on there, must not later show its score on any other surface
    // without the viewer's own dwell there.
    @Test
    fun `915 - resting on an Upcoming row whose game is already in play leaves its score hidden on Live now`() = runTest(mainDispatcherRule.dispatcher) {
        val scores = repository(event = { live(pacersEvent, "Q3 4:12", 88, 80) })
        val viewModel = scoresViewModel(scores)
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        scores.track("t", listOf(card))
        val snapshot = scores.scores.first { it[card.streamKey]?.state == ScoreState.IN }[card.streamKey]!!

        viewModel.onCardFocus(rowOf(card, snapshot, SportsLiveTab.UPCOMING), SportsLiveTab.UPCOMING)
        advanceTimeBy(5_000L); runCurrent()

        val chip = chipOf(card, snapshot, viewModel.revealed.value)
        assertTrue("Live now now shows the score the viewer never dwelt on: $chip (revealed=${viewModel.revealed.value})", chip is ScoreChip.Hidden)
        scores.untrack("t")
    }

    @Test
    fun `915 - the same game rested on in Live now still reveals`() = runTest(mainDispatcherRule.dispatcher) {
        val scores = repository(event = { live(pacersEvent, "Q3 4:12", 88, 80) })
        val viewModel = scoresViewModel(scores)
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        scores.track("t", listOf(card))
        val snapshot = scores.scores.first { it[card.streamKey]?.state == ScoreState.IN }[card.streamKey]!!

        viewModel.onCardFocus(rowOf(card, snapshot), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()

        assertTrue(chipOf(card, snapshot, viewModel.revealed.value) is ScoreChip.Live)
        scores.untrack("t")
    }

    // Q18: the game being watched is served with no score; a rest on it still turns "Score hidden" into "Score on the video".
    @Test
    fun `a watched game rested on is still stored`() = runTest(mainDispatcherRule.dispatcher) {
        val scores = repository(event = { live(pacersEvent, "Q3 4:12", 88, 80) })
        val viewModel = scoresViewModel(scores)
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        scores.track("t", listOf(card))
        val snapshot = scores.scores.first { it[card.streamKey]?.state == ScoreState.IN }[card.streamKey]!!
        val watched = snapshot.copy(
            watched = true, clockText = null, home = snapshot.home.copy(score = null), away = snapshot.away.copy(score = null)
        )

        viewModel.onCardFocus(rowOf(card, watched), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()

        assertEquals(setOf(card.streamKey), viewModel.revealed.value)
        scores.untrack("t")
    }

    // #916 (a): a spoiler-protected IN card rested on stays hidden, but must not be stored: protection ending (unfollow,
    // Reveal elsewhere) with the mode still Hide must not show the score.
    @Test
    fun `916a - a protected game rested on is not stored as revealed and stays hidden once protection ends`() = runTest(mainDispatcherRule.dispatcher) {
        val protection = MutableStateFlow(
            SpoilerProtection(games = listOf(ProtectedGame(pacersEvent.eventId, null, null, pacersEvent.startMs, savedAtMs = now)), nowMs = now)
        )
        val scores = repository(event = { live(pacersEvent, "Q3 4:12", 88, 80) }, protection = protection)
        val viewModel = scoresViewModel(scores)
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        scores.track("t", listOf(card))
        val protectedSnapshot = scores.scores.first { it[card.streamKey]?.state == ScoreState.IN }[card.streamKey]!!
        assertTrue("precondition: the served game is stamped protected", protectedSnapshot.spoilerProtected)

        viewModel.onCardFocus(rowOf(card, protectedSnapshot), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()

        protection.value = SpoilerProtection()
        val open = scores.scores.first { it[card.streamKey]?.spoilerProtected == false }[card.streamKey]!!
        val chip = chipOf(card, open, viewModel.revealed.value)
        assertTrue("the score shows after protection ends though the viewer never revealed it: $chip (revealed=${viewModel.revealed.value})", chip is ScoreChip.Hidden)
        scores.untrack("t")
    }

    @Test
    fun `916a - a protected dual pane is not stored as revealed`() = runTest(mainDispatcherRule.dispatcher) {
        val protection = MutableStateFlow(
            SpoilerProtection(games = listOf(ProtectedGame(pacersEvent.eventId, null, null, pacersEvent.startMs, savedAtMs = now)), nowMs = now)
        )
        val scores = repository(event = { live(pacersEvent, "Q3 4:12", 88, 80) }, protection = protection)
        val viewModel = scoresViewModel(scores)
        val card = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        scores.track("t", listOf(card))
        scores.scores.first { it[card.streamKey]?.spoilerProtected == true }

        viewModel.onPaneFocus(card.streamKey)
        advanceTimeBy(5_000L); runCurrent()

        assertEquals(emptySet<String>(), viewModel.revealed.value)

        // Not protected, the highlighted pane still reveals.
        protection.value = SpoilerProtection()
        scores.scores.first { it[card.streamKey]?.spoilerProtected == false }
        viewModel.onPaneFocus(null)
        viewModel.onPaneFocus(card.streamKey)
        advanceTimeBy(5_000L); runCurrent()
        assertEquals(setOf(card.streamKey), viewModel.revealed.value)
        scores.untrack("t")
    }

    @Test
    fun `916b - a dual picker row the truth pass has not confirmed is not stored as revealed`() = runTest(mainDispatcherRule.dispatcher) {
        val scores = repository(event = { live(lakersEvent, "Q1 9:00", 10, 8) })
        val viewModel = scoresViewModel(scores)
        val card = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        scores.track("t", listOf(card))
        val served = scores.scores.first { it[card.streamKey]?.state == ScoreState.IN }
        fun rowUnder(truthGame: TruthGame) = dualPickerBoards(
            listOf(card), served, ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), now,
            TruthSnapshot(now, 1, SpineState.UP, mapOf(truthGame.primaryKey to truthGame))
        ).getValue(card.streamKey)
        val unconfirmed = rowUnder(game(card, TruthStatus.Probably.Live(), null))
        assertEquals("precondition: the row shows no score", null, unconfirmed.chip)

        viewModel.onCardFocus(unconfirmed, SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()

        assertEquals(emptySet<String>(), viewModel.revealed.value)

        // Confirmed, the row reads "Score hidden" and a rest reveals it.
        viewModel.onCardFocus(null, SportsLiveTab.LIVE_NOW)
        viewModel.onCardFocus(rowUnder(game(card, TruthStatus.Confirmed.Live, spine(lakersEvent))), SportsLiveTab.LIVE_NOW)
        advanceTimeBy(5_000L); runCurrent()
        assertEquals(setOf(card.streamKey), viewModel.revealed.value)
        scores.untrack("t")
    }

    // #916 (b): the player panel's revealable() read the raw snapshot, not what the truth pass lets a row show. A row the
    // truth pass has not confirmed (ProbablyLive) shows no score; resting on it must not store a reveal that leaks the
    // moment truth confirms it.
    @Test
    fun `916b - a panel row the truth pass has not confirmed live is not stored as revealed`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val scores = repository(event = { live(lakersEvent, "Q1 9:00", 10, 8) })
        val playing = item("Indiana Pacers at Philadelphia 76ers", pacersEvent.startMs)
        val other = item("Los Angeles Lakers at Phoenix Suns", lakersEvent.startMs)
        fun snapshot(otherGame: TruthGame) = TruthSnapshot(
            now, 1, SpineState.UP,
            listOf(game(playing, TruthStatus.Confirmed.Live, spine(pacersEvent)), otherGame).associateBy { it.primaryKey }
        )
        val truth = MutableStateFlow<TruthSnapshot?>(snapshot(game(other, TruthStatus.Probably.Live(), null)))

        SportsLiveZapSessions.start(
            SportsLiveZapSession.of(listOf(playing, other), playing.streamKey, SportsLiveTab.LIVE_NOW, null, returnToHomeOnBack = false)!!
        )
        val claimed = mockk<ClaimedCatalog>(relaxed = true)
        every { claimed.key } returns CATALOG
        val repo = mockk<SportsLiveRepository>(relaxed = true)
        every { repo.latest } returns MutableStateFlow(SportsLiveLoad(listOf(playing, other), emptyList(), 0L, setOf(CATALOG)))
        every { repo.claimedCatalogs } returns flowOf(listOf(claimed))
        every { repo.endedKeys } returns MutableStateFlow(emptySet())
        every { repo.followedTeams } returns flowOf(emptyList())
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        val viewModel = SportsLiveZapViewModel(
            SavedStateHandle(mapOf("contentId" to playing.id)), mockk(relaxed = true), mockk<DirectDebridResolver>(relaxed = true),
            profiles, repo, scores, mainDispatcherRule.dispatcher, panelTruth = truth, truthAt = { snap, _ -> snap }
        )

        PanelTests.open(viewModel)
        runCurrent()
        scores.scores.first { it[other.streamKey]?.state == ScoreState.IN }
        advanceTimeBy(5_000L); runCurrent()
        assertTrue("precondition: the truth pass only thinks it live", viewModel.panel.value!!.rows.first { it.item == other }.chip == null)

        viewModel.onPanelKey()
        viewModel.onPanelRowFocus(other.streamKey)
        advanceTimeBy(5_000L); runCurrent()

        // Truth confirms the game live: its score must still wait for the viewer's own dwell on a row that showed it.
        truth.value = snapshot(game(other, TruthStatus.Confirmed.Live, spine(lakersEvent)))
        runCurrent(); advanceTimeBy(5_000L); runCurrent()
        val chip = viewModel.panel.value!!.rows.first { it.item == other }.chip
        assertTrue("the confirmed row shows a score the viewer never dwelt on: $chip (revealed=${viewModel.revealedRows})", chip !is ScoreChip.Live)
        viewModel.closePanel()
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val CATALOG = "a:sport:live"
    }
}
