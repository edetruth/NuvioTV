package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M3-C (#262 #333): the screen's state, where focus goes first and after the player, and the timer. Compose cannot run on the
 * JVM, so these are the pure decisions; real focus is proved on the TV.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchdayFocusTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val live = GameStatus.Live(event)
    private val probably = GameStatus.ProbablyLive(NOW)
    private val soon = GameStatus.StartingSoon(NOW + HOUR, 1 to 0)
    private val stamp = SpoilerStamp(ScoresMode.SHOW, myTeams = false, myTeamsResults = false)

    private fun item(name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = NOW - HOUR, sport = "Basketball", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun k(name: String) = item(name).streamKey

    private fun game(name: String, status: GameStatus): MatchdayGame {
        val row = ScoreboardRow(
            item = item(name), group = ScoreboardGroup.LIVE, chip = null, art = null,
            firstFollowed = false, secondFollowed = false, probablyEnded = false, status = status
        )
        return MatchdayGame(row, matchdayTierOf(row))
    }

    private fun layout(vararg games: Pair<String, GameStatus>, on: MatchdayLayout? = null, epoch: Int = 0) =
        matchdayLayoutOf(on, games.map { (name, status) -> game(name, status) }.filter { it.tier != MatchdayTier.OUT }, epoch, stamp)

    private val ready = MatchdayHub.Ready(emptyList())

    private fun stateOf(layout: MatchdayLayout?, hub: MatchdayHub = ready, unreachable: Boolean = false, slow: Boolean = false) =
        matchdayScreenStateOf(hub, layout, unreachable, slow)

    private fun focus(
        state: MatchdayScreenState,
        layout: MatchdayLayout?,
        memory: MatchdayFocusMemory = MatchdayFocusMemory(),
        keyPressed: Boolean = false,
        settled: Boolean = false,
        backFromGuide: Boolean = false
    ) = matchdayFocusOf(state, layout, memory, keyPressed, settled, backFromGuide)

    // ---- the state

    @Test
    fun `every state is told apart`() {
        val withStage = layout("A" to live, "S" to soon)
        assertEquals(MatchdayScreenState.NO_ADDONS, stateOf(null, hub = MatchdayHub.NoAddons))
        assertEquals(MatchdayScreenState.LOADING, stateOf(null, hub = MatchdayHub.Loading))
        assertEquals(MatchdayScreenState.LOADING_SLOW, stateOf(null, hub = MatchdayHub.Loading, slow = true))
        assertEquals(MatchdayScreenState.UNREACHABLE, stateOf(layout(), unreachable = true))
        assertEquals(MatchdayScreenState.NOTHING_AT_ALL, stateOf(layout()))
        assertEquals(MatchdayScreenState.NOTHING_LIVE, stateOf(layout("S" to soon)))
        assertEquals(MatchdayScreenState.GAMES, stateOf(withStage))
    }

    @Test
    fun `a game that went live on a held Starting soon shelf is never nothing live`() {
        // #997: the layout is held, so the game keeps its SOON shelf; the screen follows the game's own tier.
        for (now in listOf(live, probably)) {
            val held = layout("S" to now, on = layout("S" to soon))
            assertEquals(MatchdayTier.SOON, held.shelves.single().tier)
            assertEquals(1, held.games.count { it.tier != MatchdayTier.SOON })
            assertEquals(MatchdayScreenState.GAMES, stateOf(held))
        }
        // Still only starting soon: unchanged.
        assertEquals(MatchdayScreenState.NOTHING_LIVE, stateOf(layout("S" to soon, on = layout("S" to soon))))
    }

    @Test
    fun `no followed teams is the same screen, with no empty shelf`() {
        // #333: a profile that follows nobody sees the games, never an empty Your Teams row or a gate.
        val shown = layout("A" to live, "P" to probably, "S" to soon)
        assertEquals(MatchdayScreenState.GAMES, stateOf(shown))
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE, MatchdayTier.SOON), shown.shelves.map { it.tier })
    }

    @Test
    fun `Scores off never says nothing is live over games that may be`() {
        // Nothing confirmed, so no stage: the games sit under Probably live and the screen does not claim otherwise.
        val off = layout("P" to probably, "Q" to GameStatus.Live(null))
        assertNull(off.stage)
        assertEquals(MatchdayScreenState.GAMES, stateOf(off))
    }

    @Test
    fun `ended or called off cards on screen are not nothing at all`() {
        val shown = layout("A" to live)
        val over = layout("A" to GameStatus.Final(event), on = shown)
        assertEquals(MatchdayScreenState.GAMES, stateOf(over))
    }

    // ---- first focus

    @Test
    fun `first focus - the stage, else the first card`() {
        val withStage = layout("S" to soon, "A" to live, "B" to live)
        assertEquals(MatchdayFocus.Card(k("A")), focus(MatchdayScreenState.GAMES, withStage))
        val noStage = layout("P" to probably, "S" to soon)
        assertEquals(MatchdayFocus.Card(k("P")), focus(MatchdayScreenState.GAMES, noStage))
        assertEquals(MatchdayFocus.Card(k("S")), focus(MatchdayScreenState.NOTHING_LIVE, layout("S" to soon, "T" to soon)))
    }

    @Test
    fun `no state starts with nowhere to put focus (327)`() {
        val withGames = layout("A" to live, "P" to probably, "S" to soon)
        for (state in MatchdayScreenState.entries) {
            val target = focus(state, withGames.takeIf { state == MatchdayScreenState.GAMES || state == MatchdayScreenState.NOTHING_LIVE })
            assertTrue("$state starts with focus on nothing", target != MatchdayFocus.None)
        }
    }

    @Test
    fun `first focus - loading rests on Full guide, the state cards on their button`() {
        assertEquals(MatchdayFocus.FullGuide, focus(MatchdayScreenState.LOADING, null))
        assertEquals(MatchdayFocus.FullGuide, focus(MatchdayScreenState.LOADING_SLOW, null))
        for (state in listOf(MatchdayScreenState.NO_ADDONS, MatchdayScreenState.UNREACHABLE, MatchdayScreenState.NOTHING_AT_ALL)) {
            assertEquals("$state", MatchdayFocus.StateButton, focus(state, null))
        }
    }

    @Test
    fun `a card takes over from loading only while nothing was pressed or placed`() {
        val arrived = layout("A" to live)
        assertEquals(MatchdayFocus.Card(k("A")), focus(MatchdayScreenState.GAMES, arrived))
        assertEquals(MatchdayFocus.None, focus(MatchdayScreenState.GAMES, arrived, keyPressed = true))
        assertEquals(MatchdayFocus.None, focus(MatchdayScreenState.LOADING, null, keyPressed = true))
    }

    @Test
    fun `no move after a key press or once focus was placed`() {
        val shown = layout("A" to live, "B" to live)
        val memory = MatchdayFocusMemory().also { it.restedOn(k("B"), shown) }
        for (state in MatchdayScreenState.entries) {
            assertEquals("$state key", MatchdayFocus.None, focus(state, shown, memory, keyPressed = true))
            assertEquals("$state settled", MatchdayFocus.None, focus(state, shown, memory, settled = true))
            assertEquals("$state guide", MatchdayFocus.None, focus(state, shown, memory, keyPressed = true, backFromGuide = true))
        }
    }

    @Test
    fun `Back from Full guide rests on its button in every state`() {
        val shown = layout("A" to live)
        for (state in MatchdayScreenState.entries) {
            assertEquals("$state", MatchdayFocus.FullGuide, focus(state, shown, backFromGuide = true))
        }
    }

    // ---- back from the player

    @Test
    fun `return to the saved card`() {
        val before = layout("A" to live, "B" to live, "C" to live, "S" to soon)
        val memory = MatchdayFocusMemory().also { it.restedOn(k("S"), before) }
        // A fresh layout (a new visit) of the same games: the card left for the player is the one focused.
        assertEquals(MatchdayFocus.Card(k("S")), focus(MatchdayScreenState.GAMES, layout("A" to live, "B" to live, "C" to live, "S" to soon), memory))
    }

    @Test
    fun `the saved card is gone, so the nearest one after it`() {
        val before = layout("A" to live, "B" to live, "C" to live, "D" to live)
        val memory = MatchdayFocusMemory().also { it.restedOn(k("B"), before) }
        val later = layout("A" to live, "C" to live, "D" to live)
        assertEquals(MatchdayFocus.Card(k("C")), focus(MatchdayScreenState.GAMES, later, memory))
        // None after it: the one before.
        val last = MatchdayFocusMemory().also { it.restedOn(k("D"), before) }
        assertEquals(MatchdayFocus.Card(k("C")), focus(MatchdayScreenState.GAMES, layout("A" to live, "C" to live), last))
    }

    @Test
    fun `the saved card is gone with nothing near it, so the first card`() {
        val memory = MatchdayFocusMemory().also { it.restedOn(k("X"), layout("X" to live)) }
        assertEquals(MatchdayFocus.Card(k("A")), focus(MatchdayScreenState.GAMES, layout("A" to live, "S" to soon), memory))
    }

    @Test
    fun `the saved card waits for the board when Back came after a long absence`() {
        // Over 90 s the old board is refused: Loading first. Nothing is focused until games exist, and then the saved card is.
        val memory = MatchdayFocusMemory().also { it.restedOn(k("B"), layout("A" to live, "B" to live)) }
        assertEquals(MatchdayFocus.FullGuide, focus(MatchdayScreenState.LOADING, null, memory))
        assertEquals(MatchdayFocus.Card(k("B")), focus(MatchdayScreenState.GAMES, layout("A" to live, "B" to live), memory))
    }

    @Test
    fun `an empty layout has no card to focus`() {
        val memory = MatchdayFocusMemory().also { it.restedOn(k("B"), layout("B" to live)) }
        assertEquals(MatchdayFocus.None, focus(MatchdayScreenState.GAMES, layout(), memory))
    }

    // ---- places

    @Test
    fun `a card is found on the stage or in its shelf`() {
        val shown = layout("A" to live, "B" to live, "P" to probably, "S" to soon)
        assertEquals(MatchdayPlace.Stage, shown.placeOf(k("A")))
        assertEquals(MatchdayPlace.InShelf(0, 0), shown.placeOf(k("B")))
        assertEquals(MatchdayPlace.InShelf(1, 0), shown.placeOf(k("P")))
        assertEquals(MatchdayPlace.InShelf(2, 0), shown.placeOf(k("S")))
        assertNull(shown.placeOf(k("Z")))
    }

    @Test
    fun `shelf items follow the stage and the nothing-live line`() {
        val withStage = layout("A" to live, "B" to live, "S" to soon)
        assertEquals(1, withStage.shelfItemIndex(0, nothingLive = false))
        assertEquals(2, withStage.shelfItemIndex(1, nothingLive = false))
        val noStage = layout("S" to soon, "T" to soon)
        assertEquals(1, noStage.shelfItemIndex(0, nothingLive = true))
        assertEquals(0, layout("P" to probably).shelfItemIndex(0, nothingLive = false))
    }

    // ---- the one timer

    @Test
    fun `loading becomes slow after 10 s and the timer then ends`() = runTest {
        val seen = mutableListOf<Boolean>()
        val job = launch { matchdayWatchSlowLoading(true) { slow -> seen += slow } }
        advanceTimeBy(MATCHDAY_SLOW_LOADING_MS - 1)
        assertEquals(listOf(false), seen)
        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(listOf(false, true), seen)
        assertEquals(true, job.isCompleted)
    }

    @Test
    fun `a screen that is not loading starts no timer`() = runTest {
        val seen = mutableListOf<Boolean>()
        matchdayWatchSlowLoading(false) { slow -> seen += slow }
        assertEquals(listOf(false), seen)
    }

    // ---- #998 F2, F7 and #1002: focus after "N new", another profile

    @Test
    fun `after N new focus goes to the stage else the first card even after a key press`() {
        val withStage = layout("A" to live, "B" to probably, "S" to soon)
        val memory = MatchdayFocusMemory().also { it.restedOn(k("S"), withStage) }
        assertEquals(
            MatchdayFocus.Card(k("A")),
            matchdayFocusOf(MatchdayScreenState.GAMES, withStage, memory, keyPressed = true, settled = true, backFromGuide = false, refocus = true)
        )
        val noStage = layout("B" to probably, "S" to soon)
        assertEquals(
            MatchdayFocus.Card(k("B")),
            matchdayFocusOf(MatchdayScreenState.GAMES, noStage, memory, keyPressed = true, settled = true, backFromGuide = false, refocus = true)
        )
    }

    @Test
    fun `a redo of focus waits while loading and without games`() {
        for (state in listOf(MatchdayScreenState.LOADING, MatchdayScreenState.LOADING_SLOW)) {
            assertEquals(MatchdayFocus.None, matchdayFocusOf(state, null, MatchdayFocusMemory(), true, true, false, refocus = true))
        }
        assertEquals(
            MatchdayFocus.None,
            matchdayFocusOf(MatchdayScreenState.GAMES, null, MatchdayFocusMemory(), true, true, false, refocus = true)
        )
    }

    // ---- #1012: Try again on a state card, and when a redo of focus ends

    @Test
    fun `matchdayFocusOf UNREACHABLE refocus gives StateButton`() {
        val empty = layout()
        for (state in listOf(MatchdayScreenState.UNREACHABLE, MatchdayScreenState.NO_ADDONS, MatchdayScreenState.NOTHING_AT_ALL)) {
            assertEquals("$state", MatchdayFocus.StateButton, matchdayFocusOf(state, empty, MatchdayFocusMemory(), true, true, false, refocus = true))
            assertEquals("$state", MatchdayFocus.StateButton, matchdayFocusOf(state, null, MatchdayFocusMemory(), true, true, false, refocus = true))
        }
    }

    @Test
    fun `a redo of focus ends on the first reflow or at once for Try again from loading`() {
        // N new at epoch 3 with 0 presses: nothing yet, then a later board or an applied press ends it.
        val at = MatchdayReflow(epoch = 3, applied = 0)
        assertEquals(false, matchdayRefocusDone(at, MatchdayReflow(3, 0)))
        assertEquals(true, matchdayRefocusDone(at, MatchdayReflow(4, 0)))
        assertEquals(true, matchdayRefocusDone(at, MatchdayReflow(3, 1)))
        // Try again from slow loading: the epoch never moves, so the first card to take focus ends it (no 3 s yank).
        assertEquals(true, matchdayRefocusDone(null, MatchdayReflow(0, 0)))
    }

    @Test
    fun `another profile forgets the card left and an unknown one changes nothing`() {
        val shown = layout("A" to live, "B" to probably)
        val memory = MatchdayFocusMemory().also { it.forProfile(1); it.restedOn(k("B"), shown) }
        memory.forProfile(null)
        memory.forProfile(1)
        assertEquals(k("B"), memory.key)
        memory.forProfile(2)
        assertNull(memory.key)
        assertEquals(emptyList<String>(), memory.order)
        assertEquals(MatchdayFocus.Card(k("A")), focus(MatchdayScreenState.GAMES, shown, memory))
    }

    // ---- #1011 #1102 (M10a): Back inside the full guide undoes its own sub-view first, then leaves

    @Test
    fun `Back closes the guide's own sub-view first and then leaves the guide`() {
        // More live on Live now, a channel browse on Channels, a narrowed Results list: each is closed by its own Back first.
        assertEquals(false, matchdayGuideBackLeaves(SportsLiveTab.LIVE_NOW, moreLiveOpen = true, channelBrowseOpen = false, resultsNarrowed = false))
        assertEquals(false, matchdayGuideBackLeaves(SportsLiveTab.CHANNELS, moreLiveOpen = false, channelBrowseOpen = true, resultsNarrowed = false))
        assertEquals(false, matchdayGuideBackLeaves(SportsLiveTab.RESULTS, moreLiveOpen = false, channelBrowseOpen = false, resultsNarrowed = true))
        // Closed: the next Back leaves.
        for (tab in SportsLiveTab.values()) {
            assertEquals("$tab", true, matchdayGuideBackLeaves(tab, moreLiveOpen = false, channelBrowseOpen = false, resultsNarrowed = false))
        }
    }

    @Test
    fun `Back on the Upcoming day bar stays in the guide`() {
        // #1152: focus moves back to the list first; the next Back leaves. Other tabs ignore a stale day bar flag.
        assertEquals(false, matchdayGuideBackLeaves(SportsLiveTab.UPCOMING, false, false, false, dayBarHasFocus = true))
        assertEquals(true, matchdayGuideBackLeaves(SportsLiveTab.UPCOMING, false, false, false, dayBarHasFocus = false))
        for (tab in SportsLiveTab.values().filter { it != SportsLiveTab.UPCOMING }) {
            assertEquals("$tab", true, matchdayGuideBackLeaves(tab, false, false, false, dayBarHasFocus = true))
        }
    }

    @Test
    fun `a sub-view flag left set on another tab does not hold Back in the guide`() {
        // #1102: the flag is state of a tab that is not shown, there is no view to close: Back leaves.
        assertEquals(true, matchdayGuideBackLeaves(SportsLiveTab.UPCOMING, moreLiveOpen = true, channelBrowseOpen = true, resultsNarrowed = true))
        assertEquals(true, matchdayGuideBackLeaves(SportsLiveTab.REPLAYS, moreLiveOpen = true, channelBrowseOpen = true, resultsNarrowed = true))
        assertEquals(true, matchdayGuideBackLeaves(SportsLiveTab.LIVE_NOW, moreLiveOpen = false, channelBrowseOpen = true, resultsNarrowed = true))
        assertEquals(true, matchdayGuideBackLeaves(SportsLiveTab.CHANNELS, moreLiveOpen = true, channelBrowseOpen = false, resultsNarrowed = true))
    }

    @Test
    fun `every screen state has a first focus on a button or a card`() {
        val games = layout("a" to live)
        val none = layout()
        for (state in listOf(MatchdayScreenState.NO_ADDONS, MatchdayScreenState.UNREACHABLE, MatchdayScreenState.NOTHING_AT_ALL)) {
            assertEquals("$state", MatchdayFocus.StateButton, matchdayFocusOf(state, none, MatchdayFocusMemory(), false, false, false))
        }
        for (state in listOf(MatchdayScreenState.LOADING, MatchdayScreenState.LOADING_SLOW)) {
            assertEquals("$state", MatchdayFocus.FullGuide, matchdayFocusOf(state, null, MatchdayFocusMemory(), false, false, false))
        }
        for (state in listOf(MatchdayScreenState.GAMES, MatchdayScreenState.NOTHING_LIVE)) {
            assertEquals("$state", MatchdayFocus.Card(k("a")), matchdayFocusOf(state, games, MatchdayFocusMemory(), false, false, false))
        }
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val HOUR = 3_600_000L
    }
}
