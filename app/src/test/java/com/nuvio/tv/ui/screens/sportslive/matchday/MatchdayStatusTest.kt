package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveTags
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.ScoreDetails
import com.nuvio.tv.core.sportslive.scores.ScoreDetailsBuilder
import com.nuvio.tv.core.sportslive.scores.ScoreDetailsStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.TennisEnding
import com.nuvio.tv.core.sportslive.scores.TennisMatch
import com.nuvio.tv.core.sportslive.scores.TennisPlayer
import com.nuvio.tv.core.sportslive.scores.TennisSets
import com.nuvio.tv.core.sportslive.scores.TennisSet
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.GameIdentities
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.ScoreboardScores
import com.nuvio.tv.ui.screens.sportslive.guideRowOf
import com.nuvio.tv.ui.screens.sportslive.panelLineOf
import com.nuvio.tv.ui.screens.sportslive.scoreboardScoresOf
import com.nuvio.tv.ui.screens.sportslive.stageArtStatus
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoardInputs
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoardScores
import com.nuvio.tv.ui.screens.sportslive.agendaTimeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M3 (#322): a Matchday card's words come from its tier, so only a confirmed game ever reads LIVE. Rows as Classic builds them. */
class MatchdayStatusTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
    private val inPlay = event.copy(
        state = ScoreState.IN, isFinal = false, clockText = "Q3 4:12",
        home = event.home.copy(score = 80), away = event.away.copy(score = 88)
    )

    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
        chip = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    )

    private fun item(name: String, sport: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = START, sport = sport, startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private val word: (SportsLiveSportKind) -> String = { it.name.lowercase().replaceFirstChar(Char::uppercase) }

    // The card's and the stage's tag is Classic's boardTagText: the game identity's tag (#1057 F2).
    private fun matchdayCardTag(row: ScoreboardRow, label: (SportsLiveSportKind) -> String, plain: SportsLiveSportKind?): String? =
        GameIdentities.of(row, label, plain).tag.takeIf { it.isNotBlank() }

    private val pacers = item("Pacers @ 76ers", "Basketball")

    private fun row(
        item: SportsLiveItem = pacers,
        snapshot: ScoreSnapshot? = null,
        mode: ScoresMode = ScoresMode.SHOW,
        protection: SpoilerProtection = SpoilerProtection()
    ): ScoreboardRow = SportsLiveBoard.build(
        SportsLiveBoardInputs(
            tab = SportsLiveTab.LIVE_NOW, filter = null, items = listOf(item),
            scores = SportsLiveBoardScores(
                scores = snapshot?.let { mapOf(item.streamKey to protection.stamp(it)) }.orEmpty(), mode = mode, protection = protection
            ),
            ended = emptyMap(), excitement = emptyMap(), followed = emptyList(), clockMs = NOW, logoRevision = 0
        )
    ).rows!!.single()

    private fun protect(snapshot: ScoreSnapshot) =
        SpoilerProtection(games = listOf(ProtectedGame(snapshot.eventId, null, null, null, savedAtMs = NOW - 1)), nowMs = NOW)

    private fun status(row: ScoreboardRow, kickoff: String? = "8:30 PM") =
        matchdayStatusOf(MatchdayGame(row, matchdayTierOf(row)), strings, ended = "Ended", kickoff = kickoff, nowMs = NOW)

    @Test
    fun `a confirmed game reads LIVE with its clock and score`() {
        assertEquals(MatchdayStatus("LIVE", "4:12 · Q3", ScoreboardScores.Shown(88, 80, leader = 0), live = true), status(row(snapshot = inPlay)))
    }

    @Test
    fun `only tier LIVE reads LIVE`() {
        val confirmed = row(snapshot = inPlay)
        // Every status, on a row that still carries a live chip and Classic's LIVE group.
        val others = listOf(
            GameStatus.Live(null), GameStatus.ProbablyLive(START), GameStatus.ProbablyLive(null), GameStatus.Checking(START),
            GameStatus.Checking(null), GameStatus.StartingSoon(NOW + 1, 0 to 1), GameStatus.Upcoming(null, false),
            GameStatus.Postponed("Delayed", mayResume = true), GameStatus.Postponed("Delayed", mayResume = true, wasIn = false),
            GameStatus.Final(event), GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW)), GameStatus.Postponed("Postponed")
        )
        for (other in others) {
            val shown = status(confirmed.copy(status = other))
            assertFalse("$other", shown.live)
            assertFalse("$other", listOf(shown.word, shown.detail).any { it?.contains("LIVE") == true })
            assertNull("$other", shown.score)
            assertTrue("$other: no clock", shown.detail?.contains("4:12") != true)
        }
        assertTrue(status(confirmed).live)
    }

    @Test
    fun `a game called off reads ESPN's word with no score and no LIVE`() {
        val called = row(snapshot = inPlay).copy(status = GameStatus.Postponed("Cancelled"))
        val shown = status(called)
        assertEquals(MatchdayTier.CALLED_OFF, matchdayTierOf(called))
        assertEquals("Cancelled", shown.word)
        assertFalse(shown.live)
        assertNull(shown.score)
        assertEquals("Postponed", status(called.copy(status = GameStatus.Postponed(null))).word)
    }

    @Test
    fun `listed live reads Probably live with no score`() {
        val listed = row()
        // MD3 (#1219): Classic builds Probably live for an unmatched listed game now; the truth pass's Live(null) reads the same.
        assertEquals(GameStatus.ProbablyLive(START), listed.status)
        val started = "Started ${agendaTimeText(START)}"
        assertEquals(MatchdayStatus("Probably live", started), status(listed))
        assertEquals(MatchdayStatus("Probably live", started), status(listed.copy(status = GameStatus.Live(null))))
        assertEquals(MatchdayStatus("Probably live", "No start time"), status(listed.copy(status = GameStatus.ProbablyLive(null))))
    }

    @Test
    fun `a Probably live game a player of ours plays reads Watching and its start`() {
        val listed = MatchdayGame(row(), MatchdayTier.PROBABLY_LIVE)
        assertTrue(isWatching(listed, pacers))
        val started = "Started ${agendaTimeText(START)}"
        assertEquals(MatchdayStatus("Watching", started), matchdayStatusOf(listed, strings, "Ended", null, NOW, watching = "Watching"))
        // With no player, or another game playing, the card reads as before.
        assertEquals(MatchdayStatus("Probably live", started), matchdayStatusOf(listed, strings, "Ended", null, NOW, watching = null))
        assertFalse(isWatching(listed, item("Lakers @ Celtics", "Basketball")))
        // A delay keeps ESPN's word even while watched.
        val delayed = MatchdayGame(row().copy(status = GameStatus.Postponed("Delayed", true)), MatchdayTier.PROBABLY_LIVE)
        assertEquals("Delayed", matchdayStatusOf(delayed, strings, "Ended", null, NOW, watching = "Watching").word)
    }

    @Test
    fun `a game waiting for ESPN reads its start, as in Classic`() {
        val started = "Started ${agendaTimeText(START)}"
        assertEquals(MatchdayStatus(started), status(row().copy(status = GameStatus.Checking(START))))
        assertEquals(MatchdayStatus("Checking score…"), status(row().copy(status = GameStatus.Checking(null))))
        assertEquals(MatchdayStatus(started), status(row().copy(awaitingScore = true)))
    }

    @Test
    fun `hidden and protected show no score and no clock`() {
        val hidden = MatchdayStatus("LIVE", "Score hidden", score = null, live = true)
        assertEquals(hidden, status(row(snapshot = inPlay, mode = ScoresMode.HIDE_UNTIL_FOCUSED)))
        val saved = row(snapshot = inPlay, protection = protect(inPlay))
        assertEquals(ScoreChip.Hidden, saved.chip)
        assertEquals(hidden, status(saved))
    }

    @Test
    fun `a live game with no score and no clock says why, never a bare LIVE (1027)`() {
        val bare = row(snapshot = inPlay).copy(chip = ScoreChip.Live(clock = null, score = null))
        val game = MatchdayGame(bare, MatchdayTier.LIVE)
        val noScore = MatchdayStatus("LIVE", strings.listedLive, live = true)
        assertEquals(noScore, matchdayStatusOf(game, strings, "Ended", "8:30 PM", NOW))
        assertEquals(MatchdayStatus("LIVE", "Watching", live = true), matchdayStatusOf(game, strings, "Ended", "8:30 PM", NOW, watching = "Watching"))
        assertEquals(noScore, matchdayStatusOf(game.copy(row = bare.copy(chip = null)), strings, "Ended", "8:30 PM", NOW))
        // A clock alone is still a reason: it shows.
        val clockOnly = game.copy(row = bare.copy(chip = ScoreChip.Live(clock = "67'", score = null)))
        assertNull(matchdayStatusOf(clockOnly, strings, "Ended", null, NOW, watching = "Watching").score)
    }

    private fun liveOf(item: SportsLiveItem, mode: ScoresMode = ScoresMode.SHOW): MatchdayGame =
        MatchdayGame(row(item, mode = mode), MatchdayTier.LIVE)

    private fun statusOf(game: MatchdayGame, watching: String? = null) =
        matchdayStatusOf(game, strings, "Ended", "8:30 PM", NOW, watching)

    @Test
    fun `a live golf event says Live and its start time, never No score yet`() {
        val golf = liveOf(item("Masters Tournament Round 3", "Golf"))
        assertTrue(matchdayNoScoreEvent(golf.row))
        val shown = statusOf(golf)
        assertEquals(MatchdayStatus("LIVE", "Started ${agendaTimeText(START)}", live = true), shown)
        assertEquals(shown, statusOf(golf, watching = "Watching"))
    }

    @Test
    fun `a live race says Live and its start time`() {
        val race = liveOf(item("Formula 1 Monaco Grand Prix", "Motorsport"))
        assertTrue(matchdayNoScoreEvent(race.row))
        assertEquals(MatchdayStatus("LIVE", "Started ${agendaTimeText(START)}", live = true), statusOf(race))
    }

    @Test
    fun `a live fight has no crest boxes and no score slot`() {
        val fight = liveOf(item("UFC Fight Night Smith vs Jones", "MMA"))
        // The card and the stage draw the sport's icon and the title when this holds; the status carries no score.
        assertTrue(matchdayNoScoreEvent(fight.row))
        assertNull(statusOf(fight).score)
        assertTrue(matchdayNoScoreEvent(liveOf(item("Boxing Smith vs Jones", "Boxing")).row))
    }

    @Test
    fun `a no-score event under hidden scores still has its start time and no score`() {
        val golf = liveOf(item("Masters Tournament Round 3", "Golf"), mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val shown = statusOf(golf)
        assertEquals("LIVE", shown.word)
        assertNull(shown.score)
        assertEquals("Started ${agendaTimeText(START)}", shown.detail)
    }

    @Test
    fun `a no-score event asks for no crest pair and a team game keeps its art (1158)`() {
        val fight = liveOf(item("UFC Fight Night Smith vs Jones", "MMA"))
        assertNull(matchdayLogoArt(fight.row))
        val team = row()
        assertTrue(team.art === matchdayLogoArt(team))
    }

    @Test
    fun `team sports keep No score yet`() {
        val bare = row(snapshot = inPlay).copy(chip = null)
        assertFalse(matchdayNoScoreEvent(bare))
        assertFalse(matchdayNoScoreEvent(row(item("India vs Australia T20", "Cricket"))))
        assertEquals(MatchdayStatus("LIVE", strings.listedLive, live = true), statusOf(MatchdayGame(bare, MatchdayTier.LIVE)))
    }

    @Test
    fun `clock-only status shows the clock`() {
        val bare = row(snapshot = inPlay).copy(chip = ScoreChip.Live(clock = "67'", score = null))
        val shown = matchdayStatusOf(MatchdayGame(bare, MatchdayTier.LIVE), strings, "Ended", null, NOW, watching = "Watching")
        assertEquals("LIVE", shown.word)
        assertTrue("clock: ${shown.detail}", shown.detail?.contains("67'") == true)
        assertFalse(shown.detail == "Watching")
    }

    @Test
    fun `Score hidden wins over Watching`() {
        val hidden = row(snapshot = inPlay, mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val shown = matchdayStatusOf(MatchdayGame(hidden, MatchdayTier.LIVE), strings, "Ended", null, NOW, watching = "Watching")
        assertEquals(MatchdayStatus("LIVE", "Score hidden", score = null, live = true), shown)
    }

    @Test
    fun `back from the player the stage reads watching then the score once the player closes (1027)`() {
        val bare = row(snapshot = inPlay).copy(chip = ScoreChip.Live(clock = null, score = null))
        val game = MatchdayGame(bare, MatchdayTier.LIVE)
        val other = MatchdayGame(row(item("Lakers @ Celtics", "Basketball"), inPlay), MatchdayTier.LIVE)
        // The mini player plays this game: the withheld score says why. Another game's card does not.
        assertTrue(isWatching(game, pacers))
        assertFalse(isWatching(other, pacers))
        assertFalse(isWatching(game, null))
        fun word(g: MatchdayGame, playing: SportsLiveItem?) =
            matchdayStatusOf(g, strings, "Ended", null, NOW, watching = "Watching".takeIf { isWatching(g, playing) })
        assertEquals("Watching", word(game, pacers).detail)
        // The same game after the mini player closes, read again from the current state: no stale wording, its score is back.
        val back = MatchdayGame(row(snapshot = inPlay), MatchdayTier.LIVE)
        val after = word(back, null)
        assertNotNull(after.score)
        assertEquals("4:12 · Q3", after.detail)
    }

    @Test
    fun `a watched game that ended meanwhile says Ended, never Watching (1027)`() {
        val ended = MatchdayGame(row(snapshot = inPlay), MatchdayTier.ENDED)
        assertEquals(MatchdayStatus("Ended"), matchdayStatusOf(ended, strings, "Ended", null, NOW, watching = "Watching"))
    }

    @Test
    fun `a delay reads its own word and a game to come its start`() {
        val delayed = GameStatus.Postponed("Rain Delay", mayResume = true)
        assertEquals(MatchdayStatus("Delayed"), status(row().copy(status = delayed)))
        assertEquals(MatchdayStatus("Delayed", "8:30 PM"), status(row().copy(status = delayed.copy(wasIn = false))))
        val soon = row().copy(status = GameStatus.StartingSoon(NOW + 60_000, 0 to 1), startsIn = 0 to 1)
        assertEquals(MatchdayStatus("8:30 PM", "in 1 min"), status(soon))
        assertEquals(MatchdayStatus("No start time"), status(row().copy(status = GameStatus.Upcoming(null, false)), kickoff = null))
    }

    @Test
    fun `start-minute card has no empty line`() {
        // Starting soon past its start (a held layout keeps the card): the "in N min" line would be blank (#1029 item 3).
        val past = row().copy(status = GameStatus.StartingSoon(NOW - 60_000, 0 to 1), startsIn = 0 to 1)
        val shown = status(past)
        assertEquals(MatchdayStatus("Started 8:30 PM"), shown)
        // Still ahead: the countdown shows, derived from the status's own start (a row built a minute ago is not trusted).
        val ahead = row().copy(status = GameStatus.StartingSoon(NOW + 5 * 60_000, 0 to 9), startsIn = 0 to 9)
        assertEquals(MatchdayStatus("8:30 PM", "in 5 min"), status(ahead))
        // No known time of day: no invented start.
        assertEquals(MatchdayStatus("No start time"), status(past, kickoff = null))
    }

    @Test
    fun `probably-live card first line is the tag`() {
        val shelf = "Probably live"
        val plain = MatchdayStatus("Probably live", "Started 2:00 PM")
        assertEquals(MatchdayCardHead(MatchdayStatus("NBA", "Started 2:00 PM"), null), matchdayCardHead(plain, shelf, "NBA"))
        // No tag known: the words stay, so the card never loses its first line.
        assertEquals(MatchdayCardHead(plain, null), matchdayCardHead(plain, shelf, null))
        // A card in another shelf (held there after its game went probably live) keeps the words and the tag beside them.
        assertEquals(MatchdayCardHead(plain, "NBA"), matchdayCardHead(plain, "Live now", "NBA"))
        // Words other than the shelf's own (Delayed, a start time) are information, not a repeat.
        val delayed = MatchdayStatus("Delayed")
        assertEquals(MatchdayCardHead(delayed, "NBA"), matchdayCardHead(delayed, shelf, "NBA"))
    }

    @Test
    fun `a game that ended reads Ended with no score`() {
        assertEquals(MatchdayStatus("Ended"), status(row(snapshot = event)))
        val estimate = GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW))
        assertEquals(MatchdayStatus("Probably ended"), status(row().copy(status = estimate)))
    }

    @Test
    fun `OK on an ended game says Ended and every other game plays`() {
        val ended = row(snapshot = event)
        assertEquals(MatchdayTier.ENDED, matchdayTierOf(ended))
        assertEquals(MatchdayOk.SAY_STATUS, matchdayOkOf(MatchdayGame(ended, MatchdayTier.ENDED)))
        // A final with no ESPN match behind it (a non-estimate JustEnded) says so as well.
        val justEnded = row().copy(status = GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, NOW)))
        assertEquals(MatchdayTier.ENDED, matchdayTierOf(justEnded))
        assertEquals(MatchdayOk.SAY_STATUS, matchdayOkOf(MatchdayGame(justEnded, MatchdayTier.ENDED)))
        // A game only estimated to be over may still be on: OK plays it, as in Classic.
        val estimate = row().copy(status = GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW)))
        assertEquals(MatchdayOk.PLAY, matchdayOkOf(MatchdayGame(estimate, matchdayTierOf(estimate))))
        for (live in listOf(row(snapshot = inPlay), row())) assertEquals(MatchdayOk.PLAY, matchdayOkOf(MatchdayGame(live, matchdayTierOf(live))))
    }

    @Test
    fun `OK on Called off shows the line`() {
        // A game called off has nothing to play: OK says its word (Postponed, Cancelled), never a stream attempt (#1057 F4).
        val called = row().copy(status = GameStatus.Postponed("Cancelled"))
        val game = MatchdayGame(called, matchdayTierOf(called))
        assertEquals(MatchdayTier.CALLED_OFF, game.tier)
        assertEquals(MatchdayOk.SAY_STATUS, matchdayOkOf(game))
        assertEquals("Cancelled", status(called).word)
        // A delay that may resume is still a game that may come back: it plays as in Classic.
        val delayed = row().copy(status = GameStatus.Postponed("Rain Delay", mayResume = true))
        assertEquals(MatchdayOk.PLAY, matchdayOkOf(MatchdayGame(delayed, matchdayTierOf(delayed))))
    }

    @Test
    fun `OK on Ended expands mini player playing it`() {
        // The mini player plays this game and its card reads Ended (a held watched game): OK goes back to the player first (#1057 F3).
        val ended = MatchdayGame(row(snapshot = event), MatchdayTier.ENDED)
        assertEquals(MatchdayOk.SAY_STATUS, matchdayOkOf(ended, playingNow = false))
        assertEquals(MatchdayOk.PLAY, matchdayOkOf(ended, playingNow = true))
        val called = MatchdayGame(row().copy(status = GameStatus.Postponed("Cancelled")), MatchdayTier.CALLED_OFF)
        assertEquals(MatchdayOk.PLAY, matchdayOkOf(called, playingNow = true))
    }

    @Test
    fun `a card tag is the league as Classic words it and never a round or a result`() {
        assertEquals("NBA", matchdayCardTag(row(snapshot = inPlay), word, null))
        // Classic's rule for a card with no ESPN league: the sport's word, upper case.
        assertEquals("BASKETBALL", matchdayCardTag(row(), word, SportsLiveSportKind.BASKETBALL))
        assertNull(matchdayCardTag(row(item("Somebody vs Somebody", "other")), word, null))
    }

    @Test
    fun `a tag is the same under Hide and protection and a tennis round is never in it`() {
        val shown = matchdayCardTag(row(snapshot = inPlay), word, null)
        assertEquals(shown, matchdayCardTag(row(snapshot = inPlay, mode = ScoresMode.HIDE_UNTIL_FOCUSED), word, null))
        assertEquals(shown, matchdayCardTag(row(snapshot = inPlay, protection = protect(inPlay)), word, null))
        val a = TennisPlayer("Carlos Alcaraz", false, listOf(TennisSet(6)), setsWon = 1)
        val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(3)))
        fun side(player: TennisPlayer, short: String) = ScoreTeam(
            id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
            logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
        )
        val match = ScoreSnapshot(
            eventId = "tennis-live:2", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.IN, clockText = "1st",
            isFinal = false, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
            individual = TennisMatch("Final", listOf(a, b), TennisEnding.COMPLETED, live = true)
        )
        val tag = matchdayCardTag(row(item("Carlos Alcaraz vs Flavio Cobolli", "Tennis"), match), word, SportsLiveSportKind.TENNIS)
        assertEquals("ATP", tag)
        assertFalse(tag!!.contains("final", ignoreCase = true))
    }

    @Test
    fun `card and stage tag equal boardTagText`() {
        // boardTagText is GameIdentities.of(row).tag: the card and the stage read the same game identity as Classic's rows (#1057 F2).
        val long = row(snapshot = inPlay).copy(leagueTag = "Indian Super League")
        val classic = GameIdentities.of(long, word, null).tag
        assertEquals(classic, matchdayCardTag(long, word, null))
        // A long league comes shortened to the shared vocabulary (rowTagText kept all 19 letters and was cut at 72 dp).
        assertTrue(classic, classic.isNotEmpty() && classic.length <= SportsLiveTags.MAX_CHARS)
    }

    @Test
    fun `a protected tennis match has no set columns`() {
        val a = TennisPlayer("Carlos Alcaraz", false, listOf(TennisSet(6), TennisSet(2)), setsWon = 1)
        val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(3), TennisSet(1)))
        fun side(player: TennisPlayer, short: String) = ScoreTeam(
            id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
            logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
        )
        val match = ScoreSnapshot(
            eventId = "tennis-live:1", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.IN, clockText = "2nd",
            isFinal = false, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
            individual = TennisMatch("Semifinal", listOf(a, b), TennisEnding.COMPLETED, live = true)
        )
        val card = item("Carlos Alcaraz vs Flavio Cobolli", "Tennis")
        // The columns are there when nothing is hidden, so their absence below means something.
        assertNotNull(row(card, match).tennis)
        val saved = row(card, match, protection = protect(match))
        assertNull(saved.tennis)
        assertEquals(MatchdayStatus("LIVE", "Score hidden", score = null, live = true), status(saved))
        assertNull(row(card, match, mode = ScoresMode.HIDE_UNTIL_FOCUSED).tennis)
    }

    @Test
    fun `a live tennis match draws its set columns and none when hidden or protected`() {
        val a = TennisPlayer("Carlos Alcaraz", false, listOf(TennisSet(6), TennisSet(2)), setsWon = 1)
        val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(3), TennisSet(1)))
        fun side(player: TennisPlayer, short: String) = ScoreTeam(
            id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
            logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
        )
        val match = ScoreSnapshot(
            eventId = "tennis-live:2", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.IN, clockText = "2nd",
            isFinal = false, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
            individual = TennisMatch("Semifinal", listOf(a, b), TennisEnding.COMPLETED, live = true)
        )
        val card = item("Carlos Alcaraz vs Flavio Cobolli", "Tennis")
        fun game(row: ScoreboardRow) = MatchdayGame(row, matchdayTierOf(row))
        val shown = row(card, match)
        assertEquals(MatchdayTier.LIVE, game(shown).tier)
        val sets = matchdayTennisOf(game(shown))
        assertNotNull(sets)
        assertEquals(listOf(6, 2), sets!!.first)
        assertEquals(listOf(3, 1), sets.second)
        // Hide before the reveal, a protected game, and a game that is not confirmed live: no columns.
        assertNull(matchdayTennisOf(game(row(card, match, mode = ScoresMode.HIDE_UNTIL_FOCUSED))))
        assertNull(matchdayTennisOf(game(row(card, match, protection = protect(match)))))
        assertNull(matchdayTennisOf(game(shown.copy(status = GameStatus.ProbablyLive(START)))))
        // Not tennis: nothing.
        assertNull(matchdayTennisOf(game(row(snapshot = inPlay))))
    }

    @Test
    fun `live tennis with sets and no chip score has no No-score-yet line`() {
        val a = TennisPlayer("Carlos Alcaraz", false, listOf(TennisSet(6), TennisSet(2)), setsWon = 1)
        val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(3), TennisSet(1)))
        fun side(player: TennisPlayer, short: String) = ScoreTeam(
            id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
            logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
        )
        val match = ScoreSnapshot(
            eventId = "tennis-live:3", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.IN, clockText = "2nd",
            isFinal = false, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
            individual = TennisMatch("Semifinal", listOf(a, b), TennisEnding.COMPLETED, live = true)
        )
        val tennis = row(item("Carlos Alcaraz vs Flavio Cobolli", "Tennis"), match)
        assertNotNull(tennis.tennis)
        // The chip carries no score and no clock, yet the set columns are drawn: the line must not say why there is no score over them.
        val noChip = status(tennis.copy(chip = null))
        assertTrue(noChip.live)
        assertNull(noChip.detail)
        // A game that is not tennis and has no score still says why.
        assertEquals(strings.listedLive, status(row(snapshot = inPlay).copy(chip = null)).detail)
    }

    @Test
    fun `one live tennis match words its score the same on every surface and none when hidden`() {
        val a = TennisPlayer("Carlos Alcaraz", false, listOf(TennisSet(6, won = true), TennisSet(2)), setsWon = 1)
        val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(3), TennisSet(1)))
        fun side(player: TennisPlayer, short: String) = ScoreTeam(
            id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
            logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
        )
        val match = ScoreSnapshot(
            eventId = "tennis-live:1215", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.IN, clockText = null,
            isFinal = false, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
            individual = TennisMatch("Semifinal", listOf(a, b), TennisEnding.COMPLETED, live = true)
        )
        val card = item("Carlos Alcaraz vs Flavio Cobolli", "Tennis")
        val words = "Sets 1–0 · Games 2–1"
        val shown = row(card, match)
        // The chip, the Matchday card and stage line, the guide row, the panel row, the stage's preview and the title.
        assertEquals(words, ScoreChips.text(shown.chip!!, strings.chip))
        assertEquals(words, status(shown).detail)
        assertEquals(words, guideRowOf(shown, strings, kickoff = null, tag = "ATP").score)
        assertEquals(words, (panelLineOf(shown, strings, kickoff = null).scores as ScoreboardScores.Shown).text(strings.chip))
        assertEquals(words, stageArtStatus(shown, strings, kickoff = null).score.let { (it as ScoreboardScores.Shown).text(strings.chip) })
        val details = ScoreDetailsBuilder.of(card, match, ScoresMode.SHOW, revealed = false) as ScoreDetails.Shown
        assertEquals("Alcaraz – Cobolli · $words", ScoreDetailsBuilder.scorelineText(details, SCORE_DETAILS_STRINGS))
        // Hidden or protected: no number on any surface (Scores Off has no chip at all).
        val hidden = row(card, match, mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        assertEquals(ScoreboardScores.Hidden, scoreboardScoresOf(hidden.chip))
        assertNull(guideRowOf(hidden, strings, kickoff = null, tag = "ATP").score)
        assertNull(status(hidden).score)
        assertNull(row(card, match, protection = protect(match)).tennis)
        // A match not in play reads its sets alone, never a games count.
        val over = (match.individual as TennisMatch).copy(live = false)
        assertEquals("Sets 2–1", TennisSets.score(over, true, 2, 1).text(strings.chip))
    }

    @Test
    fun `a card grows with the font scale and five sets use the compact digits`() {
        assertEquals(104f, matchdayScaledHeight(MatchdayCardHeight, 1f).value, 0.01f)
        assertEquals(104f, matchdayScaledHeight(MatchdayCardHeight, 0.85f).value, 0.01f)
        assertEquals(135.2f, matchdayScaledHeight(MatchdayCardHeight, 1.3f).value, 0.01f)
        assertEquals(195f, matchdayScaledHeight(MatchdayStageHeight, 1.3f).value, 0.01f)
        assertFalse(matchdaySetsCompact(3))
        assertTrue(matchdaySetsCompact(5))
    }

    private val SCORE_DETAILS_STRINGS = ScoreDetailsStrings(
        scoreline = "%1\$s %2\$d–%3\$d %4\$s", sides = "%1\$s – %2\$s", overtime = "OT", overtimeN = "%1\$dOT", extraTime = "ET%1\$d",
        shootout = "SO", emptyPeriod = "–", scorer = "%1\$s %2\$s", penalty = "%1\$s (pen)", ownGoal = "%1\$s (OG)", separator = ", "
    )

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val START = NOW - 3_600_000L
    }
}
