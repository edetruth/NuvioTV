package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #765 (TV pass #759, 2026-12-03): a startless add-on card "PPCFC vs Gangwon" stayed Probably live about 30 min after ESPN's
 * full time (AFC Champions League Two, afc.cup, 12:15Z). ESPN's teams as its scoreboard wrote them that day: "Phnom Penh Crown
 * FC" (PPC, short "Phnom Penh") 0-2 "Gangwon FC" (GAN, short "Gangwon").
 */
class StartlessClubInitialsTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(abbreviation: String, display: String, short: String) = ScoreTeam(
        id = abbreviation, abbreviation = abbreviation, displayName = display, shortDisplayName = short, name = display,
        location = display, logo = null, score = null, linescores = emptyList()
    )

    private val today = LocalDate.of(2026, 12, 3)

    private fun final(home: ScoreTeam, away: ScoreTeam, id: String = "ppc", at: String = "2026-12-03T12:15:00Z") = ScoreSnapshot(
        eventId = id, league = EspnLeagueMap.SOCCER_ALL, leagueSlug = "afc.cup", startMs = ms(at), state = ScoreState.POST,
        clockText = "FT", isFinal = true, home = home, away = away
    )

    private val ppc = final(team("PPC", "Phnom Penh Crown FC", "Phnom Penh"), team("GAN", "Gangwon FC", "Gangwon"))

    private fun card(title: String) = SportsLiveItem(
        meta = MetaPreview(
            id = title, type = ContentType.UNKNOWN, rawType = "tv", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = "Soccer",
        startHasTimeOfDay = false, teams = SportsLiveTeams.parse(title)
    )

    private val strict = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)

    private fun soleFinal(title: String, game: ScoreSnapshot = ppc, slate: List<ScoreSnapshot> = listOf(game)): String? =
        strict.soleFinalToday(ScoreCard.from(card(title))!!, listOf(game), slate, listOf(EspnLeague("soccer", "afc.cup")), today) { _, _ -> true }?.eventId

    @Test
    fun `the real card PPCFC vs Gangwon takes ESPN's sole final of the day`() {
        assertEquals("ppc", soleFinal("PPCFC vs Gangwon"))
    }

    @Test
    fun `the full-name copy Phnom Penh Crown vs Gangwon FC takes it too`() {
        assertEquals("ppc", soleFinal("Phnom Penh Crown vs Gangwon FC"))
    }
}
