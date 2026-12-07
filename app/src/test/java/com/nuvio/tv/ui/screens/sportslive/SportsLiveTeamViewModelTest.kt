package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.PlayerCardTarget
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.TeamFixtures
import com.nuvio.tv.core.sportslive.scores.TeamPageData
import com.nuvio.tv.core.sportslive.scores.TeamPageLoad
import com.nuvio.tv.core.sportslive.scores.TeamPages
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveTeamViewModelTest {
    @Test
    fun `a failed held-final re-check shows the finals and ends the loop instead of crashing (649 L2)`() = runTest {
        val published = mutableListOf<Set<String>>()
        val event = game
        releaseHeldFinals(
            first = mapOf(event.eventId to 1_000L),
            events = listOf(event),
            heldFinals = { error("settings read failed") },
            now = { testScheduler.currentTime },
            publish = { published += it }
        )
        assertEquals(listOf(emptySet<String>()), published)
    }

    @Test
    fun `a failed held-final re-check releases only the finals due by then, a later one stays held (649 B2)`() = runTest {
        val published = mutableListOf<Set<String>>()
        val early = game.copy(eventId = "early")
        val later = game.copy(eventId = "later")
        releaseHeldFinals(
            first = mapOf("early" to 5_000L, "later" to 50_000L),
            events = listOf(early, later),
            heldFinals = { error("settings read failed") },
            now = { testScheduler.currentTime },
            publish = { published += it }
        )
        // At 5 s only the early final is due; the later one keeps its own time, then the loop ends.
        assertEquals(listOf(setOf("later"), emptySet<String>()), published)
        assertEquals(50_000L, testScheduler.currentTime)
    }

    @Test
    fun `a cancelled first held-final read stays a cancel, never read as none held (654)`() = runTest {
        val thrown = runCatching {
            heldFinalsOrNone({ throw kotlinx.coroutines.CancellationException("left") }, emptyList())
        }.exceptionOrNull()
        assertTrue(thrown is kotlinx.coroutines.CancellationException)
    }

    @Test
    fun `a failed first held-final read loads the Team page instead of crashing (649 B3)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        val vm = SportsLiveTeamViewModel(
            request = SportsLiveTeamRequest(sixers),
            loadTeam = { _: EspnLeague, _: String -> TeamPageLoad.Loaded(page) },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            items = items,
            now = { TeamFixtures.NOW },
            heldFinals = { error("settings read failed") }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
    }


    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    // Pacers @ 76ers (2026-11-15): the 76ers' page, opened from that game.
    private val game = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
    private val sixers = TeamPages.refOf(game, ScoreSide.HOME)!!

    private val schedule = TeamPages.snapshots(TeamFixtures.schedule(TeamFixtures.NBA_SCHEDULE).events!!, EspnLeagueMap.NBA)
    private val page = TeamPageData(
        header = TeamPages.header(TeamFixtures.team(TeamFixtures.NBA_TEAM), null)!!,
        recent = TeamPages.recent(schedule),
        upcoming = TeamPages.upcoming(schedule, TeamFixtures.NOW),
        leaders = emptyList()
    )

    private val settings = MutableStateFlow(ScoreSettings())
    private val followed = MutableStateFlow<List<FollowedTeam>>(emptyList())
    private val items = MutableStateFlow<List<SportsLiveItem>>(emptyList())
    private val requests = mutableListOf<String>()

    private fun TestScope.viewModel(
        request: SportsLiveTeamRequest? = SportsLiveTeamRequest(sixers),
        protection: kotlinx.coroutines.flow.Flow<SpoilerProtection> = kotlinx.coroutines.flow.flowOf(SpoilerProtection()),
        inPlay: kotlinx.coroutines.flow.Flow<Set<String>> = kotlinx.coroutines.flow.flowOf(emptySet())
    ) = SportsLiveTeamViewModel(
        request = request,
        loadTeam = { league: EspnLeague, id: String ->
            requests += "${league.path}/$id"
            TeamPageLoad.Loaded(page)
        },
        settings = settings,
        followedTeams = followed,
        follow = { team -> followed.update { it + team } },
        unfollow = { team -> followed.update { list -> list.filterNot { it == team } } },
        items = items,
        now = { TeamFixtures.NOW },
        protection = protection,
        inPlay = inPlay
    ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    @Test
    fun `Scores Off - nothing is requested until Reveal, then everything shows`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val vm = viewModel()
        vm.setVisible(true)
        advanceTimeBy(60_000); runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(GameLoadStatus.WAITING_REVEAL, vm.uiState.value.status)
        assertFalse(vm.uiState.value.showsRecord)
        assertFalse(vm.uiState.value.showsResults)

        vm.reveal()
        runCurrent()
        assertEquals(listOf("basketball/nba/${sixers.teamId}"), requests)
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
        assertTrue(vm.uiState.value.showsRecord)
        assertTrue(vm.uiState.value.showsResults)
    }

    @Test
    fun `Hide until focused - record and standing show, the last results wait for Reveal`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        assertEquals(1, requests.size)
        assertTrue(vm.uiState.value.showsRecord)
        assertFalse(vm.uiState.value.showsResults)
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsResults)
        // Reveal does not load again.
        assertEquals(1, requests.size)
    }

    @Test
    fun `a final the score delay still holds shows no result and no record line until the lists serve it (#361)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        val held = page.recent.first()
        val inPlay = MutableStateFlow(setOf(held.eventId))
        val vm = viewModel(inPlay = inPlay)
        vm.setVisible(true)
        runCurrent()
        assertFalse(vm.uiState.value.showsResult(held, emptySet()))
        assertTrue(vm.uiState.value.showsResult(page.recent.last(), emptySet()))
        assertTrue(vm.uiState.value.hasProtectedResult)
        assertFalse(vm.uiState.value.showsRecordLine)

        // The delay passes: the lists serve the final, the row and the line show.
        inPlay.value = emptySet()
        runCurrent()
        assertTrue(vm.uiState.value.showsResult(held, emptySet()))
        assertTrue(vm.uiState.value.showsRecordLine)
    }

    @Test
    fun `a final the score delay holds stays hidden once no list tracks it, until it is due, as on Results (361 C3)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        val held = page.recent.first()
        val asked = mutableListOf<List<String>>()
        // Live now no longer tracks the game: the lists serve nothing for it.
        val vm = SportsLiveTeamViewModel(
            request = SportsLiveTeamRequest(sixers),
            loadTeam = { _: EspnLeague, _: String -> TeamPageLoad.Loaded(page) },
            settings = settings,
            followedTeams = followed,
            follow = {},
            unfollow = {},
            items = items,
            now = { TeamFixtures.NOW },
            heldFinals = { events ->
                asked += events.map { it.eventId }
                if (testScheduler.currentTime < 60_000L) mapOf(held.eventId to TeamFixtures.NOW + 60_000L) else emptyMap()
            }
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertEquals(page.recent.map { it.eventId }, asked.first())
        assertFalse(vm.uiState.value.showsResult(held, emptySet()))
        assertTrue(vm.uiState.value.showsResult(page.recent.last(), emptySet()))
        assertFalse(vm.uiState.value.showsRecordLine)
        // Due: the row and the line show.
        advanceTimeBy(60_001L); runCurrent()
        assertTrue(vm.uiState.value.showsResult(held, emptySet()))
        assertTrue(vm.uiState.value.showsRecordLine)
    }

    @Test
    fun `Reveal shows a last result the score delay still holds (646)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val held = page.recent.first()
        val vm = viewModel(inPlay = MutableStateFlow(setOf(held.eventId)))
        vm.setVisible(true)
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsResult(held, emptySet()))
        assertTrue(vm.uiState.value.showsRecordLine)
    }

    @Test
    fun `a focus dwell on a held row reveals nothing when the delay ends (#361)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val held = page.recent.first()
        val inPlay = MutableStateFlow(setOf(held.eventId))
        val vm = viewModel(inPlay = inPlay)
        vm.setVisible(true)
        runCurrent()
        vm.onRecentFocus(held.eventId)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        inPlay.value = emptySet()
        runCurrent()
        assertFalse(vm.uiState.value.showsResult(held, vm.recentRevealed.value))
    }

    @Test
    fun `it loads only while on screen, once per open`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel()
        runCurrent()
        assertTrue(requests.isEmpty())
        vm.setVisible(true); runCurrent()
        vm.setVisible(false); runCurrent()
        vm.setVisible(true); runCurrent()
        assertEquals(1, requests.size)
        assertEquals(page, vm.uiState.value.data)
    }

    @Test
    fun `no request - no page`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(request = null)
        vm.setVisible(true); runCurrent()
        assertNull(vm.uiState.value.team)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `Follow stores the team with ESPN's id and league, and Following unfollows it`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel()
        vm.toggleFollow(); runCurrent()
        val team = followed.value.single()
        assertEquals("Philadelphia 76ers", team.name)
        assertEquals(sixers.teamId, team.espnId)
        assertEquals("basketball/nba", team.league)
        assertTrue(vm.uiState.value.followed)

        vm.toggleFollow(); runCurrent()
        assertTrue(followed.value.isEmpty())
        assertFalse(vm.uiState.value.followed)
    }

    @Test
    fun `the Replay pill shows only on a strict replay match`() = runTest(mainDispatcherRule.dispatcher) {
        val strict = TeamFixtures.replay("Indiana Pacers vs Philadelphia 76ers", "2026-11-15T18:30:00Z")
        val loose = TeamFixtures.replay("Pacers vs Sixers highlights", "2026-11-13T00:30:00Z")
        items.value = listOf(strict, loose)
        val vm = viewModel()
        vm.setVisible(true); runCurrent()
        assertEquals(mapOf("401909985" to strict), vm.uiState.value.replays)
    }

    // Tonight's game at Orlando (2026-11-19 00:00Z), as an addon lists it.
    private val orlandoCard = TeamFixtures.replay("Philadelphia 76ers vs Orlando Magic", "2026-11-19T00:00:00Z", kind = SportsLiveKind.EVENTS)

    @Test
    fun `an upcoming game with a strictly matched card offers Remind me, and following the team reminds it automatically`() = runTest(mainDispatcherRule.dispatcher) {
        items.value = listOf(orlandoCard)
        val vm = viewModel()
        vm.setVisible(true); runCurrent()
        val card = vm.uiState.value.cards["401910010"]!!
        assertEquals(orlandoCard.streamKey, card.streamKey)
        assertEquals(UpcomingAction.REMIND, upcomingAction(page.upcoming.first(), card, TeamFixtures.NOW))
        assertTrue(GameReminders.canRemind(card, TeamFixtures.NOW))
        val reminders = RemindersState(remindMyTeams = true)
        assertFalse(reminders.isReminded(card))
        // A reminder set by hand is found again on the page's card.
        assertTrue(GameReminders.toggle(reminders, card, TeamFixtures.NOW).isReminded(card))

        vm.toggleFollow(); runCurrent()
        val followedCard = vm.uiState.value.cards.getValue("401910010")
        assertTrue(followedCard.followed)
        assertTrue(reminders.isReminded(followedCard))
        assertFalse(reminders.copy(remindMyTeams = false).isReminded(followedCard))
    }

    @Test
    fun `a live game with a card is watched - one without a card opens its Game page`() {
        val tonight = page.upcoming.first().copy(state = ScoreState.IN)
        val live = orlandoCard.copy(isLive = true)
        assertEquals(UpcomingAction.WATCH, upcomingAction(tonight, live, TeamFixtures.NOW))
        assertEquals(UpcomingAction.GAME_PAGE, upcomingAction(tonight, null, TeamFixtures.NOW))
    }

    @Test
    fun `a card naming only one of the teams is never the game's card`() {
        val wrong = TeamFixtures.replay("Philadelphia 76ers vs Boston Celtics", "2026-11-19T00:00:00Z", kind = SportsLiveKind.EVENTS)
        assertTrue(teamPageCards(page.upcoming, listOf(wrong), followed = false, nowMs = TeamFixtures.NOW).isEmpty())
    }

    // --- G5, G6: a protected last result is not given away by the header or a Player card ---

    private fun pageWithLatestSaved(mode: ScoresMode, revealed: Boolean = false): SportsLiveTeamUiState {
        val latest = page.recent.first()
        val saved = ProtectedGame(latest.eventId, home = null, away = null, startMs = latest.startMs, savedAtMs = TeamFixtures.NOW)
        return SportsLiveTeamUiState(
            team = sixers, data = page, status = GameLoadStatus.READY, mode = mode, revealed = revealed,
            protection = SpoilerProtection(games = listOf(saved), nowMs = TeamFixtures.NOW)
        )
    }

    @Test
    fun `the header record and streak hide while a last result is protected, whatever the mode or Reveal`() {
        assertTrue(page.header.streak != null || page.header.record != null)
        val open = SportsLiveTeamUiState(team = sixers, data = page, status = GameLoadStatus.READY, mode = ScoresMode.SHOW)
        assertFalse(open.hasProtectedResult)
        assertTrue(open.showsRecordLine)

        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            for (revealed in listOf(false, true)) {
                val state = pageWithLatestSaved(mode, revealed)
                assertTrue(state.hasProtectedResult)
                assertFalse("$mode revealed=$revealed", state.showsRecordLine)
            }
        }
        // Upcoming games and leaders are not results: they still show.
        assertTrue(pageWithLatestSaved(ScoresMode.SHOW).showsRecord)
    }

    @Test
    fun `a Player card opened from a Team page with a protected result is spoiler-safe and not revealed`() {
        val target = PlayerCardTarget(EspnLeagueMap.NBA, "3059318", "J. Embiid", sixers.name)

        val protectedRequest = teamPlayerCardRequest(target, pageWithLatestSaved(ScoresMode.SHOW, revealed = true))
        assertTrue(protectedRequest.spoilerSafe)
        assertFalse(protectedRequest.revealed)
        // The card then keeps its last games behind Reveal even under Scores Show.
        val card = SportsLivePlayerCardUiState(target = target, mode = ScoresMode.SHOW, spoilerSafe = protectedRequest.spoilerSafe, revealed = protectedRequest.revealed)
        assertFalse(card.showsGame(focused = true))
        assertTrue(card.showsReveal)

        // Nothing protected: the card inherits the page's shown results (BUG19).
        val open = SportsLiveTeamUiState(team = sixers, data = page, status = GameLoadStatus.READY, mode = ScoresMode.SHOW)
        assertEquals(SportsLivePlayerCardRequest(target, spoilerSafe = false, revealed = true), teamPlayerCardRequest(target, open))
    }

    @Test
    fun `the next game opened from a Team page with a protected result hides both records (914)`() {
        val next = page.upcoming.first()
        val request = teamGameRequest(next, pageWithLatestSaved(ScoresMode.SHOW), card = null, revealed = false)
        assertTrue(request.spoilerSafe)
        assertFalse(SportsLiveGameUiState(event = next, spoilerSafe = request.spoilerSafe).showsUpcomingRecords)
    }

    @Test
    fun `with nothing protected the next game is not spoiler-safe, a finished game never becomes so (914)`() {
        val open = SportsLiveTeamUiState(team = sixers, data = page, status = GameLoadStatus.READY, mode = ScoresMode.SHOW)
        val next = page.upcoming.first()
        assertFalse(teamGameRequest(next, open, card = null, revealed = false).spoilerSafe)
        assertTrue(SportsLiveGameUiState(event = next, spoilerSafe = false).showsUpcomingRecords)
        // A finished game keeps the page's own flag, protected result or not.
        val finished = page.recent.last()
        assertFalse(teamGameRequest(finished, open, card = null, revealed = true).spoilerSafe)
        assertFalse(teamGameRequest(finished, pageWithLatestSaved(ScoresMode.SHOW), card = null, revealed = false).spoilerSafe)
    }

    @Test
    fun `a Team page from a Replays card menu is spoiler-safe, from Live now as before`() {
        assertEquals(SportsLiveTeamRequest(sixers, spoilerSafe = true), sportsLiveCardTeamRequest(sixers, SportsLiveTab.REPLAYS))
        assertEquals(SportsLiveTeamRequest(sixers, spoilerSafe = false), sportsLiveCardTeamRequest(sixers, SportsLiveTab.LIVE_NOW))
    }

    @Test
    fun `a failed Team load offers Try again that loads it afresh (#97)`() = runTest(mainDispatcherRule.dispatcher) {
        var answer: TeamPageLoad = TeamPageLoad.Failed
        val vm = SportsLiveTeamViewModel(
            request = SportsLiveTeamRequest(sixers),
            loadTeam = { league: EspnLeague, id: String ->
                requests += "${league.path}/$id"
                answer
            },
            settings = settings,
            followedTeams = followed,
            follow = { team -> followed.update { it + team } },
            unfollow = { team -> followed.update { list -> list.filterNot { it == team } } },
            items = items,
            now = { TeamFixtures.NOW }
        ).also { backgroundScope.launch { it.uiState.collect {} } }
        vm.setVisible(true)
        runCurrent()
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)

        vm.retry()
        runCurrent()
        assertEquals(2, requests.size)
        assertEquals(GameLoadStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)

        answer = TeamPageLoad.Loaded(page)
        vm.retry()
        runCurrent()
        assertEquals(3, requests.size)
        assertEquals(GameLoadStatus.READY, vm.uiState.value.status)
    }

    @Test
    fun `Hide until I reveal - passing through the Last 5 rows reveals none, only a row held for the dwell after a key press (538)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val recent = vm.uiState.value.data!!.recent
        assertEquals(TeamPages.RECENT, recent.size)
        fun shown() = recent.filter { vm.uiState.value.showsResult(it, vm.recentRevealed.value) }.map { it.eventId }
        // The screen's Results key-press guard: a row focused before any key press in the list never starts the dwell.
        val guard = ResultsRevealGuard()
        fun focusRow(id: String) = vm.onRecentFocus(guard.focusTarget(id))

        // The page opens (or focus comes back) on an older game: held there well past the dwell, nothing shows.
        focusRow(recent.first().eventId)
        advanceTimeBy(5 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(shown().isEmpty())

        // Down through all five rows, each held just under the dwell: each press cancels the last row's dwell.
        for (event in recent) {
            guard.onKey()
            focusRow(event.eventId)
            advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS - 1); runCurrent()
            assertTrue("after ${event.eventId}", shown().isEmpty())
        }
        // The last row stays focused to the full dwell: its score alone shows.
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(recent.last().eventId), shown())

        // A key press during the dwell (Up to the row above) cancels it; leaving the list stops any dwell, for good.
        guard.onKey()
        focusRow(recent[recent.size - 2].eventId)
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS / 2); runCurrent()
        guard.onKey()
        focusRow(recent[recent.size - 3].eventId)
        guard.onLeave()
        vm.onRecentFocus(null)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(listOf(recent.last().eventId), shown())
        // OK opens the Game page revealed exactly as the row shows.
        assertFalse(vm.uiState.value.showsResult(recent.first(), vm.recentRevealed.value))
    }

    @Test
    fun `Hide until I reveal - the page going off screen stops a pending Last 5 dwell (538)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val row = vm.uiState.value.data!!.recent.first()
        vm.onRecentFocus(row.eventId)
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS / 2); runCurrent()
        vm.setVisible(false)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        assertFalse(vm.uiState.value.showsResult(row, vm.recentRevealed.value))
    }

    @Test
    fun `Last 5 dwell - Show shows every row with no focus, a protected row never shows (538)`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val recent = vm.uiState.value.data!!.recent
        assertTrue(recent.all { vm.uiState.value.showsResult(it, emptySet()) })
        // A protected game (Watch later, #151): never, even after a full dwell.
        val saved = pageWithLatestSaved(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertFalse(saved.showsResult(page.recent.first(), setOf(page.recent.first().eventId)))
        assertTrue(saved.showsResult(page.recent[1], setOf(page.recent[1].eventId)))
        assertFalse(saved.showsResult(page.recent[1], emptySet()))
    }

    // --- #538 review findings F1-F4 (Gemini, on the verifier's run) ---

    private val teamScreenSource: String
        get() = java.io.File("src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTeamScreen.kt").readText()

    @Test
    fun `538 F1 - OK on a Last 5 row mid-dwell stops its reveal, so Back from the Game page never shows the score`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val row = vm.uiState.value.data!!.recent[1]
        val guard = ResultsRevealGuard()
        guard.onKey()
        vm.onRecentFocus(guard.focusTarget(row.eventId))
        advanceTimeBy(700); runCurrent()
        // OK: openGame stops the pending reveal first, while the page is still on screen through its exit fade.
        guard.onLeave()
        vm.onRecentFocus(null)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        // Back: focus comes back to the row with the guard disarmed, so nothing starts either.
        vm.onRecentFocus(guard.focusTarget(row.eventId))
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertFalse(vm.uiState.value.showsResult(row, vm.recentRevealed.value))
        // The screen does it at the start of openGame, before the Game page opens.
        val openGame = teamScreenSource.substringAfter("fun openGame(").substringBefore("SportsLiveGameRequests.open(")
        assertTrue(openGame.contains("revealGuard.onLeave()"))
        assertTrue(openGame.contains("viewModel.onRecentFocus(null)"))
    }

    @Test
    fun `538 F2 - the games list's key guard sees held repeats, ahead of dpadRepeatThrottle as on Results`() {
        val chain = teamScreenSource.substringAfter("val gamesModifier =").substringBefore("LazyColumn(")
        val keys = chain.indexOf("onPreviewKeyEvent")
        val throttle = chain.indexOf("dpadRepeatThrottle()")
        assertTrue("guard key handler missing", keys >= 0)
        assertTrue("throttle missing", throttle >= 0)
        // dpadRepeatThrottle consumes every held repeat: a handler after it never sees a held Down from the header.
        assertTrue(keys < throttle)
        assertFalse(chain.trimStart().startsWith("listModifier"))
    }

    @Test
    fun `538 F3 - a lone Last 5 row focused on entry reveals after a D-pad press on it, never after OK`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        // No next games and one last result: the header's Down lands on it and focus can never move to another row.
        val lone = vm.uiState.value.data!!.recent.first().eventId
        val guard = ResultsRevealGuard()
        vm.onRecentFocus(guard.focusTarget(lone))
        advanceTimeBy(5 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())

        // OK or Back neither arms the guard nor starts anything (round 2 F4).
        val okFirst = ResultsRevealGuard()
        assertNull(okFirst.onKey(lone, startsReveal = teamKeyStartsReveal(android.view.KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(okFirst.armed)
        assertFalse(teamKeyStartsReveal(android.view.KeyEvent.KEYCODE_BACK))
        assertFalse(teamKeyStartsReveal(android.view.KeyEvent.KEYCODE_ENTER))

        // Down with nowhere to go: this press arms the guard and starts the row's dwell.
        vm.onRecentFocus(guard.onKey(lone, startsReveal = teamKeyStartsReveal(android.view.KeyEvent.KEYCODE_DPAD_DOWN)))
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS - 1); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        advanceTimeBy(1); runCurrent()
        assertEquals(setOf(lone), vm.recentRevealed.value)
        // A move on another row hands the reveal to that row (the focus change it causes moves it on at once).
        assertEquals("other", guard.onKey("other", startsReveal = true))
        // No row focused (a next game, the list's edge): nothing to start.
        assertNull(ResultsRevealGuard().onKey(null, startsReveal = true))
    }

    @Test
    fun `538 F3 - a next game taking focus mid-dwell stops the Last 5 row's reveal`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val row = vm.uiState.value.data!!.recent.first()
        val guard = ResultsRevealGuard()
        guard.onKey()
        vm.onRecentFocus(guard.focusTarget(row.eventId))
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS / 2); runCurrent()
        // Up onto the last next game: its row reports focus with no result to reveal.
        vm.onRecentFocus(null)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
    }

    @Test
    fun `538 F4 - no focus reveal is kept under Show, Off or spoiler-safe, so a later switch to Hide shows nothing`() = runTest(mainDispatcherRule.dispatcher) {
        for (case in listOf("show", "off-revealed", "safe", "hide-revealed")) {
            settings.value = ScoreSettings(
                mode = when (case) {
                    "show" -> ScoresMode.SHOW
                    "off-revealed" -> ScoresMode.OFF
                    else -> ScoresMode.HIDE_UNTIL_FOCUSED
                }
            )
            val vm = viewModel(request = SportsLiveTeamRequest(sixers, spoilerSafe = case == "safe"))
            vm.setVisible(true)
            if (case.endsWith("revealed")) vm.reveal()
            runCurrent()
            val row = vm.uiState.value.data!!.recent.first()
            vm.onRecentFocus(row.eventId)
            advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
            assertTrue(case, vm.recentRevealed.value.isEmpty())
            vm.setVisible(false)
            runCurrent()
        }
        // Show, then the setting switches to Hide: the row focused under Show stays hidden.
        settings.value = ScoreSettings(mode = ScoresMode.SHOW)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val row = vm.uiState.value.data!!.recent.first()
        vm.onRecentFocus(row.eventId)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        runCurrent()
        assertEquals(ScoresMode.HIDE_UNTIL_FOCUSED, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.showsResult(row, vm.recentRevealed.value))
    }

    // --- #538 round 2 review findings (Gemini) ---

    private fun protectedLatest(): SpoilerProtection {
        val latest = page.recent.first()
        val saved = ProtectedGame(latest.eventId, home = null, away = null, startMs = latest.startMs, savedAtMs = TeamFixtures.NOW)
        return SpoilerProtection(games = listOf(saved), nowMs = TeamFixtures.NOW)
    }

    @Test
    fun `538 r2 F1 - a protected Last 5 row keeps no focus reveal, so the protection ending never shows its score`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val protection = MutableStateFlow(protectedLatest())
        val vm = viewModel(protection = protection)
        vm.setVisible(true)
        runCurrent()
        val saved = vm.uiState.value.data!!.recent.first()
        assertTrue(vm.uiState.value.protection.protects(saved))
        vm.onRecentFocus(saved.eventId)
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        // Unfollow, Watch later removed or the protection running out: the row stays hidden under Hide.
        protection.value = SpoilerProtection()
        runCurrent()
        assertFalse(vm.uiState.value.protection.protects(saved))
        assertFalse(vm.uiState.value.showsResult(saved, vm.recentRevealed.value))
        // An unprotected row still reveals after the dwell; an id not on the page never does.
        val other = vm.uiState.value.data!!.recent[1]
        vm.onRecentFocus(other.eventId)
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(setOf(other.eventId), vm.recentRevealed.value)
        vm.onRecentFocus("not-on-the-page")
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(setOf(other.eventId), vm.recentRevealed.value)
    }

    @Test
    fun `538 r2 F2 - OK or Back going down late in the dwell stops it before the release opens the Game page`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val recent = vm.uiState.value.data!!.recent
        val keys = listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_BACK)
        for ((i, key) in keys.withIndex()) {
            val row = recent[i].eventId
            val guard = ResultsRevealGuard()
            guard.onKey()
            vm.onRecentFocus(guard.focusTarget(row))
            advanceTimeBy(900); runCurrent()
            // The key goes down at 900 ms and is held 400 ms: the dwell must not land before its release.
            teamListKeyDown(guard, row, key) { vm.onRecentFocus(it) }
            advanceTimeBy(400); runCurrent()
            assertFalse("key $key", vm.uiState.value.showsResult(recent[i], vm.recentRevealed.value))
        }
        assertTrue(vm.recentRevealed.value.isEmpty())
        // A row already revealed stays revealed through OK (the Game page opens revealed, as the row shows).
        val guard = ResultsRevealGuard()
        guard.onKey()
        vm.onRecentFocus(guard.focusTarget(recent[3].eventId))
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        teamListKeyDown(guard, recent[3].eventId, android.view.KeyEvent.KEYCODE_DPAD_CENTER) { vm.onRecentFocus(it) }
        runCurrent()
        assertTrue(vm.uiState.value.showsResult(recent[3], vm.recentRevealed.value))
    }

    @Test
    fun `538 r2 F3 - a setting or Reveal change mid-dwell stops the pending reveal`() = runTest(mainDispatcherRule.dispatcher) {
        for (change in listOf("off", "show", "reveal")) {
            settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
            val vm = viewModel()
            vm.setVisible(true)
            runCurrent()
            val row = vm.uiState.value.data!!.recent.first()
            vm.onRecentFocus(row.eventId)
            advanceTimeBy(500); runCurrent()
            when (change) {
                "off" -> settings.value = ScoreSettings(mode = ScoresMode.OFF)
                "show" -> settings.value = ScoreSettings(mode = ScoresMode.SHOW)
                else -> vm.reveal()
            }
            runCurrent()
            advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
            assertTrue(change, vm.recentRevealed.value.isEmpty())
            if (change != "reveal") {
                // Back to Hide: the row was never held for a whole dwell under Hide, so it stays hidden.
                settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
                runCurrent()
                assertFalse(change, vm.uiState.value.showsResult(row, vm.recentRevealed.value))
            }
            vm.setVisible(false)
            runCurrent()
        }
    }

    @Test
    fun `538 r2 F4 - a non-move key first never strands a lone Last 5 row, the D-pad press after it still reveals it`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        vm.setVisible(true)
        runCurrent()
        val lone = vm.uiState.value.data!!.recent.first().eventId
        val guard = ResultsRevealGuard()
        vm.onRecentFocus(guard.focusTarget(lone))
        val nonMoves = listOf(
            android.view.KeyEvent.KEYCODE_VOLUME_UP, android.view.KeyEvent.KEYCODE_MENU, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            android.view.KeyEvent.KEYCODE_CHANNEL_UP, android.view.KeyEvent.KEYCODE_DPAD_CENTER
        )
        for (key in nonMoves) {
            teamListKeyDown(guard, lone, key) { vm.onRecentFocus(it) }
            assertFalse("key $key", guard.armed)
        }
        advanceTimeBy(10 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        // Down with nowhere to go: the row's dwell starts and lands at 1 s.
        teamListKeyDown(guard, lone, android.view.KeyEvent.KEYCODE_DPAD_DOWN) { vm.onRecentFocus(it) }
        assertTrue(guard.armed)
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS - 1); runCurrent()
        assertTrue(vm.recentRevealed.value.isEmpty())
        advanceTimeBy(1); runCurrent()
        assertEquals(setOf(lone), vm.recentRevealed.value)
        // Every D-pad direction is a move; each starts the focused row's reveal, armed or not.
        val moves = listOf(
            android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        )
        for (key in moves) {
            assertTrue("key $key", teamKeyStartsReveal(key))
            assertEquals("key $key", "r", ResultsRevealGuard().onKey("r", startsReveal = true))
        }
    }

    @Test
    fun `538 r2 F5 - the screen wires a next game's focus and every key down in the games list to the reveal`() {
        val upcoming = teamScreenSource.substringAfter("data.upcoming.forEach").substringBefore("NextGameRow(")
        assertTrue(upcoming.contains("focusedRecent = null"))
        assertTrue(upcoming.contains("viewModel.onRecentFocus(null)"))
        val chain = teamScreenSource.substringAfter("val gamesModifier =").substringBefore("LazyColumn(")
        assertTrue(chain.contains("teamListKeyDown(revealGuard, focusedRecent, native.keyCode)"))
        assertTrue(chain.contains("ACTION_DOWN"))
    }
}
