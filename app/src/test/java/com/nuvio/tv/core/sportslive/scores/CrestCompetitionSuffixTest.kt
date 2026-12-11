package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * live.37 L1 (#787, #1073): a competition ESPN's league index names, written after a team ("Sassuolo Coppa Italia",
 * "Feyenoord UEFA Champions League Football"), comes off the side and is the league; the crest is looked up on the clean name.
 */
class CrestCompetitionSuffixTest {

    private fun <T> v2(on: Boolean = true, block: () -> T): T {
        val was = SportsLiveTitleCleanup.on
        SportsLiveTitleCleanup.on = on
        try {
            return block()
        } finally {
            SportsLiveTitleCleanup.on = was
        }
    }

    private fun replay(name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Replays",
        kind = SportsLiveKind.REPLAY, isLive = false, isChannel = false, startMs = 1_800_000_000_000L, sport = "Football",
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun listed(id: String, name: String) =
        DirectoryTeam(id, name, name, name.take(3).uppercase(), null, name, "https://a.espncdn.com/i/teamlogos/soccer/500/$id.png")

    private fun book(league: String, vararg names: String): TeamLogoBook {
        val directory = TeamDirectory()
        directory.put(EspnLeague("soccer", league), names.mapIndexed { index, name -> listed("${index + 1}", name) }, 1_000L)
        return TeamLogoBook(active = true, directory = directory)
    }

    @Test
    fun `a league of the index after a team comes off it and is the league`() {
        v2 {
            assertEquals("Sassuolo" to "Coppa Italia", SportsLiveDisplayText.competitionSuffix("Sassuolo Coppa Italia"))
            assertEquals("Sassuolo", SportsLiveDisplayText.teamSide("Sassuolo Coppa Italia"))
            assertEquals("Feyenoord" to "UEFA Champions League", SportsLiveDisplayText.competitionSuffix("Feyenoord UEFA Champions League Football"))
            assertEquals("Feyenoord", SportsLiveDisplayText.teamSide("Feyenoord UEFA Champions League"))
        }
        v2(on = false) {
            assertEquals("Feyenoord UEFA", SportsLiveDisplayText.teamSide("Feyenoord UEFA Champions League"))
        }
    }

    @Test
    fun `a women's or youth competition, a bare competition and a plain name stay as they were`() {
        v2 {
            // The women's league is no cut here (the fixed list may still cut "Champions League"): never the men's team alone.
            assertNotEquals("Arsenal", SportsLiveDisplayText.competitionSuffix("Arsenal UEFA Women's Champions League")?.first)
            assertEquals("Arsenal UEFA Women's", SportsLiveDisplayText.teamSide("Arsenal UEFA Women's"))
            assertNull(SportsLiveDisplayText.competitionSuffix("UEFA Youth League Real Madrid"))
            assertNull(SportsLiveDisplayText.competitionSuffix("Coppa Italia"))
            assertNull(SportsLiveDisplayText.competitionSuffix("Real Madrid"))
        }
    }

    @Test
    fun `a country before the league comes off with it`() {
        v2 {
            assertEquals("Cagliari" to "Serie A", SportsLiveDisplayText.competitionSuffix("Cagliari Italy Serie A Football"))
            assertEquals("Cruz Azul" to "Liga MX", SportsLiveDisplayText.competitionSuffix("Cruz Azul Mexico Liga MX Soccer"))
        }
    }

    @Test
    fun `a replay card finds both crests on the clean names`() {
        v2 {
            val coppa = replay("Juventus vs Sassuolo Coppa Italia")
            val art = GameArt.ofReplay(coppa, coppa.meta.name, book("ita.coppa_italia", "Juventus", "Sassuolo"))!!
            assertEquals("Sassuolo", art.second.name)
            assertNotNull(art.first.logo)
            assertNotNull(art.second.logo)
            assertEquals("Coppa Italia", art.league)

            val cup = replay("Napoli vs Feyenoord UEFA Champions League Football")
            val ucl = GameArt.ofReplay(cup, cup.meta.name, book("uefa.champions", "Napoli", "Feyenoord"))!!
            assertEquals("Feyenoord", ucl.second.name)
            assertNotNull(ucl.second.logo)
            assertNotNull(ucl.first.logo)
        }
    }

    @Test
    fun `a name no team of the list carries gets no crest, never another team's`() {
        v2 {
            val cup = replay("Napoli vs Feyenoord UEFA Champions League Football")
            val art = GameArt.ofReplay(cup, cup.meta.name, book("uefa.champions", "Napoli", "Feyenoordia"))!!
            // A card gets its crests only when both sides resolve: one side no list names gives none, never a wrong one.
            assertNull(art.first.logo)
            assertNull(art.second.logo)
        }
    }

    @Test
    fun `the cut fails closed when no real team would remain`() {
        v2 {
            assertEquals("New England" to "Leagues Cup", SportsLiveDisplayText.competitionSuffix("New England Leagues Cup"))
            assertEquals("Sporting Portugal" to "Primeira Liga", SportsLiveDisplayText.competitionSuffix("Sporting Portugal Primeira Liga"))
            assertNull(SportsLiveDisplayText.competitionSuffix("- Italy Serie A"))
            assertNull(SportsLiveDisplayText.competitionSuffix("Italy Serie A"))
            assertEquals("Cruz Azul" to "Liga MX", SportsLiveDisplayText.competitionSuffix("Cruz Azul Mexico Liga MX"))
        }
    }

    @Test
    fun `a bracketed league leaves no dangling bracket`() {
        v2 {
            assertEquals("Dortmund" to "Bundesliga", SportsLiveDisplayText.competitionSuffix("Dortmund (Bundesliga)"))
        }
    }

    @Test
    fun `the Pinatar Cup and Arnold Clark Cup are women's and never cut`() {
        v2 {
            assertNull(SportsLiveDisplayText.competitionSuffix("Spain Pinatar Cup"))
            assertNull(SportsLiveDisplayText.competitionSuffix("England Arnold Clark Cup"))
            assertEquals(true, EspnLeagueIndex.isWomen(EspnLeagueIndex.find("Pinatar Cup")!!))
            assertEquals(true, EspnLeagueIndex.isWomen(EspnLeagueIndex.find("Arnold Clark Cup")!!))
        }
    }
}
