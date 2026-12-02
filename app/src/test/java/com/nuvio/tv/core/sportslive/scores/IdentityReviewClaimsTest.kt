package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The l32-720 review's BLOCK claims (B1-B5), each reproduced as a test first (tasks/review-l32-720-20261202-1152-gemini.md):
 * an identity the card does not state itself (its sport, its squad) is never supplied by inference or by its catalog.
 */
class IdentityReviewClaimsTest {

    private val start = "2026-11-29T17:00:00Z"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private fun game(home: String, away: String, league: EspnLeague, at: String = start, id: String = "g") = ScoreSnapshot(
        eventId = id, league = league, startMs = ms(at), state = ScoreState.PRE, clockText = null, isFinal = false,
        home = team(home), away = team(away)
    )

    private fun item(
        title: String,
        sport: String? = null,
        genres: List<String> = emptyList(),
        catalog: String = "Live",
        addon: String = "a",
        startMs: Long? = ms(start),
        timed: Boolean = true
    ) = SportsLiveItem(
        meta = MetaPreview(
            id = "$addon|$title|$sport|$genres|$catalog", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = genres
        ),
        addonId = addon, addonName = addon, addonBaseUrl = "https://example.invalid", catalogKey = "c-$catalog", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = startMs, sport = sport,
        startHasTimeOfDay = timed, teams = SportsLiveTeams.parse(title)
    )

    private fun dirTeam(name: String) = DirectoryTeam(id = name, displayName = name, shortName = name, abbreviation = null, location = null, nickname = null, logo = "")

    private val eng1 = EspnLeague("soccer", "eng.1")
    private val directory = TeamDirectory().apply { put(eng1, listOf(dirTeam("Arsenal"), dirTeam("Chelsea")), 0L) }

