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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        // The ordinary no-start match (ESPN's day, the pair's one meeting) takes it as well.
        val card = ScoreCard.from(card("PPCFC vs Gangwon"))!!
        assertEquals("ppc", ScoreMatcher(zone = { ZoneOffset.UTC }).match(card, listOf(ppc), ms("2026-12-03T14:30:00Z"))?.eventId)
    }

    @Test
    fun `the full-name copy Phnom Penh Crown vs Gangwon FC takes it too`() {
        assertEquals("ppc", soleFinal("Phnom Penh Crown vs Gangwon FC"))
    }

    @Test
    fun `fails closed - a second meeting of the pair that day gives no final`() {
        val again = ppc.copy(eventId = "again", startMs = ms("2026-12-03T18:00:00Z"))
        assertNull(soleFinal("PPCFC vs Gangwon", slate = listOf(ppc, again)))
    }

    // ESPN's real teams (scoreboards and team lists of 2026-12-03): abbreviation, displayName, shortDisplayName.
    private val lionCity = team("LCS", "Lion City Sailors FC", "LC Sailors")
    private val maccabi = team("MTA", "Maccabi Tel-Aviv", "Maccabi Tel-Aviv")
    private val nycfc = team("NYC", "New York City FC", "NYCFC")
    private val interMiami = team("MIA", "Inter Miami CF", "Miami")
    private val congViettel = team("TCV", "The Cong-Viettel FC", "The Cong-Viettel")
    private val phnomPenh = team("PPC", "Phnom Penh Crown FC", "Phnom Penh")
    private val gangwon = team("GAN", "Gangwon FC", "Gangwon")
    private val kitchee = team("KIT", "Kitchee SC", "Kitchee SC")

    private fun strong(name: String, team: ScoreTeam) = ScoreMatcher.isStrongSide(name, team, "afc.cup")

    @Test
    fun `a club's code with its club tag or its initials names it STRONG`() {
        listOf(
            "PPCFC" to phnomPenh, "PPC" to phnomPenh, "LCSFC" to lionCity, "MTAFC" to maccabi, "MTA" to maccabi,
            "NYCFC" to nycfc, "IMCF" to interMiami, "TCV" to congViettel, "TCVFC" to congViettel
        ).forEach { (name, team) -> assertTrue("$name / ${team.displayName}", strong(name, team)) }
    }

    @Test
    fun `no code from a word, a two-word name, two letters or another club`() {
        listOf(
            // Written in lower or mixed case: a word, never a code.
            "Ppcfc" to phnomPenh, "Lcsfc" to lionCity,
            // A two-word name has no initials ("GFC", "KSC"); two letters left after the tag are no code.
            "GFC" to gangwon, "KSC" to kitchee, "PPFC" to phnomPenh,
            // Another club's initials.
            "PPCFC" to gangwon, "LCSFC" to phnomPenh, "IMFC" to interMiami
        ).forEach { (name, team) -> assertFalse("$name / ${team.displayName}", strong(name, team)) }
    }

    // Review on #765 (BLOCK): ESPN's real USL teams (2026-12-03) whose two words + FC read like English clubs' codes.
    private val detroit = team("DET", "Detroit City FC", "Detroit")
    private val louisville = team("LOU", "Louisville City FC", "Louisville")
    private val loudoun = team("LOU", "Loudoun United FC", "Loudoun")

    @Test
    fun `an English club's code never names a USL club - DCFC LCFC LUFC NCFC`() {
        listOf("DCFC" to detroit, "LCFC" to louisville, "LUFC" to loudoun, "NCFC" to team("NC", "North Carolina FC", "N Carolina"))
            .forEach { (name, team) -> assertFalse("$name / ${team.displayName}", strong(name, team)) }
        // Derby vs Leicester never takes the USL game Detroit City vs Louisville City.
        val usl = ScoreSnapshot(
            eventId = "usl", league = EspnLeagueMap.SOCCER_ALL, leagueSlug = "usa.usl.1", startMs = ms("2026-12-03T00:00:00Z"),
            state = ScoreState.IN, clockText = "60'", isFinal = false, home = detroit, away = louisville
        )
        val card = ScoreCard.from(card("DCFC vs LCFC"))!!
        assertNull(ScoreMatcher(zone = { ZoneOffset.UTC }).match(card, listOf(usl), ms("2026-12-03T01:00:00Z")))
    }

    @Test
    fun `initials and the code without its tag`() {
        assertEquals(setOf("ppcfc", "ppc"), ScoreMatcher.initials("Phnom Penh Crown FC"))
        assertEquals(setOf("mta"), ScoreMatcher.initials("Maccabi Tel-Aviv"))
        assertEquals(emptySet<String>(), ScoreMatcher.initials("Gangwon FC"))
        assertEquals("ppc", ScoreMatcher.codeWithoutTag("ppcfc"))
        assertNull(ScoreMatcher.codeWithoutTag("bkfc"))
        assertNull(ScoreMatcher.codeWithoutTag("ppcfx"))
    }
}
