package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.core.sportslive.scores.SportsLiveOffStatus
import com.nuvio.tv.core.sportslive.scores.SportsLiveSpineView
import com.nuvio.tv.core.sportslive.scores.withResultWithheld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * live.29 step 4 (#531): the spoiler table (#497) and the ESPN state matrix (#502) for the truth pass. Every served shape
 * of an ESPN game x Show / Hide until I reveal / Off x watched or not goes the real way, served snapshot → status
 * projection (or Off's C-start statuses) → truth pass → [GameStatus] → the one status line, with the card's score chip.
 * The status may be red only from a served IN (a held final stays red, G1); the line never carries a score outside Show
 * and never a result under Off; a watched game never ends before its picture. Graduation in place shows the red dot only.
 *
 * The other surfaces (row, stage, TalkBack, panel, dual, mini player, alert) read these statuses from steps 6-8; their
 * per-surface rows join this table there.
 */
class SportsLiveTruthSpoilerTest {

    /** Saturday 2026-11-22 19:30 ET (the plan's busy clock). */
    private val busy = ZonedDateTime.of(2026, 11, 22, 19, 30, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli()
    private val start = busy - 30 * MIN

    private val config = SportsLiveTruthConfig.DEFAULT
    private val item = AlertFixtures.item(isLive = true, startMs = start)
    private val key = item.streamKey

    private val chipStrings = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed", chip = chipStrings
    )
    private val timeOf: (Long, Boolean) -> String = { _, timed -> if (timed) "3:30 PM" else "Sat 21 Nov" }

    /** The scores in the fixtures below: none may show outside Show. */
    private val scoreDigits = listOf("101", "99", "55", "48")

    /** One ESPN game as it may be served. */
    private enum class Shape { PRE, IN, HALFTIME, FINAL, POSTPONED, CANCELLED, DELAYED, SUSPENDED, UNKNOWN }

    private fun snapshotOf(shape: Shape): ScoreSnapshot = when (shape) {
        Shape.PRE -> AlertFixtures.pre()
        Shape.IN -> AlertFixtures.live(55, 48)
        Shape.HALFTIME -> AlertFixtures.live(55, 48, clock = "Halftime")
        Shape.FINAL -> AlertFixtures.final(101, 99)
        Shape.POSTPONED -> off("Postponed", mayResume = false)
        Shape.CANCELLED -> off("Canceled", mayResume = false)
        Shape.DELAYED -> off("Rain Delay", mayResume = true)
        Shape.SUSPENDED -> off("Suspended", mayResume = true)
        Shape.UNKNOWN -> AlertFixtures.pre().copy(state = ScoreState.UNKNOWN)
    }.copy(startMs = start)

    private fun off(text: String, mayResume: Boolean) = AlertFixtures.pre().copy(state = ScoreState.OFF, clockText = text, mayResume = mayResume)

    /** What one pass shows: the truth status, the [GameStatus] and its line. */
    private data class Shown(val truth: TruthStatus, val status: GameStatus, val line: String)

    /**
     * [shape] served to a profile in [mode], [watched] (the delay holds a just-ended final back: served POST without its
     * result, G1). Under Off the repository serves only C-start statuses ([SportsLiveOffStatus]) and no chip.
     */
    private fun show(shape: Shape, mode: ScoresMode, watched: Boolean, memory: TruthMemory = TruthMemory()): Shown {
        val snapshot = snapshotOf(shape)
        val off = mode == ScoresMode.OFF
        val held = watched && !off && snapshot.state == ScoreState.POST
        val served: ScoreSnapshot? = when {
            off -> null
            // What ScoreDelay serves a held final: state POST, its result withheld.
            held -> snapshot.withResultWithheld()
            else -> snapshot
        }
        val statuses: Map<String, SpineStatus> = if (off) {
            SportsLiveOffStatus.observe(snapshot, start)?.let { SportsLiveOffStatus.served(it, busy, delayMs = 0L).first }
                ?.let { mapOf(key to it) } ?: emptyMap()
        } else {
            SportsLiveSpineView.project(mapOf(key to served!!), if (held) setOf(snapshot.eventId) else emptySet())
        }
        val inputs = TruthInputs(
            profileId = 1, rows = listOf(item), served = statuses,
            attachments = if (off) emptyMap() else SportsLiveSpineView.attachments(mapOf(key to served!!), emptySet()),
            feeds = SpineBudget.leaguesOf(listOf(item)).associate { it.league to SpineFeedCondition.ANSWERED },
            scoresOff = off
        )
        val game = SportsLiveTruth.compute(inputs, memory, config, busy).snapshot.games.getValue(key)
        val chip = served?.let { ScoreChips.of(item, it, mode, revealed = false) }
        val status = GameStatus.of(game, busy, served)
        return Shown(game.status, status, GameStatusText.of(status, chip, strings, timeOf, "basketball"))
    }

    // ---- #497: the spoiler table ----

    @Test
    fun `every served shape x Show, Hide, Off x watched - red only from IN, no score outside Show, no result under Off`() {
        for (shape in Shape.values()) for (mode in ScoresMode.values()) for (watched in listOf(false, true)) {
            val shown = show(shape, mode, watched)
            val case = "$shape $mode watched=$watched -> $shown"
            val inPlay = shape == Shape.IN || shape == Shape.HALFTIME || (shape == Shape.FINAL && watched && mode != ScoresMode.OFF)
            assertEquals("red: $case", inPlay, shown.truth == TruthStatus.Confirmed.Live)
            assertEquals("Live: $case", inPlay, shown.status is GameStatus.Live)
            if (mode != ScoresMode.SHOW) assertTrue("a score outside Show: $case", scoreDigits.none { it in shown.line })
            if (mode == ScoresMode.OFF) {
                assertFalse("a result under Off: $case", shown.truth == TruthStatus.Confirmed.Final)
                assertFalse("a final word under Off: $case", "Final" in shown.line || "FT" in shown.line)
            }
            if (watched && mode != ScoresMode.OFF) {
                assertFalse("ended before the picture: $case", shown.truth == TruthStatus.Confirmed.Final || "Final" in shown.line)
            }
            // A live line never carries a score, in any mode: the score lives in the chip.
            if (shown.status is GameStatus.Live) assertTrue("a score on a live line: $case", scoreDigits.none { it in shown.line })
        }
    }

    @Test
    fun `the final shows its score under Show only, and Score hidden under Hide`() {
        val showLine = show(Shape.FINAL, ScoresMode.SHOW, watched = false)
        assertEquals(TruthStatus.Confirmed.Final, showLine.truth)
        assertTrue(showLine.line, "101" in showLine.line && "99" in showLine.line)
        assertEquals("Score hidden", show(Shape.FINAL, ScoresMode.HIDE_UNTIL_FOCUSED, watched = false).line)
        // Under Off a final is never served: the game reads by its start, never ended early by the feed (C-start).
        val offLine = show(Shape.FINAL, ScoresMode.OFF, watched = false)
        assertEquals(TruthStatus.Probably.Live(), offLine.truth)
        assertEquals("Started 3:30 PM", offLine.line)
    }

    @Test
    fun `a watched game whose final the delay holds back reads LIVE with no clock and no score`() {
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED)) {
            val shown = show(Shape.FINAL, mode, watched = true)
            assertEquals(TruthStatus.Confirmed.Live, shown.truth)
            assertEquals(GameStatus.Live(null), shown.status)
            assertTrue(shown.line, shown.line == "LIVE" || shown.line == "Score hidden")
        }
    }

    @Test
    fun `graduation in place - Checking, then red with the dot only, in every mode`() {
        val waiting = TruthInputs(
            profileId = 1, rows = listOf(item),
            feeds = SpineBudget.leaguesOf(listOf(item)).associate { it.league to SpineFeedCondition.WAITING }
        )
        val first = SportsLiveTruth.compute(waiting, TruthMemory(), config, busy)
        val checking = GameStatus.of(first.snapshot.games.getValue(key), busy)
        assertEquals(GameStatus.Checking(start), checking)
        assertEquals("Started 3:30 PM", GameStatusText.of(checking, null, strings, timeOf))
        // The first answer: in play.
        assertEquals("Score hidden", show(Shape.IN, ScoresMode.HIDE_UNTIL_FOCUSED, watched = false, memory = first.memory).line)
        assertEquals("LIVE", show(Shape.IN, ScoresMode.OFF, watched = false, memory = first.memory).line)
        assertEquals("● Q2 5:00", show(Shape.IN, ScoresMode.SHOW, watched = false, memory = first.memory).line)
    }

    // ---- #502: the ESPN state matrix ----

    @Test
    fun `every ESPN state to one status - Show`() {
        fun status(shape: Shape) = show(shape, ScoresMode.SHOW, watched = false)
        assertTrue(status(Shape.PRE).status is GameStatus.StartingSoon)
        assertEquals(TruthStatus.Confirmed.Pre, status(Shape.PRE).truth)
        assertEquals(TruthStatus.Confirmed.Live, status(Shape.HALFTIME).truth)
        assertEquals(GameStatus.Postponed("Postponed", mayResume = false), status(Shape.POSTPONED).status)
        assertEquals(GameStatus.Postponed("Canceled", mayResume = false), status(Shape.CANCELLED).status)
        // A delay or suspension may resume: never Just ended.
        assertEquals(GameStatus.Postponed("Rain Delay", mayResume = true), status(Shape.DELAYED).status)
        assertEquals(GameStatus.Postponed("Suspended", mayResume = true), status(Shape.SUSPENDED).status)
        assertTrue(status(Shape.FINAL).status is GameStatus.Final)
        // A state ESPN does not name decides nothing: the row by its start, never red.
        assertEquals(TruthStatus.Probably.Live(), status(Shape.UNKNOWN).truth)
    }

    @Test
    fun `a delay after play started is in play, before it a pre-game delay`() {
        val inPlay = TruthMemory(wasIn = setOf(snapshotOf(Shape.IN).eventId))
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), show(Shape.DELAYED, ScoresMode.SHOW, false, inPlay).truth)
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = false), show(Shape.DELAYED, ScoresMode.SHOW, false).truth)
    }

    @Test
    fun `every ESPN state under Off - started is red, postponed and cancelled read so, the rest by start time`() {
        fun truth(shape: Shape) = show(shape, ScoresMode.OFF, watched = false).truth
        assertEquals(TruthStatus.Confirmed.Live, truth(Shape.IN))
        assertEquals(TruthStatus.Confirmed.Off("Postponed", mayResume = false, wasIn = false), truth(Shape.POSTPONED))
        assertEquals(TruthStatus.Confirmed.Off("Cancelled", mayResume = false, wasIn = false), truth(Shape.CANCELLED))
        // Delays, suspensions, finals and scheduled games tell an Off profile nothing.
        listOf(Shape.PRE, Shape.FINAL, Shape.DELAYED, Shape.SUSPENDED, Shape.UNKNOWN).forEach { shape ->
            assertEquals("$shape", TruthStatus.Probably.Live(), truth(shape))
        }
    }

    private companion object {
        const val MIN = 60_000L
    }
}
