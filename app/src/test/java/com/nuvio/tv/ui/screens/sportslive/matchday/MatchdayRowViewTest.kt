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
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M4-B (#1292): what the rows draw. Subtitles and counts read the row's FULL list, "All N" appears past the cap of 10, "n of N"
 * past 4 cards, and a card past the cap is reached through its row's All N tile (Back never lands on the top).
 */
class MatchdayRowViewTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val live = GameStatus.Live(event)
    private val probably = GameStatus.ProbablyLive(NOW)
    private val soon = GameStatus.StartingSoon(NOW + HOUR, 1 to 0)
    private val over = GameStatus.Final(event)

    private fun game(name: String, status: GameStatus): MatchdayGame {
        val item = SportsLiveItem(
            meta = MetaPreview(
                id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
                releaseInfo = null, imdbRating = null, genres = emptyList()
            ),
            addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
            kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
            startMs = NOW - HOUR, sport = "Basketball", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
        )
        val row = ScoreboardRow(
            item = item, group = ScoreboardGroup.LIVE, chip = null, art = null,
            firstFollowed = false, secondFollowed = false, probablyEnded = false, status = status
        )
        return MatchdayGame(row, matchdayTierOf(row))
    }

    private fun games(n: Int, status: GameStatus, prefix: String = "G") = List(n) { game("$prefix$it", status) }

    private fun layoutOf(slate: List<MatchdayGame>) =
        matchdayLayoutOf(null, slate, 0, SpoilerStamp(ScoresMode.SHOW, myTeams = false, myTeamsResults = false)) { "NBA" }

    // Subtitles (design 1.4, BLOCK 1 and 2)

    @Test
    fun `a subtitle counts every confirmed game of the full row not the drawn ten`() {
        assertEquals(MatchdayRowSubtitle.Live(46), matchdayRowSubtitleOf(games(46, live), scoresOff = false))
    }

    @Test
    fun `a row of only Starting soon games never says live or Probably live`() {
        assertEquals(MatchdayRowSubtitle.Soon, matchdayRowSubtitleOf(games(3, soon), scoresOff = false))
    }

    @Test
    fun `a row of only Probably live games says Probably live`() {
        assertEquals(MatchdayRowSubtitle.ProbablyLive, matchdayRowSubtitleOf(games(2, probably), scoresOff = false))
    }

    @Test
    fun `a confirmed game among Probably live ones counts only the confirmed`() {
        assertEquals(MatchdayRowSubtitle.Live(1), matchdayRowSubtitleOf(games(2, probably) + game("L", live), scoresOff = false))
    }

    @Test
    fun `a row of only ended games has no subtitle`() {
        assertEquals(MatchdayRowSubtitle.None, matchdayRowSubtitleOf(games(2, over), scoresOff = false))
    }

    @Test
    fun `a Soon game and a Probably live game say Probably live first`() {
        assertEquals(MatchdayRowSubtitle.ProbablyLive, matchdayRowSubtitleOf(games(1, soon) + games(1, probably, "P"), scoresOff = false))
    }

    @Test
    fun `with Scores off every row says N games`() {
        assertEquals(MatchdayRowSubtitle.Games(4), matchdayRowSubtitleOf(games(4, probably), scoresOff = true))
        assertEquals(MatchdayRowSubtitle.Games(2), matchdayRowSubtitleOf(games(2, soon), scoresOff = true))
    }

    // Cap and All N (design 1.2)

    @Test
    fun `a row of 46 draws ten cards and an All 46 tile`() {
        val drawn = matchdayDrawnOf(games(46, live))
        assertEquals(10, drawn.cards.size)
        assertEquals(46, drawn.allCount)
        assertEquals("G0", drawn.cards.first().row.item.id)
    }

    @Test
    fun `ten cards or fewer have no All tile and eleven have one`() {
        assertNull(matchdayDrawnOf(games(10, live)).allCount)
        assertEquals(10, matchdayDrawnOf(games(10, live)).cards.size)
        assertNull(matchdayDrawnOf(games(3, live)).allCount)
        assertEquals(11, matchdayDrawnOf(games(11, live)).allCount)
    }

    // n of N (design 1.2)

    @Test
    fun `n of N shows only past four cards and counts the full row`() {
        assertNull(matchdayPositionOf(total = 4, index = 1))
        assertEquals(3 to 7, matchdayPositionOf(total = 7, index = 2))
        assertEquals(12 to 46, matchdayPositionOf(total = 46, index = 11))
    }

    // Focus slots and Back

    @Test
    fun `a card in the first ten is its own focus slot and one past the cap is its rows All tile`() {
        val shown = layoutOf(games(46, live))
        val rows = shown.shelves
        val rowKey = rows.last().key
        val inRow = rows.last().games
        val keyAt = { i: Int -> inRow[i].row.item.streamKey }
        assertEquals(MatchdaySlot.Card(keyAt(0)), shown.slotOf(keyAt(0)))
        assertEquals(MatchdaySlot.Card(keyAt(9)), shown.slotOf(keyAt(9)))
        assertEquals(MatchdaySlot.AllTile(rowKey), shown.slotOf(keyAt(10)))
        assertEquals(MatchdaySlot.AllTile(rowKey), shown.slotOf(keyAt(40)))
    }

    @Test
    fun `the main card is the stage slot and an unknown card has none`() {
        val shown = layoutOf(games(3, live))
        assertEquals(MatchdaySlot.Stage, shown.slotOf(shown.stage!!.row.item.streamKey))
        assertNull(shown.slotOf("nobody"))
    }

    @Test
    fun `LIVE N counts the full row of 46 not the drawn ten`() {
        val shown = layoutOf(games(46, live))
        assertEquals(46, shown.liveCount)
        assertEquals(45, shown.shelves.sumOf { it.games.size })
    }

    private companion object {
        const val NOW = 1_763_200_000_000L
        const val HOUR = 3_600_000L
    }
}
