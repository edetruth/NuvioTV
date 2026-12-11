package com.nuvio.tv.ui.screens.sportslive.dual

import com.nuvio.tv.core.sportslive.SportsLiveFullTimeToasts
import com.nuvio.tv.core.sportslive.FullTimeToastStrings
import com.nuvio.tv.core.sportslive.GameEndStrings
import com.nuvio.tv.core.sportslive.SportsLiveGameEnd
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreDetailsStrings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TennisEnding
import com.nuvio.tv.core.sportslive.scores.TennisMatch
import com.nuvio.tv.core.sportslive.scores.TennisPlayer
import com.nuvio.tv.core.sportslive.scores.TennisSet
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #1221: a tennis final words its score "Sets 2-1" on the chip, the game-end card, the full-time toast and the Dual strip. */
class TennisWordingAcrossSurfacesTest {

    private val name = "Carlos Alcaraz vs Flavio Cobolli"
    private val item = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = START, sport = "Tennis", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    // Alcaraz won 6-4 3-6 6-3: two sets to one.
    private val a = TennisPlayer("Carlos Alcaraz", true, listOf(TennisSet(6, won = true), TennisSet(3), TennisSet(6, won = true)), setsWon = 2)
    private val b = TennisPlayer("Flavio Cobolli", false, listOf(TennisSet(4), TennisSet(6, won = true), TennisSet(3)), setsWon = 1)

    private fun side(player: TennisPlayer, short: String) = ScoreTeam(
        id = null, abbreviation = null, displayName = player.name, shortDisplayName = short, name = short, location = null,
        logo = null, score = player.setsWon, linescores = player.sets.map { it.games }
    )

    private val final = ScoreSnapshot(
        eventId = "tennis-live:3", league = EspnLeagueMap.ATP, startMs = START, state = ScoreState.POST, clockText = "Final",
        isFinal = true, home = side(a, "Alcaraz"), away = side(b, "Cobolli"),
        individual = TennisMatch("Final", listOf(a, b), TennisEnding.COMPLETED, live = true)
    )

    @Test
    fun `a tennis final reads Sets 2-1 on every surface and a hidden score stays hidden`() {
        val chipStrings = ScoreChipStrings(
            score = "%1\$d\u20132\$d".replace("2\$d", "%2\$d"), live = "%1\$s \u00b7 %2\$s", final = "%1\$s %2\$s",
            finalNote = "Final", postponed = "Postponed", hidden = "Score hidden"
        )
        val details = ScoreDetailsStrings(
            scoreline = "%1\$s %2\$d\u2013%3\$d %4\$s", sides = "%1\$s \u2013 %2\$s", overtime = "OT", overtimeN = "%1\$dOT",
            extraTime = "ET%1\$d", shootout = "SO", emptyPeriod = "\u2013", scorer = "%1\$s %2\$s", penalty = "%1\$s (pen)",
            ownGoal = "%1\$s (OG)", separator = ", "
        )
        val sets = "Sets 2\u20131"
        val chip = ScoreChips.of(item, final, ScoresMode.SHOW, revealed = true) as ScoreChip.Final
        assertEquals(sets, chip.score.text(chipStrings))

        // Game-end card.
        assertEquals("Final \u00b7 Alcaraz \u2013 Cobolli \u00b7 $sets".replace("Alcaraz", "Carlos Alcaraz").replace("Cobolli", "Flavio Cobolli"),
            SportsLiveGameEnd.title(item, final, ScoresMode.SHOW, GameEndStrings("Game over", "Final \u00b7 %1\$s %2\$d\u2013%3\$d %4\$s")))
        // Full-time toast.
        val toast = SportsLiveFullTimeToasts.of(item, final, ScoresMode.SHOW, seenLive = true)!!
        assertEquals("Full time \u00b7 $sets", SportsLiveFullTimeToasts.text(toast, FullTimeToastStrings("Full time", "Full time \u00b7 %1\$s", "%1\$d\u2013%2\$d")))
        // Dual strip.
        val strip = DualScoreStrip.of(item, final, ScoresMode.SHOW, revealed = false, codeOf = { null })!!
        assertTrue(strip.scoreline(details), strip.scoreline(details).endsWith(" \u00b7 $sets"))

        // Hidden stays hidden exactly as before.
        assertEquals("Game over", SportsLiveGameEnd.title(item, final, ScoresMode.HIDE_UNTIL_FOCUSED, GameEndStrings("Game over", "Final \u00b7 %1\$s %2\$d\u2013%3\$d %4\$s")))
        assertEquals("Full time", SportsLiveFullTimeToasts.text(
            SportsLiveFullTimeToasts.of(item, final, ScoresMode.HIDE_UNTIL_FOCUSED, seenLive = true)!!,
            FullTimeToastStrings("Full time", "Full time \u00b7 %1\$s", "%1\$d\u2013%2\$d")
        ))
    }

    private companion object {
        const val START = 1_700_000_000_000L
    }
}
