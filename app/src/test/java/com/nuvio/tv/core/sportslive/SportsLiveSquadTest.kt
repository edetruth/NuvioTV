package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #683 item 2: the one squad reader every matcher, merger and router uses. */
class SportsLiveSquadTest {

    private fun q(name: String) = SportsLiveSquad.split(name).qualifier
    private fun base(name: String) = SportsLiveSquad.split(name).base

    @Test
    fun `the old copies' women's forms are one qualifier`() {
        // ScoreMatcher.WOMEN, SportsLiveTeams.WOMEN_WORDS, SportsLiveNations.QUALIFIER, SportsLiveCricket.WOMEN.
        for (name in listOf("Namibia (W)", "Namibia (Women)", "Namibia Women", "Namibia Women's", "Namibia Women’s", "Namibia W", "namibia womens")) {
            assertEquals(name, "w", q(name))
            assertEquals(name, "Namibia", base(name).replaceFirstChar(Char::uppercase))
        }
    }

    @Test
    fun `women's sides in other languages`() {
        val cases = mapOf(
            "Bayern München Frauen" to "Bayern München", "Roma Femminile" to "Roma", "Ajax Vrouwen" to "Ajax",
            "Real Madrid Femenino" to "Real Madrid", "Barcelona Femení" to "Barcelona", "Benfica Feminino" to "Benfica",
            "Lyon Féminin" to "Lyon", "PSG Féminines" to "PSG", "Tigres Femenil" to "Tigres", "Durham Ladies" to "Durham",
            "Vålerenga Damer" to "Vålerenga", "GK Durach Damen" to "GK Durach", "Pilot Mound Fem." to "Pilot Mound", "Rosengård Kvinnor" to "Rosengård"
        )
        for ((name, expected) in cases) {
            assertEquals(name, "w", q(name))
            assertEquals(name, expected, base(name))
        }
    }

    @Test
    fun `youth forms, old and new`() {
        val cases = mapOf(
            "England U21" to "u21", "England U-21" to "u21", "England Under 21" to "u21", "England Under-21" to "u21",
            "England U21s" to "u21", "England (U21)" to "u21", "England [U21]" to "u21", "Brasil Sub-17" to "u17",
            "Brasil Sub 17" to "u17", "Real Madrid Youth" to "u19", "Roma Primavera" to "youth", "Sevilla Juvenil" to "youth"
        )
        for ((name, expected) in cases) assertEquals(name, expected, q(name))
        assertEquals("England", base("England Under 21"))
        assertEquals("Brasil", base("Brasil Sub 17"))
    }

    @Test
    fun `reserve sides`() {
        val cases = mapOf(
            "Bayern Munich II" to "Bayern Munich", "Real Madrid B" to "Real Madrid", "Real Madrid Castilla" to "Real Madrid",
            "Barcelona Atlètic" to "Barcelona", "Liverpool Reserves" to "Liverpool", "Valencia Mestalla" to "Valencia",
            "Milan Futuro" to "Milan", "Jong Ajax" to "Ajax"
        )
        for ((name, expected) in cases) {
            assertEquals(name, "res", q(name))
            assertEquals(name, expected, base(name))
        }
        assertEquals("res3", q("Bayern Munich III"))
    }

    @Test
    fun `combined markers are one sorted qualifier`() {
        assertEquals("u19 w", q("England Women U19"))
        assertEquals("u19 w", q("England U19 Women"))
        assertEquals("u17 w", q("Brazil U17 (W)"))
        assertEquals("England", base("England Women U19"))
    }

    @Test
    fun `senior names keep no qualifier (false-positive guards)`() {
        for (name in listOf(
            "Boca Juniors", "Argentinos Juniors", "Wolverhampton Wanderers", "West Ham", "Washington Wizards", "Wigan",
            "Lady Vols", "Tennessee Lady Volunteers", "Atletico Madrid", "Club Atletico", "Bangladesh A", "Schalke 04",
            "Hannover 96", "Young Boys", "Notre Dame", "Wanderers", "Benfica", "Bodo/Glimt", "W", "Women", "B", "II",
            "Under 21", "Plan W Real", "Wrexham", "Real Betis", "Bburago", "Sub", "U2 United", "Willem II", "Case Western Reserve",
            "Sudbury Wolves U18 AAA"
        )) {
            assertNull(name, q(name))
        }
        // "W" or "B" inside a name is no marker: only a last word after a name.
        assertNull(q("W Connection"))
        assertNull(q("B36 Torshavn"))
    }

    @Test
    fun `competition names in other languages`() {
        for (text in listOf(
            "Frauen-Bundesliga", "Serie A Femminile", "Liga F", "NWSL", "Vrouwen Eredivisie", "KNVB Beker Vrouwen",
            "Women's International Friendly", "NCAAW Soccer", "Damallsvenskan", "Liga MX Femenil", "Primera División Femenina",
            "Barclays WSL", "A-League Women", "W-League", "Toppserien Kvinner", "UWCL"
        )) {
            assertEquals(text, "w", SportsLiveSquad.ofCompetition(text))
        }
        assertEquals("u21", SportsLiveSquad.ofCompetition("Men's U-21 Friendly"))
        assertEquals("u21", SportsLiveSquad.ofCompetition("EURO U-21 Qualifying"))
        assertEquals("u17", SportsLiveSquad.ofCompetition("FIFA U-17 World Cup"))
        assertEquals("u20", SportsLiveSquad.ofCompetition("Copa Libertadores Sub-20"))
        assertEquals("u21", SportsLiveSquad.ofCompetition("Under 21 International Friendly"))
        assertEquals("u19", SportsLiveSquad.ofCompetition("UEFA Youth League"))
        assertEquals("youth", SportsLiveSquad.ofCompetition("Campionato Primavera"))
        assertEquals("u17 w", SportsLiveSquad.ofCompetition("FIFA U-17 Women's World Cup"))
    }

    @Test
    fun `senior competitions say no squad`() {
        for (text in listOf(
            "Bundesliga", "Serie A", "LaLiga", "Premier League", "UEFA Champions League", "FIFA World Cup", "U.S. Open Cup",
            "Men's and Women's Basketball", "Soccer", "Football", "Liga Profesional", "Notre Dame Football", "Women and Men"
        )) {
            assertNull(text, SportsLiveSquad.ofCompetition(text))
        }
    }

    @Test
    fun `helpers`() {
        assertTrue(SportsLiveSquad.isWomen("u17 w"))
        assertFalse(SportsLiveSquad.isWomen("u17"))
        assertFalse(SportsLiveSquad.isWomen(null))
        assertEquals("u17", SportsLiveSquad.withoutWomen("u17 w"))
        assertNull(SportsLiveSquad.withoutWomen("w"))
        assertEquals("u17 w", SportsLiveSquad.union("w", "u17"))
        assertEquals("w", SportsLiveSquad.union("w", "w"))
        assertEquals("w", SportsLiveSquad.union(null, "w"))
    }
}
