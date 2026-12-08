package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.SportsLiveForceSwitch
import com.nuvio.tv.core.sportslive.SportsLiveOpenGame
import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.data.local.StreamAutoPlayMode
import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayerController
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniStop
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLivePlayViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val resolver = mockk<SportsLiveZapResolver>()
    private var mode = StreamAutoPlayMode.FIRST_STREAM
    private var modeChosen = true
    private val openGame = MutableStateFlow<SportsLiveOpenGame?>(null)

    private fun newViewModel(repo: SportsLiveRepository? = null): SportsLivePlayViewModel {
        val settings = mockk<PlayerSettingsDataStore>()
        every { settings.playerSettings } answers { flowOf(PlayerSettings(streamAutoPlayMode = mode, streamAutoPlayModeChosen = modeChosen)) }
        val debrid = mockk<DirectDebridResolver>()
        coEvery { debrid.shouldResolveToPlayableStream(any()) } returns false
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        val sportsPrefs = mockk<SportsLivePreferencesDataStore>()
        every { sportsPrefs.openGame } returns openGame
        return SportsLivePlayViewModel(resolver, settings, debrid, profiles, sportsPrefs, repo)
    }

    private fun TestScope.eventsOf(viewModel: SportsLivePlayViewModel): List<SportsLivePlayEvent> {
        val events = mutableListOf<SportsLivePlayEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { events += it } }
        return events
    }

    @Test
    fun `dismiss while a stream is looked up plays nothing`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } coAnswers { awaitCancellation() }
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(MERGED)
        runCurrent()
        assertTrue(viewModel.state.value is SportsLivePlayState.Resolving)
        viewModel.dismiss()
        advanceUntilIdle()

        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
        assertEquals(emptyList<SportsLivePlayEvent>(), events)
    }

    @Test
    fun `an upcoming merged game with no streams in manual mode shows the no stream toast`() = runTest(mainDispatcherRule.dispatcher) {
        mode = StreamAutoPlayMode.MANUAL
        coEvery { resolver.resolveAll(any()) } returns emptyList()
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(UPCOMING_MERGED)
        advanceUntilIdle()

        assertEquals(listOf(SportsLivePlayEvent.NoStream("A vs B")), events)
        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
    }

    @Test
    fun `a second pick from the picker does nothing`() = runTest(mainDispatcherRule.dispatcher) {
        openGame.value = SportsLiveOpenGame.LET_ME_CHOOSE
        coEvery { resolver.resolveAll(any()) } returns listOf(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(MERGED)
        advanceUntilIdle()
        assertEquals(SportsLivePlayState.Picking(MERGED, listOf(STREAM)), viewModel.state.value)

        viewModel.pick(STREAM)
        viewModel.pick(STREAM)
        advanceUntilIdle()

        assertEquals(1, events.size)
        val play = events.single() as SportsLivePlayEvent.Play
        assertEquals(MERGED, play.target.item)
        // A game is not a replay: its player zaps (G4).
        assertFalse(play.target.replay)
        assertEquals(STREAM.url, play.target.playback?.url)
        // A stream the user picked is not announced.
        assertNull(play.source)
        coVerify(exactly = 0) { resolver.lookup(any()) }
    }

    @Test
    fun `an event not yet collected when dismissed is never delivered`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel()

        // No collector: the screen is stopped while the stream is found.
        viewModel.play(MERGED)
        advanceUntilIdle()
        viewModel.dismiss()
        val events = eventsOf(viewModel)
        advanceUntilIdle()

        assertEquals(emptyList<SportsLivePlayEvent>(), events)
    }

    @Test
    fun `a merged game from Home plays its best stream, returns Home, and registers its other sources`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveExtraSources.reset()
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(MERGED, returnToHomeOnBack = true)
            advanceUntilIdle()

            val target = (events.single() as SportsLivePlayEvent.Play).target
            assertTrue(target.returnToHomeOnBack)
            assertTrue(target.autoPicked)
            assertTrue(SportsLiveExtraSources.isRegistered(MERGED.id))
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `OK on a live single-source game plays its best stream with one lookup and names the source`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()

            val play = events.single() as SportsLivePlayEvent.Play
            assertEquals(SINGLE, play.target.item)
            assertEquals(STREAM.url, play.target.playback?.url)
            // As a zap plays a single-source game: its own links fail over via the sports marking.
            assertFalse(play.target.autoPicked)
            assertEquals("two", play.source)
            assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
            // One lookup (the resolver's cached one), never the all-sources fetch.
            coVerify(exactly = 1) { resolver.lookup(SINGLE) }
            coVerify(exactly = 0) { resolver.resolveAll(any()) }
        }

    @Test
    fun `OK on a channel plays its best stream too`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(CHANNEL, returnToHomeOnBack = true)
        advanceUntilIdle()

        val play = events.single() as SportsLivePlayEvent.Play
        assertEquals(CHANNEL, play.target.item)
        assertTrue(play.target.returnToHomeOnBack)
    }

    @Test
    fun `no streams at all shows a toast and opens nothing, so no addon is asked again`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.NothingFound
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            viewModel.play(MERGED)
            advanceUntilIdle()

            assertEquals(listOf(SportsLivePlayEvent.NothingFound, SportsLivePlayEvent.NothingFound), events)
            assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
            coVerify(exactly = 2) { resolver.lookup(any()) }
            coVerify(exactly = 0) { resolver.resolveAll(any()) }
        }

    @Test
    fun `streams with none playable open the single source's Stream screen to pick, with a message`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.NonePlayable(listOf(STREAM))
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()

            assertEquals(
                listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true, noStreamFound = true)),
                events
            )
            coVerify(exactly = 1) { resolver.lookup(any()) }
            coVerify(exactly = 0) { resolver.resolveAll(any()) }
        }

    @Test
    fun `a merged game with none playable lists its already fetched streams in the picker`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.NonePlayable(listOf(STREAM))
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(MERGED)
            advanceUntilIdle()

            assertEquals(SportsLivePlayState.Picking(MERGED, listOf(STREAM)), viewModel.state.value)
            assertEquals(emptyList<SportsLivePlayEvent>(), events)
            // The picker's streams come from the one lookup: no all-sources fetch.
            coVerify(exactly = 1) { resolver.lookup(any()) }
            coVerify(exactly = 0) { resolver.resolveAll(any()) }
        }

    @Test
    fun `an unset setting is Let me choose for a manual-autoplay player, and an explicit choice wins`() =
        runTest(mainDispatcherRule.dispatcher) {
            mode = StreamAutoPlayMode.MANUAL
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true)), events)
            coVerify(exactly = 0) { resolver.lookup(any()) }

            openGame.value = SportsLiveOpenGame.PLAY_BEST
            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertTrue(events.last() is SportsLivePlayEvent.Play)
        }

    @Test
    fun `the player's untouched manual default still plays the best stream`() = runTest(mainDispatcherRule.dispatcher) {
        mode = StreamAutoPlayMode.MANUAL
        modeChosen = false
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        advanceUntilIdle()

        assertTrue(events.single() is SportsLivePlayEvent.Play)
    }

    @Test
    fun `let me choose opens the Stream screen for picking without a lookup`() = runTest(mainDispatcherRule.dispatcher) {
        openGame.value = SportsLiveOpenGame.LET_ME_CHOOSE
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        advanceUntilIdle()

        assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true)), events)
        coVerify(exactly = 0) { resolver.lookup(any()) }
    }

    @Test
    fun `choose stream on a single-source card opens the Stream screen for picking`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.chooseStream(SINGLE)
        advanceUntilIdle()

        assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true)), events)
        coVerify(exactly = 0) { resolver.lookup(any()) }
    }

    @Test
    fun `choose stream on a merged card opens the picker across its sources`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.resolveAll(any()) } returns listOf(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.chooseStream(MERGED)
        advanceUntilIdle()

        assertEquals(SportsLivePlayState.Picking(MERGED, listOf(STREAM)), viewModel.state.value)
        assertEquals(emptyList<SportsLivePlayEvent>(), events)
        coVerify(exactly = 0) { resolver.lookup(any()) }
    }

    @Test
    fun `replays and upcoming single-source cards open their Stream screen as before`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.play(REPLAY)
        advanceUntilIdle()
        viewModel.play(UPCOMING)
        advanceUntilIdle()

        assertEquals(
            listOf(SportsLivePlayEvent.OpenStreamScreen(REPLAY), SportsLivePlayEvent.OpenStreamScreen(UPCOMING)),
            events
        )
        coVerify(exactly = 0) { resolver.lookup(any()) }
    }

    @Test
    fun `a spoiler-safe card the user picks for keeps its links masked on its Stream screen`() =
        runTest(mainDispatcherRule.dispatcher) {
            // #479 (F12): the Let me choose path to the Stream screen passes the card's spoiler safety on, as the others do.
            SportsLiveExtraSources.reset()
            openGame.value = SportsLiveOpenGame.LET_ME_CHOOSE
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)
            viewModel.playCard(SINGLE, spoilerSafe = true) { null }
            advanceUntilIdle()
            assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true)), events)
            assertTrue(SportsLiveExtraSources.isSpoilerSafe(SINGLE.id))
            openGame.value = SportsLiveOpenGame.PLAY_BEST
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `OK on a card takes over its playing preview only when the stored setting plays the best stream`() =
        runTest(mainDispatcherRule.dispatcher) {
            // Stored before the view model exists: the very first OK must honour it.
            openGame.value = SportsLiveOpenGame.LET_ME_CHOOSE
            var takeOvers = 0
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.playCard(SINGLE) { takeOvers++; STREAM }
            advanceUntilIdle()
            assertEquals(0, takeOvers)
            assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(SINGLE, manualSelection = true)), events)

            openGame.value = SportsLiveOpenGame.PLAY_BEST
            viewModel.playCard(SINGLE) { takeOvers++; STREAM }
            advanceUntilIdle()
            assertEquals(1, takeOvers)
            val play = events.last() as SportsLivePlayEvent.Play
            assertEquals(STREAM.url, play.target.playback?.url)
            // Instant start: the preview's stream, no lookup.
            coVerify(exactly = 0) { resolver.lookup(any()) }
        }

    @Test
    fun `a previewed stream plays at once, without a lookup or the Stream screen`() = runTest(mainDispatcherRule.dispatcher) {
        SportsLiveExtraSources.reset()
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.playResolved(SINGLE, STREAM)
        viewModel.playResolved(MERGED, STREAM)
        advanceUntilIdle()

        val play = events.single() as SportsLivePlayEvent.Play
        val target = play.target
        assertEquals(MERGED, target.item)
        assertEquals(STREAM.url, target.playback?.url)
        assertTrue(target.autoPicked)
        assertTrue(!target.returnToHomeOnBack)
        assertEquals("two", play.source)
        assertTrue(SportsLiveExtraSources.isRegistered(MERGED.id))
        coVerify(exactly = 0) { resolver.lookup(any()) }
        SportsLiveExtraSources.reset()
    }

    @Test
    fun `a previewed single-source stream opens the player directly`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.playResolved(SINGLE, STREAM)
        advanceUntilIdle()

        val target = (events.single() as SportsLivePlayEvent.Play).target
        assertEquals(SINGLE, target.item)
        assertEquals(STREAM.url, target.playback?.url)
        assertTrue(!target.autoPicked)
    }

    // --- Every Watch opens the player with a zap session (#173 follow-up): the panel and CH± work ---

    private fun lineupRepo(items: List<SportsLiveItem>?): SportsLiveRepository {
        val claimed = mockk<ClaimedCatalog>(relaxed = true)
        every { claimed.key } returns SINGLE.catalogKey
        every { claimed.addon.id } returns "one"
        val repo = mockk<SportsLiveRepository>(relaxed = true)
        every { repo.latest } returns MutableStateFlow(items?.let { SportsLiveLoad(it, emptyList(), 0L, setOf(SINGLE.catalogKey)) })
        every { repo.claimedCatalogs } returns flowOf(listOf(claimed))
        every { repo.endedKeys } returns MutableStateFlow(emptySet())
        every { repo.followedTeams } returns flowOf(emptyList())
        return repo
    }

    private fun zapViewModelFor(contentId: String, repo: SportsLiveRepository): SportsLiveZapViewModel {
        val debrid = mockk<DirectDebridResolver>()
        coEvery { debrid.shouldResolveToPlayableStream(any()) } returns false
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        return SportsLiveZapViewModel(SavedStateHandle(mapOf("contentId" to contentId)), resolver, debrid, profiles, repo, mockk(relaxed = true))
    }

    @Test
    fun `an alert Watch from outside Sports Live opens the player with a session over the shared list`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveZapSessions.clear()
            val other = item("other", "one").copy(meta = item("other", "one").meta.copy(name = "C vs D"))
            val repo = lineupRepo(listOf(other, SINGLE))
            val viewModel = newViewModel(repo)
            val events = eventsOf(viewModel)

            viewModel.playResolved(SINGLE, STREAM)
            advanceUntilIdle()

            assertTrue(events.single() is SportsLivePlayEvent.Play)
            val session = SportsLiveZapSessions.activeFor(SINGLE.id)!!
            assertEquals(SINGLE.streamKey, session.current.streamKey)
            assertEquals(setOf(SINGLE.id, other.id), session.items.map { it.id }.toSet())
            // The player that opens has its panel and CH±.
            assertTrue(zapViewModelFor(SINGLE.id, repo).hasSession)
            SportsLiveZapSessions.clear()
        }

    @Test
    fun `with the shared list not loaded yet the game still gets a session, and the player loads the list`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveZapSessions.clear()
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val repo = lineupRepo(null)
            val viewModel = newViewModel(repo)
            eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()

            assertEquals(listOf(SINGLE.id), SportsLiveZapSessions.activeFor(SINGLE.id)!!.items.map { it.id })
            val zap = zapViewModelFor(SINGLE.id, repo)
            advanceUntilIdle()
            assertTrue(zap.hasSession)
            coVerify { repo.load(any(), false, any()) }
            SportsLiveZapSessions.clear()
        }

    @Test
    fun `a replay starts no session, and a session already on the game is kept`() = runTest(mainDispatcherRule.dispatcher) {
        SportsLiveZapSessions.clear()
        val repo = lineupRepo(listOf(SINGLE))
        val viewModel = newViewModel(repo)
        eventsOf(viewModel)
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        viewModel.playReplay(listOf(REPLAY), "A vs B")
        advanceUntilIdle()
        assertNull(SportsLiveZapSessions.current())

        // The section's Live now session (its origin, the section, as the hover preview's Watch, #211).
        val fromLiveNow = SportsLiveZapSession.of(listOf(SINGLE), SINGLE.streamKey, SportsLiveTab.LIVE_NOW, "x", returnToHomeOnBack = false)!!
        SportsLiveZapSessions.start(fromLiveNow)
        viewModel.playResolved(SINGLE, STREAM)
        advanceUntilIdle()
        assertTrue(SportsLiveZapSessions.current() === fromLiveNow)
        SportsLiveZapSessions.clear()
    }

    // --- Catch up replays (#58): played at once, never the addon's page or Stream screen ---

    @Test
    fun `a catch-up replay with one source plays its stream at once, under ESPN's matchup`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.playReplay(listOf(REPLAY.copy(meta = REPLAY.meta.copy(name = "A 101-99 B"))), "Away at Home")
        advanceUntilIdle()

        val play = events.single() as SportsLivePlayEvent.Play
        assertEquals(STREAM.url, play.target.playback?.url)
        assertEquals("Away at Home", play.target.item.meta.name)
        // G4: marked a replay, so the section starts no zap session over the Replays list for it.
        assertTrue(play.target.replay)
        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
    }

    @Test
    fun `a catch-up replay's links stay masked on the next screen and in Sources, the same item played as a game does not`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveExtraSources.reset()
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val viewModel = newViewModel()
            eventsOf(viewModel)

            viewModel.playReplay(listOf(REPLAY), "Away at Home")
            advanceUntilIdle()
            assertTrue(SportsLiveExtraSources.isSpoilerSafe(REPLAY.id))

            viewModel.playResolved(REPLAY, STREAM)
            advanceUntilIdle()
            assertFalse(SportsLiveExtraSources.isSpoilerSafe(REPLAY.id))
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `choose stream on a merged replay whose result is hidden lists and plays its links with the score masked`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveExtraSources.reset()
            coEvery { resolver.resolveAll(any()) } returns listOf(STREAM.copy(name = "A 2-1 B 720p"))
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.chooseStream(MERGED_REPLAY, spoilerSafe = true)
            advanceUntilIdle()
            val picking = viewModel.state.value as SportsLivePlayState.Picking
            assertEquals(listOf("720p"), picking.streams.map { it.name })

            viewModel.pick(picking.streams.single())
            advanceUntilIdle()
            val play = events.single() as SportsLivePlayEvent.Play
            assertEquals("720p", play.target.playback?.streamName)
            // Its other links (the Stream screen, the Sources panel) stay masked too.
            assertTrue(SportsLiveExtraSources.isSpoilerSafe(MERGED_REPLAY.id))
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `a merged replay whose result shows lists its links as they are`() = runTest(mainDispatcherRule.dispatcher) {
        SportsLiveExtraSources.reset()
        val scored = STREAM.copy(name = "A 2-1 B 720p")
        coEvery { resolver.resolveAll(any()) } returns listOf(scored)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.chooseStream(MERGED_REPLAY)
        advanceUntilIdle()
        assertEquals(SportsLivePlayState.Picking(MERGED_REPLAY, listOf(scored)), viewModel.state.value)
        viewModel.pick(scored)
        advanceUntilIdle()
        assertEquals("A 2-1 B 720p", (events.single() as SportsLivePlayEvent.Play).target.playback?.streamName)
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(MERGED_REPLAY.id))
        SportsLiveExtraSources.reset()
    }

    @Test
    fun `a single-source replay whose result is hidden opens its Stream screen flagged spoiler-safe, until shown`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveExtraSources.reset()
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            viewModel.chooseStream(REPLAY, spoilerSafe = true)
            advanceUntilIdle()
            assertEquals(listOf(SportsLivePlayEvent.OpenStreamScreen(REPLAY, manualSelection = true)), events)
            assertTrue(SportsLiveExtraSources.isSpoilerSafe(REPLAY.id))

            viewModel.chooseStream(REPLAY)
            advanceUntilIdle()
            assertFalse(SportsLiveExtraSources.isSpoilerSafe(REPLAY.id))

            // OK on the card goes the same way.
            viewModel.playCard(REPLAY, spoilerSafe = true) { null }
            advanceUntilIdle()
            assertEquals(SportsLivePlayEvent.OpenStreamScreen(REPLAY), events.last())
            assertTrue(SportsLiveExtraSources.isSpoilerSafe(REPLAY.id))
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `a replay whose result is hidden opens its Stream screen and player under ESPN's matchup, with no addon title or art`() =
        runTest(mainDispatcherRule.dispatcher) {
            SportsLiveExtraSources.reset()
            val scored = REPLAY.copy(
                meta = REPLAY.meta.copy(
                    name = "A 2-1 B", poster = "https://img.example.invalid/final-score.jpg",
                    background = "https://img.example.invalid/celebration.jpg", logo = "https://img.example.invalid/logo.png"
                )
            )
            val viewModel = newViewModel()
            val events = eventsOf(viewModel)

            // Choose stream: the Stream screen's header is the matchup, with no poster, backdrop or logo.
            viewModel.chooseStream(sportsLiveCardToPlay(scored, hidden = true) { "Away at Home" }, spoilerSafe = true)
            advanceUntilIdle()
            val open = events.single() as SportsLivePlayEvent.OpenStreamScreen
            val route = streamRouteFor(open.item, returnToHomeOnBack = false, manualSelection = open.manualSelection)
            assertTrue(route, route.contains("?poster=&backdrop=&logo=&"))
            assertTrue(route, route.contains("&contentName=Away%20at%20Home&"))
            assertFalse(route, route.contains("2-1") || route.contains("img.example.invalid"))

            // OK on the card: the player (or the Stream screen a link needing preparation opens) is named the same way.
            viewModel.playCard(sportsLiveCardToPlay(scored, hidden = true) { "Away at Home" }, spoilerSafe = true) { MINI_STREAM }
            advanceUntilIdle()
            val played = (events.last() as SportsLivePlayEvent.Play).target.item
            assertEquals("Away at Home", played.meta.name)
            assertNull(played.meta.poster)
            assertNull(played.meta.backdropUrl)

            // Its result shown (Show with nothing hidden, or Reveal): the addon's own header, as before.
            val shown = sportsLiveCardToPlay(scored, hidden = false) { "Away at Home" }
            assertEquals(scored, shown)
            assertTrue(streamRouteFor(shown, returnToHomeOnBack = false).contains("final-score"))

            // No ESPN game: the card's own title stands in, with its score masked.
            assertEquals("A – B", sportsLiveCardToPlay(scored, hidden = true) { "A 2-1 B" }.meta.name)
            SportsLiveExtraSources.reset()
        }

    @Test
    fun `a catch-up replay from several sources offers the sources, and the pick plays`() = runTest(mainDispatcherRule.dispatcher) {
        val other = item("replay-2", "two").copy(kind = SportsLiveKind.REPLAY, isLive = false)
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.playReplay(listOf(REPLAY, other), "Away at Home")
        advanceUntilIdle()
        val picking = viewModel.state.value as SportsLivePlayState.PickingReplaySource
        assertEquals(listOf("one", "two"), picking.sources.map { it.first.addonName })
        assertTrue(events.isEmpty())

        viewModel.pickReplaySource(1)
        advanceUntilIdle()
        val play = events.single() as SportsLivePlayEvent.Play
        assertEquals("replay-2", play.target.item.id)
        assertTrue(play.target.replay)
    }

    @Test
    fun `a catch-up replay with no playable stream says so and opens no Stream screen`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.NonePlayable(listOf(STREAM))
        val viewModel = newViewModel()
        val events = eventsOf(viewModel)

        viewModel.playReplay(listOf(REPLAY), "Away at Home")
        advanceUntilIdle()

        assertEquals(listOf(SportsLivePlayEvent.NoStream("Away at Home")), events)
    }

    // --- L (live.25): Watch on the mini player's game takes it back full screen: no lookup, no new player ---

    private class Mini(val controller: SportsLiveMiniPlayerController) {
        /** Watches that took the mini player back full screen. */
        var expands = 0
        val sessionId: Long get() = (controller.state.value as SportsLiveMiniState.Playing).sessionId
    }

    /** The mini player playing [game] on [MINI_STREAM]; [linkPlaying]: that link draws frames. */
    private fun TestScope.miniPlaying(game: SportsLiveItem = MERGED, linkPlaying: Boolean = true): Mini {
        // No idle timeout in these tests: advanceUntilIdle never stops it.
        val controller = SportsLiveMiniPlayerController(backgroundScope, idleTimeoutMs = Long.MAX_VALUE)
        controller.onBackFromPlayer(game.id, SportsLiveZapSession(listOf(game), 0, SportsLiveTab.LIVE_NOW, null, false), MINI_STREAM)
        return Mini(controller).also { if (linkPlaying) controller.onLinkPlaying(it.sessionId, true) }
    }

    private fun SportsLivePlayViewModel.backTo(mini: Mini) = apply {
        backToMini = { item, stream -> sportsLiveBackToMiniGame(item, stream, mini.controller).also { if (it) mini.expands++ } }
    }

    @Test
    fun `every Watch on the mini player's game takes it back full screen with no lookup and no new player`() =
        runTest(mainDispatcherRule.dispatcher) {
            val mini = miniPlaying()
            var takeOvers = 0
            val viewModel = newViewModel().backTo(mini)
            val events = eventsOf(viewModel)

            // The stage's Watch, the Game and Team pages' Watch, an alert's Watch now.
            viewModel.play(SINGLE)
            // Home's Live now card.
            viewModel.play(SINGLE, returnToHomeOnBack = true)
            // OK on its card in a list, with its hover preview playing.
            viewModel.playCard(MERGED) { takeOvers++; STREAM }
            // Another addon's copy of the game.
            viewModel.play(item("other-game", "two"))
            viewModel.playResolved(SINGLE, STREAM)
            viewModel.rejoin(SINGLE, STREAM)
            advanceUntilIdle()

            assertEquals(6, mini.expands)
            assertEquals("no player opens on a new stream", emptyList<SportsLivePlayEvent>(), events)
            assertEquals(0, takeOvers)
            assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
            coVerify(exactly = 0) { resolver.lookup(any()) }
            coVerify(exactly = 0) { resolver.resolveAll(any()) }
            assertTrue(mini.controller.isActive)
        }

    @Test
    fun `another game opens its own stream as usual while the mini player plays`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val mini = miniPlaying()
        val viewModel = newViewModel().backTo(mini)
        val events = eventsOf(viewModel)

        viewModel.play(CHANNEL)
        advanceUntilIdle()

        assertEquals(0, mini.expands)
        val play = events.single() as SportsLivePlayEvent.Play
        assertEquals(CHANNEL, play.target.item)
        assertEquals(STREAM.url, play.target.playback?.url)
        coVerify(exactly = 1) { resolver.lookup(CHANNEL) }
    }

    @Test
    fun `Choose stream on the mini player's game still lists its streams, and only its playing link goes back to it`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.resolveAll(any()) } returns listOf(MINI_STREAM, STREAM)
            val mini = miniPlaying()
            val viewModel = newViewModel().backTo(mini)
            val events = eventsOf(viewModel)

            viewModel.chooseStream(MERGED)
            advanceUntilIdle()
            assertEquals(SportsLivePlayState.Picking(MERGED, listOf(MINI_STREAM, STREAM)), viewModel.state.value)
            assertEquals(0, mini.expands)

            viewModel.pick(MINI_STREAM)
            advanceUntilIdle()
            assertEquals(1, mini.expands)
            assertEquals(emptyList<SportsLivePlayEvent>(), events)
            assertEquals(SportsLivePlayState.Idle, viewModel.state.value)

            // Another of the game's links opens as usual.
            viewModel.chooseStream(MERGED)
            advanceUntilIdle()
            viewModel.pick(STREAM)
            advanceUntilIdle()
            assertEquals(1, mini.expands)
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
        }

    @Test
    fun `the mini player expands only for its own game, and a picked stream only for the link it plays`() =
        runTest(mainDispatcherRule.dispatcher) {
            val mini = miniPlaying(linkPlaying = false)
            val requests = mutableListOf<SportsLiveMiniState.Playing>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { mini.controller.expandRequests.collect { requests += it } }

            assertFalse(sportsLiveBackToMiniGame(CHANNEL, null, mini.controller))
            assertFalse("its link draws no frames yet", sportsLiveBackToMiniGame(SINGLE, MINI_STREAM, mini.controller))
            assertTrue(requests.isEmpty())
            assertTrue(sportsLiveBackToMiniGame(SINGLE, null, mini.controller))
            assertEquals(1, requests.size)

            mini.controller.onLinkPlaying(mini.sessionId, true)
            assertFalse("another link of the game", sportsLiveBackToMiniGame(SINGLE, STREAM, mini.controller))
            assertTrue(sportsLiveBackToMiniGame(SINGLE, MINI_STREAM, mini.controller))

            mini.controller.stop(SportsLiveMiniStop.USER_STOP)
            assertFalse("no mini player", sportsLiveBackToMiniGame(SINGLE, null, mini.controller))
        }

    // --- #804 true make before break: while something plays, a game switches only once it draws a frame ---

    private class FakeSwitchFirst(
        var mode: SportsLiveSwitchMode,
        var outcome: suspend (Stream?) -> SportsLiveStartFirst = { SportsLiveStartFirst.Go(it!!) }
    ) : SportsLiveSwitchFirstPort {
        val started = mutableListOf<Pair<SportsLiveItem, Stream?>>()
        val noted = mutableListOf<SportsLiveItem>()
        val abandoned = mutableListOf<SportsLiveItem>()
        var lastNextLink: (suspend (tried: Set<String>) -> Stream?)? = null
        var tracked: Job? = null
        private val force = SportsLiveForceSwitch()

        override fun mode() = mode
        override fun forced(item: SportsLiveItem) = force.take(item.streamKey, 0)
        override fun noteUnverifiable(item: SportsLiveItem) {
            noted += item
            force.note(item.streamKey, 0)
        }

        override suspend fun startFirst(
            item: SportsLiveItem,
            first: Stream?,
            playable: suspend (Stream) -> Boolean,
            nextLink: suspend (tried: Set<String>) -> Stream?,
            mayReveal: () -> Boolean
        ): SportsLiveStartFirst {
            started += item to first
            lastNextLink = nextLink
            return outcome(first)
        }

        override fun track(job: Job?, onCancel: () -> Unit) {
            tracked = job
        }

        override fun abandon(item: SportsLiveItem) {
            abandoned += item
        }
    }

    private fun newViewModel(switchFirst: FakeSwitchFirst) = newViewModel().also { it.switchFirst = switchFirst }

    @Test
    fun `a Watch while the mini player plays opens nothing until the game drew its first frame, then plays the link that drew (804)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val drew = CompletableDeferred<SportsLiveStartFirst>()
            val proven = STREAM.copy(url = "https://cdn.example.invalid/proven.m3u8")
            val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { drew.await() }
            val viewModel = newViewModel(first)
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            runCurrent()
            assertEquals("no player opens and nothing stops before the first frame", emptyList<SportsLivePlayEvent>(), events)
            assertEquals(listOf(SINGLE to STREAM), first.started)

            drew.complete(SportsLiveStartFirst.Go(proven))
            advanceUntilIdle()
            val play = events.single() as SportsLivePlayEvent.Play
            assertEquals(proven.url, play.target.playback?.url)
        }

    @Test
    fun `quiet_resolve_shows_no_dialog_over_video`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } coAnswers { awaitCancellation() }
        val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND)
        val viewModel = newViewModel(first)

        viewModel.play(SINGLE)
        runCurrent()
        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
        assertTrue("Back ends the quiet lookup", first.tracked?.isActive == true)
        viewModel.dismiss()
    }

    @Test
    fun `with nothing playing a Watch still shows its lookup and plays at once, with no background start`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val first = FakeSwitchFirst(SportsLiveSwitchMode.NONE)
            val viewModel = newViewModel(first)
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            assertTrue(first.started.isEmpty())
            assertNull(first.tracked)
        }

    @Test
    fun `all_dead_stays_with_line, what plays is never stopped (804 repro)`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { SportsLiveStartFirst.Failed })
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        advanceUntilIdle()
        assertEquals(listOf(SportsLivePlayEvent.NoWorkingStream("A vs B")), events)
        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
    }

    @Test
    fun `a game that cannot be checked stays, and Watch again on it soon switches as before (Q2)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { SportsLiveStartFirst.Unverifiable }
            val viewModel = newViewModel(first)
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(listOf(SportsLivePlayEvent.CannotCheck("A vs B")), events)
            assertEquals(listOf(SINGLE), first.noted)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.last() as SportsLivePlayEvent.Play).target.playback?.url)
            assertEquals("forced: no second background start", 1, first.started.size)
        }

    @Test
    fun `a Watch left while its game starts in the background plays nothing later`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val drew = CompletableDeferred<SportsLiveStartFirst>()
        val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { drew.await() })
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        runCurrent()
        viewModel.dismiss()
        drew.complete(SportsLiveStartFirst.Go(STREAM))
        advanceUntilIdle()
        assertEquals(emptyList<SportsLivePlayEvent>(), events)
    }

    @Test
    fun `movie_keeps_playing_during_check (fallback B)`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val checking = CompletableDeferred<SwitchCheck>()
        coEvery { resolver.checkForSwitch(any()) } coAnswers { checking.await() }
        val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        runCurrent()
        assertEquals(emptyList<SportsLivePlayEvent>(), events)
        assertEquals(SportsLivePlayState.Idle, viewModel.state.value)
        checking.complete(SwitchCheck.READY)
        advanceUntilIdle()
        assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
    }

    @Test
    fun `fallback B never switches to links no probe can test, a dead game or a busy check (804 stop-rule split)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val expected = mapOf(
                SwitchCheck.UNVERIFIABLE to SportsLivePlayEvent.CannotCheck("A vs B"),
                SwitchCheck.DEAD to SportsLivePlayEvent.NoStream("A vs B"),
                SwitchCheck.BUSY to SportsLivePlayEvent.SourcesBusy
            )
            expected.forEach { (check, event) ->
                coEvery { resolver.checkForSwitch(any()) } returns check
                val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
                val events = eventsOf(viewModel)
                viewModel.play(SINGLE)
                advanceUntilIdle()
                assertEquals(listOf(event), events)
            }
        }

    @Test
    fun `Back right after the game drew lets the shown game go, and nothing plays (841)`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        lateinit var viewModel: SportsLivePlayViewModel
        val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) {
            // The game drew and was shown; Back lands before its player opens.
            viewModel.dismiss()
            SportsLiveStartFirst.Go(it!!)
        }
        viewModel = newViewModel(first)
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        advanceUntilIdle()
        assertEquals(emptyList<SportsLivePlayEvent>(), events)
        assertEquals(listOf(SINGLE), first.abandoned)
    }

    @Test
    fun `a game opened as usual is never let go`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
        val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND)
        val viewModel = newViewModel(first)
        val events = eventsOf(viewModel)

        viewModel.play(SINGLE)
        advanceUntilIdle()
        assertEquals(1, events.size)
        assertTrue(first.abandoned.isEmpty())
    }

    @Test
    fun `a TV with no second decoder falls back to the check, never to No working stream (840)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            coEvery { resolver.checkForSwitch(any()) } returns SwitchCheck.READY
            val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { SportsLiveStartFirst.NoDecoder })
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            coVerify(exactly = 1) { resolver.checkForSwitch(any()) }
        }

    @Test
    fun `an alert's Watch the gate already checked is not checked a second time in fallback B`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE, prechecked = true)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            coVerify(exactly = 0) { resolver.checkForSwitch(any()) }
        }

    @Test
    fun `leaving Dual Screen on the pane's own stream goes full screen without a second probe (889)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.checkForSwitch(any()) } returns SwitchCheck.BUSY
            val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
            val events = eventsOf(viewModel)

            viewModel.playResolved(SINGLE, STREAM, prechecked = true)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            coVerify(exactly = 0) { resolver.checkForSwitch(any()) }
        }

    @Test
    fun `a stream the user picks in Choose stream plays even when the game's own check fails (889 B1)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.resolveAll(any()) } returns listOf(STREAM)
            coEvery { resolver.checkForSwitch(any()) } returns SwitchCheck.DEAD
            coEvery { resolver.verifyAndHold(any(), any()) } returns ProbeVerdict.OK
            val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
            val events = eventsOf(viewModel)

            viewModel.chooseStream(MERGED)
            advanceUntilIdle()
            viewModel.pick(STREAM)
            advanceUntilIdle()

            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            coVerify(exactly = 0) { resolver.checkForSwitch(any()) }
        }

    // --- live.35 B4 (#892 #902 #903): one rule, no entry skips the check unless its link is proven ---

    @Test
    fun `no second decoder and a link no probe can test never replaces what plays (892)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            coEvery { resolver.checkForSwitch(any()) } returns SwitchCheck.UNVERIFIABLE
            val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND) { SportsLiveStartFirst.NoDecoder })
            val events = eventsOf(viewModel)

            viewModel.play(SINGLE)
            advanceUntilIdle()
            assertEquals(listOf<SportsLivePlayEvent>(SportsLivePlayEvent.CannotCheck("A vs B")), events)
        }

    @Test
    fun `a proven link in the background mode starts no hidden player (903)`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND)
            val viewModel = newViewModel(first)
            val events = eventsOf(viewModel)

            viewModel.playResolved(SINGLE, STREAM, prechecked = true)
            advanceUntilIdle()
            assertEquals(STREAM.url, (events.single() as SportsLivePlayEvent.Play).target.playback?.url)
            assertTrue("no third decoder", first.started.isEmpty())
        }

    @Test
    fun `a pick while something plays is verified on its own link, never the game's best one (903)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.resolveAll(any()) } returns listOf(STREAM)
            // A dead picked link stays on what plays and says so; one no probe can test says it cannot check.
            val expected = mapOf(
                ProbeVerdict.DEAD to SportsLivePlayEvent.NoStream("A vs B"),
                ProbeVerdict.UNKNOWN to SportsLivePlayEvent.CannotCheck("A vs B")
            )
            expected.forEach { (verdict, event) ->
                coEvery { resolver.verifyAndHold(any(), any()) } returns verdict
                val viewModel = newViewModel(FakeSwitchFirst(SportsLiveSwitchMode.CHECK))
                val events = eventsOf(viewModel)
                viewModel.chooseStream(MERGED)
                advanceUntilIdle()
                viewModel.pick(STREAM)
                advanceUntilIdle()
                assertEquals(listOf<SportsLivePlayEvent>(event), events)
            }
            coVerify(exactly = 0) { resolver.checkForSwitch(any()) }
        }

    @Test
    fun `a pick in the background mode never falls back onto the game's other links (903)`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { resolver.resolveAll(any()) } returns listOf(STREAM)
            coEvery { resolver.lookup(any()) } returns SportsLiveLookup.Found(STREAM)
            coEvery { resolver.recoveryStream(any(), any()) } returns STREAM
            val picked = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND)
            val viewModel = newViewModel(picked)
            eventsOf(viewModel)
            viewModel.chooseStream(MERGED)
            advanceUntilIdle()
            viewModel.pick(STREAM)
            advanceUntilIdle()
            assertNull(picked.lastNextLink?.invoke(emptySet()))

            val watched = FakeSwitchFirst(SportsLiveSwitchMode.BACKGROUND)
            val other = newViewModel(watched)
            eventsOf(other)
            other.play(SINGLE)
            advanceUntilIdle()
            assertEquals(STREAM, watched.lastNextLink?.invoke(emptySet()))
        }

    private companion object {
        fun item(id: String, addon: String) = SportsLiveItem(
            meta = MetaPreview(
                id = id,
                type = ContentType.UNKNOWN,
                rawType = "sport",
                name = "A vs B",
                poster = null,
                posterShape = PosterShape.LANDSCAPE,
                background = null,
                logo = null,
                description = null,
                releaseInfo = "LIVE",
                imdbRating = null,
                genres = emptyList()
            ),
            addonId = addon,
            addonName = addon,
            addonBaseUrl = "https://$addon.example.invalid",
            catalogKey = "${addon}_sport_live",
            catalogName = "Live",
            kind = SportsLiveKind.EVENTS,
            isLive = true,
            isChannel = false,
            startMs = null,
            sport = null
        )

        val SINGLE = item("game", "one")
        val MERGED = SINGLE.copy(alternates = listOf(item("other-game", "two")))
        val CHANNEL = item("channel", "one").copy(kind = SportsLiveKind.CHANNELS, isLive = false, isChannel = true)
        val UPCOMING = item("later", "one").copy(isLive = false, startMs = 4_000_000_000_000L, startHasTimeOfDay = true)
        val UPCOMING_MERGED = MERGED.copy(isLive = false, startMs = 4_000_000_000_000L, startHasTimeOfDay = true)
        val REPLAY = item("replay", "one").copy(kind = SportsLiveKind.REPLAY, isLive = false)
        val MERGED_REPLAY = REPLAY.copy(alternates = listOf(item("other-replay", "two").copy(kind = SportsLiveKind.REPLAY, isLive = false)))

        val STREAM = Stream(
            name = "Two 720p",
            title = null,
            description = null,
            url = "https://cdn.example.invalid/two.m3u8",
            ytId = null,
            infoHash = null,
            fileIdx = null,
            externalUrl = null,
            behaviorHints = null,
            addonName = "two",
            addonLogo = null
        )

        val MINI_STREAM = STREAM.copy(name = "One 1080p", url = "https://cdn.example.invalid/one.m3u8", addonName = "one")
    }
}
