package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ResultDay
import com.nuvio.tv.core.sportslive.scores.ResultsLoad
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.ScoreFeed
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SportsResults
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Results' Today (#67): the opening day, the Earlier days, the 2-minute refresh and the live line. */
class SportsLiveResultsTodayTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeProvider : ScoreProvider {
        val calls = mutableListOf<ScoreFeed>()
        var respond: (ScoreFeed) -> ScoreboardResult = { ScoreboardResult(emptyList()) }
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            val feed = ScoreFeed(league, date)
            calls += feed
            return respond(feed)
        }
    }

    private val provider = FakeProvider()
    private val settings = MutableStateFlow(ScoreSettings())
    private val followed = MutableStateFlow<List<FollowedTeam>>(emptyList())
    private val mySports = MutableStateFlow(MySports.decode(setOf("basketball")))
    private val prefs = mockk<SportsLivePreferencesDataStore> {
        every { scoreSettings } returns settings
        every { followedTeams } returns followed
        every { mySports } returns this@SportsLiveResultsTodayTest.mySports
        every { spoilerProtection } returns kotlinx.coroutines.flow.flowOf(com.nuvio.tv.core.sportslive.scores.SpoilerProtection())
    }
    private val base = Instant.parse("2026-11-16T22:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 11, 16)
    private val aFinal = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.state == ScoreState.POST && it.isFinal }

    private fun TestScope.repository() = ResultsRepository(
        provider = provider,
        settings = settings,
        followedTeams = followed,
        mySports = mySports,
        now = { base + testScheduler.currentTime },
        zone = { ZoneOffset.UTC }
    )

    private fun todayHasFinal(has: Boolean) {
        provider.respond = { feed ->
            ScoreboardResult(if (has && feed.date == today) listOf(aFinal.copy(eventId = "final", startMs = base - 20 * 60 * 60_000L)) else emptyList())
        }
    }

    private fun TestScope.viewModel(repo: ResultsRepository = repository()) = SportsLiveResultsViewModel(repo, prefs, mainDispatcherRule.dispatcher)

    private fun SportsLiveResultsViewModel.close() = viewModelScope.cancel()

    @Test
    fun `opens on Today once it has a final, else on Yesterday`() = runTest {
        todayHasFinal(true)
        val vm = viewModel()
        assertNull(vm.selectedDay.value)
        vm.setActive(true)
        runCurrent()
        assertEquals(SportsResults.TODAY, vm.selectedDay.value)
        // Today's load decided the day and is shown as is: one request.
        assertEquals(1, provider.calls.size)
        vm.close()

        todayHasFinal(false)
        val before = viewModel()
        before.setActive(true)
        runCurrent()
        assertEquals(SportsResults.YESTERDAY, before.selectedDay.value)
        before.close()
    }

    @Test
    fun `the opening rule needs a final in My sports`() {
        val date = today
        assertEquals(SportsResults.YESTERDAY, defaultResultsDay(ResultsLoad.Loaded(date, emptyList(), emptyList())))
        assertEquals(SportsResults.YESTERDAY, defaultResultsDay(ResultsLoad.Failed))
        assertEquals(SportsResults.YESTERDAY, defaultResultsDay(ResultsLoad.Off))
        val row = SportsResults.rows(listOf(aFinal), emptyList())
        assertEquals(SportsResults.TODAY, defaultResultsDay(ResultsLoad.Loaded(date, row, listOf(aFinal), MySports.decode(setOf("basketball")))))
        // A final outside My sports does not open Today.
        assertEquals(SportsResults.YESTERDAY, defaultResultsDay(ResultsLoad.Loaded(date, row, listOf(aFinal), MySports.decode(setOf("hockey")))))
    }

    @Test
    fun `the chosen day is remembered for the process, and an Earlier day opens Earlier`() = runTest {
        val repo = repository()
        val vm = viewModel(repo)
        vm.selectDay(4)
        assertEquals(4, repo.chosenDay)
        vm.close()
        val again = viewModel(repo)
        assertEquals(4, again.selectedDay.value)
        assertTrue(again.earlierShown.value)
        again.close()
    }

    @Test
    fun `the chosen day is kept under 10 min away on the same ESPN day`() {
        val at = base // 17 00 US Eastern
        assertFalse(resultsDayExpired(at, at + 60_000L))
        assertFalse(resultsDayExpired(at, at + SportsLiveRefreshPlan.OPEN_STALE_MS - 1))
        assertTrue(resultsDayExpired(at, at + SportsLiveRefreshPlan.OPEN_STALE_MS))
        // One 10-minute rule: Replays refreshes on opening after it too.
        assertEquals(10 * 60_000L, SportsLiveRefreshPlan.OPEN_STALE_MS)
        assertEquals(SportsLiveRefreshPlan.OPEN_STALE_MS, SportsLiveRefreshPlan.of(com.nuvio.tv.domain.model.SportsLiveTab.REPLAYS)?.openStaleMs)
        // 23 58 US Eastern: a minute later is the same ESPN day, three minutes later a new one.
        val beforeMidnight = Instant.parse("2026-11-17T04:58:00Z").toEpochMilli()
        assertFalse(resultsDayExpired(beforeMidnight, beforeMidnight + 60_000L))
        assertTrue(resultsDayExpired(beforeMidnight, beforeMidnight + 3 * 60_000L))
    }

    @Test
    fun `a quick hop away from Results keeps the chosen day (live20 user report)`() = runTest {
        todayHasFinal(true)
        val repo = repository()
        val vm = viewModel(repo)
        backgroundScope.launch { vm.uiState.collect {} }
        vm.selectDay(3)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        // Live now for a few minutes, then back.
        vm.setActive(false)
        advanceTimeBy(SportsLiveRefreshPlan.OPEN_STALE_MS - 60_000L); runCurrent()
        vm.setActive(true)
        runCurrent()
        assertEquals(3, vm.selectedDay.value)
        assertEquals(3, repo.chosenDay)
        assertEquals(0, vm.uiState.value.freshOpens)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `back on Results after 10 min away it opens afresh at the top (live20 user report)`() = runTest {
        todayHasFinal(true)
        val repo = repository()
        val vm = viewModel(repo)
        backgroundScope.launch { vm.uiState.collect {} }
        vm.selectDay(SportsResults.YESTERDAY)
        vm.jumpTo(ResultsJump.YourTeams)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        // Watching games on Live now, then back to Results.
        vm.setActive(false)
        advanceTimeBy(SportsLiveRefreshPlan.OPEN_STALE_MS); runCurrent()
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        // Today, every league, a new list (its key changes, so it starts at its top).
        assertEquals(SportsResults.TODAY, vm.selectedDay.value)
        assertEquals(SportsResults.TODAY, repo.chosenDay)
        assertFalse(vm.earlierShown.value)
        val state = vm.uiState.value
        assertEquals(1, state.freshOpens)
        assertNull(state.jump)
        assertEquals(ResultsStatus.READY, state.status)
        // A screen built soon after (another visit) opens on Today too.
        vm.setActive(false)
        vm.close()
        assertEquals(SportsResults.TODAY, viewModel(repo).also { it.close() }.selectedDay.value)
    }

    @Test
    fun `time on a Game page opened from Results is not time away`() = runTest {
        todayHasFinal(true)
        val repo = repository()
        val vm = viewModel(repo)
        vm.selectDay(3)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        // OK on a row: the Game page for 30 min, then back.
        vm.setActive(false)
        vm.onGamePageShown(true)
        advanceTimeBy(30 * 60_000L); runCurrent()
        vm.onGamePageShown(false)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(3, vm.selectedDay.value)
        // Again, but Watch replay from the Game page plays for 11 min: that counts.
        vm.setActive(false)
        vm.onGamePageShown(true)
        advanceTimeBy(60_000L); runCurrent()
        vm.onGamePageShown(false)
        advanceTimeBy(SportsLiveRefreshPlan.OPEN_STALE_MS + 60_000L); runCurrent()
        vm.onGamePageShown(true)
        advanceTimeBy(60_000L); runCurrent()
        vm.onGamePageShown(false)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(SportsResults.TODAY, vm.selectedDay.value)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `a new ESPN day opens Results afresh even after a quick hop`() = runTest {
        todayHasFinal(true)
        val repo = repository()
        val vm = viewModel(repo)
        backgroundScope.launch { vm.uiState.collect {} }
        // 23 57 US Eastern.
        advanceTimeBy(7 * 60 * 60_000L - 3 * 60_000L); runCurrent()
        vm.selectDay(3)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        vm.setActive(false)
        // Back at 00 03: "3 days ago" would now be another date.
        advanceTimeBy(5 * 60_000L); runCurrent()
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, vm.uiState.value.freshOpens)
        // Always Today after a reset, even with no final yet (its empty state offers Yesterday).
        assertEquals(SportsResults.TODAY, vm.selectedDay.value)
        assertEquals(SportsResults.TODAY, repo.chosenDay)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `a fresh open hides again the scores Hide until focused revealed`() = runTest {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        todayHasFinal(true)
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        vm.onRowFocus("final")
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(setOf("final"), vm.uiState.value.revealed)
        // A quick hop keeps it revealed.
        vm.setActive(false)
        advanceTimeBy(60_000L); runCurrent()
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(setOf("final"), vm.uiState.value.revealed)
        // Back after 10 min: hidden again.
        vm.setActive(false)
        advanceTimeBy(SportsLiveRefreshPlan.OPEN_STALE_MS); runCurrent()
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertTrue(vm.uiState.value.revealed.isEmpty())
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `the first open still uses the opening rule`() = runTest {
        todayHasFinal(false)
        val repo = repository()
        val vm = viewModel(repo)
        vm.setActive(true)
        runCurrent()
        assertEquals(SportsResults.YESTERDAY, vm.selectedDay.value)
        assertNull(repo.chosenDay)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `Earlier opens the 5 older days in place and closing it goes back to Yesterday`() = runTest {
        val days = (0..6).map { ResultDay(it, today.minusDays(it.toLong()), it == 1) }
        assertEquals(listOf(0, 1), resultRailDays(days, earlierOpen = false).map { it.daysAgo })
        assertEquals((0..6).toList(), resultRailDays(days, earlierOpen = true).map { it.daysAgo })

        val vm = viewModel()
        vm.selectDay(SportsResults.TODAY)
        assertFalse(vm.earlierShown.value)
        vm.toggleEarlier()
        assertTrue(vm.earlierShown.value)
        // Opening it selects nothing.
        assertEquals(SportsResults.TODAY, vm.selectedDay.value)
        vm.selectDay(5)
        vm.toggleEarlier()
        assertFalse(vm.earlierShown.value)
        assertEquals(SportsResults.YESTERDAY, vm.selectedDay.value)
        vm.close()
    }

    @Test
    fun `Today refreshes every 2 min only while Results is shown`() = runTest {
        todayHasFinal(true)
        val vm = viewModel()
        vm.setActive(true)
        runCurrent()
        assertEquals(1, provider.calls.size)
        advanceTimeBy(119_000); runCurrent()
        assertEquals(1, provider.calls.size)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(2, provider.calls.size)
        // Another tab, the player or the background: nothing.
        vm.setActive(false)
        runCurrent()
        advanceTimeBy(30 * 60_000L); runCurrent()
        assertEquals(2, provider.calls.size)
        // Back on Results: one fetch, then every 2 min again.
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(3, provider.calls.size)
        advanceTimeBy(120_000); runCurrent()
        assertEquals(4, provider.calls.size)
        vm.close()
    }

    @Test
    fun `back on Results the day keeps its list while it reloads (#67 review)`() = runTest {
        todayHasFinal(true)
        val vm = viewModel()
        vm.selectDay(SportsResults.YESTERDAY)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        val shown = vm.shownLoad.value
        assertTrue(shown is ResultsLoad.Loaded)
        // The Game page or a replay, then back: the list never empties.
        vm.setActive(false)
        runCurrent()
        vm.setActive(true)
        runCurrent()
        assertTrue(vm.shownLoad.value is ResultsLoad.Loaded)
        // A different day starts empty.
        vm.selectDay(3)
        runCurrent()
        assertNull(vm.shownLoad.value)
        vm.close()
    }

    @Test
    fun `Yesterday refreshes every 2 min while one of its games is live, then stops (#67 review)`() = runTest {
        var live = true
        provider.respond = { feed ->
            ScoreboardResult(if (feed.date == today.minusDays(1)) listOf(aFinal.copy(eventId = "late", state = if (live) ScoreState.IN else ScoreState.POST)) else emptyList())
        }
        val vm = viewModel()
        vm.selectDay(SportsResults.YESTERDAY)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        // My sports' feed only: an empty day also looks once in other sports (results redesign), never again.
        assertEquals(1, nbaCalls())
        live = false
        advanceTimeBy(120_000); runCurrent()
        assertEquals(2, nbaCalls())
        // Over: no more refreshes.
        val all = provider.calls.size
        advanceTimeBy(60 * 60_000L); runCurrent()
        assertEquals(2, nbaCalls())
        assertEquals(all, provider.calls.size)
        vm.close()
    }

    @Test
    fun `a past day is not refreshed`() = runTest {
        val vm = viewModel()
        vm.selectDay(SportsResults.YESTERDAY)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, nbaCalls())
        val all = provider.calls.size
        advanceTimeBy(60 * 60_000L); runCurrent()
        assertEquals(1, nbaCalls())
        assertEquals(all, provider.calls.size)
        vm.close()
    }

    private fun nbaCalls() = provider.calls.count { it.league == EspnLeagueMap.NBA }

    @Test
    fun `an empty day from My sports offers the games of other sports, fetched once`() = runTest {
        // Yesterday: nothing in basketball, one hockey final.
        provider.respond = { feed ->
            ScoreboardResult(
                if (feed.date == today.minusDays(1) && feed.league == EspnLeagueMap.NHL) {
                    listOf(aFinal.copy(eventId = "nhl", league = EspnLeagueMap.NHL, leagueSlug = "nhl", competitionId = null, leagueName = "NHL"))
                } else {
                    emptyList()
                }
            )
        }
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.selectDay(SportsResults.YESTERDAY)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        val state = vm.uiState.value
        assertEquals(1, state.otherCount)
        assertEquals(1, provider.calls.count { it.league == EspnLeagueMap.NHL })
        // See 1 game in other sports: the list narrows to them, focus asked for.
        val focusBefore = state.jumpFocus
        vm.jumpTo(ResultsJump.OtherSports)
        runCurrent()
        val other = vm.uiState.value
        assertEquals(ResultsJump.OtherSports, other.jump)
        assertEquals(listOf("nhl"), other.items.filterIsInstance<ResultListItem.Row>().map { it.row.key })
        assertTrue(other.jumpFocus > focusBefore)
        // Back: every league again; nothing fetched again.
        vm.jumpTo(null)
        runCurrent()
        assertNull(vm.uiState.value.jump)
        assertEquals(1, provider.calls.count { it.league == EspnLeagueMap.NHL })
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `other sports that fail to load say so with Retry, and are not remembered as none for the day (M3)`() = runTest {
        // Yesterday: nothing in basketball; every other sport's feed fails.
        var espnDown = true
        provider.respond = { feed ->
            when {
                feed.league.sport == "basketball" -> ScoreboardResult(emptyList())
                espnDown -> ScoreboardResult.FAILED
                feed.date == today.minusDays(1) && feed.league == EspnLeagueMap.NHL ->
                    ScoreboardResult(listOf(aFinal.copy(eventId = "nhl", league = EspnLeagueMap.NHL, leagueSlug = "nhl", competitionId = null, leagueName = "NHL")))
                else -> ScoreboardResult(emptyList())
            }
        }
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.selectDay(SportsResults.YESTERDAY)
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        vm.loadOtherSports()
        advanceTimeBy(1_000); runCurrent()
        val failed = vm.uiState.value
        assertTrue(failed.otherFailed)
        assertNull(failed.otherEntries)
        assertNull(failed.otherCount)
        assertFalse(failed.otherLoading)
        // Retry once ESPN answers: the hockey final is there.
        espnDown = false
        vm.retryOtherSports()
        advanceTimeBy(1_000); runCurrent()
        val loaded = vm.uiState.value
        assertFalse(loaded.otherFailed)
        assertEquals(1, loaded.otherCount)
        // Reopening Other sports after a failure asks again too.
        val asked = provider.calls.size
        vm.loadOtherSports()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(asked, provider.calls.size)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `a your-team row rested on stays hidden after Unfollow (916)`() = runTest {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val celtics = aFinal.home
        followed.value = listOf(FollowedTeam(celtics.displayName.orEmpty(), "Basketball", espnId = celtics.id, league = "basketball/nba"))
        every { prefs.spoilerProtection } returns followed.map { teams ->
            com.nuvio.tv.core.sportslive.scores.SpoilerProtection(followed = teams, nowMs = base + 60_000L, myTeamsResults = true)
        }
        io.mockk.coEvery { prefs.unfollow(any()) } answers { followed.value = emptyList() }
        todayHasFinal(true)
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        fun row() = vm.uiState.value.items.filterIsInstance<ResultListItem.Row>().single().row
        assertEquals(ResultHiddenReason.YOUR_TEAM, vm.uiState.value.hiddenReason(row()))
        vm.onRowFocus(row().key)
        advanceTimeBy(5_000); runCurrent()

        // Unfollow from the row's own Hold OK menu: the score still waits for a rest on the row as it reads now.
        // The day lists the row as not followed once Today refreshes (2 min).
        vm.toggleFollow(row(), com.nuvio.tv.core.sportslive.scores.ScoreSide.HOME)
        advanceTimeBy(ResultsRepository.TODAY_TTL_MS + 5_000); runCurrent()
        assertFalse(row().followed)
        assertFalse(vm.uiState.value.showsScore(row()))
        vm.onRowFocus(null)
        vm.onRowFocus(row().key)
        advanceTimeBy(5_000); runCurrent()
        assertTrue(vm.uiState.value.showsScore(row()))
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `a followed team's result stays hidden on open, focus and return, until revealed`() = runTest {
        val celtics = aFinal.home
        followed.value = listOf(FollowedTeam(celtics.displayName.orEmpty(), "Basketball", espnId = celtics.id, league = "basketball/nba"))
        // Show, and the profile turned the older "hide my teams' scores" (live chips) off: still hidden in Results, by
        // M2's own "Hide my teams' results" key (on until set).
        val stored = MutableStateFlow<List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>>(emptyList())
        val protection = kotlinx.coroutines.flow.combine(stored, followed) { games, teams ->
            com.nuvio.tv.core.sportslive.scores.SpoilerProtection(games = games, myTeams = false, followed = teams, nowMs = base + 60_000L, myTeamsResults = true)
        }
        every { prefs.spoilerProtection } returns protection
        io.mockk.coEvery { prefs.updateProtectedGames(any()) } answers {
            val change = firstArg<(List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>) -> List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>>()
            stored.value = change(stored.value)
        }
        todayHasFinal(true)
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        val row = vm.uiState.value.items.filterIsInstance<ResultListItem.Row>().single().row
        assertTrue(row.followed)
        assertFalse(vm.uiState.value.showsScore(row))
        // Focused long enough (or restored after a replay): still hidden.
        vm.onRowFocus(row.key)
        advanceTimeBy(5_000); runCurrent()
        assertFalse(vm.uiState.value.showsScore(row))
        vm.setActive(false)
        advanceTimeBy(60_000); runCurrent()
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        assertFalse(vm.uiState.value.showsScore(row))
        // Reveal result: shown, for good.
        vm.reveal(listOf(row))
        runCurrent()
        assertTrue(vm.uiState.value.showsScore(row))
        assertTrue(stored.value.single().endedAtMs != null)
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `Reveal all for this day shows every hidden result of the day`() = runTest {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        todayHasFinal(true)
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        val row = vm.uiState.value.items.filterIsInstance<ResultListItem.Row>().single().row
        assertFalse(vm.uiState.value.showsScore(row))
        vm.revealDay()
        runCurrent()
        assertTrue(vm.uiState.value.showsScore(row))
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `Reveal all for this day leaves a followed team's result hidden and its protection on`() = runTest {
        // Review S3: Reveal all used to end your teams' and saved games' protection for good, everywhere.
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val celtics = aFinal.home
        followed.value = listOf(FollowedTeam(celtics.displayName.orEmpty(), "Basketball", espnId = celtics.id, league = "basketball/nba"))
        val stored = MutableStateFlow<List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>>(emptyList())
        val protection = kotlinx.coroutines.flow.combine(stored, followed) { games, teams ->
            com.nuvio.tv.core.sportslive.scores.SpoilerProtection(games = games, myTeams = true, followed = teams, nowMs = base + 60_000L)
        }
        every { prefs.spoilerProtection } returns protection
        io.mockk.coEvery { prefs.updateProtectedGames(any()) } answers {
            val change = firstArg<(List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>) -> List<com.nuvio.tv.core.sportslive.scores.ProtectedGame>>()
            stored.value = change(stored.value)
        }
        todayHasFinal(true)
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.setActive(true)
        advanceTimeBy(1_000); runCurrent()
        val row = vm.uiState.value.items.filterIsInstance<ResultListItem.Row>().single().row
        assertTrue(row.followed)
        assertFalse(vm.uiState.value.showsScore(row))
        vm.revealDay()
        advanceTimeBy(1_000); runCurrent()
        assertFalse(vm.uiState.value.showsScore(row))
        assertTrue(stored.value.isEmpty())
        vm.setActive(false)
        vm.close()
    }

    @Test
    fun `Scores Off makes no request at all`() = runTest {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val vm = viewModel()
        vm.setActive(true)
        advanceTimeBy(30 * 60_000L); runCurrent()
        assertTrue(provider.calls.isEmpty())
        vm.close()
    }

    @Test
    fun `the live line shows on Today only, once loaded, while Live now has live games`() {
        val ready = SportsLiveResultsUiState(daysAgo = SportsResults.TODAY, status = ResultsStatus.READY, liveNow = 3)
        assertTrue(ready.showsLiveNow(liveGames = 2))
        // ESPN counts a game live, but Live now has none: no line that would land on an empty tab (QA pass 3).
        assertFalse(ready.showsLiveNow(liveGames = 0))
        assertFalse(ready.copy(daysAgo = SportsResults.YESTERDAY).showsLiveNow(liveGames = 2))
        assertFalse(ready.copy(status = ResultsStatus.LOADING).showsLiveNow(liveGames = 2))
    }

    /** #263 MD1 Catch Up: Today's and Yesterday's finals load only while Catch Up is shown, never under Scores Off. */
    @Test
    fun `Catch Up finals load only while shown, after the setting is read, never under Off`() = runTest(timeout = kotlin.time.Duration.parse("30s")) {
        val yesterday = today.minusDays(1)
        provider.respond = { feed ->
            val final = when (feed.date) {
                today -> aFinal.copy(eventId = "today", startMs = base - 4 * 60 * 60_000L)
                yesterday -> aFinal.copy(eventId = "yesterday", startMs = base - 26 * 60 * 60_000L)
                else -> null
            }
            // A game still in play is never a final.
            ScoreboardResult(listOfNotNull(final, final?.copy(eventId = "live-${feed.date}", state = ScoreState.IN, isFinal = false)))
        }
        // The profile's Scores setting as the ViewModel reads it: nothing until it is read.
        val settingsRead = kotlinx.coroutines.flow.MutableSharedFlow<ScoreSettings>(replay = 1)
        val unread = mockk<SportsLivePreferencesDataStore> {
            every { scoreSettings } returns settingsRead
            every { followedTeams } returns followed
            every { mySports } returns this@SportsLiveResultsTodayTest.mySports
            every { spoilerProtection } returns kotlinx.coroutines.flow.flowOf(com.nuvio.tv.core.sportslive.scores.SpoilerProtection())
        }
        val vm = SportsLiveResultsViewModel(repository(), unread, mainDispatcherRule.dispatcher)
        backgroundScope.launch { vm.catchUpFinals.collect {} }

        // Not shown: nothing loads.
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        assertEquals(0, provider.calls.size)

        // Shown, the setting not read yet: still nothing (fail closed).
        vm.setCatchUpActive(true)
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        assertEquals(0, provider.calls.size)

        // Setting read (Show): Today's and Yesterday's finals only.
        settingsRead.emit(ScoreSettings(mode = ScoresMode.SHOW))
        runCurrent()
        val finals = vm.catchUpFinals.value!!
        assertEquals(listOf("today"), finals[SportsResults.TODAY]?.map { it.eventId })
        assertEquals(listOf("yesterday"), finals[SportsResults.YESTERDAY]?.map { it.eventId })
        assertTrue(provider.calls.isNotEmpty())

        // Hidden again: nothing kept, no new requests.
        vm.setCatchUpActive(false)
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        val requests = provider.calls.size

        // Scores Off, shown: no finals and no ESPN requests.
        settingsRead.emit(ScoreSettings(mode = ScoresMode.OFF))
        vm.setCatchUpActive(true)
        runCurrent()
        assertEquals(emptyMap<Int, Any>(), vm.catchUpFinals.value)
        assertEquals(requests, provider.calls.size)

        vm.setCatchUpActive(false)
        vm.close()
    }

    /** Verifier red proof (#263 Gemini BLOCK 1): a final the score delay still holds back must not reach Catch Up. */
    @Test
    fun `RED - Catch Up finals leave out a final the score delay holds back`() = runTest(timeout = kotlin.time.Duration.parse("30s")) {
        settings.value = ScoreSettings(mode = ScoresMode.SHOW, delaySeconds = 60)
        provider.respond = { feed ->
            ScoreboardResult(if (feed.date == today) listOf(
                aFinal.copy(eventId = "long-over", startMs = base - 20 * 60 * 60_000L),
                aFinal.copy(eventId = "recent", startMs = base - 3 * 60 * 60_000L)
            ) else emptyList())
        }
        val vm = viewModel()
        backgroundScope.launch { vm.catchUpFinals.collect {} }
        vm.setCatchUpActive(true)
        runCurrent()
        assertEquals(listOf("long-over"), vm.catchUpFinals.value!![SportsResults.TODAY]?.map { it.eventId })
        vm.setCatchUpActive(false)
        vm.close()
    }
}
