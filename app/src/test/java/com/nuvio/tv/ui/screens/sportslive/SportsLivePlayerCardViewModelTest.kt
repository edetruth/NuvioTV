package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.scores.EspnAthleteResponseDto
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnGameLogDto
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GameSummaryFixtures
import com.nuvio.tv.core.sportslive.scores.PlayerCard
import com.nuvio.tv.core.sportslive.scores.PlayerCardTarget
import com.nuvio.tv.core.sportslive.scores.PlayerCards
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.core.sportslive.scores.TeamLeader
import com.nuvio.tv.core.sportslive.scores.TeamRef
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
class SportsLivePlayerCardViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val embiid: PlayerCard = PlayerCards.parse(
        EspnFixtures.moshi.adapter(EspnAthleteResponseDto::class.java).fromJson(EspnFixtures.json("espn_athlete_nba_3059318.json"))!!,
        EspnFixtures.moshi.adapter(EspnGameLogDto::class.java).fromJson(EspnFixtures.json("espn_gamelog_nba_3059318.json")),
        "basketball"
    )!!
    private val target = PlayerCardTarget(EspnLeagueMap.NBA, "3059318", "J. Embiid", "Philadelphia 76ers")
    private val settings = MutableStateFlow(ScoreSettings())
    private val requests = mutableListOf<String>()
    private var nextCard: PlayerCard? = embiid
    /** While set, a load waits for it (a retry still running). */
    private var gate: CompletableDeferred<Unit>? = null

    private fun viewModel(request: SportsLivePlayerCardRequest? = SportsLivePlayerCardRequest(target)) =
        SportsLivePlayerCardViewModel(
            request = request,
            loadCard = { league: EspnLeague, id: String ->
                requests += "${league.path}/$id"
                gate?.await()
                nextCard
            },
            settings = settings
        )

    @Test
    fun `Scores Show - requested on open, everything shows, no Reveal`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel()
        runCurrent()
        assertEquals(listOf("basketball/nba/3059318"), requests)
        val state = vm.uiState.value
        assertEquals(PlayerCardStatus.READY, state.status)
        assertEquals(embiid, state.card)
        assertTrue(state.showsLastGames)
        assertFalse(state.showsReveal)
    }

    @Test
    fun `Scores Off - nothing is requested until Reveal, then everything shows`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val vm = viewModel()
        advanceTimeBy(120_000); runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(PlayerCardStatus.WAITING_REVEAL, vm.uiState.value.status)
        assertNull(vm.uiState.value.card)
        assertTrue(vm.uiState.value.showsReveal)
        // The header still has the name and team the card was opened with.
        assertEquals("J. Embiid", vm.uiState.value.target!!.name)

        vm.reveal()
        runCurrent()
        assertEquals(listOf("basketball/nba/3059318"), requests)
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
        assertTrue(vm.uiState.value.showsLastGames)
        assertFalse(vm.uiState.value.showsReveal)
    }

    @Test
    fun `Hide until focused - season stats show, each last game shows while its row has focus`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        runCurrent()
        assertEquals(1, requests.size)
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
        assertEquals(embiid.season, vm.uiState.value.card!!.season)
        assertFalse(vm.uiState.value.showsLastGames)
        // No Reveal button: focus reveals one row at a time (#134).
        assertFalse(vm.uiState.value.showsReveal)
        assertTrue(vm.uiState.value.revealsOnFocus)
        assertFalse(vm.uiState.value.showsGame(focused = false))
        assertTrue(vm.uiState.value.showsGame(focused = true))

        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsLastGames)
        // Reveal requests nothing more.
        assertEquals(1, requests.size)
    }

    @Test
    fun `opened from a Game page that already shows the score - no second Reveal`() = runTest(mainDispatcherRule.dispatcher) {
        // A spoiler-safe page the user revealed, under Hide until I reveal or Never show alike.
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            settings.value = ScoreSettings(mode = mode)
            val vm = viewModel(SportsLivePlayerCardRequest(target, spoilerSafe = true, revealed = true))
            runCurrent()
            assertEquals("$mode", PlayerCardStatus.READY, vm.uiState.value.status)
            assertTrue("$mode", vm.uiState.value.showsLastGames)
            assertFalse("$mode", vm.uiState.value.showsReveal)
        }
    }

    @Test
    fun `opened from a spoiler-safe Game page - the last games wait for Reveal even under Show`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(SportsLivePlayerCardRequest(target, spoilerSafe = true))
        runCurrent()
        assertFalse(vm.uiState.value.showsLastGames)
        assertTrue(vm.uiState.value.showsReveal)
        assertFalse(vm.uiState.value.showsGame(focused = true))
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsLastGames)
    }

    // Tier 1 H6: spoiler protection (#151) holds on the Player card's last games, as on the Team page.

    @Test
    fun `a last game saved for Watch later stays hidden under Show and after Reveal, the others show`() = runTest(mainDispatcherRule.dispatcher) {
        val saved = embiid.lastGames[0]
        val other = embiid.lastGames[1]
        val now = (saved.startMs ?: 0L) + 60_000L
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(ProtectedGame(saved.eventId, null, null, saved.startMs, savedAtMs = now)), nowMs = now))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection)
        runCurrent()
        val state = vm.uiState.value
        assertTrue(state.showsLastGames)
        assertFalse(state.showsGame(saved, focused = true))
        assertTrue(state.showsGame(other, focused = false))
        vm.reveal()
        runCurrent()
        assertFalse(vm.uiState.value.showsGame(saved, focused = true))
        // Its protection ended (Reveal result on its Game page): it shows.
        protection.value = protection.value.copy(games = protection.value.games.map { it.copy(endedAtMs = now) })
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(saved, focused = false))
    }

    @Test
    fun `a final the score delay still holds stays hidden until it is due, as on Results (632)`() = runTest(mainDispatcherRule.dispatcher) {
        val held = embiid.lastGames[0]
        val other = embiid.lastGames[1]
        val now = 1_000_000L
        val asked = mutableListOf<List<String>>()
        val vm = SportsLivePlayerCardViewModel(
            SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings,
            heldFinals = { events ->
                asked += events.map { it.eventId }
                if (testScheduler.currentTime < 60_000L) mapOf(held.eventId to now + 60_000L) else emptyMap()
            },
            now = { now }
        )
        runCurrent()
        assertEquals(embiid.lastGames.map { it.eventId }, asked.first())
        val state = vm.uiState.value
        assertTrue(state.showsLastGames)
        assertFalse(state.showsGame(held, focused = true))
        assertFalse(state.offersRevealResult(held))
        assertTrue(state.showsGame(other, focused = false))
        // A focus dwell on the held row reveals nothing.
        vm.onGameFocus(held.eventId)
        advanceTimeBy(5_000L); runCurrent()
        assertTrue(vm.gamesRevealed.value.isEmpty())
        // Due: it shows.
        advanceTimeBy(60_000L); runCurrent()
        assertTrue(vm.uiState.value.showsGame(held, focused = false))
    }

    @Test
    fun `a held last game stays hidden whatever Reveal or Scores Show the card was opened with, until the card's own Reveal (651)`() = runTest(mainDispatcherRule.dispatcher) {
        val held = embiid.lastGames[0]
        for (mode in ScoresMode.entries) for (openedRevealed in listOf(false, true)) for (pressReveal in listOf(false, true)) {
            val case = "$mode, opened revealed $openedRevealed, Reveal pressed $pressReveal"
            settings.value = ScoreSettings(mode = mode, delaySeconds = 60)
            val start = testScheduler.currentTime
            val vm = SportsLivePlayerCardViewModel(
                SportsLivePlayerCardRequest(target, revealed = openedRevealed), { _, _ -> embiid }, settings,
                heldFinals = { if (testScheduler.currentTime < start + 60_000L) mapOf(held.eventId to start + 60_000L) else emptyMap() },
                now = { testScheduler.currentTime }
            )
            runCurrent()
            if (pressReveal) {
                vm.reveal()
                runCurrent()
            }
            // Held: hidden unless Reveal was pressed on this card (Scores Off loads on that Reveal, #646 shows it then).
            assertEquals(case, pressReveal, vm.uiState.value.showsGame(held, focused = true))
            assertFalse(case, vm.uiState.value.offersRevealResult(held))
            // Due: it shows as the mode and Reveal say, like every other last game.
            advanceTimeBy(60_001L); runCurrent()
            assertEquals(case, vm.uiState.value.showsGame(embiid.lastGames[1], focused = true), vm.uiState.value.showsGame(held, focused = true))
        }
    }

    @Test
    fun `a failed first held-final read loads the Player card instead of crashing (649 B3)`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = SportsLivePlayerCardViewModel(
            SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings,
            heldFinals = { error("settings read failed") },
            now = { 1_000_000L }
        )
        runCurrent()
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
    }

    @Test
    fun `Reveal shows a last game the score delay still holds (646)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        val held = embiid.lastGames[0]
        val vm = SportsLivePlayerCardViewModel(
            SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings,
            inPlay = MutableStateFlow(setOf(held.eventId))
        )
        vm.reveal()
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(held, focused = false))
    }

    @Test
    fun `a game the lists still serve in play stays hidden, as on the Team page (632 B2)`() = runTest(mainDispatcherRule.dispatcher) {
        val held = embiid.lastGames[0]
        val inPlay = MutableStateFlow(setOf(held.eventId))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, inPlay = inPlay)
        runCurrent()
        assertFalse(vm.uiState.value.showsGame(held, focused = true))
        assertFalse(vm.uiState.value.offersRevealResult(held))
        assertTrue(vm.uiState.value.showsGame(embiid.lastGames[1], focused = false))
        inPlay.value = emptySet()
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(held, focused = false))
    }

    @Test
    fun `my teams' results hidden - the followed team's recent finals stay hidden on its player's card`() = runTest(mainDispatcherRule.dispatcher) {
        val last = embiid.lastGames[0]
        val now = (last.startMs ?: 0L) + 60_000L
        val sixers = listOf(FollowedTeam("Philadelphia 76ers", "Basketball"))
        val protection = MutableStateFlow(SpoilerProtection(myTeamsResults = true, followed = sixers, nowMs = now))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection)
        runCurrent()
        assertFalse(vm.uiState.value.showsGame(last, focused = true))
        protection.value = protection.value.copy(myTeamsResults = false)
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(last, focused = false))
    }

    // #550: a protected last game (Watch later, your team's) never shows by focus or Reveal, so its row offers Reveal
    // result, as Results' More… does: it shows at once and its protection ends for good.

    @Test
    fun `a Watch later game - its row offers Reveal result, which shows it and ends its protection (#550)`() = runTest(mainDispatcherRule.dispatcher) {
        val saved = embiid.lastGames[0]
        val other = embiid.lastGames[1]
        val now = (saved.startMs ?: 0L) + 60_000L
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(ProtectedGame(saved.eventId, null, null, saved.startMs, savedAtMs = now)), nowMs = now))
        val ended = mutableListOf<ScoreSnapshot>()
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection, endProtection = { ended.add(it) })
        runCurrent()
        val state = vm.uiState.value
        assertTrue(state.offersRevealResult(saved))
        assertTrue(state.savedForLater(saved))
        assertFalse(state.offersRevealResult(other))
        assertFalse(state.savedForLater(other))
        assertFalse(state.showsGame(saved, focused = true))

        vm.revealResult(saved)
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(saved, focused = false))
        assertFalse(vm.uiState.value.offersRevealResult(saved))
        assertEquals(listOf(saved.eventId), ended.map { it.eventId })
        // What is stored ends the protection on every surface.
        val after = protection.value.copy(games = SpoilerProtection.ended(protection.value.games, ended.single(), now))
        assertFalse(PlayerCards.protects(after, target.league, embiid.bio.team, saved))

        // A game that is not protected has nothing to reveal: nothing is stored.
        vm.revealResult(other)
        runCurrent()
        assertEquals(1, ended.size)
    }

    @Test
    fun `your team's hidden final under Hide until I reveal - Reveal result shows it without focus (#550)`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val last = embiid.lastGames[0]
        val now = (last.startMs ?: 0L) + 60_000L
        val sixers = listOf(FollowedTeam("Philadelphia 76ers", "Basketball"))
        val protection = MutableStateFlow(SpoilerProtection(myTeamsResults = true, followed = sixers, nowMs = now))
        val ended = mutableListOf<ScoreSnapshot>()
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection, endProtection = { ended.add(it) })
        runCurrent()
        assertTrue(vm.uiState.value.offersRevealResult(last))
        assertFalse(vm.uiState.value.savedForLater(last))
        assertFalse(vm.uiState.value.showsGame(last, focused = true))

        vm.revealResult(last)
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(last, focused = false))
        assertEquals(listOf(last.eventId), ended.map { it.eventId })
        // The stored end is an ended entry: "Hide my teams' results" does not protect it again.
        val after = protection.value.copy(games = SpoilerProtection.ended(emptyList(), ended.single(), now))
        assertFalse(PlayerCards.protects(after, target.league, embiid.bio.team, last))
    }

    @Test
    fun `nothing offers Reveal result before the profile's spoiler protection is read (#550)`() = runTest(mainDispatcherRule.dispatcher) {
        val ended = mutableListOf<ScoreSnapshot>()
        val vm = SportsLivePlayerCardViewModel(
            SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, kotlinx.coroutines.flow.emptyFlow(), endProtection = { ended.add(it) }
        )
        runCurrent()
        val game = embiid.lastGames[0]
        assertFalse(vm.uiState.value.offersRevealResult(game))
        vm.revealResult(game)
        runCurrent()
        assertTrue(ended.isEmpty())
        assertFalse(vm.uiState.value.showsGame(game, focused = true))
    }

    @Test
    fun `Reveal result marks the final seen and its stored end survives a Back right after (#550 review F6 F8)`() = runTest(mainDispatcherRule.dispatcher) {
        val saved = embiid.lastGames[0]
        val now = (saved.startMs ?: 0L) + 60_000L
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(ProtectedGame(saved.eventId, null, null, saved.startMs, savedAtMs = now)), nowMs = now))
        val gate = CompletableDeferred<Unit>()
        var written = false
        val seen = mutableListOf<String>()
        val vm = SportsLivePlayerCardViewModel(
            SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection,
            endProtection = { gate.await(); written = true },
            resultSeen = { seen.add(it) }
        )
        runCurrent()
        vm.revealResult(saved)
        runCurrent()
        assertEquals(listOf(saved.eventId), seen)
        // Back: the view model is cleared while the write is still running.
        vm.viewModelScope.cancel()
        gate.complete(Unit)
        runCurrent()
        assertTrue(written)
    }

    @Test
    fun `my teams' protection ends 48 hours after the start on the Player card, Watch later still offers Reveal result (#550)`() = runTest(mainDispatcherRule.dispatcher) {
        val last = embiid.lastGames[0]
        val start = last.startMs!!
        val hour = 3_600_000L
        val sixers = listOf(FollowedTeam("Philadelphia 76ers", "Basketball"))
        val otherGame = embiid.lastGames[1]
        val saved = ProtectedGame(otherGame.eventId, null, null, otherGame.startMs, savedAtMs = start + hour)
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(saved), myTeams = true, followed = sixers, nowMs = start + 47 * hour))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection)
        runCurrent()
        assertTrue(vm.uiState.value.offersRevealResult(last))
        assertFalse(vm.uiState.value.showsGame(last, focused = false))

        protection.value = protection.value.copy(nowMs = start + 49 * hour)
        runCurrent()
        assertFalse(vm.uiState.value.offersRevealResult(last))
        assertTrue(vm.uiState.value.showsGame(last, focused = false))
        // Saved for Watch later: still protected (7 days after saving).
        assertTrue(vm.uiState.value.offersRevealResult(otherGame))
        assertTrue(vm.uiState.value.savedForLater(otherGame))
    }

    @Test
    fun `spoiler-safe opener - after the page's Reveal a protected game still offers Reveal result, the others show (#550)`() = runTest(mainDispatcherRule.dispatcher) {
        val saved = embiid.lastGames[0]
        val other = embiid.lastGames[1]
        val now = (saved.startMs ?: 0L) + 60_000L
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(ProtectedGame(saved.eventId, null, null, saved.startMs, savedAtMs = now)), nowMs = now))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target, spoilerSafe = true), { _, _ -> embiid }, settings, protection)
        runCurrent()
        assertTrue(vm.uiState.value.showsReveal)
        vm.reveal()
        runCurrent()
        assertFalse(vm.uiState.value.showsReveal)
        assertTrue(vm.uiState.value.showsGame(other, focused = false))
        assertFalse(vm.uiState.value.showsGame(saved, focused = true))
        assertTrue(vm.uiState.value.offersRevealResult(saved))
        vm.revealResult(saved)
        runCurrent()
        assertTrue(vm.uiState.value.showsGame(saved, focused = false))
    }

    @Test
    fun `no last game shows before the profile's spoiler protection is read`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, kotlinx.coroutines.flow.emptyFlow())
        runCurrent()
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
        assertFalse(vm.uiState.value.showsGame(embiid.lastGames[0], focused = true))
    }

    @Test
    fun `a failure shows unavailable, without Reveal`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        nextCard = null
        val vm = viewModel()
        runCurrent()
        assertEquals(PlayerCardStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.showsReveal)
    }

    @Test
    fun `turning Scores Off after the card loaded requests nothing more`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel()
        runCurrent()
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        runCurrent()
        assertEquals(1, requests.size)
        assertFalse(vm.uiState.value.showsLastGames)
    }

    @Test
    fun `no request - nothing loads`() = runTest(mainDispatcherRule.dispatcher) {
        val vm = viewModel(request = null)
        runCurrent()
        assertNull(vm.uiState.value.target)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `Game page - a top performer opens a card on a pro or college league, never on EuroLeague`() {
        val nba = GameSummaryFixtures.summary(GameSummaryFixtures.NBA, EspnLeagueMap.NBA, "401909994")
        val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
        val state = SportsLiveGameUiState(event = event, summary = nba)
        val targets = nba.performers.map(gamePlayerTarget(state))
        assertTrue(targets.all { it != null })
        val tatum = targets.first { it!!.name == "J. Tatum" }!!
        assertEquals("4065648", tatum.athleteId)
        val celtics = if (nba.home.short == "BOS") nba.home else nba.away
        assertEquals(celtics.fullName, tatum.team)

        val college = SportsLiveGameUiState(event = event, summary = nba.copy(league = EspnLeagueMap.COLLEGE_BASKETBALL))
        assertTrue(nba.performers.map(gamePlayerTarget(college)).all { it?.league == EspnLeagueMap.COLLEGE_BASKETBALL })
        val euro = SportsLiveGameUiState(event = event, summary = nba.copy(league = EspnLeagueMap.EUROLEAGUE))
        assertTrue(nba.performers.map(gamePlayerTarget(euro)).all { it == null })
        // Not loaded yet: nothing to open.
        assertTrue(nba.performers.map(gamePlayerTarget(SportsLiveGameUiState(event = event))).all { it == null })
    }

    @Test
    fun `Game page - a Box score row opens its player's card, with the side's team and the league`() {
        val nba = GameSummaryFixtures.summary(GameSummaryFixtures.NBA, EspnLeagueMap.NBA, "401909994")
        val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
        val state = SportsLiveGameUiState(event = event, summary = nba)
        val boston = nba.boxScore.first { it.team == "BOS" }
        val tatumRow = boston.tables.single().rows.first { it.player == "J. Tatum" }
        val celtics = if (boston.side == ScoreSide.HOME) nba.home else nba.away
        assertEquals(
            PlayerCardTarget(EspnLeagueMap.NBA, "4065648", "J. Tatum", celtics.fullName),
            gameBoxScoreTarget(state)(boston.side, tatumRow)
        )
        // Every played row of this game opens a card.
        assertTrue(nba.boxScore.all { team -> team.tables.all { table -> table.rows.all { gameBoxScoreTarget(state)(team.side, it) != null } } })

        // No athlete id, a league ESPN has no athletes for, or no summary yet: no card.
        assertNull(gameBoxScoreTarget(state)(boston.side, tatumRow.copy(athleteId = null)))
        assertNull(gameBoxScoreTarget(state)(boston.side, tatumRow.copy(athleteId = " ")))
        val euro = SportsLiveGameUiState(event = event, summary = nba.copy(league = EspnLeagueMap.EUROLEAGUE))
        assertNull(gameBoxScoreTarget(euro)(boston.side, tatumRow))
        // A college box score row opens one (BUG11: NCAAM rows did nothing).
        val college = SportsLiveGameUiState(event = event, summary = nba.copy(league = EspnLeagueMap.COLLEGE_BASKETBALL))
        assertEquals(EspnLeagueMap.COLLEGE_BASKETBALL, gameBoxScoreTarget(college)(boston.side, tatumRow)?.league)
        assertNull(gameBoxScoreTarget(SportsLiveGameUiState(event = event))(boston.side, tatumRow))
    }

    @Test
    fun `Player card request - a Box score row, a performer and a leader each carry the athlete and league`() {
        val nba = GameSummaryFixtures.summary(GameSummaryFixtures.NBA, EspnLeagueMap.NBA, "401909994")
        val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
        val state = SportsLiveGameUiState(event = event, summary = nba, spoilerSafe = true)
        val row = nba.boxScore.first().tables.single().rows.first()
        val fromRow = SportsLivePlayerCardRequest(gameBoxScoreTarget(state)(nba.boxScore.first().side, row)!!, spoilerSafe = state.spoilerSafe)
        assertEquals(row.athleteId, fromRow.target.athleteId)
        assertEquals(EspnLeagueMap.NBA, fromRow.target.league)
        // A Game page opened spoiler-safe keeps the card's last games hidden.
        assertTrue(fromRow.spoilerSafe)

        val performer = nba.performers.first()
        val fromPerformer = gamePlayerTarget(state)(performer)!!
        assertEquals(performer.athleteId, fromPerformer.athleteId)
        assertEquals(EspnLeagueMap.NBA, fromPerformer.league)

        val leader = TeamLeader("Points", "T. Maxey", "G", "26.5", athleteId = "4431678")
        val sixers = TeamRef(EspnLeagueMap.NBA, "20", event, ScoreSide.HOME)
        assertEquals(PlayerCardTarget(EspnLeagueMap.NBA, "4431678", "T. Maxey", sixers.name), PlayerCards.targetFor(leader, sixers))
        assertNull(PlayerCards.targetFor(leader.copy(athleteId = null), sixers))
    }

    @Test
    fun `a failed Player card offers Try again that loads it afresh (#97)`() = runTest(mainDispatcherRule.dispatcher) {
        nextCard = null
        val vm = viewModel()
        runCurrent()
        assertEquals(PlayerCardStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)

        vm.retry()
        runCurrent()
        assertEquals(2, requests.size)
        assertEquals(PlayerCardStatus.FAILED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)

        nextCard = embiid
        vm.retry()
        runCurrent()
        assertEquals(3, requests.size)
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
        assertEquals(embiid, vm.uiState.value.card)
    }

    @Test
    fun `a retry cut short by Scores Off leaves no Trying behind - Reveal then loads on the skeleton (review R7)`() = runTest(mainDispatcherRule.dispatcher) {
        nextCard = null
        val vm = viewModel()
        runCurrent()
        assertEquals(PlayerCardStatus.FAILED, vm.uiState.value.status)

        gate = CompletableDeferred()
        nextCard = embiid
        vm.retry()
        runCurrent()
        assertTrue(vm.uiState.value.retrying)

        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        runCurrent()
        assertFalse(vm.uiState.value.retrying)

        vm.reveal()
        runCurrent()
        assertEquals(PlayerCardStatus.LOADING, vm.uiState.value.status)
        assertFalse(vm.uiState.value.retrying)
        gate!!.complete(Unit)
        runCurrent()
        assertEquals(PlayerCardStatus.READY, vm.uiState.value.status)
    }

    // #549: Hide until I reveal on the Player card uses Results' dwell and key guard, so focus passing a row shows nothing.

    @Test
    fun `549 - Hide until I reveal - focus passing under the dwell never shows a last game, holding it does after a D-pad press`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val vm = viewModel()
        runCurrent()
        val games = embiid.lastGames.take(3)
        val guard = ResultsRevealGuard()
        // Arriving on the first game by itself starts nothing.
        vm.onGameFocus(guard.focusTarget(games[0].eventId))
        advanceTimeBy(5 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.gamesRevealed.value.isEmpty())
        // Down, Down, Down: each row holds focus for less than the dwell, none shows its score as focus passes.
        for (game in games) {
            vm.onGameFocus(teamListKeyDownTarget(guard, game.eventId, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS - 1); runCurrent()
            assertFalse(vm.uiState.value.showsGame(game, vm.gamesRevealed.value.contains(game.eventId)))
        }
        assertTrue(vm.gamesRevealed.value.isEmpty())
        // Held for the whole dwell, the last row shows.
        advanceTimeBy(1); runCurrent()
        assertEquals(setOf(games.last().eventId), vm.gamesRevealed.value)
        assertTrue(vm.uiState.value.showsGame(games.last(), vm.gamesRevealed.value.contains(games.last().eventId)))
        assertFalse(vm.uiState.value.showsGame(games.first(), vm.gamesRevealed.value.contains(games.first().eventId)))
    }

    @Test
    fun `549 - a lone last game focused on entry reveals after a D-pad press on it, never after OK, a protected one never`() = runTest(mainDispatcherRule.dispatcher) {
        settings.value = ScoreSettings(mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val saved = embiid.lastGames[0]
        val now = (saved.startMs ?: 0L) + 60_000L
        val protection = MutableStateFlow(SpoilerProtection(games = listOf(ProtectedGame(saved.eventId, null, null, saved.startMs, savedAtMs = now)), nowMs = now))
        val vm = SportsLivePlayerCardViewModel(SportsLivePlayerCardRequest(target), { _, _ -> embiid }, settings, protection)
        runCurrent()
        val lone = embiid.lastGames[1]
        val guard = ResultsRevealGuard()
        // OK on it neither arms the guard nor starts the dwell.
        vm.onGameFocus(teamListKeyDownTarget(guard, lone.eventId, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        advanceTimeBy(5 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertTrue(vm.gamesRevealed.value.isEmpty())
        // Down with nowhere to go still starts its dwell.
        vm.onGameFocus(teamListKeyDownTarget(guard, lone.eventId, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        advanceTimeBy(ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(setOf(lone.eventId), vm.gamesRevealed.value)
        // A protected game's dwell never starts.
        vm.onGameFocus(saved.eventId)
        advanceTimeBy(5 * ResultSpoilerReveal.REVEAL_AFTER_MS); runCurrent()
        assertEquals(setOf(lone.eventId), vm.gamesRevealed.value)
    }

    /** What the screen's key handler hands the view model ([teamListKeyDown]) for [keyCode] while [focused] holds focus. */
    private fun teamListKeyDownTarget(guard: ResultsRevealGuard, focused: String, keyCode: Int): String? {
        var target: String? = null
        teamListKeyDown(guard, focused, keyCode) { target = it }
        return target
    }
}
