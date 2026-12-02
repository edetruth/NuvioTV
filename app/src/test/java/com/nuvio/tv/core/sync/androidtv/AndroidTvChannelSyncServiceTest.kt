package com.nuvio.tv.core.sync.androidtv

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.recommendations.TvRecommendationManager
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.data.local.CachedInProgressItem
import com.nuvio.tv.data.local.ContinueWatchingEnrichmentCache
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.sportslive.SportsLiveExtraSources
import com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * #686 stage C review, claim 2: the gate-change collector and the CW snapshot collector both reconcile the launcher
 * channel. Runs never overlap, and each reads the gate when its turn comes, so an older run cannot put a hidden replay's
 * tile back after a newer run took it off.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidTvChannelSyncServiceTest {

    private val now = AlertFixtures.START + 60 * 60_000L
    private val manager: AndroidTvChannelManager = mockk(relaxed = true)
    private val cache: ContinueWatchingEnrichmentCache = mockk(relaxed = true)
    private val layout: LayoutPreferenceDataStore = mockk(relaxed = true)
    private val recommendations: TvRecommendationManager = mockk(relaxed = true)
    private val settings = AndroidTvChannelSyncService.ChannelSettingsSnapshot(
        daysCap = TraktSettingsDataStore.CONTINUE_WATCHING_DAYS_CAP_ALL, dismissedNextUp = emptySet(), useEpisodeThumbnails = false
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { 1 }
        every { layout.customPosterUrlPattern } returns flowOf("")
        every { layout.customPosterEnabledScreens } returns flowOf(emptySet())
        coEvery { cache.getInProgressSnapshot() } returns listOf(cached("replay"), cached("tt0111161"))
        coEvery { cache.getNextUpSnapshot() } returns emptyList()
    }

    @After
    fun tearDown() {
        SportsLiveExtraSources.reset()
        unmockkAll()
    }

    private fun cached(id: String) = CachedInProgressItem(
        contentId = id, contentType = "movie", name = "Team A 2-1 Team B", poster = null, backdrop = null, logo = null,
        videoId = id, season = null, episode = null, episodeTitle = null, position = 1L, duration = 10L,
        lastWatched = now, progressPercent = null
    )

    private fun rule(mode: ScoresMode) =
        SportsLiveReplayGate.onRules(mapOf(1 to SportsLiveReplayGate.Rule(1, mode, SpoilerProtection(nowMs = now))))

    @Test
    fun `R2 an older channel run never publishes after a newer one and the newer reads the gate in its turn`() = runTest {
        rule(ScoresMode.SHOW)
        SportsLiveReplayGate.remember(listOf(AlertFixtures.item(name = "Team A vs Team B", id = "replay", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY)))
        val published = mutableListOf<List<String>>()
        var inside = 0
        var mostInside = 0
        val firstHeld = CompletableDeferred<Unit>()
        coEvery { manager.reconcile(any()) } coAnswers {
            inside++
            mostInside = maxOf(mostInside, inside)
            published += firstArg<List<WatchProgress>>().map { it.contentId }
            if (published.size == 1) firstHeld.await()
            inside--
        }
        val service = AndroidTvChannelSyncService(mockk<Context>(relaxed = true), manager, cache, layout, mockk(relaxed = true), recommendations)

        launch { service.reconcileFromCache(settings) } // e.g. a CW snapshot: the replay still shown
        runCurrent()
        rule(ScoresMode.HIDE_UNTIL_FOCUSED) // the gate change's own run
        launch { service.reconcileFromCache(settings) }
        runCurrent()
        assertEquals("the newer run waits for the older one", 1, published.size)
        firstHeld.complete(Unit)
        runCurrent()

        assertEquals(1, mostInside)
        assertEquals(listOf(listOf("replay", "tt0111161"), listOf("tt0111161")), published)
    }
}