    private fun match(item: SportsLiveItem, vararg events: ScoreSnapshot): String? =
        ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard.from(item)!!, events.toList(), ms(start))?.eventId

    // B1: the lists' inference never takes away a sport the card stated itself.
    @Test
    fun `B1 a stated sport stays stated after the lists infer its league`() {
        for (stated in listOf(
            item("Arsenal vs Chelsea", sport = "Premier League", genres = listOf("Premier League")),
            item("Arsenal vs Chelsea", sport = "Soccer", genres = listOf("Soccer")),
            item("Arsenal vs Chelsea", sport = "Football", genres = listOf("Football"))
        )) {
            val inferred = SportsLiveSportInference.infer(stated, directory)
            assertTrue(stated.sport, ScoreCard.statesSport(inferred))
            // ±3 h kept: ESPN's game 2 h after its listed start.
            assertEquals(stated.sport, "g", match(inferred, game("Arsenal", "Chelsea", eng1, at = "2026-11-29T19:00:00Z")))
        }
        // A card no source gives a sport is still inferred, and still not stated.
        val plain = SportsLiveSportInference.infer(item("Arsenal vs Chelsea"), directory)
        assertEquals("Premier League", plain.sport)
        assertFalse(ScoreCard.statesSport(plain))
    }

    // B2: a decorated generic word ("🏅 Other Sports") is no sport; a sport word with no ESPN feed ("Handball") is one.
    @Test
    fun `B2 a symbol-prefixed generic sport states no sport, a Handball card does`() {
        assertFalse(ScoreCard.statesSport(item("Simba vs Orlando Pirates", sport = "🏅 Other Sports", genres = listOf("🏅 Other Sports"))))
        assertFalse(ScoreCard.statesSport(item("Simba vs Orlando Pirates", sport = "🔴 Live Events", genres = listOf("🔴 Live Events"))))
        assertFalse(ScoreCard.statesSport(item("Simba vs Orlando Pirates", sport = "PPV", genres = listOf("PPV"))))
        assertTrue(ScoreCard.statesSport(item("Simba vs Orlando Pirates", sport = "🤾 Handball", genres = listOf("🤾 Handball"))))
        // So the decorated "Other Sports" card is held to ±45 min.
        val near = game("Simba", "Orlando Pirates", EspnLeagueMap.SOCCER_ALL, at = "2026-11-29T19:00:00Z")
        assertNull(match(item("Simba vs Orlando Pirates", sport = "🏅 Other Sports", genres = listOf("🏅 Other Sports")), near))
    }

    // B3: with its sport only inferred, a card with no time of day (or none at all) can't meet the ±45 min rule.
    @Test
    fun `B3 untimed and date-only inferred cards take no game`() {
        val later = game("Arsenal", "Chelsea", eng1, at = "2026-11-29T23:00:00Z")
        val untimed = SportsLiveSportInference.infer(item("Arsenal vs Chelsea", startMs = null, timed = false), directory)
        val dated = SportsLiveSportInference.infer(item("Arsenal vs Chelsea", startMs = ms("2026-11-29T00:00:00Z"), timed = false), directory)
        assertTrue(untimed.sportInferred && dated.sportInferred)
        assertNull(match(untimed, later))
        assertNull(match(dated, later))
        // A card whose own texts state the sport keeps its day match.
        assertEquals("g", match(item("Arsenal vs Chelsea", sport = "Premier League", startMs = ms("2026-11-29T00:00:00Z"), timed = false), later))
    }

    // B4: a catalog joining a men's and a women's competition never sends a plain card to the women's feed only.
    @Test
    fun `B4 mixed catalogs route plain cards to the mens feed, never the womens`() {
        val ucl = EspnLeagueMap.leaguesFor(item("Arsenal vs Chelsea", sport = "Soccer", genres = listOf("Soccer"), catalog = "UCL & UWCL"))
        assertTrue(ucl.toString(), EspnLeague("soccer", "uefa.champions") in ucl && ucl.none(::isWomenFeedOf))
        val nba = EspnLeagueMap.leaguesFor(item("Lakers vs Celtics", sport = "Basketball", genres = listOf("Basketball"), catalog = "NBA / WNBA"))
        assertTrue(nba.toString(), EspnLeagueMap.NBA in nba && nba.none(::isWomenFeedOf))
        val ncaa = EspnLeagueMap.leaguesFor(item("Duke vs North Carolina", sport = "Basketball", genres = listOf("Basketball"), catalog = "NCAAM / NCAAW"))
        assertTrue(ncaa.toString(), ncaa.none(::isWomenFeedOf))
        val mls = EspnLeagueMap.leaguesFor(item("LA Galaxy vs Seattle Sounders", sport = "Soccer", genres = listOf("Soccer"), catalog = "MLS and NWSL"))
        assertTrue(mls.toString(), mls.none(::isWomenFeedOf))
        // A catalog of one women's league whose teams carry their own names routes there (WNBA, NWSL).
        assertEquals(listOf(EspnLeagueMap.WNBA), EspnLeagueMap.leaguesFor(item("Las Vegas Aces vs Seattle Storm", sport = "Basketball", catalog = "WNBA")))
        // A women's catalog of clubs that share the men's names never chooses the women's feed for a plain card.
        val wsl = EspnLeagueMap.leaguesFor(item("Arsenal vs Chelsea", sport = "Soccer", genres = listOf("Soccer"), catalog = "Women's Super League"))
        assertTrue(wsl.toString(), wsl.none(::isWomenFeedOf))
    }

    @Test
    fun `B4 a plain card under a womens catalog veto never takes a womens feed game by the catalog alone`() {
        val wsl = game("Arsenal", "Chelsea", EspnLeague("soccer", "eng.w.1"), id = "wsl")
        assertNull(match(item("Arsenal vs Chelsea", sport = "Soccer", catalog = "WSL"), wsl))
        assertNull(match(item("Arsenal vs Chelsea", sport = "Soccer", catalog = "UWCL"), game("Arsenal", "Chelsea", EspnLeague("soccer", "uefa.wchampions"), id = "u")))
        // Its own marker, or a feed that is its own league's (the WNBA's teams are named only there), still matches.
        assertEquals("wsl", match(item("Arsenal Women vs Chelsea Women", sport = "Soccer", catalog = "WSL"), wsl))
        val wnba = game("Las Vegas Aces", "Seattle Storm", EspnLeagueMap.WNBA, id = "wnba")
        assertEquals("wnba", match(item("Las Vegas Aces vs Seattle Storm", sport = "Basketball", catalog = "WNBA"), wnba))
    }

    // B5: the bucketer never reads a catalog's women's word as the card's, to merge it with a women's copy.
    @Test
    fun `B5 a mens card in a mixed catalog is never merged with a womens copy`() {
        val mens = item("Arsenal vs Chelsea", catalog = "EPL & WSL", addon = "a")
        val womens = item("Arsenal W vs Chelsea W", catalog = "Live", addon = "b")
        val rows = SportsLiveItemBucketer.bucketTab(listOf(mens, womens), SportsLiveTab.LIVE_NOW, ms(start), listOf("a", "b"))
        assertEquals(rows.joinToString { it.meta.name }, 2, rows.size)
    }

    private fun isWomenFeedOf(league: EspnLeague) = league in EspnLeagueMap.WOMEN_FEEDS || EspnLeagueIndex.isWomen(league)
}
