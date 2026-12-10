package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #1228 (feed-lab pass 2026-12-10 10:01): copies of one game shown as two or three rows. C1 one game written in four
 * languages; C2 the sides reversed with a feed letter on one side. Guards: a letter that is a squad (A side, B reserve,
 * W women's) and same-pair games at other times stay apart.
 */
class SportsLiveDuplicateGamesTest {

    private val start = Instant.parse("2026-12-10T19:15:00Z").toEpochMilli()
    private val before = start - 60 * 60_000L
    private val order = listOf("a", "b", "c", "d")

    private val nfl = TeamDirectory().apply {
        put(EspnLeagueMap.NFL, TeamDirectory.parse(EspnFixtures.json("espn_teams_nfl_20261118.json"), EspnFixtures.moshi)!!, fetchedAt = 1L)
    }

    private fun game(addon: String, name: String, sport: String?, at: Long = start, live: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = "$addon-$name-$at", type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = addon, addonName = addon, addonBaseUrl = "https://example.invalid", catalogKey = "$addon:tv:live",
        catalogName = "Events", kind = SportsLiveKind.EVENTS, isLive = live, isChannel = false,
        startMs = at, sport = sport, startHasTimeOfDay = true,
        teams = SportsLiveTeams.parse(name)
    )

    private fun merge(items: List<SportsLiveItem>, nowMs: Long = before, events: SportsLiveMatchedEvents = SportsLiveMatchedEvents()) =
        SportsLiveItemBucketer.merge(items, order, nowMs, nfl, events)

    // ---- C1: one game, four languages ----

    private val handball = listOf(
        game("a", "DANMARK vs ROMANIA", "Other Sports"),
        game("b", "HANDBOLLS-EM DANMARK vs RUMÄNIEN", "Other Sports"),
        game("c", "KÄSIPALLON EM-KISAT TANSKA vs ROMANIA", "Other Sports"),
        game("d", "DÄNEMARK vs RUMÄNIEN", "Other Sports")
    )

    @Test
    fun `C1 one game written in Danish, Swedish, Finnish and German is one row`() {
        assertEquals(4, merge(handball).single().sourceCount)
        // Folded as some addons write it.
        assertEquals(1, merge(listOf(handball[0], game("b", "DANEMARK vs RUMANIEN", "Other Sports"))).size)
    }

    @Test
    fun `C1 after kick-off the four copies are still one row`() {
        val live = handball.map { it.copy(isLive = true) }
        assertEquals(4, merge(live, nowMs = start + 10 * 60_000L).single().sourceCount)
    }

    // ---- C2: reversed sides, a feed letter on one side ----

    private val full = game("b", "New England Patriots vs Minnesota Vikings", "American Football")
    private val lettered = game("a", "Vikings vs Patriots A", "American Football")

    @Test
    fun `C2 reversed sides with a feed letter on one side are one row shown as the copy with team logos`() {
        val row = merge(listOf(lettered, full)).single()
        assertEquals(2, row.sourceCount)
        assertEquals("New England Patriots vs Minnesota Vikings", row.meta.name)
        assertEquals(full.teams, row.teams)
    }

    @Test
    fun `C2 transitions an ESPN match landing and kick-off keep one row`() {
        val first = SportsLiveItemBucketer.mergeIncremental(null, listOf(lettered, full), order, before, stamp = 1L, directory = nfl,
            matchedEvents = SportsLiveMatchedEvents())
        assertEquals(1, first.output.size)
        // The NFL copy matches ESPN's game (revision bump): the list is built again.
        val events = SportsLiveMatchedEvents().apply { record(listOf(full.streamKey), nflGame, before) }
        val rebuilt = SportsLiveItemBucketer.mergeIncremental(first, listOf(lettered, full), order, before + 60_000L, stamp = 1L,
            directory = nfl, matchedEvents = events)
        assertEquals("New England Patriots vs Minnesota Vikings", rebuilt.output.single().meta.name)
        // Upcoming to Live at kick-off.
        val live = listOf(lettered.copy(isLive = true), full.copy(isLive = true))
        assertEquals("New England Patriots vs Minnesota Vikings", merge(live, nowMs = start + 5 * 60_000L, events = events).single().meta.name)
    }

    @Test
    fun `C2 F1 the copy shown for its logos never takes away the sport a copy states`() {
        for (sport in listOf(null, "Other Sports")) {
            val row = merge(listOf(game("a", "Vikings vs Patriots A", "NFL"), full.copy(sport = sport))).single()
            assertEquals("New England Patriots vs Minnesota Vikings", row.meta.name)
            assertEquals("NFL", row.sport)
        }
    }

    @Test
    fun `C2 F3 a lettered full name and a nickname-only copy are one row`() {
        val rows = merge(listOf(game("a", "Vikings vs New England Patriots A", "American Football"),
            game("b", "Patriots vs Vikings", "American Football")))
        assertEquals(1, rows.size)
    }

    private val nflGame = ScoreSnapshot(
        eventId = "ne-min", league = EspnLeagueMap.NFL, startMs = start, state = ScoreState.PRE, clockText = null, isFinal = false,
        home = ScoreTeam(id = "17", abbreviation = "NE", displayName = "New England Patriots", shortDisplayName = "Patriots",
            name = "Patriots", location = "New England", logo = null, score = null, linescores = emptyList()),
        away = ScoreTeam(id = "16", abbreviation = "MIN", displayName = "Minnesota Vikings", shortDisplayName = "Vikings",
            name = "Vikings", location = "Minnesota", logo = null, score = null, linescores = emptyList())
    )

    // ---- Guards: these stay apart ----

    @Test
    fun `guard a B feed is a reserve word and its later copy stays apart`() {
        val b = game("c", "Vikings vs Patriots B", "American Football", at = start + 105 * 60_000L)
        assertEquals(2, merge(listOf(full, b)).size)
        // Even at one time a B side is never cut.
        assertEquals(2, merge(listOf(full, game("c", "Vikings vs Patriots B", "American Football"))).size)
    }

    @Test
    fun `guard an A side on both sides is a squad, not a feed letter`() {
        assertEquals(2, merge(listOf(game("a", "India A vs England A", "Cricket"), game("b", "India vs England", "Cricket"))).size)
    }

    @Test
    fun `guard a B team and a W side stay apart from the first team`() {
        assertEquals(2, merge(listOf(game("a", "Barcelona B vs Sevilla", "Soccer"), game("b", "Barcelona vs Sevilla", "Soccer"))).size)
        assertEquals(2, merge(listOf(game("a", "Arsenal W vs Chelsea W", "Soccer"), game("b", "Arsenal vs Chelsea", "Soccer"))).size)
        assertEquals(2, merge(listOf(game("a", "Arsenal W vs Chelsea", "Soccer"), game("b", "Arsenal vs Chelsea", "Soccer"))).size)
    }

    @Test
    fun `guard a doubleheader and a mens and womens game of one pair stay apart`() {
        val day = Instant.parse("2026-12-10T13:05:00Z").toEpochMilli()
        val first = game("a", "New York Yankees vs Boston Red Sox", "Baseball", at = day)
        val second = game("b", "New York Yankees vs Boston Red Sox", "Baseball", at = day + (5 * 60 + 35) * 60_000L)
        assertEquals(2, merge(listOf(first, second), nowMs = day - 60_000L).size)
        val men = game("a", "Duke vs North Carolina", "Men's College Basketball", at = start)
        val women = game("b", "Duke vs North Carolina", "Women's College Basketball", at = start + 120 * 60_000L)
        assertEquals(2, merge(listOf(men, women)).size)
    }
}
