package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertContent
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlert
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertContent
import com.nuvio.tv.core.sportslive.scores.ChipScore
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreDetails
import com.nuvio.tv.core.sportslive.scores.ScoreDetailsBuilder
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.sportsLiveGameHomeFirst
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #740: a card's orientation (which side is ESPN's home team) reads the same identity as its match: the side names, the
 * card's own squad ([ScoreCard.qualifier]) and its veto ([ScoreCard.listingVeto]). A genre-only women's card matched to
 * the women's game shows its chip, logos, stats and alert scores; a card its veto keeps off a game is not oriented on it.
 */
class SportsLiveCardOrientationTest {

    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
    private val start = "2026-11-29T15:00:00Z"

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String, score: Int) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = "https://example.invalid/$name.png", score = score, linescores = emptyList()
    )

    private fun game(home: String, away: String, league: EspnLeague, id: String, slug: String = league.league) = ScoreSnapshot(
        eventId = id, league = league, leagueSlug = slug, leagueName = null, startMs = ms(start),
        state = ScoreState.IN, clockText = "34'", isFinal = false,
        home = team(home, 2), away = team(away, 1)
    )

    private val eng1 = EspnLeague("soccer", "eng.1")

    // A weekend double-header: the men's game on its league, the women's on a mixed board (its slug says women's).
    private val men = game("Arsenal", "Chelsea", eng1, "men")
    private val women = game("Arsenal Women", "Chelsea Women", EspnLeagueMap.SOCCER_ALL, "women", slug = "eng.w.1")

    private fun item(title: String, catalog: String = "Live", genres: List<String> = emptyList()) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$catalog|$genres", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = ms(start), sport = "Soccer",
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title)
    )

    private fun matched(item: SportsLiveItem, event: ScoreSnapshot): Boolean =
        matcher.match(ScoreCard.from(item)!!, listOf(event), ms(start)) != null

    // The card whose squad comes only from its own genres.
    private val genreOnly = item("Arsenal vs Chelsea", genres = listOf("Soccer", "WSL"))

    @Test
    fun `a genre-only womens card is matched to the womens game and oriented on it`() {
        assertEquals("women", matcher.match(ScoreCard.from(genreOnly)!!, listOf(men, women), ms(start))?.eventId)
        assertEquals(true, ScoreChips.firstIsHome(genreOnly, women))
        assertEquals(women, ScoreChips.matchedEvent(genreOnly, women))
        assertTrue(sportsLiveGameHomeFirst(genreOnly, women))
    }

    @Test
    fun `every surface of a genre-only womens card shows its game`() {
        assertEquals(ScoreChip.Live("34'", ChipScore(2, 1)), ScoreChips.of(genreOnly, women, ScoresMode.SHOW, revealed = false))
        val art = GameArt.of(genreOnly, women)!!
        assertEquals(true, art.firstIsHome)
        assertEquals("https://example.invalid/Arsenal Women.png", art.first.logo)
        assertTrue(ScoreDetailsBuilder.of(genreOnly, women, ScoresMode.SHOW, revealed = false) is ScoreDetails.Shown)
        val alert = SportsLiveAlertContent.of(SportsLiveAlert.FullTime(genreOnly, women, namesOnly = false)) as AlertContent.FullTime
        assertEquals(2, alert.first.score)
        assertEquals(1, alert.second.score)
    }

    @Test
    fun `the card in written order is oriented the other way round`() {
        val reversed = item("Chelsea vs Arsenal", genres = listOf("Soccer", "WSL"))
        assertEquals(false, ScoreChips.firstIsHome(reversed, women))
        assertEquals(ScoreChip.Live("34'", ChipScore(1, 2)), ScoreChips.of(reversed, women, ScoresMode.SHOW, revealed = false))
    }

    @Test
    fun `a plain card is still never oriented on the womens game`() {
        val plain = item("Arsenal vs Chelsea")
        assertEquals("men", matcher.match(ScoreCard.from(plain)!!, listOf(men, women), ms(start))?.eventId)
        assertNull(ScoreChips.firstIsHome(plain, women))
        assertNull(ScoreChips.of(plain, women, ScoresMode.SHOW, revealed = false))
        assertEquals(true, ScoreChips.firstIsHome(plain, men))
    }

    @Test
    fun `match and orientation agree for every card and game`() {
        val cards = listOf(
            item("Arsenal vs Chelsea"),
            item("Arsenal vs Chelsea", genres = listOf("Soccer", "WSL")),
            item("Arsenal vs Chelsea", genres = listOf("Women's Super League")),
            item("Arsenal vs Chelsea", catalog = "WSL"),
            item("WSL - Arsenal vs Chelsea"),
            item("Arsenal (W) vs Chelsea (W)"),
            item("Arsenal Women vs Chelsea Women"),
            item("Arsenal vs Chelsea", genres = listOf("Premier League"))
        )
        val wslFeed = game("Arsenal", "Chelsea", EspnLeague("soccer", "eng.w.1"), "wsl")
        for (card in cards) for (event in listOf(men, women, wslFeed)) {
            val label = "${card.meta.id} on ${event.eventId}"
            assertEquals(label, matched(card, event), ScoreChips.firstIsHome(card, event) != null)
        }
        // The catalog's squad only vetoes: such a card is never oriented on the men's game it can't take.
        assertNull(ScoreChips.firstIsHome(item("Arsenal vs Chelsea", catalog = "WSL"), men))
        assertNotNull(ScoreChips.firstIsHome(item("Arsenal vs Chelsea", catalog = "WSL"), wslFeed))
    }
}
