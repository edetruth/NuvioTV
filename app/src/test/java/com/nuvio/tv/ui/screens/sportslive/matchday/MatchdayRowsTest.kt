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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M4-A (#1292 #1293): the main card pick, the rows (Your Teams, one per league, More live, Starting soon), each game once,
 * the order inside a row, and that a held layout keeps every game's row and place. Case numbers: the plan on #1292.
 */
class MatchdayRowsTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val live = GameStatus.Live(event)
    private val probably = GameStatus.ProbablyLive(NOW)
    private val soon = GameStatus.StartingSoon(NOW + HOUR, 1 to 0)
    private val over = GameStatus.Final(event)

    /** One game of the slate: its name, status, league tag ("" = none), followed or not, and its pre-game rating. */
    private data class G(val name: String, val status: GameStatus, val league: String = "", val followed: Boolean = false, val rating: Double = 0.0)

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

    private fun game(g: G): MatchdayGame {
        val row = ScoreboardRow(
            item = item(g.name), group = ScoreboardGroup.LIVE, chip = null, art = null,
            firstFollowed = g.followed, secondFollowed = false, probablyEnded = false, status = g.status,
            pregameRating = g.rating
        )
        return MatchdayGame(row, matchdayTierOf(row))
    }

    private var leagues: Map<String, String> = emptyMap()

    private fun stamp(mode: ScoresMode = ScoresMode.SHOW) = SpoilerStamp(mode, myTeams = false, myTeamsResults = false)

    private fun layout(vararg slate: G, on: MatchdayLayout? = null, epoch: Int = 0, mode: ScoresMode = ScoresMode.SHOW, applied: Int = 0): MatchdayLayout {
        leagues = leagues + slate.associate { it.name to it.league }
        return matchdayLayoutOf(on, slate.map(::game), epoch, stamp(mode), applied) { row -> leagues[row.item.id].orEmpty() }
    }

    private val MatchdayLayout.stageName get() = stage?.row?.item?.id
    private val MatchdayLayout.rows get() = shelves.map { shelf -> shelf.key to shelf.games.map { it.row.item.id } }

    // Main card (#1293)

    @Test
    fun `case 1 a followed confirmed game beats a higher rated one`() {
        val shown = layout(G("A", live, "NBA", rating = 9.0), G("F", live, "NBA", followed = true, rating = 1.0))
        assertEquals("F", shown.stageName)
    }

    @Test
    fun `case 1 among followed games the higher rating wins`() {
        val shown = layout(G("F1", live, followed = true, rating = 1.0), G("F2", live, followed = true, rating = 4.0), G("A", live, rating = 9.0))
        assertEquals("F2", shown.stageName)
    }

    @Test
    fun `case 2 no followed game, the highest pre-game rating wins`() {
        val shown = layout(G("A", live, rating = 0.0), G("B", live, rating = 5.0), G("C", live, rating = 2.0))
        assertEquals("B", shown.stageName)
    }

    @Test
    fun `case 3 nothing rated, the first confirmed game in board order`() {
        assertEquals("A", layout(G("P", probably), G("A", live), G("B", live)).stageName)
    }

    @Test
    fun `case 4 a tie on rating keeps board order`() {
        assertEquals("A", layout(G("A", live, rating = 3.0), G("B", live, rating = 3.0)).stageName)
    }

    @Test
    fun `case 5 a followed Probably live game never takes the main card`() {
        val shown = layout(G("FP", probably, followed = true, rating = 9.0), G("A", live))
        assertEquals("A", shown.stageName)
        assertEquals(listOf(MatchdayRowKey.YourTeams to listOf("FP")), shown.rows)
    }

    @Test
    fun `case 6 the pick is the same under Show and Hide`() {
        val slate = arrayOf(G("A", live, "NBA", rating = 1.0), G("B", live, "NFL", rating = 6.0), G("F", soon, followed = true))
        assertEquals(layout(*slate).stageName, layout(*slate, mode = ScoresMode.HIDE_UNTIL_FOCUSED).stageName)
        assertEquals(layout(*slate).rows, layout(*slate, mode = ScoresMode.HIDE_UNTIL_FOCUSED).rows)
    }

    // Rows (#1292)

    @Test
    fun `case 8 followed games sit in Your Teams only, first, live before Probably live before Soon`() {
        val shown = layout(
            G("A", live, "NBA"), G("FS", soon, "NBA", followed = true), G("FP", probably, "NBA", followed = true),
            G("FL", live, "NBA", followed = true), G("B", live, "NBA"), G("C", live, "NBA"), G("S", soon, "NBA")
        )
        assertEquals("FL", shown.stageName)
        assertEquals(
            listOf(
                MatchdayRowKey.YourTeams to listOf("FP", "FS"),
                MatchdayRowKey.League("NBA") to listOf("A", "B", "C"),
                MatchdayRowKey.Soon to listOf("S")
            ),
            shown.rows
        )
    }

    @Test
    fun `case 9 with no followed team there is no Your Teams row`() {
        val shown = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", live, "NBA"), G("S", soon))
        assertFalse(shown.shelves.any { it.key == MatchdayRowKey.YourTeams })
        assertTrue(shown.shelves.none { it.games.isEmpty() })
    }

    @Test
    fun `case 10 a league with one game and an untagged game go to More live`() {
        val shown = layout(G("A", live, "NBA"), G("X1", live, "NHL"), G("X2", probably, "NHL"), G("Y", live, "NFL"), G("U", live, ""))
        assertEquals("A", shown.stageName)
        assertEquals(
            listOf(MatchdayRowKey.League("NHL") to listOf("X1", "X2"), MatchdayRowKey.MoreLive to listOf("Y", "U")),
            shown.rows
        )
    }

    @Test
    fun `case 11 the one-game test counts after the main card took its game`() {
        val shown = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("X1", live, "NHL"), G("X2", live, "NHL"))
        assertEquals("A", shown.stageName)
        assertEquals(listOf(MatchdayRowKey.League("NHL") to listOf("X1", "X2"), MatchdayRowKey.MoreLive to listOf("B")), shown.rows)
    }

    @Test
    fun `case 11 the one-game test counts after Your Teams took its games`() {
        val shown = layout(G("Z", live), G("F", live, "NBA", followed = true), G("B", live, "NBA"), G("C", live, "NBA", followed = true))
        assertEquals("F", shown.stageName)
        assertEquals(listOf(MatchdayRowKey.YourTeams to listOf("C"), MatchdayRowKey.MoreLive to listOf("Z", "B")), shown.rows)
    }

    @Test
    fun `case 12 leagues in order of first appearance, More live after them, Starting soon last`() {
        val shown = layout(
            G("S", soon, "NBA"), G("P1", probably, "NHL"), G("A", live, "NBA"), G("M", live, "MLS"), G("B", live, "NBA"),
            G("P2", probably, "NHL"), G("C", live, "NBA")
        )
        assertEquals("A", shown.stageName)
        assertEquals(
            listOf(
                MatchdayRowKey.League("NHL") to listOf("P1", "P2"),
                MatchdayRowKey.League("NBA") to listOf("B", "C"),
                MatchdayRowKey.MoreLive to listOf("M"),
                MatchdayRowKey.Soon to listOf("S")
            ),
            shown.rows
        )
    }

    @Test
    fun `case 13 inside a row confirmed first, then rating, then board order`() {
        val shown = layout(
            G("TOP", live, "X", rating = 9.0), G("P", probably, "NBA", rating = 8.0), G("A", live, "NBA", rating = 1.0),
            G("B", live, "NBA", rating = 4.0), G("C", live, "NBA", rating = 1.0)
        )
        assertEquals("TOP", shown.stageName)
        assertEquals(listOf(MatchdayRowKey.League("NBA") to listOf("B", "A", "C", "P")), shown.rows)
    }

    // Held layout (transitions)

    @Test
    fun `case 14 held, a game keeps its row and place when its tier or rating changes`() {
        val shown = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", probably, "NBA"), G("D", live, "NBA"))
        assertEquals(listOf(MatchdayRowKey.League("NBA") to listOf("B", "D", "C")), shown.rows)
        // Next board: C is confirmed and rated high, B lost ESPN. Nothing moves.
        val held = layout(G("A", live, "NBA"), G("B", probably, "NBA"), G("C", live, "NBA", rating = 9.0), G("D", live, "NBA"), on = shown)
        assertEquals("A", held.stageName)
        assertEquals(shown.rows, held.rows)
        assertEquals(MatchdayTier.LIVE, held.shelves.single().games.last().tier)
    }

    @Test
    fun `case 14 held, a new league waits for N new, then joins as a row`() {
        val shown = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", live, "NBA"))
        val held = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", live, "NBA"), G("X1", live, "NHL"), G("X2", live, "NHL"), on = shown)
        assertEquals(shown.rows, held.rows)
        assertEquals(2, held.pending)
        val applied = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", live, "NBA"), G("X1", live, "NHL"), G("X2", live, "NHL"), on = held, applied = 1)
        assertEquals(
            listOf(MatchdayRowKey.League("NBA") to listOf("B", "C"), MatchdayRowKey.League("NHL") to listOf("X1", "X2")),
            applied.rows
        )
        assertEquals(0, applied.pending)
    }

    @Test
    fun `case 14 held, a followed game stays in Your Teams after it starts`() {
        val shown = layout(G("A", live, "NBA"), G("F", soon, "NBA", followed = true))
        assertEquals(listOf(MatchdayRowKey.YourTeams to listOf("F")), shown.rows)
        val held = layout(G("A", live, "NBA"), G("F", live, "NBA", followed = true), on = shown)
        assertEquals("A", held.stageName)
        assertEquals(listOf(MatchdayRowKey.YourTeams to listOf("F")), held.rows)
    }

    @Test
    fun `case 15 held, a game that ends stays as Ended and leaves on a fresh layout`() {
        val shown = layout(G("A", live, "NBA"), G("B", live, "NBA"), G("C", live, "NBA"))
        val held = layout(G("A", live, "NBA"), G("B", over, "NBA"), G("C", live, "NBA"), on = shown)
        assertEquals(shown.rows, held.rows)
        assertEquals(MatchdayTier.ENDED, held.shelves.single().games.first().tier)
        val fresh = layout(G("A", live, "NBA"), G("B", over, "NBA"), G("C", live, "NBA"), on = held, epoch = 1)
        assertEquals(listOf(MatchdayRowKey.MoreLive to listOf("C")), fresh.rows)
    }

    @Test
    fun `case 16 a busy slate draws each game exactly once`() {
        val tags = listOf("NBA", "NHL", "NFL", "EPL", "", "ATP")
        val statuses = listOf(live, probably, soon, live, over)
        val slate = (0 until 46).map { i ->
            G("g$i", statuses[i % statuses.size], tags[i % tags.size], followed = i % 7 == 0, rating = (i % 5).toDouble())
        }
        val shown = layout(*slate.toTypedArray())
        val drawn = shown.games.map { it.row.item.id }
        assertEquals(drawn.distinct(), drawn)
        val expected = slate.filter { it.status !== over }.map { it.name }.toSet()
        assertEquals(expected, drawn.toSet())
        assertEquals(slate.count { it.status === live }, shown.liveCount)
        assertTrue(shown.shelves.filter { it.key is MatchdayRowKey.League }.all { it.games.size >= 2 })
    }

    @Test
    fun `case 17 another profile lays out afresh with its own followed teams`() {
        val holder = MatchdayLayoutHolder()
        val leagueOf: (ScoreboardRow) -> String = { "NBA" }
        val forA = listOf(G("A", live), G("F", live, followed = true), G("B", live)).map(::game)
        val a = holder.update(MatchdayHub.Ready(forA), 0, stamp(), held = true, profile = 1, leagueOf = leagueOf)!!
        assertEquals("F", a.stageName)
        val forB = listOf(G("A", live), G("F", live), G("B", live)).map(::game)
        val b = holder.update(MatchdayHub.Ready(forB), 0, stamp(), held = true, profile = 2, leagueOf = leagueOf)!!
        assertEquals("A", b.stageName)
        assertEquals(listOf(MatchdayRowKey.League("NBA") to listOf("F", "B")), b.rows)
    }

    private companion object {
        const val NOW = 1_763_200_000_000L
        const val HOUR = 3_600_000L
    }
}
