package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SportsResults
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * #263 MD1 Catch Up (part A): the score-free builder of Matchday's Catch Up pill, from today's and yesterday's finals and
 * the Replays bucket. Cases (a)-(i) of the plan's spoiler checklist (#1249, #343, #90).
 */
class SportsLiveCatchUpTodayTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    // Pacers at 76ers (18:00Z, final 124-131) and Knicks at Raptors (23:00Z), both final, on ESPN's 2026-11-15.
    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val finals = nba.filter { it.state == ScoreState.POST && it.isFinal }
    private val pacersGame = nba.first { it.eventId == "401909985" }
    private val knicksGame = nba.first { it.eventId == "401909990" }

    // ESPN's 2026-11-16 (07:00 US Eastern): Today is the 16th, Yesterday the 15th.
    private val now = ms("2026-11-16T12:00:00Z")
    private val finalsByDay = mapOf(SportsResults.TODAY to emptyList(), SportsResults.YESTERDAY to finals)
    private val matchup: (ScoreSnapshot) -> String = { "${it.away.catchUpName} at ${it.home.catchUpName}" }

    private fun replay(
        name: String,
        start: String? = "2026-11-15T18:00:00Z",
        addonId: String = "a",
        type: ContentType = ContentType.UNKNOWN,
        alternates: List<SportsLiveItem> = emptyList(),
        followed: Boolean = false
    ) = SportsLiveItem(
        meta = MetaPreview(
            id = "$addonId:$name", type = type, rawType = if (type == ContentType.UNKNOWN) "sport" else type.toApiString(), name = name, poster = "https://example.invalid/p.jpg",
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = "Final 124-131",
            releaseInfo = null, imdbRating = null, genres = listOf("Basketball")
        ),
        addonId = addonId, addonName = addonId, addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Replays",
        kind = SportsLiveKind.REPLAY, isLive = false, isChannel = false,
        startMs = start?.let(::ms), sport = "Basketball", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name),
        alternates = alternates, followed = followed
    )

    private val scoredReplay = replay("Indiana Pacers vs Philadelphia 76ers 124-131")
    private val otReplay = replay("Indiana Pacers vs Philadelphia 76ers (OT)", addonId = "b")
    private val pensReplay = replay("Arsenal vs Chelsea 1-1 (aet, 4-2 pens)", addonId = "c")

    private fun build(
        mode: ScoresMode? = ScoresMode.SHOW,
        replays: List<SportsLiveItem> = listOf(scoredReplay, otReplay, pensReplay),
        matches: Map<String, ScoreSnapshot> = mapOf(scoredReplay.streamKey to pacersGame, otReplay.streamKey to pacersGame),
        protection: SpoilerProtection = SpoilerProtection(nowMs = now),
        finals: Map<Int, List<ScoreSnapshot>> = finalsByDay
    ) = catchUpTodayOf(finals, replays, matches, mode, protection, now, matchup)

    private fun CatchUpToday.texts(): List<String> = entries.flatMap { entry ->
        listOfNotNull(entry.title, entry.league, entry.logoArt?.league) +
            listOfNotNull(entry.logoArt?.first, entry.logoArt?.second).flatMap { listOfNotNull(it.name, it.short, it.shortName, it.record) }
    }

    @Test
    fun `a - no entry text carries a score or how it ended under any setting or protection`() {
        val saved = SpoilerProtection(games = listOf(ProtectedGame(pacersGame.eventId, null, null, pacersGame.startMs, savedAtMs = now - 60_000L)), nowMs = now)
        val myTeams = SpoilerProtection(myTeams = true, followed = listOf(FollowedTeam("Indiana Pacers", "Basketball")), nowMs = now)
        val spoiler = Regex("""124|131|\bOT\b|pens|aet|\d+\s*-\s*\d+""", RegexOption.IGNORE_CASE)
        for (mode in ScoresMode.entries) {
            for (protection in listOf(SpoilerProtection(nowMs = now), saved, myTeams)) {
                val built = build(mode = mode, protection = protection)
                assertNotNull("$mode", built)
                assertTrue("$mode", built!!.entries.isNotEmpty())
                built.texts().forEach { assertFalse("$mode $protection: $it", spoiler.containsMatchIn(it)) }
            }
        }
    }

    @Test
    fun `b - Scores Off lists no finals and keeps the replays masked`() {
        val built = build(mode = ScoresMode.OFF)!!
        assertTrue(built.entries.none { it.kind == CatchUpTodayKind.FINAL_NO_REPLAY })
        // No ESPN game is used under Off: every replay is listed on its own, masked, with no logos.
        val listed = built.entries.flatMap { it.replays }.map { it.streamKey }.toSet()
        assertEquals(setOf(scoredReplay.streamKey, otReplay.streamKey, pensReplay.streamKey), listed)
        assertTrue(built.entries.all { it.kind == CatchUpTodayKind.REPLAY && it.logoArt == null })
        assertTrue(built.entries.none { it.title.contains("124") || it.title.contains("OT") || it.title.contains("pens") })
    }

    @Test
    fun `c - nothing is built until the Scores setting is read`() {
        assertNull(build(mode = null))
    }

    @Test
    fun `d - under Show an unmatched replay is still masked and a matched one is named by ESPN`() {
        val unmatched = replay("Team A 2-1 Team B", addonId = "d")
        val built = build(replays = listOf(scoredReplay, unmatched), matches = mapOf(scoredReplay.streamKey to pacersGame))!!
        val other = built.entries.single { unmatched in it.replays }
        assertTrue(other.title, other.title.contains("Team A") && other.title.contains("–"))
        assertFalse(other.title, other.title.contains(Regex("""\d""")))
        val matched = built.entries.single { scoredReplay in it.replays }
        assertEquals("Indiana Pacers at Philadelphia 76ers", matched.title)
    }

    @Test
    fun `e - team folders and replays outside Today and Yesterday are left out`() {
        val folder = replay("Indiana Pacers", type = ContentType.SERIES, addonId = "f")
        val old = replay("Team C vs Team D", start = "2026-11-13T18:00:00Z", addonId = "g")
        val undated = replay("Team E vs Team F", start = null, addonId = "h")
        val today = replay("Team G vs Team H", start = "2026-11-16T11:00:00Z", addonId = "i")
        val built = build(replays = listOf(folder, old, undated, today), matches = emptyMap())!!
        val listed = built.entries.flatMap { it.replays }
        assertEquals(listOf(today), listed)
        // An individual sport's final has no sides to name: left out.
        val solo = pacersGame.copy(eventId = "solo", individual = com.nuvio.tv.core.sportslive.scores.RaceResult(null, emptyList()))
        val withSolo = build(replays = emptyList(), matches = emptyMap(), finals = mapOf(SportsResults.TODAY to listOf(solo)))!!
        assertTrue(withSolo.entries.isEmpty())
    }

    @Test
    fun `f - a final and its replays are one entry, the item first, then its alternates, then other sources`() {
        val alternate = replay("Indiana Pacers vs Philadelphia 76ers", addonId = "x")
        val first = replay("Indiana Pacers vs Philadelphia 76ers HD", alternates = listOf(alternate))
        val second = replay("Pacers vs 76ers", addonId = "y")
        val built = build(replays = listOf(first, second), matches = mapOf(first.streamKey to pacersGame, second.streamKey to pacersGame))!!
        val pacers = built.entries.filter { it.key.contains(pacersGame.eventId) }
        assertEquals(1, pacers.size)
        assertEquals(CatchUpTodayKind.REPLAY, pacers.single().kind)
        assertEquals(listOf(first, alternate, second), pacers.single().replays)
        // The other finals have no replay yet.
        assertTrue(built.entries.filter { it.key != pacers.single().key }.all { it.kind == CatchUpTodayKind.FINAL_NO_REPLAY })
    }

    @Test
    fun `g - a shelf lists saved games first, then followed teams, then the newest`() {
        val protection = SpoilerProtection(
            games = listOf(ProtectedGame(pacersGame.eventId, null, null, pacersGame.startMs, savedAtMs = now - 60_000L)),
            followed = listOf(FollowedTeam("New York Knicks", "Basketball")),
            nowMs = now
        )
        val built = build(replays = emptyList(), matches = emptyMap(), protection = protection)!!
        val yesterday = built.shelves.single { it.kind == CatchUpShelfKind.YESTERDAY }.entries
        assertEquals(pacersGame.eventId, yesterday.first().key.substringAfter("|"))
        assertTrue(yesterday.first().saved)
        // Newest first among the rest (two 23:00Z games share a start).
        val rest = yesterday.drop(1).map { it.startMs!! }
        assertEquals(rest.sortedDescending(), rest)
        // The followed team's game is on Your teams.
        val yours = built.shelves.single { it.kind == CatchUpShelfKind.YOUR_TEAMS }.entries
        assertEquals(listOf(knicksGame.eventId), yours.map { it.key.substringAfter("|") })
        assertTrue(yours.single().followed)
    }

    @Test
    fun `h - an unmatched replay has no logos and a matched game's logos carry no records`() {
        val recorded = pacersGame.copy(away = pacersGame.away.copy(record = "10-2"), home = pacersGame.home.copy(record = "3-9"))
        val unmatched = replay("Team A vs Team B", addonId = "d")
        val built = build(
            replays = listOf(scoredReplay, unmatched),
            matches = mapOf(scoredReplay.streamKey to recorded),
            finals = mapOf(SportsResults.YESTERDAY to listOf(recorded))
        )!!
        assertNull(built.entries.single { unmatched in it.replays }.logoArt)
        val art = built.entries.single { scoredReplay in it.replays }.logoArt!!
        assertNull(art.first.record)
        assertNull(art.second.record)
        assertEquals("Indiana Pacers", art.first.name)
    }

    @Test
    fun `i - a shelf holds at most 30 games`() {
        val many = (0 until 31).map { pacersGame.copy(eventId = "e$it", startMs = pacersGame.startMs!! + it * 60_000L) }
        val built = build(replays = emptyList(), matches = emptyMap(), finals = mapOf(SportsResults.YESTERDAY to many))!!
        assertEquals(30, built.shelves.single { it.kind == CatchUpShelfKind.YESTERDAY }.entries.size)
    }
}
