package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 step 3: what addons wrap around a game's title is no part of a side ([SportsLiveTitleNoise]). */
class SportsLiveTitleNoiseTest {

    private fun parse(title: String) = SportsLiveTeams.parse(title)

    @Test
    fun `a live marker in another language is no part of the first side`() {
        assertEquals(TeamPair("Real Madrid", "Barcelona"), parse("EN DIRECTO: Real Madrid vs Barcelona"))
        assertEquals(TeamPair("Flamengo", "Palmeiras"), parse("AO VIVO | Flamengo x Palmeiras"))
        assertEquals(TeamPair("Inter", "Milan"), parse("DIRETTA Inter vs Milan"))
        assertEquals(TeamPair("Bayern Munich", "Dortmund"), parse("Direkt - Bayern Munich vs Dortmund"))
        // A word that only begins like one stays.
        assertEquals("Directorio FC vs Lions", SportsLiveTitleNoise.withoutLiveWords("Directorio FC vs Lions"))
    }

    @Test
    fun `a date or time after @ or at is never a side`() {
        // " at " splits; the "@ Sep 11 08:00PM ET" tail and the weekday before it go.
        assertEquals(TeamPair(home = "Wisconsin", away = "Ohio State"), parse("Ohio State at Wisconsin Fri @ Sep 11 08:00PM ET"))
        assertEquals(TeamPair("Liverpool", "Everton"), parse("Liverpool vs Everton at 20:00"))
        // One team and a date: no game.
        assertNull(parse("Ohio State @ Sep 11 8:00PM ET"))
        // The Connecticut Sun, not a Sunday: no digit after "@".
        assertEquals(TeamPair(home = "Sun", away = "Storm"), parse("Storm @ Sun"))
        // Real sides with numbers stay.
        assertEquals("Lakers @ 76ers", SportsLiveTitleNoise.withoutDateTail("Lakers @ 76ers"))
        assertEquals("Hannover 96 at Schalke 04", SportsLiveTitleNoise.withoutDateTail("Hannover 96 at Schalke 04"))
    }

    @Test
    fun `date and time tails`() {
        assertTrue(SportsLiveTitleNoise.isDateTimeTail("Sep 11 8:00PM ET"))
        assertTrue(SportsLiveTitleNoise.isDateTimeTail("20:00"))
        assertTrue(SportsLiveTitleNoise.isDateTimeTail("Sun, Sep 11 3pm"))
        assertTrue(SportsLiveTitleNoise.isDateTimeTail("2026-11-25 19:45 GMT"))
        assertFalse(SportsLiveTitleNoise.isDateTimeTail("Sun"))
        assertFalse(SportsLiveTitleNoise.isDateTimeTail("Sun 7"))
        assertFalse(SportsLiveTitleNoise.isDateTimeTail("76ers"))
        assertFalse(SportsLiveTitleNoise.isDateTimeTail("Schalke 04"))
    }

    @Test
    fun `a UK kick-off clock and a catch-up tail go`() {
        assertEquals(TeamPair("Arsenal", "Chelsea"), parse("Arsenal v Chelsea: Kick-off 7.45pm"))
        assertEquals(TeamPair("Celtic", "Rangers"), parse("Celtic v Rangers (KO 12:30)"))
        assertEquals(
            TeamPair("Arsenal", "Chelsea"),
            parse("Arsenal vs Chelsea start:2026-11-25 20:00:00 stop:2026-11-25 22:00:00")
        )
    }

    @Test
    fun `French, German and Spanish separators`() {
        assertEquals(TeamPair("Lyon", "Marseille"), parse("Lyon contre Marseille"))
        assertEquals(TeamPair("Bayern", "Dortmund"), parse("Bayern gegen Dortmund"))
        assertEquals(TeamPair("Benfica", "Porto"), parse("Benfica contra Porto"))
    }

    @Test
    fun `UTF-8 read as Latin-1 is read again, clean text never touched`() {
        assertEquals("Bayern München vs Dortmund", SportsLiveTitleNoise.repairMojibake("Bayern MÃ¼nchen vs Dortmund"))
        assertEquals(TeamPair("Bayern München", "Dortmund"), parse("Bayern MÃ¼nchen vs Dortmund"))
        assertEquals("Atlético Madrid", SportsLiveTitleNoise.repairMojibake("Atlético Madrid"))
        assertEquals("São Paulo x Grêmio", SportsLiveTitleNoise.repairMojibake("São Paulo x Grêmio"))
        assertEquals("Plain", SportsLiveTitleNoise.repairMojibake("Plain"))
    }
    // --- Review #527 F11, F13 ---

    @Test
    fun `valid capitals with an accent before a no-break space or middle dot are never re-read (F11)`() {
        for (title in listOf("MALM\u00D6\u00A0VS AIK", "BOD\u00D8\u00A0GLIMT vs LASK", "SAN JOS\u00C9\u00A0vs LA", "K\u00D6LN\u00B7Bayern")) {
            assertEquals(title, SportsLiveTitleNoise.repairMojibake(title))
        }
        assertEquals("Malm\u00F6 vs AIK", SportsLiveTitleNoise.repairMojibake("Malm\u00C3\u00B6 vs AIK"))
    }

    @Test
    fun `a KO clock with a colon and a bracketed live marker go whole (F13)`() {
        assertEquals(TeamPair("Celtic", "Rangers"), parse("Celtic v Rangers KO: 12:30"))
        assertEquals("Celtic v Rangers", SportsLiveTitleNoise.withoutKickOff("Celtic v Rangers KO:12:30"))
        assertEquals(TeamPair("Real Madrid", "Barcelona"), parse("[EN DIRECTO] Real Madrid vs Barcelona"))
        assertEquals(TeamPair("Flamengo", "Palmeiras"), parse("(AO VIVO) Flamengo x Palmeiras"))
    }
}
