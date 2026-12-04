package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.AttachKind
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.GameArtTeam
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.core.sportslive.truth.TruthInputs
import com.nuvio.tv.core.sportslive.truth.TruthMemory
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #792 (TV pass #790, cold start): no ESPN board had answered yet, so every row waited only the 4 s Checking moment and then
 * read "Probably live · Live scores temporarily unavailable" until ESPN's first answers landed ~20 s later. A followed team's
 * finished game sat in the PROBABLY LIVE lane, so it was a Your teams card beside its row. The warm path's rule (#596: a row
 * whose own boards are being asked waits as Checking, at most UNANSWERED_MAX_MS) now holds before the first board answers.
 * Through the real truth pass, Live now's statuses and the strip.
 */
class SportsLiveColdStartWaitTest {

    private val config = SportsLiveTruthConfig.DEFAULT
    private val now = AlertFixtures.START + 3 * HOUR

    // As on the TV: the followed NBA game listed live, started 9:00 PM and long over; an NHL game listed live, no start time.
    private val blazers = AlertFixtures.item(name = "Trail Blazers @ Jazz", isLive = true, startMs = now - 2 * HOUR, followed = true)
    private val kings = AlertFixtures.item(name = "Kings @ Wild", isLive = true, startMs = null, sport = "Hockey")
    private val items = listOf(blazers, kings)
    private val keys = items.mapTo(HashSet()) { it.streamKey }

    private fun feeds(condition: SpineFeedCondition) =
        items.flatMap { item -> SpineBudget.leaguesOf(listOf(item)).map { it.league } }.associateWith { condition }

    private val waiting = feeds(SpineFeedCondition.WAITING)

    private val finalSnapshot: ScoreSnapshot = AlertFixtures.final(102, 95)
    private val servedFinal = SpineStatus(
        finalSnapshot.eventId, ScoreState.POST, false, AlertFixtures.START, false, kept = false, silent = false, isFinal = true, offText = null
    )

    /** The cold start's passes in order, memory carried, as the hub runs them. */
    private class Run(val test: SportsLiveColdStartWaitTest) {
        var memory = TruthMemory()
        fun pass(inputs: TruthInputs, at: Long) =
            SportsLiveTruth.compute(inputs, memory, test.config, at).also { memory = it.memory }.snapshot
    }

    private fun cold(inFlight: Set<String> = keys, feeds: Map<EspnLeague, SpineFeedCondition> = waiting) =
        TruthInputs(profileId = 1, rows = items, feeds = feeds, unanswered = keys, inFlight = inFlight)

    private fun board(statuses: Map<String, GameStatus>): List<ScoreboardRow> = items.map { item ->
        val status = statuses.getValue(item.streamKey)
        ScoreboardRow(
            item = item,
            group = scoreboardGroupOf(status, item),
            chip = null,
            art = GameArt(
                first = GameArtTeam(name = "Portland Trail Blazers", short = "POR", logo = null),
                second = GameArtTeam(name = "Utah Jazz", short = "UTAH", logo = null),
                league = "NBA",
                startMs = item.startMs,
                hasTimeOfDay = item.startMs != null
            ),
            firstFollowed = item.followed,
            secondFollowed = false,
            probablyEnded = false,
            status = status
        )
    }

    @Test
    fun `#792 - on a cold start a row whose boards are being asked waits as Checking past the usual moment, never Probably live`() {
        val run = Run(this)
        // The open's first pass: nothing answered, the repository has not published what it asks yet.
        val first = run.pass(cold(inFlight = emptySet()), now)
        items.forEach { assertTrue(it.meta.name, first.games.getValue(it.streamKey).status is TruthStatus.Checking) }
        // The repository asks their boards (none failing): in flight.
        run.pass(cold(), now + 1_000L)
        // Past the usual Checking moment, ESPN still slow (the TV: first answers ~20 s after the rows): still Checking.
        val slow = now + config.checkingMaxMs + 500L
        val pass = run.pass(cold(), slow)
        items.forEach { item ->
            val game = pass.games.getValue(item.streamKey)
            assertTrue("${item.meta.name} read ${game.status}", game.status is TruthStatus.Checking)
        }
        val rows = SportsLiveTruthLiveNow.rows(items, pass, emptyMap(), slow)
        assertEquals(keys, rows.checking)
        assertTrue(rows.probably.isEmpty())
        // The followed game is never "Probably live" on the strip either.
        val strip = YourTeams.strip(board(rows.statuses), emptyList(), emptyList(), slow)
        assertTrue(strip.filterIsInstance<YourTeamsEntry.Live>().none { it.row.status is GameStatus.ProbablyLive })

        // ESPN answers: the followed game is a final. It leaves the live lane and the strip: one place, Just ended.
        val answered = now + 22_000L
        val final = run.pass(
            cold(inFlight = setOf(kings.streamKey), feeds = feeds(SpineFeedCondition.ANSWERED)).copy(
                served = mapOf(blazers.streamKey to servedFinal),
                attachments = mapOf(blazers.streamKey to SpineAttachment(finalSnapshot.eventId, EspnLeagueMap.NBA, AttachKind.FEED)),
                unanswered = setOf(kings.streamKey)
            ),
            answered
        )
        val after = SportsLiveTruthLiveNow.rows(items, final, mapOf(blazers.streamKey to finalSnapshot), answered)
        assertTrue(after.statuses.getValue(blazers.streamKey) is GameStatus.Final)
        assertTrue(after.statuses.getValue(kings.streamKey) is GameStatus.Checking)
        val settled = board(after.statuses)
        assertEquals(ScoreboardGroup.JUST_ENDED, settled.single { it.item == blazers }.group)
        assertTrue(YourTeams.strip(settled, emptyList(), emptyList(), answered).none { it is YourTeamsEntry.Live && it.row.item == blazers })
    }

    @Test
    fun `#792 - the cold wait keeps the warm bounds - 60 s cap, a failing board, boards not asked`() {
        // Capped as #596's: past UNANSWERED_MAX_MS from its first need, Probably live with the "scores unavailable" reason.
        val capped = Run(this).apply { pass(cold(), now) }.pass(cold(), now + SportsLiveTruth.UNANSWERED_MAX_MS)
        val blazersCapped = capped.games.getValue(blazers.streamKey)
        assertTrue(blazersCapped.status is TruthStatus.Probably.Live)
        assertEquals(WhyCode.SPINE_DOWN, blazersCapped.why)
        // Its boards not asked (over the budget, never tracked): the usual moment only, as before.
        val notAsked = Run(this).apply { pass(cold(inFlight = emptySet()), now) }
            .pass(cold(inFlight = emptySet()), now + config.checkingMaxMs + 500L)
        assertTrue(notAsked.games.getValue(blazers.streamKey).status is TruthStatus.Probably.Live)
        // Its board failing: no wait (ESPN unreachable), as before.
        val failing = Run(this).pass(cold(feeds = feeds(SpineFeedCondition.FAILING)), now)
        assertFalse(failing.games.getValue(blazers.streamKey).status is TruthStatus.Checking)
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }
}
