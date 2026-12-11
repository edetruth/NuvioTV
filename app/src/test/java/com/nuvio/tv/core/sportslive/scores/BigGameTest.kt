package com.nuvio.tv.core.sportslive.scores

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The big-game score per sport (#137), rank display, Games to watch and the reason lines. */
class BigGameTest {

    private fun team(
        name: String,
        id: String? = null,
        rank: Int? = null,
        record: String? = null,
        form: String? = null
    ) = ScoreTeam(id, null, name, name, name, null, null, null, emptyList(), record = record, rank = rank, form = form)

    private fun game(
        league: EspnLeague,
        away: ScoreTeam,
        home: ScoreTeam,
        broadcasts: List<String> = emptyList(),
        headline: String? = null,
        seasonType: Int? = 2,
        spread: Double? = null,
        individual: IndividualResult? = null
    ) = ScoreSnapshot(
        eventId = "${away.displayName}@${home.displayName}",
        league = league,
        startMs = 0L,
        state = ScoreState.PRE,
        clockText = null,
        isFinal = false,
        home = home,
        away = away,
        broadcasts = broadcasts,
        headline = headline,
        seasonType = seasonType,
        spread = spread,
        individual = individual
    )

    private val strings = BigGameStrings(
        versus = "%1\$s vs %2\$s",
        topFour = "Top-4 clash",
        relegation = "Relegation battle",
        derby = "Derby",
        playoffs = "Playoffs",
        separator = " · ",
        ordinal = BigGameText::englishOrdinal
    )

    private fun line(rating: BigGameRating) = BigGameText.line(rating.reasons, strings)

    private val cbb = EspnLeagueMap.COLLEGE_BASKETBALL

    // ---- College ----

    @Test
    fun `college - two ranked teams make a big game, the higher the ranks the bigger`() {
        val top = BigGame.rate(game(cbb, team("Florida", rank = 1), team("Houston", rank = 8)))
        val lower = BigGame.rate(game(cbb, team("Kansas", rank = 18), team("Texas", rank = 24)))
        assertTrue(top.isBig)
        assertTrue(top.score > lower.score)
        assertEquals("#1 vs #8", line(top))
    }

    @Test
    fun `college - the reason line adds national TV and the event's name`() {
        val rating = BigGame.rate(
            game(cbb, team("Kansas", rank = 11), team("Houston", rank = 8), broadcasts = listOf("ESPN"), headline = "Players Era 8 - Championship")
        )
        assertEquals("#8 vs #11 · ESPN · Players Era 8 - Championship", line(rating))
    }

    @Test
    fun `college - one ranked team is named, unranked games are not big`() {
        val one = BigGame.rate(game(cbb, team("Southern Utah"), team("Texas", rank = 6)))
        assertEquals("#6 Texas", line(one))
        assertFalse(one.isBig)
        // ESPN's 99 is "unranked" and never reaches a team ([EspnScoreProvider.rankOf]).
        assertNull(EspnScoreProvider.rankOf(EspnCuratedRankDto(99)))
        assertEquals(0.0, BigGame.rate(game(cbb, team("A"), team("B"))).score, 0.0)
    }

    // ---- Pro ----

    @Test
    fun `pro - two winning records and two top places are big, records read away first`() {
        val nba = EspnLeagueMap.NBA
        val standings = mapOf("1" to TeamStanding(1, 15, "East"), "2" to TeamStanding(3, 15, "East"))
        val rating = BigGame.rate(game(nba, team("Cavaliers", "2", record = "12-3"), team("Grizzlies", "1", record = "11-4")), standings)
        assertTrue(rating.isBig)
        assertEquals("1st vs 3rd · 12–3 vs 11–4", line(rating))
    }

    @Test
    fun `pro - a losing record or too few games is no big game, the postseason is`() {
        val nfl = EspnLeagueMap.NFL
        assertFalse(BigGame.rate(game(nfl, team("A", record = "8-7"), team("B", record = "11-4"))).isBig)
        assertFalse(BigGame.rate(game(nfl, team("A", record = "2-0"), team("B", record = "3-0"))).isBig)
        val playoffs = BigGame.rate(game(nfl, team("A", record = "8-7"), team("B", record = "9-6"), seasonType = 3, broadcasts = listOf("CBS")))
        assertTrue(playoffs.isBig)
        assertEquals("Playoffs · CBS", line(playoffs))
    }

    @Test
    fun `pro - a regional channel adds nothing, a close spread adds a little`() {
        val nba = EspnLeagueMap.NBA
        val base = BigGame.rate(game(nba, team("A"), team("B"))).score
        assertEquals(base, BigGame.rate(game(nba, team("A"), team("B"), broadcasts = listOf("DAZN MEM", "KUNP 16"))).score, 0.0)
        assertTrue(BigGame.rate(game(nba, team("A"), team("B"), spread = -2.5)).score > base)
        assertEquals(base, BigGame.rate(game(nba, team("A"), team("B"), spread = -6.5)).score, 0.0)
    }

    @Test
    fun `a followed team is boosted, never made big by that alone`() {
        val nba = EspnLeagueMap.NBA
        val plain = BigGame.rate(game(nba, team("A"), team("B")))
        val followed = BigGame.rate(game(nba, team("A"), team("B")), followed = true)
        assertTrue(followed.score > plain.score)
        assertFalse(followed.isBig)
    }

    // ---- Soccer ----

    private val epl = EspnLeague("soccer", "eng.1")

    @Test
    fun `soccer - a title clash, a top-four race and a relegation six-pointer`() {
        fun rated(home: Int, away: Int) = BigGame.rate(
            game(epl, team("Away", "a"), team("Home", "h")),
            mapOf("h" to TeamStanding(home, 20, null), "a" to TeamStanding(away, 20, null))
        )
        assertEquals("1st vs 2nd", line(rated(1, 2)))
        assertTrue(rated(1, 2).isBig)
        assertEquals("Top-4 clash", line(rated(3, 5)))
        assertEquals("Relegation battle", line(rated(17, 19)))
        assertEquals("", line(rated(9, 12)))
    }

    @Test
    fun `soccer - a curated derby is big, form adds a little`() {
        val derby = BigGame.rate(game(epl, team("Tottenham Hotspur"), team("Arsenal")), emptyMap())
        assertEquals("Derby", line(derby))
        assertTrue(BigGame.isDerby(game(epl, team("Everton"), team("Liverpool"))))
        assertFalse(BigGame.isDerby(game(epl, team("Everton"), team("Arsenal"))))
        val inForm = BigGame.rate(game(epl, team("A", form = "WWWWW"), team("B", form = "WWWDW")))
        val outOfForm = BigGame.rate(game(epl, team("A", form = "LLLLL"), team("B", form = "LLDLL")))
        assertTrue(inForm.score > outOfForm.score)
    }

    // ---- Tennis ----

    private fun tennis(first: Int?, second: Int?, round: String?) = TennisMatch(
        round,
        listOf(TennisPlayer("Jannik Sinner", false, emptyList(), rank = first), TennisPlayer("Carlos Alcaraz", false, emptyList(), rank = second)),
        TennisEnding.COMPLETED,
        live = true
    )

    @Test
    fun `tennis - both rankings and the round, a final weighing most`() {
        val atp = EspnLeagueMap.ATP
        val semi = BigGame.rate(game(atp, team("x"), team("y"), individual = tennis(2, 1, "Semifinal")))
        assertTrue(semi.isBig)
        assertEquals("#1 vs #2 · Semifinal", line(semi))
        val final = BigGame.rate(game(atp, team("x"), team("y"), individual = tennis(2, 1, "Final")))
        val early = BigGame.rate(game(atp, team("x"), team("y"), individual = tennis(2, 1, "Round 1")))
        assertTrue(final.score > semi.score && semi.score > early.score)
        assertFalse(BigGame.rate(game(atp, team("x"), team("y"), individual = tennis(140, 212, "Round 1"))).isBig)
        assertEquals(1, BigGame.roundPoints("Quarterfinal"))
        assertEquals(0, BigGame.roundPoints("Group Stage"))
    }

    // #905: a scheduled tournament final read "Final" under its row and on the panel, as if it were over. A round or note
    // that is a game status word on its own never shows bare: a future game must never read as over.
    @Test
    fun `a scheduled tennis final never reads Final, it reads Tournament final`() {
        val atp = EspnLeagueMap.ATP
        val final = BigGame.rate(game(atp, team("x"), team("y"), individual = tennis(2, 1, "Final")))
        assertEquals("#1 vs #2 · Tournament final", line(final))
        assertEquals(3, BigGame.roundPoints("Final"))
    }

    @Test
    fun `an event note that is only a status word never reads as one`() {
        assertEquals("Tournament final", BigGameText.piece(BigGameReason(BigGameReasonKind.EVENT, "Finals"), strings))
        assertNull(BigGameText.piece(BigGameReason(BigGameReasonKind.EVENT, "Postponed"), strings))
        assertNull(BigGameText.piece(BigGameReason(BigGameReasonKind.ROUND, " live "), strings))
        // A name that merely contains the word stays as it is.
        assertEquals("FA Cup Final", BigGameText.piece(BigGameReason(BigGameReasonKind.EVENT, "FA Cup Final"), strings))
        assertEquals("Semifinal", BigGameText.piece(BigGameReason(BigGameReasonKind.ROUND, "Semifinal"), strings))
        assertEquals("ESPN", BigGameText.piece(BigGameReason(BigGameReasonKind.NETWORK, "ESPN"), strings))
    }

    @Test
    fun `the stage's tennis round reads the same way`() {
        assertEquals("Tournament final", RoundLabel.of("Final"))
        assertEquals("Tournament final", RoundLabel.of(" FINALS "))
        assertEquals("Quarterfinal", RoundLabel.of("Quarterfinal"))
        assertNull(RoundLabel.of("Full-time"))
        assertNull(RoundLabel.of("  "))
    }

    // #905 review B5: Kotlin's lowercase() is locale-free (Locale.ROOT), so a Turkish TV still folds "FINAL" and "LIVE".
    @Test
    fun `status words fold the same on a Turkish TV`() {
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            assertEquals("Tournament final", RoundLabel.of("FINAL"))
            assertNull(RoundLabel.of("LIVE"))
            assertNull(RoundLabel.of("IN PROGRESS"))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    // ---- Rank display ----

    @Test
    fun `ranks show for ranked college teams anywhere, tennis off the rows, pro never`() {
        assertEquals(3, RankDisplay.rank(cbb, 3))
        assertEquals(25, RankDisplay.rank(EspnLeagueMap.COLLEGE_FOOTBALL, 25))
        assertNull(RankDisplay.rank(cbb, 26))
        assertNull(RankDisplay.rank(cbb, null))
        assertNull(RankDisplay.rank(EspnLeagueMap.NBA, 3))
        assertEquals(140, RankDisplay.rank(EspnLeagueMap.ATP, 140))
        assertTrue(RankDisplay.onRows(cbb))
        assertFalse(RankDisplay.onRows(EspnLeagueMap.ATP))
        assertFalse(RankDisplay.onRows(EspnLeagueMap.NFL))
        assertEquals("#3", RankDisplay.label(3))
    }

    @Test
    fun `a drawn card carries a ranked college team's rank, a pro team's never`() {
        val event = game(cbb, team("Arizona", rank = 12), team("UConn", rank = 3))
        val art = GameArt.ofEvent(event)
        assertEquals(12, art.first.rank)
        assertEquals(3, art.second.rank)
        assertTrue(art.ranksOnRows)
        val pro = GameArt.ofEvent(game(EspnLeagueMap.NBA, team("A", rank = 3), team("B")))
        assertNull(pro.first.rank)
        assertFalse(pro.ranksOnRows)
    }

    // ---- Games to watch ----

    @Test
    fun `games to watch - at most three, biggest first, only big games with a reason`() {
        val games = listOf(
            game(cbb, team("A", rank = 20), team("B", rank = 22)),
            game(cbb, team("C", rank = 1), team("D", rank = 2)),
            game(cbb, team("E"), team("F")),
            game(cbb, team("G", rank = 5), team("H", rank = 9)),
            game(cbb, team("I", rank = 10), team("J", rank = 12))
        )
        val picks = GamesToWatch.pick(games) { BigGame.rate(it) }
        assertEquals(GamesToWatch.MAX, picks.size)
        assertEquals(listOf("C@D", "G@H", "I@J"), picks.map { "${it.first.away.displayName}@${it.first.home.displayName}" })
        assertEquals(listOf("#1 vs #2", "#5 vs #9", "#10 vs #12"), picks.map { line(it.second) })
        assertTrue(GamesToWatch.pick(listOf(games[2])) { BigGame.rate(it) }.isEmpty())
    }

    @Test
    fun `games to watch - shown soonest first, the stakes score only picks which, ties keep stakes order`() {
        fun name(g: ScoreSnapshot) = "${g.away.displayName}@${g.home.displayName}"
        // Listed out of start order; the weakest game (A@B) starts earliest and must still be dropped.
        val games = listOf(
            game(cbb, team("C", rank = 1), team("D", rank = 2)),
            game(cbb, team("G", rank = 5), team("H", rank = 9)),
            game(cbb, team("I", rank = 10), team("J", rank = 12)),
            game(cbb, team("M", rank = 6), team("N", rank = 8)),
            game(cbb, team("A", rank = 20), team("B", rank = 22))
        )
        val starts = mapOf("C" to 20 * 60L, "G" to 19 * 60L + 20, "I" to 12 * 60L, "M" to 12 * 60L, "A" to 11 * 60L)
        val byStakes = GamesToWatch.pick(games) { BigGame.rate(it) }.map { name(it.first) }
        assertEquals(3, byStakes.size)
        assertFalse(byStakes.contains("A@B"))
        val picks = GamesToWatch.pick(games, start = { starts.getValue(it.away.displayName.orEmpty()) }) { BigGame.rate(it) }.map { name(it.first) }
        assertEquals(byStakes.sortedBy { starts.getValue(it.substringBefore('@')) }, picks)
        val tied = picks.filter { starts.getValue(it.substringBefore('@')) == 12 * 60L }
        assertEquals(byStakes.filter { it in tied }, tied)
    }

    @Test
    fun `games to watch - a followed team's game needs to be big too`() {
        val plain = game(EspnLeagueMap.NBA, team("A"), team("B"))
        assertTrue(GamesToWatch.pick(listOf(plain)) { BigGame.rate(it, followed = true) }.isEmpty())
    }

    @Test
    fun `ordinals and long event names read well`() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd"), listOf(1, 2, 3, 4, 11, 12, 13, 21, 22).map(BigGameText::englishOrdinal))
        assertEquals("Players Era 8", BigGame.eventName(" Players Era 8 "))
        assertNull(BigGame.eventName(" "))
        assertEquals("ESPN", BigGame.nationalNetwork(listOf("ESPN+", "ESPN")))
        assertNull(BigGame.nationalNetwork(listOf("SECN+", "BlazerVision")))
    }
    /**
     * Case 7 on #1292 (#1293, PRE == IN): the main card's rating reads only what cannot move once a game is under way, so a
     * real game rated before kickoff and rated in play (score, clock, a live line) is the same, and a spread never counts.
     */
    @Test
    fun `the main card rating of a game in play equals its pre-game rating`() {
        val slates = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA) +
            EspnFixtures.events(EspnFixtures.CBB_LIVE_20261117, EspnLeagueMap.COLLEGE_BASKETBALL) +
            EspnFixtures.events(EspnFixtures.CFB_FBS_20261120, EspnLeagueMap.COLLEGE_FOOTBALL) +
            EspnFixtures.events(EspnFixtures.ENG1_20261108, EspnFixtures.ENG1) +
            EspnFixtures.events(EspnFixtures.SOCCER_ALL_LIVE_20261117, EspnLeague("soccer", "all"))
        assertTrue("fixtures hold 20 events, got ${slates.size}", slates.size >= 20)
        val rated = slates.map { event ->
            val pre = event.copy(state = ScoreState.PRE, clockText = null, isFinal = false, spread = -2.5,
                home = event.home.copy(score = null), away = event.away.copy(score = null))
            val inPlay = event.copy(state = ScoreState.IN, clockText = "Q3 4:12", isFinal = false, spread = 14.5,
                home = event.home.copy(score = 71), away = event.away.copy(score = 40))
            assertEquals(event.eventId, BigGame.pregameScore(pre), BigGame.pregameScore(inPlay), 0.0)
            assertEquals(event.eventId, BigGame.pregameScore(event.copy(spread = null)), BigGame.pregameScore(pre), 0.0)
            BigGame.pregameScore(pre)
        }
        // Not vacuous: real slates carry ranks, records, channels or notes that rate.
        assertTrue(rated.any { it > 0.0 })
    }

    @Test
    fun `the main card rating never carries the followed boost or a spread`() {
        val game = game(EspnLeagueMap.NBA, team("A", record = "12-3"), team("B", record = "11-4"), spread = -1.5)
        assertEquals(BigGame.rate(game.copy(spread = null), followed = false).score, BigGame.pregameScore(game), 0.0)
        assertTrue(BigGame.rate(game, followed = true).score > BigGame.pregameScore(game))
    }
}
