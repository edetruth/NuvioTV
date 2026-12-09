package com.nuvio.tv.ui.screens.sportslive

import android.view.KeyEvent
import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveGuideStyle
import com.nuvio.tv.core.sportslive.SportsLiveOkOnLive
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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

/** live.21 B2: OK opens the new in-player guide, a pick switches and closes it, and it closes itself when idle. */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveGuideViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Before
    fun setUp() = SportsLiveZapSessions.clear()

    @After
    fun tearDown() = SportsLiveZapSessions.clear()

    private val now = System.currentTimeMillis()

    private fun keyEvent(code: Int, act: Int, down: Long = 0L, repeat: Int = 0): KeyEvent = mockk {
        every { keyCode } returns code
        every { action } returns act
        every { repeatCount } returns repeat
        every { eventTime } returns down
        every { downTime } returns down
        every { isLongPress } returns false
    }

    private fun okEvent(act: Int, down: Long = 0L, repeat: Int = 0): KeyEvent = keyEvent(KeyEvent.KEYCODE_DPAD_CENTER, act, down, repeat)

    @Test
    fun `with the new guide a short OK opens it on its release in the player's preview, and it closes itself after 20 s without a key`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            assertTrue(viewModel.guideTable.value)

            // Not while the player is busy (controls, a dialog, a card).
            assertFalse(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 1L), playerIdle = false, partyActive = false))
            assertFalse(viewModel.panelOpen.value)
            // #218: the press waits (it may be a hold); its release opens the guide, and never reaches a row of it.
            var tableKeys = 0
            viewModel.guideKeyHandler = { tableKeys++; true }
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 2L), playerIdle = true, partyActive = false))
            assertFalse(viewModel.panelOpen.value)
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP, down = 2L), playerIdle = false, partyActive = false))
            assertTrue(viewModel.panelOpen.value)
            assertFalse(viewModel.playerMenu.value)
            assertEquals(0, tableKeys)

            advanceTimeBy(GUIDE_IDLE_CLOSE_MS - 1_000L)
            runCurrent()
            assertTrue(viewModel.panelOpen.value)
            // A key restarts the wait.
            viewModel.onPanelKey(KeyEvent.KEYCODE_DPAD_DOWN)
            advanceTimeBy(GUIDE_IDLE_CLOSE_MS - 1_000L)
            runCurrent()
            assertTrue(viewModel.panelOpen.value)
            // The Hold OK menu keeps it open as long as it is up.
            viewModel.onGuideMenu(held = true)
            advanceTimeBy(GUIDE_IDLE_CLOSE_MS * 2)
            runCurrent()
            assertTrue(viewModel.panelOpen.value)
            viewModel.onGuideMenu(held = false)
            advanceTimeBy(GUIDE_IDLE_CLOSE_MS + 1_000L)
            runCurrent()
            assertFalse(viewModel.panelOpen.value)
            viewModel.guideKeyHandler = null
        }

    @Test
    fun `the open table gets every key first from the player's preview, whatever holds focus, and Back passes`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            PanelTests.open(viewModel)
            val seen = mutableListOf<Int>()
            // The table takes what it uses and passes Back (false).
            viewModel.guideKeyHandler = { event -> seen += event.keyCode; event.keyCode != KeyEvent.KEYCODE_BACK }
            // OK on a row: both halves of the press reach the table, none is taken as an opening OK.
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 10L), playerIdle = false, partyActive = false))
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP, down = 10L), playerIdle = false, partyActive = false))
            assertTrue(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, 20L), playerIdle = false, partyActive = false))
            assertFalse(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, 30L), playerIdle = false, partyActive = false))
            assertEquals(
                listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK),
                seen
            )
            viewModel.closePanel()
            viewModel.guideKeyHandler = null
            // Closed: keys are the player's again (Down zaps there).
            assertFalse(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, 40L), playerIdle = true, partyActive = false))
        }

    @Test
    fun `a Down held in the table as it closes never zaps, and a new press after it is the player's again`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            var clock = 0L
            val viewModel = guideViewModel(guide = true, uptimeMs = { clock })
            runCurrent()
            PanelTests.open(viewModel)
            viewModel.guideKeyHandler = { true }
            // Held Down scrolls the table.
            assertTrue(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, 100L), playerIdle = false, partyActive = false))
            clock = 400L
            viewModel.closePanel()
            viewModel.guideKeyHandler = null
            // The rest of that press, its repeats and its release, is taken: never a zap.
            assertTrue(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, 100L, repeat = 6), playerIdle = true, partyActive = false))
            assertTrue(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP, 100L), playerIdle = true, partyActive = false))
            // CH- held across the close too.
            assertTrue(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.ACTION_DOWN, 300L, repeat = 2), playerIdle = true, partyActive = false))
            // A new press is the player's (Down zaps there).
            assertFalse(viewModel.onGuidePreviewKey(keyEvent(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_DOWN, 500L), playerIdle = true, partyActive = false))
        }

    @Test
    fun `a game picked in the guide closes it, the switch going ahead`() = runPanelTest(mainDispatcherRule.dispatcher) {
        val viewModel = guideViewModel(guide = true)
        runCurrent()
        PanelTests.open(viewModel)
        assertTrue(viewModel.panelOpen.value)
        viewModel.onPanelPick(other)
        assertFalse(viewModel.panelOpen.value)
        // No idle close is left waiting.
        advanceTimeBy(GUIDE_IDLE_CLOSE_MS * 2)
        runCurrent()
        assertFalse(viewModel.panelOpen.value)
    }

    @Test
    fun `with the side panel, or OK on live set to Pause, OK stays the player's and nothing closes by itself`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val panel = guideViewModel(guide = false)
            runCurrent()
            // #218: the press waits for its release (it may be a hold), then the player's own OK runs, once.
            var replayed = 0
            panel.shortOk = { replayed++; true }
            assertTrue(panel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN), playerIdle = true, partyActive = false))
            assertEquals(0, replayed)
            assertTrue(panel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP), playerIdle = true, partyActive = false))
            assertEquals(1, replayed)
            assertFalse(panel.panelOpen.value)
            panel.shortOk = null
            // The side panel open: the preview leaves its keys alone.
            PanelTests.open(panel)
            assertFalse(panel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 5L), playerIdle = false, partyActive = false))
            panel.closePanel()
            PanelTests.open(panel)
            advanceTimeBy(GUIDE_IDLE_CLOSE_MS * 2)
            runCurrent()
            assertTrue(panel.panelOpen.value)
            panel.closePanel()

            SportsLiveZapSessions.clear()
            val pause = guideViewModel(guide = true, okOnLive = SportsLiveOkOnLive.PAUSE)
            runCurrent()
            assertFalse(pause.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN), playerIdle = true, partyActive = false))
            assertFalse(pause.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP), playerIdle = true, partyActive = false))
            assertFalse(pause.panelOpen.value)

            // During a watch party OK is never the guide's.
            SportsLiveZapSessions.clear()
            val party = guideViewModel(guide = true)
            runCurrent()
            assertFalse(party.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN), playerIdle = true, partyActive = true))
            assertFalse(party.panelOpen.value)
        }

    @Test
    fun `Hold OK while watching opens the player menu on its release, with the report snapshot taken as the hold starts`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val captured = mutableListOf<String>()
            var saved = 0
            val viewModel = guideViewModel(guide = true, captureReport = { trigger -> captured += trigger; { saved++ } })
            runCurrent()
            var replayed = 0
            viewModel.shortOk = { replayed++; true }
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 7L), playerIdle = true, partyActive = false))
            // The system's long-press time: the first repeat. The snapshot now, before any menu draws.
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 7L, repeat = 1), playerIdle = true, partyActive = false))
            assertEquals(1, captured.size)
            assertFalse(viewModel.playerMenu.value)
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 7L, repeat = 2), playerIdle = true, partyActive = false))
            assertEquals(1, captured.size)
            // The release opens the menu; the guide and the player's own OK never ran.
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP, down = 7L), playerIdle = true, partyActive = false))
            assertTrue(viewModel.playerMenu.value)
            assertFalse(viewModel.panelOpen.value)
            assertEquals(0, replayed)
            // Report a problem saves the snapshot taken at the hold, once.
            viewModel.onPlayerMenuReport()
            assertFalse(viewModel.playerMenu.value)
            assertEquals(1, saved)
            assertEquals(1, captured.size)
            // Dismissed with nothing picked: nothing is saved.
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 9L), playerIdle = true, partyActive = false))
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_DOWN, down = 9L, repeat = 1), playerIdle = true, partyActive = false))
            assertTrue(viewModel.onGuidePreviewKey(okEvent(KeyEvent.ACTION_UP, down = 9L), playerIdle = true, partyActive = false))
            viewModel.dismissPlayerMenu()
            assertEquals(1, saved)
            viewModel.shortOk = null
        }

    @Test
    fun `player menu Choose stream opens the in-player Sources panel and keeps the game playing`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            var sourcesOpened = 0
            viewModel.openSources = { sourcesOpened++ }
            val events = mutableListOf<SportsLiveZapEvent>()
            backgroundScope.launch { viewModel.events.toList(events) }
            viewModel.onPlayerMenuChooseStream()
            runCurrent()
            assertEquals(1, sourcesOpened)
            assertFalse(viewModel.playerMenu.value)
            // No navigation away from the player, and the session still plays the same game.
            assertTrue(events.isEmpty())
            assertEquals(playing.streamKey, viewModel.nowPlaying?.streamKey)
        }

    @Test
    fun `Choose stream on the playing game row of the panel opens the in-player Sources panel`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            var sourcesOpened = 0
            viewModel.openSources = { sourcesOpened++ }
            val events = mutableListOf<SportsLiveZapEvent>()
            backgroundScope.launch { viewModel.events.toList(events) }
            viewModel.openPanel()
            runCurrent()
            viewModel.onPanelChooseStream(playing)
            runCurrent()
            assertEquals(1, sourcesOpened)
            assertFalse(viewModel.panelOpen.value)
            assertTrue(events.isEmpty())
        }

    @Test
    fun `Choose stream on another game row opens that game's Stream screen over the player`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            var sourcesOpened = 0
            viewModel.openSources = { sourcesOpened++ }
            val events = mutableListOf<SportsLiveZapEvent>()
            backgroundScope.launch { viewModel.events.toList(events) }
            viewModel.openPanel()
            runCurrent()
            viewModel.onPanelChooseStream(other, wasPlaying = true)
            runCurrent()
            assertEquals(0, sourcesOpened)
            assertEquals(1, events.size)
            val target = (events.single() as SportsLiveZapEvent.Navigate).target
            assertEquals(other.id, target.item.id)
            // 830: the player stays under the picker (Back returns to it) and resumes there.
            assertTrue(target.keepPlayer)
            assertTrue(viewModel.consumeResumeOnReturn())
        }

    @Test
    fun `Back from another game's picker without a pick returns to the game that was playing with its session`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            viewModel.openPanel()
            runCurrent()
            viewModel.onPanelChooseStream(other, wasPlaying = true)
            runCurrent()
            // The picker's pick needs the session on the other game ...
            assertEquals(other.id, SportsLiveZapSessions.current()?.current?.id)
            // ... but the player coming back is on the game that was playing, still with its session.
            SportsLiveZapSessions.restoreFor(playing.id)
            assertEquals(playing.id, SportsLiveZapSessions.activeFor(playing.id)?.current?.id)
        }

    @Test
    fun `after a pick on the other game the new player keeps its session and the old one is not brought back`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val viewModel = guideViewModel(guide = true)
            runCurrent()
            viewModel.openPanel()
            runCurrent()
            viewModel.onPanelChooseStream(other, wasPlaying = true)
            runCurrent()
            // The pick opens the other game's player, which resumes on its own content.
            SportsLiveZapSessions.restoreFor(other.id)
            assertEquals(other.id, SportsLiveZapSessions.activeFor(other.id)?.current?.id)
            SportsLiveZapSessions.restoreFor(playing.id)
            assertEquals(other.id, SportsLiveZapSessions.current()?.current?.id)
        }

    private val playing = item("a", now - HOUR)
    private val other = item("b", now - HOUR / 2)

    private fun TestScope.guideViewModel(
        guide: Boolean,
        okOnLive: SportsLiveOkOnLive = SportsLiveOkOnLive.DEFAULT,
        captureReport: (String) -> (() -> Unit) = { { } },
        uptimeMs: () -> Long = { 0L },
        heldKeys: SportsLiveHeldKeyGuard = SportsLiveHeldKeyGuard()
    ): SportsLiveZapViewModel {
        val latest = MutableStateFlow(SportsLiveLoad(listOf(playing, other), emptyList(), 0L, setOf(CATALOG)))
        SportsLiveZapSessions.start(
            SportsLiveZapSession.of(latest.value.items, playing.streamKey, SportsLiveTab.LIVE_NOW, null, returnToHomeOnBack = false)!!
        )
        val scores = LiveScoresRepository(
            provider = object : ScoreProvider {
                override suspend fun scoreboard(league: EspnLeague, date: LocalDate) = ScoreboardResult(emptyList())
            },
            settings = MutableStateFlow(ScoreSettings(mode = ScoresMode.OFF)), scope = backgroundScope,
            now = { now + testScheduler.currentTime }, zone = { ZoneOffset.UTC }, jitter = { 0L },
            espnStarts = SportsLiveEspnStarts()
        )
        val claimed = mockk<ClaimedCatalog>(relaxed = true)
        every { claimed.key } returns CATALOG
        val repo = mockk<SportsLiveRepository>(relaxed = true)
        every { repo.latest } returns latest
        every { repo.claimedCatalogs } returns flowOf(listOf(claimed))
        every { repo.endedKeys } returns MutableStateFlow(emptySet())
        every { repo.followedTeams } returns flowOf(emptyList())
        val profiles = mockk<ProfileManager>()
        every { profiles.activeProfileId } returns MutableStateFlow(1)
        val resolver = mockk<SportsLiveZapResolver>()
        coEvery { resolver.resolve(any()) } returns null
        return SportsLiveZapViewModel(
            SavedStateHandle(mapOf("contentId" to playing.id)), resolver, mockk<DirectDebridResolver>(relaxed = true),
            profiles, repo, scores, mainDispatcherRule.dispatcher,
            okOnLive = flowOf(okOnLive),
            guideStyleSetting = flowOf(if (guide) SportsLiveGuideStyle.TABLE_SMOOTH else SportsLiveGuideStyle.PANEL),
            captureReport = captureReport,
            uptimeMs = uptimeMs,
            heldKeys = heldKeys
        )
    }

    private fun item(id: String, startMs: Long?) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = "Team $id vs Other $id", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "addon", addonName = "Sports", addonBaseUrl = "https://example.invalid", catalogKey = CATALOG,
        catalogName = "Live", kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse("Team $id vs Other $id")
    )

    private companion object {
        const val HOUR = 3_600_000L
        const val CATALOG = "addon:tv:live"
    }
}
