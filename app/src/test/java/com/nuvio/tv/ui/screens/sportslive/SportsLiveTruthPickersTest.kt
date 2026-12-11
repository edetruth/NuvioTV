package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveLinkVerdicts
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTriedGames
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * live.29 #581 (step 7 remainder) in the player: under the ESPN-first list the panel's next-game pickers (Next live game,
 * the dual pick) skip only what the truth pass calls over, and Now playing outside the panel's lists reads the truth pass
 * (review #524a L4). Classic stays as it was.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveTruthPickersTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Before
    fun setUp() = SportsLiveZapSessions.clear()

    @After
    fun tearDown() = SportsLiveZapSessions.clear()

    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val pacersEvent = nba.first { it.eventId == "401909985" }
    private val now = pacersEvent.startMs!! + 60 * 60_000L

    private fun item(name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = "LIVE", imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = CATALOG, catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = pacersEvent.startMs, sport = "Basketball", startHasTimeOfDay = true,
        teams = SportsLiveTeams.parse(name)
    )

    private val playing = item("Indiana Pacers at Philadelphia 76ers")
    private val delayed = item("Los Angeles Lakers at Phoenix Suns")
    private val ended = item("Charlotte Hornets at Los Angeles Clippers")
    private val noLink = item("Boston Celtics at New York Knicks")

    private fun game(item: SportsLiveItem, status: TruthStatus) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), null, status, WhyCode.UNCOVERED, item.startMs, true)

    private fun truth(vararg games: TruthGame) = TruthSnapshot(now, 1, SpineState.UP, games.associateBy { it.primaryKey })

    private fun scores(scope: CoroutineScope) = LiveScoresRepository(
        provider = object : ScoreProvider {
            override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
        },
        settings = MutableStateFlow(ScoreSettings()), scope = scope,
        now = { now }, zone = { ZoneOffset.UTC }, jitter = { 0L }, espnStarts = SportsLiveEspnStarts()
    )

    /**
     * A player on [playing] over [sessionItems]; the addons list [listed]; the probe found no stream for [probeEnded] (the
     * panel's lists leave those out); [linkVerdicts] holds the link checks' dead verdicts.
     */
    private fun viewModel(
        scope: CoroutineScope,
        sessionItems: List<SportsLiveItem>,
        listed: List<SportsLiveItem> = sessionItems,
        probeEnded: Set<String> = emptySet(),
        panelTruth: MutableStateFlow<TruthSnapshot?>,
        linkVerdicts: SportsLiveLinkVerdicts = SportsLiveLinkVerdicts()
    ): SportsLiveZapViewModel {
        SportsLiveZapSessions.start(
            SportsLiveZapSession.of(sessionItems, playing.streamKey, SportsLiveTab.LIVE_NOW, null, returnToHomeOnBack = false)!!
        )
        val claimed = mockk<ClaimedCatalog>(relaxed = true)
        every { claimed.key } returns CATALOG
        val repo = mockk<SportsLiveRepository>(relaxed = true)
        every { repo.latest } returns MutableStateFlow(SportsLiveLoad(listed, emptyList(), 0L, setOf(CATALOG)))
        every { repo.claimedCatalogs } returns flowOf(listOf(claimed))
        every { repo.endedKeys } returns MutableStateFlow(probeEnded)
        every { repo.followedTeams } returns flowOf(emptyList())
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        return SportsLiveZapViewModel(
            SavedStateHandle(mapOf("contentId" to playing.id)), mockk(relaxed = true), mockk<DirectDebridResolver>(relaxed = true),
            profiles, repo, scores(scope), mainDispatcherRule.dispatcher, tried = SportsLiveTriedGames(), linkVerdicts = linkVerdicts,
            // The snapshot as built: the tests pin its statuses.
            panelTruth = panelTruth, truthAt = { snapshot, _ -> snapshot }
        )
    }

    @Test
    fun `live 29 581 - the panel's dual pick leaves out only the truth pass's over games, classic its own`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val all = listOf(playing, delayed, ended, noLink)
        val truth = MutableStateFlow<TruthSnapshot?>(
            truth(
                game(playing, TruthStatus.Confirmed.Live),
                // A rain delay in play may resume: no game over.
                game(delayed, TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true)),
                game(ended, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now)),
                // The probe found no stream, but ESPN serves it in play: never over (G4a).
                game(noLink, TruthStatus.Confirmed.Live)
            )
        )
        val viewModel = viewModel(backgroundScope, all, probeEnded = setOf(noLink.streamKey), panelTruth = truth)
        runCurrent()
        val pick = viewModel.dualPick()!!
        assertEquals(setOf(ended.streamKey), pick.endedKeys)
        assertEquals(setOf(delayed, noLink), pick.candidates.toSet())

        // Classic (the list turned back): the probe's verdict counts again.
        truth.value = null
        runCurrent()
        assertTrue(noLink.streamKey in viewModel.dualPick()!!.endedKeys)
    }

    @Test
    fun `live 29 581 - Next live game offers a game ESPN serves in play though its link check found it dead`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // A dead link verdict never ends a game ESPN serves in play (G4a): Next live game goes to it (classic skipped it).
        val served = MutableStateFlow<TruthSnapshot?>(truth(game(playing, TruthStatus.Confirmed.Live), game(noLink, TruthStatus.Confirmed.Live)))
        val verdicts = SportsLiveLinkVerdicts().also { it.markDead(noLink.streamKey, SportsLiveLinkVerdicts.Dead(now, now)) }
        val first = viewModel(backgroundScope, listOf(playing, noLink), panelTruth = served, linkVerdicts = verdicts)
        runCurrent()
        assertTrue(first.nextLiveGameAfterFailure())
        assertEquals(noLink.streamKey, SportsLiveZapSessions.current()?.current?.streamKey)
    }

    @Test
    fun `live 29 581 - Next live game never offers a game the truth pass calls Probably ended`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val over = MutableStateFlow<TruthSnapshot?>(truth(game(playing, TruthStatus.Confirmed.Live), game(ended, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now))))
        val second = viewModel(backgroundScope, listOf(playing, ended), panelTruth = over)
        runCurrent()
        assertFalse(second.nextLiveGameAfterFailure())
        assertTrue(second.nextExhausted.value)
    }

    @Test
    fun `live 29 581 - Now playing outside the panel's lists reads the truth pass, never the classic rules`() = runPanelTest(mainDispatcherRule.dispatcher) {
        // Started from Upcoming or the Game page: the addons' lists leave the game playing out.
        val truth = MutableStateFlow<TruthSnapshot?>(truth(game(playing, TruthStatus.Probably.Live()), game(delayed, TruthStatus.Confirmed.Live)))
        val viewModel = viewModel(backgroundScope, listOf(playing, delayed), listed = listOf(delayed), panelTruth = truth)
        PanelTests.open(viewModel)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        val state = viewModel.panel.value!!
        assertFalse(state.rows.any { it.item.streamKey == playing.streamKey })
        assertTrue(state.nowPlayingRow!!.status is GameStatus.ProbablyLive)

        // Classic: the panel's own rules (listed live, unmatched): MD3 (#1219) reads it Probably live too, never a red Live.
        truth.value = null
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(viewModel.panel.value!!.nowPlayingRow!!.status is GameStatus.ProbablyLive)
        viewModel.closePanel()
    }

    @Test
    fun `live 29 581 - the game playing is judged beside the panel's games only when no card plays it`() {
        val alternate = item("Indiana Pacers at Philadelphia 76ers").copy(addonId = "b")
        val merged = playing.copy(alternates = listOf(alternate))
        assertEquals(listOf(delayed, playing), panelTruthItems(listOf(delayed), playing))
        assertEquals(listOf(delayed, merged), panelTruthItems(listOf(delayed, merged), playing))
        // Playing a merged card's other source: its card is judged, and Now playing reads the card's status.
        assertEquals(listOf(merged), panelTruthItems(listOf(merged), alternate))
        assertEquals(merged.streamKey, panelPlayingTruthKey(listOf(merged), alternate.streamKey))
        assertEquals(playing.streamKey, panelPlayingTruthKey(listOf(delayed), playing.streamKey))
        assertEquals(listOf(delayed), panelTruthItems(listOf(delayed), playing.copy(isChannel = true)))
        assertEquals(listOf(delayed), panelTruthItems(listOf(delayed), null))
    }

    private companion object {
        const val CATALOG = "a:sport:live"
    }
}
