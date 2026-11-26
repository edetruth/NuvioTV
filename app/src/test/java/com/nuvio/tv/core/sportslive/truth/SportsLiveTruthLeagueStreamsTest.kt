package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 6b (#578): the truth pass fills `leagueStreams` (D6: bare league streams by sport chip key) and puts live
 * coverage (RedZone, Court 1, a simulcast: Q-G10) with the channels, never with the games or Other streams.
 */
class SportsLiveTruthLeagueStreamsTest {

    private val now = AlertFixtures.START + 30 * 60_000L
    private val config = SportsLiveTruthConfig.DEFAULT

    private fun item(name: String, sport: String?) =
        AlertFixtures.item(name = name, sport = sport, isLive = true, startMs = AlertFixtures.START)

    private fun pass(
        vararg rows: com.nuvio.tv.domain.model.SportsLiveItem,
        served: Map<String, SpineStatus> = emptyMap(),
        deadLinks: Map<String, Long> = emptyMap(),
        memory: TruthMemory = TruthMemory(),
        nowMs: Long = now,
        notGames: Set<String> = emptySet()
    ) = SportsLiveTruth.compute(
        TruthInputs(profileId = 1, rows = rows.toList(), served = served, deadLinks = deadLinks, notGames = notGames), memory, config, nowMs
    ).snapshot

    private val soccerKey = SportsLiveSportKind.filterKeyOf(SportsLiveSportKind.SOCCER)

    @Test
    fun `D6 - a bare league stream is an Other stream listed under its sport chip key`() {
        val isl = item("ISL", "Soccer")
        val snapshot = pass(isl)
        assertTrue(isl.streamKey in snapshot.otherStreams)
        assertEquals(setOf(isl.streamKey), snapshot.leagueStreams[soccerKey])
    }

    @Test
    fun `D6 - a bare stream of no known sport is in no line`() {
        val bkfc = item("BKFC", null)
        val snapshot = pass(bkfc)
        assertTrue(bkfc.streamKey in snapshot.otherStreams)
        assertTrue(snapshot.leagueStreams.values.none { bkfc.streamKey in it })
    }

    @Test
    fun `D6 - a two-sided game is never a league stream`() {
        val game = item("Arsenal vs Chelsea", "Soccer")
        val snapshot = pass(game)
        assertNotNull(snapshot.games[game.streamKey])
        assertTrue(snapshot.leagueStreams.isEmpty())
    }

    @Test
    fun `Q-G10 - live coverage goes with the channels, never Other streams, and is still judged`() {
        val redZone = item("NFL RedZone", "Football")
        val court = item("Wimbledon Court 1", "Tennis")
        val simulcast = item("Premier League Simulcast", "Soccer")
        val snapshot = pass(redZone, court, simulcast)
        listOf(redZone, court, simulcast).forEach { row ->
            assertTrue(row.displayNameForTest(), row.streamKey in snapshot.channels)
            assertFalse(row.streamKey in snapshot.otherStreams)
            // Kept among the games for its end turns and the link check (review #578 M1).
            assertNotNull(snapshot.games[row.streamKey])
        }
    }

    @Test
    fun `fix-check L2 - live coverage also flagged not a game goes to the Channels lane, not Other streams`() {
        val redZone = item("NFL RedZone", "Football")
        val snapshot = pass(redZone, notGames = setOf(redZone.streamKey))
        assertTrue(redZone.streamKey in snapshot.channels)
        assertFalse(redZone.streamKey in snapshot.otherStreams)
        assertNotNull(snapshot.games[redZone.streamKey])
    }

    @Test
    fun `review M1 - live coverage whose links are dead is ended`() {
        val redZone = item("NFL RedZone", "Football")
        val snapshot = pass(redZone, deadLinks = mapOf(redZone.streamKey to now - 60_000L))
        assertTrue(redZone.streamKey in snapshot.channels)
        assertTrue(snapshot.games.getValue(redZone.streamKey).status is TruthStatus.Probably.Ended)
    }

    @Test
    fun `review M1 - untimed live coverage ends at the untimed max, never lives forever`() {
        val redZone = AlertFixtures.item(name = "NFL RedZone", sport = "Football", isLive = true, startMs = null)
        val first = now - config.untimedMaxMs - 60_000L
        val snapshot = pass(redZone, memory = TruthMemory(firstSeenUntimed = mapOf(redZone.streamKey to first)))
        assertTrue(snapshot.games.getValue(redZone.streamKey).status is TruthStatus.Probably.Ended)
        // Read later through at(): a live one turns ended by its clock turn too.
        val fresh = pass(redZone)
        val later = fresh.at(now + config.untimedMaxMs + 1_000L, config)
        assertTrue(later.games.getValue(redZone.streamKey).status is TruthStatus.Probably.Ended)
    }

    @Test
    fun `Q-G10 - a game with two sides or a row ESPN serves is never live coverage`() {
        val twoSided = item("Chiefs vs Bills Simulcast", "Football")
        val redZone = item("NFL RedZone", "Football")
        val served = mapOf(
            redZone.streamKey to SpineStatus("e1", ScoreState.IN, false, AlertFixtures.START, false, kept = false, silent = false, isFinal = false, offText = null)
        )
        val snapshot = pass(twoSided, redZone, served = served)
        assertFalse(twoSided.streamKey in snapshot.channels)
        assertFalse(redZone.streamKey in snapshot.channels)
    }

    @Test
    fun `Q-G10 - coverage words match whole words, Court and Table only with a number or Centre`() {
        val words = config.liveCoverageWords
        listOf("NFL RedZone", "NFL Red Zone", "Court 1", "Centre Court", "Center Court Live", "Table 3", "UCL Multiplex",
            "Whip-Around Show", "Masters Featured Groups").forEach { title ->
            assertTrue(title, SportsLiveTruth.coverageTitle(title, words))
        }
        listOf("Food Court Live", "Table Tennis World Cup", "Courtside Show", "Redzones", "UFC 310", "ISL").forEach { title ->
            assertFalse(title, SportsLiveTruth.coverageTitle(title, words))
        }
    }

    private fun com.nuvio.tv.domain.model.SportsLiveItem.displayNameForTest(): String = meta.name
}
