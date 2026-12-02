package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #719 (owner 2026-12-02): a card whose sport is unknown or only inferred takes a game only within ±45 min of its start,
 * never the ±14 h time-off match (#181); a card whose own texts name its sport keeps both.
 */
class SportStatedMatchTest {

    private val start = "2026-11-29T17:00:00Z"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private fun game(at: String, id: String = "g", league: EspnLeague = EspnLeague("soccer", "esp.1")) = ScoreSnapshot(
        eventId = id, league = league, startMs = ms(at), state = ScoreState.PRE, clockText = null, isFinal = false,
        home = team("Real Madrid"), away = team("Barcelona")
    )

    private fun item(
        title: String = "Real Madrid vs Barcelona",
        sport: String? = null,
        genres: List<String> = emptyList(),
        catalog: String = "Live",
        inferred: Boolean = false,
        alternates: List<SportsLiveItem> = emptyList()
    ) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$sport|$genres|$catalog|$inferred", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = ms(start), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title), sportInferred = inferred, alternates = alternates
    )

    // A fresh matcher per question: it remembers a card's match by its key.
    private fun match(item: SportsLiveItem, vararg events: ScoreSnapshot): String? =
        ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard.from(item)!!, events.toList(), ms(start))?.eventId

    @Test
    fun `which cards state their sport`() {
        assertTrue(ScoreCard.statesSport(item(sport = "Soccer")))
        assertTrue(ScoreCard.statesSport(item(genres = listOf("Basketball"), sport = "Basketball")))
        assertTrue(ScoreCard.statesSport(item(title = "LaLiga - Real Madrid vs Barcelona")))
        assertTrue(ScoreCard.statesSport(item(sport = "Handball")))
        // No sport, or the catalog's name only (#ruling: knownSport), or one the lists inferred.
        assertFalse(ScoreCard.statesSport(item()))
        assertFalse(ScoreCard.statesSport(item(sport = "Other Sports", genres = listOf("Other Sports"))))
        assertFalse(ScoreCard.statesSport(item(sport = "LaLiga", catalog = "LaLiga")))
        assertFalse(ScoreCard.statesSport(item(sport = "LaLiga", genres = listOf("LaLiga"), inferred = true)))
        // A merged copy that states it is enough.
        assertTrue(ScoreCard.statesSport(item(sport = "LaLiga", inferred = true, alternates = listOf(item(sport = "Soccer")))))
    }

    @Test
    fun `near window - an unstated card takes the game within 45 min only`() {
        assertEquals("g", match(item(), game("2026-11-29T17:10:00Z")))
        assertEquals("g", match(item(), game("2026-11-29T17:45:00Z")))
        assertNull(match(item(), game("2026-11-29T19:30:00Z")))
        assertNull(match(item(), game("2026-11-29T14:30:00Z")))
        // A stated sport keeps the 3 h window.
        assertEquals("g", match(item(sport = "Soccer"), game("2026-11-29T19:30:00Z")))
    }

    @Test
    fun `an inferred sport never takes the time-off match, a stated one keeps it (181)`() {
        val later = game("2026-11-29T23:00:00Z")
        assertNull(match(item(sport = "LaLiga", inferred = true), later))
        assertEquals("g", match(item(sport = "Soccer", genres = listOf("Soccer")), later))
        assertNull(match(item(), later))
    }

    @Test
    fun `an inferred copy from the lists is marked so`() {
        val raw = item()
        assertFalse(raw.sportInferred)
        assertTrue(raw.copy(sport = "LaLiga", sportInferred = true).let { !ScoreCard.statesSport(it) })
    }

    @Test
    fun `a remembered match is dropped when the card's sport stops being stated`() {
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val teams = SportsLiveTeams.parse("Real Madrid vs Barcelona")!!
        val stated = ScoreCard("k", teams, ms(start), hasTimeOfDay = true)
        val g = game("2026-11-29T19:30:00Z")
        assertEquals("g", matcher.match(stated, listOf(g), ms(start))?.eventId)
        assertNull(matcher.match(stated.copy(sportStated = false), listOf(g), ms(start)))
    }
}
