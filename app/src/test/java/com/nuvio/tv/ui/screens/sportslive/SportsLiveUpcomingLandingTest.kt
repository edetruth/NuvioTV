package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GamesToWatch
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * #608 (research #607): Upcoming never re-sorts during a visit ([upcomingKeptOn]); a cold open waits for its Today to be
 * answered or a full Games to watch ([upcomingReady]). The visit wiring is tested in SportsLiveViewModelTest.
 */
class SportsLiveUpcomingLandingTest {

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 11, 18, 13, 9, 0, 0, zone).toInstant().toEpochMilli()

    private fun at(hour: Int, day: Int = 18): Long = ZonedDateTime.of(2026, 11, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun item(name: String, startMs: Long) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = listOf("College Basketball")
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Events",
        kind = SportsLiveKind.EVENTS, isLive = false, isChannel = false,
        startMs = startMs, sport = "College Basketball", startHasTimeOfDay = true,
        teams = SportsLiveTeams.parse(name)
    )

    private fun team(name: String, rank: Int?) = ScoreTeam(null, null, name, name, name, null, null, null, emptyList(), rank = rank)

    private fun event(id: String, startMs: Long, home: ScoreTeam, away: ScoreTeam) = ScoreSnapshot(
        eventId = id, league = EspnLeagueMap.COLLEGE_BASKETBALL, startMs = startMs, state = ScoreState.PRE,
        clockText = null, isFinal = false, home = home, away = away
    )

    private val small = item("Iowa vs Purdue", at(19))
    private val big = item("Florida vs Duke", at(20))
    private val other = item("Kansas vs Houston", at(22))
    private val late = item("Texas vs Baylor", at(21))
    private val tomorrow = item("Utah vs Arizona", at(19, day = 19))

    /** Upcoming's scores once its feeds answered: every game matched, Florida vs Duke big ([allBig]: all three). */
    private fun scores(otherStart: Long = at(22), allBig: Boolean = false) = mapOf(
        big.streamKey to event("1", at(20), team("Florida", 1), team("Duke", 2)),
        small.streamKey to event("2", at(19), team("Iowa", 3.takeIf { allBig }), team("Purdue", 4.takeIf { allBig })),
        other.streamKey to event("3", otherStart, team("Kansas", 5.takeIf { allBig }), team("Houston", 6.takeIf { allBig }))
    )

    private fun board(items: List<SportsLiveItem>, scores: Map<String, ScoreSnapshot> = emptyMap()) = SportsLiveBoard.build(
        SportsLiveBoardInputs(
            tab = SportsLiveTab.UPCOMING, filter = null, items = items,
            scores = SportsLiveBoardScores(scores = scores, mode = ScoresMode.SHOW), ended = emptyMap(), excitement = emptyMap(),
            followed = emptyList(), clockMs = now, logoRevision = 0
        ),
        zone
    )

    /** What the viewer sees move: each day, slot (Games to watch or a time) and game in list order. */
    private fun structure(board: SportsLiveBoard): List<String> {
        val agenda = board.agenda!!
        return agenda.days.map { "day ${it.date} pending=${it.pending}" } +
            agenda.slots.map { "slot ${it.day} picks=${it.picks} start=${it.startMs} count=${it.count}" } +
            agenda.games.map { "game ${it.row.item.meta.name} day=${it.day} slot=${it.slot} pick=${it.pick}" }
    }

    private fun names(board: SportsLiveBoard): List<String> = board.agenda!!.games.map { (if (it.pick) "*" else "") + it.row.item.meta.name }

    @Test
    fun `late data after first paint never reorders the visible list`() {
        val items = listOf(small, big, other)
        val first = board(items)
        // Upcoming's scores answer after the first paint: built afresh, Games to watch would go on top.
        val fresh = board(items, scores())
        assertNotEquals(structure(first), structure(fresh))
        val shown = upcomingKeptOn(fresh, first)
        assertEquals(structure(first), structure(shown))
        // Content updates in place: each row is the fresh one.
        assertEquals(fresh.rowOf.getValue(big.streamKey), shown.agenda!!.games.single { it.row.item.streamKey == big.streamKey }.row)
        assertEquals(shown.agenda!!.items, shown.items)
        // The same data again: the shown board itself.
        assertSame(shown, upcomingKeptOn(board(items, scores()), shown))
    }

    @Test
    fun `a game whose start moved keeps its slot and that slot's time`() {
        val items = listOf(small, big, other)
        val first = board(items, scores())
        // ESPN moves Kansas vs Houston from 10 PM to 6 PM: built afresh it would lead the day.
        val moved = board(items, scores(otherStart = at(18)))
        assertEquals("Kansas vs Houston", moved.agenda!!.games.first { !it.pick }.row.item.meta.name)
        val kept = upcomingKeptOn(moved, first)
        assertEquals(structure(first), structure(kept))
        assertEquals(at(22), kept.agenda!!.slots[kept.agenda!!.games.single { it.row.item.streamKey == other.streamKey }.slot].startMs)
    }

    @Test
    fun `a game that left drops in place, a new one waits for the next visit, a later day shows as built`() {
        // Florida vs Duke has left; Texas vs Baylor is new today; tomorrow's day was sorted meanwhile.
        val kept = upcomingKeptOn(board(listOf(small, late, other, tomorrow)), board(listOf(small, big, other)))
        assertEquals(listOf("Iowa vs Purdue", "Kansas vs Houston", "Utah vs Arizona"), names(kept))
        assertEquals(listOf(at(19), at(22), at(19, day = 19)), kept.agenda!!.slots.map { it.startMs })
        assertEquals(2, kept.agenda!!.days.size)
    }

    @Test
    fun `a day whose games all left goes, with no empty tab and list positions intact`() {
        val kept = board(listOf(tomorrow)).agenda!!.keptOn(board(listOf(small, tomorrow)).agenda!!)
        assertEquals(1, kept.days.size)
        assertEquals(1, kept.listIndexOf(0))
        assertEquals(2, kept.entries.size)
    }

    @Test
    fun `Games to watch never grow, never hold a game without its slot row, and drop a game no longer big`() {
        // A new big game waits for the next visit, its pick too.
        val inList = upcomingKeptOn(board(listOf(small, big, other), scores()), board(listOf(small, other)))
        assertTrue(inList.agenda!!.games.none { it.row.item.streamKey == big.streamKey })
        // Late picks wait too.
        assertTrue(upcomingKeptOn(board(listOf(small, big, other), scores()), board(listOf(small, big, other))).agenda!!.games.none { it.pick })
        // A pick no longer big (Scores Off, an unfollow) leaves Games to watch.
        val bare = board(listOf(small, big, other))
        assertTrue(upcomingKeptOn(bare, board(listOf(small, big, other), scores())).agenda!!.games.none { it.pick })
    }

    @Test
    fun `ready when every Today game is matched or confirmed absent, or Games to watch is full`() {
        val built = board(listOf(small, big, tomorrow))
        assertTrue(upcomingReady(built, setOf(small.streamKey, big.streamKey), emptySet()))
        assertFalse(upcomingReady(built, setOf(small.streamKey), emptySet()))
        assertTrue(upcomingReady(built, setOf(small.streamKey), setOf(big.streamKey)))
        // One pick while other feeds are out is not ready; a full Games to watch is.
        val items = listOf(small, big, other)
        assertFalse(upcomingReady(board(items, scores()), setOf(big.streamKey), emptySet()))
        val full = board(items, scores(allBig = true))
        assertEquals(GamesToWatch.MAX, full.agenda!!.slots.first().count)
        assertTrue(upcomingReady(full, emptySet(), emptySet()))
    }
}
