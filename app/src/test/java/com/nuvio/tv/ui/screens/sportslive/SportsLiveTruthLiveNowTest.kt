package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthOver
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthInputs
import com.nuvio.tv.core.sportslive.truth.TruthMemory
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.home.homeTruthWork
import com.nuvio.tv.ui.screens.sportslive.dual.dualPickerBoards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 step 6 (#528): Live now drawn from the truth pass under the ESPN-first list (spec live-now, "ESPN-first list"). */
class SportsLiveTruthLiveNowTest {

    private val now = AlertFixtures.START + 30 * MINUTE
    private val start = AlertFixtures.START
    private val game = AlertFixtures.item(name = "Pacers @ 76ers", isLive = true, startMs = start)
    private val cricket = AlertFixtures.item(name = "India vs Australia", sport = "Cricket", isLive = true, startMs = start)
    private val untimed = AlertFixtures.item(name = "Mumbai vs Chennai", sport = "Cricket", isLive = true, startMs = null)
    private val channel = AlertFixtures.item(name = "Sports One", isChannel = true, isLive = true, startMs = null)
    private val bare = AlertFixtures.item(name = "ISL", sport = "Soccer", isLive = true, startMs = start)

    private val inPlay: ScoreSnapshot = AlertFixtures.live(55, 48)
    private val spine = SpineEvent(inPlay.eventId, EspnLeagueMap.NBA, ScoreState.IN, start, "Indiana Pacers" to "Philadelphia 76ers", null)

    private fun truthGame(
        item: SportsLiveItem,
        status: TruthStatus,
        why: WhyCode = WhyCode.UNCOVERED,
        event: SpineEvent? = null,
        startKnown: Boolean = item.startMs != null
    ) = TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, why, item.startMs, startKnown)

    private fun snapshot(vararg games: TruthGame, otherStreams: Set<String> = emptySet()) =
        TruthSnapshot(now - 1_000, 1, SpineState.UP, games.associateBy { it.primaryKey }, otherStreams = otherStreams)

    // ---- each truth status to Live now's sets ----

    @Test
    fun `red only for a game ESPN serves in play, with its own event's clock`() {
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(game),
            snapshot(truthGame(game, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine)),
            mapOf(game.streamKey to inPlay),
            now
        )
        assertEquals(GameStatus.Live(inPlay), rows.statuses[game.streamKey])
        assertEquals(setOf(game.streamKey), rows.confirmedLive)
        assertTrue(rows.probably.isEmpty() && rows.checking.isEmpty() && rows.ended.isEmpty())
    }

    @Test
    fun `a snapshot of another event never lends a clock to a confirmed row`() {
        val other = inPlay.copy(eventId = "other")
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(game),
            snapshot(truthGame(game, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine)),
            mapOf(game.streamKey to other),
            now
        )
        assertEquals(GameStatus.Live(null), rows.statuses[game.streamKey])
    }

    @Test
    fun `probably live, checking, not started and a row not judged yet - none of them red or counted live`() {
        val later = AlertFixtures.item(name = "Bulls @ Knicks", isLive = true, startMs = now + 2 * HOUR)
        val notJudged = AlertFixtures.item(name = "Heat @ Magic", isLive = true, startMs = start)
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(cricket, game, later, notJudged, untimed),
            snapshot(
                truthGame(cricket, TruthStatus.Probably.Live(), WhyCode.UNCOVERED),
                truthGame(game, TruthStatus.Checking(now + 3_000), WhyCode.ATTACHED),
                truthGame(later, TruthStatus.Probably.NotStarted(now + 2 * HOUR)),
                truthGame(untimed, TruthStatus.Probably.Live(), WhyCode.NO_START, startKnown = false)
            ),
            emptyMap(),
            now
        )
        assertEquals(GameStatus.ProbablyLive(start), rows.statuses[cricket.streamKey])
        assertEquals(GameStatus.ProbablyLive(null), rows.statuses[untimed.streamKey])
        assertEquals(GameStatus.Checking(start), rows.statuses[game.streamKey])
        // A row the pass has not judged yet (cold open, a profile just switched to) waits: never red before its pass.
        assertEquals(GameStatus.Checking(start), rows.statuses[notJudged.streamKey])
        assertTrue(rows.statuses[later.streamKey] is GameStatus.StartingSoon)
        assertEquals(setOf(cricket.streamKey, untimed.streamKey), rows.probably)
        assertEquals(setOf(game.streamKey, notJudged.streamKey), rows.checking)
        assertTrue(rows.confirmedLive.isEmpty())
        assertEquals(WhyCode.NO_START, rows.why[untimed.streamKey])
        assertNull(rows.why[notJudged.streamKey])
    }

    @Test
    fun `finals and estimates go to Just ended, only ESPN finals are confirmed over`() {
        val final = AlertFixtures.final(101, 99)
        val finalEvent = spine.copy(state = ScoreState.POST)
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(game, cricket),
            snapshot(
                truthGame(game, TruthStatus.Confirmed.Final, WhyCode.ATTACHED, finalEvent),
                truthGame(cricket, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now - MINUTE))
            ),
            mapOf(game.streamKey to final),
            now
        )
        assertEquals(GameStatus.Final(final), rows.statuses[game.streamKey])
        assertEquals(EndedSignal.FINAL, rows.ended.getValue(game.streamKey).signal)
        assertSame(final, rows.ended.getValue(game.streamKey).event)
        assertEquals(EndedSignal.ESTIMATE, rows.ended.getValue(cricket.streamKey).signal)
        assertEquals(setOf(game.streamKey), rows.confirmedOver)
    }

    @Test
    fun `postponed is not playing, a delay that may resume is not`() {
        val other = AlertFixtures.item(name = "Bulls @ Knicks", isLive = true, startMs = start)
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(game, other),
            snapshot(
                truthGame(game, TruthStatus.Confirmed.Off("Postponed", mayResume = false), WhyCode.ATTACHED, spine),
                truthGame(other, TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), WhyCode.ATTACHED, spine)
            ),
            emptyMap(),
            now
        )
        assertEquals(setOf(game.streamKey), rows.notPlaying)
        assertEquals(ScoreboardGroup.NOT_PLAYING, scoreboardGroupOf(rows.statuses.getValue(game.streamKey), game))
        assertEquals(ScoreboardGroup.LIVE, scoreboardGroupOf(rows.statuses.getValue(other.streamKey), other))
    }

    @Test
    fun `a channel is left to the board and a closed-world row goes to Other streams`() {
        val rows = SportsLiveTruthLiveNow.rows(listOf(channel, bare), snapshot(otherStreams = setOf(bare.streamKey)), emptyMap(), now)
        // #605: an Other stream has the status the Other streams list draws (no start), never none (a classic fallback).
        assertEquals(mapOf(bare.streamKey to GameStatus.Upcoming(null, hasTimeOfDay = false)), rows.statuses)
        assertEquals(setOf(bare.streamKey), rows.otherStreams)
    }

    @Test
    fun `605 an untagged untimed row is an Other stream on every surface, never live or probably live`() {
        val blind = AlertFixtures.item(name = "BG Pathum United vs Lion City Sailors", sport = null, isLive = true, startMs = null)
        // The hub hands the pass the lists' "no sport" reading (review F5).
        val inputs = TruthInputs(profileId = 1, rows = listOf(blind), untagged = setOf(blind.streamKey))
        val truth = SportsLiveTruth.compute(inputs, TruthMemory(), SportsLiveTruthConfig.DEFAULT, now).snapshot
        val key = blind.streamKey
        // A stale in-play snapshot raced onto the row is never drawn.
        val scores = mapOf(key to inPlay)
        // Live now: Other streams, in no lane and no count.
        val rows = SportsLiveTruthLiveNow.rows(listOf(blind), truth, scores, now)
        assertEquals(setOf(key), rows.otherStreams)
        assertTrue(key !in rows.probably && key !in rows.checking && key !in rows.confirmedLive && key !in rows.countedLive)
        assertEquals(GameStatus.Upcoming(null, hasTimeOfDay = false), rows.statuses[key])
        assertTrue(sportsLiveTruthScores(scores, rows.statuses).isEmpty())
        // Kept on a frozen board: never red, never Probably live.
        val board = scoreboardRows(
            items = listOf(blind), tab = SportsLiveTab.LIVE_NOW, scores = scores, mode = ScoresMode.SHOW,
            revealed = emptySet(), nowMs = now, keepOrder = true, truth = rows.statuses
        ).single()
        assertFalse(board.status is GameStatus.Live || board.status is GameStatus.ProbablyLive)
        assertEquals(0, SportsLiveTruthLiveNow.confirmedInPlace(listOf(board)))
        // Player panel: leaves the list, passed over by CH+-; its row reads the same status.
        val split = panelTruthSplit(listOf(blind), listOf(blind), rows, scores)
        assertTrue(split.live.isEmpty() && split.justEnded.isEmpty())
        assertTrue(key in split.finished)
        val panelRow = groupPanelRows(listOf(blind), scores, ScoresMode.SHOW, emptySet(), now, listedLive = true, truth = rows.statuses).single()
        assertFalse(panelRow.status is GameStatus.Live || panelRow.status is GameStatus.ProbablyLive)
        // Dual picker: the same status, no score.
        val dual = dualPickerBoards(listOf(blind), scores, ScoresMode.SHOW, emptySet(), now, truth).getValue(key)
        assertFalse(dual.status is GameStatus.Live || dual.status is GameStatus.ProbablyLive)
        assertNull(dual.chip)
        // Up next, Next live game, Second game, the dual panes and the player's zap pick: passed over.
        assertEquals(setOf(key), SportsLiveTruthOver.sourceKeys(listOf(blind), truth))
        // Home: leaves the Live now row, never counted.
        val home = homeTruthWork(listOf(blind), listOf(blind), truth, scores, now)
        assertTrue(key in home.work.ended && key in home.work.over)
        assertEquals(0, home.liveCount)
        assertTrue(home.probablyLive.isEmpty())
    }

    // ---- lanes ----

    @Test
    fun `probably live and checking sit in the PROBABLY LIVE lane on Live now, never on Upcoming`() {
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, scoreboardGroupOf(GameStatus.ProbablyLive(start), cricket))
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, scoreboardGroupOf(GameStatus.Checking(start), game))
        assertEquals(ScoreboardGroup.LATER, scoreboardGroupOf(GameStatus.ProbablyLive(start), cricket, SportsLiveTab.UPCOMING))
        assertEquals(ScoreboardGroup.LIVE.ordinal + 1, ScoreboardGroup.PROBABLY_LIVE.ordinal)
        assertFalse(ScoreboardGroup.PROBABLY_LIVE.over)
    }

    @Test
    fun `the board lists LIVE, then PROBABLY LIVE, then the rest, and a probably row with a stale snapshot shows no score`() {
        val rows = scoreboardRows(
            items = listOf(cricket, game),
            tab = SportsLiveTab.LIVE_NOW,
            scores = mapOf(game.streamKey to inPlay, cricket.streamKey to inPlay.copy(eventId = "stale")),
            mode = ScoresMode.SHOW,
            revealed = emptySet(),
            nowMs = now,
            keepOrder = true,
            truth = mapOf(cricket.streamKey to GameStatus.ProbablyLive(start), game.streamKey to GameStatus.Live(inPlay))
        )
        assertEquals(listOf(game.streamKey, cricket.streamKey), rows.map { it.item.streamKey })
        assertEquals(listOf(ScoreboardGroup.LIVE, ScoreboardGroup.PROBABLY_LIVE), rows.map { it.group })
        assertTrue(rows[0].chip is ScoreChip.Live)
        assertNotNull(rows[0].progress)
        assertNull(rows[1].chip)
        assertNull(rows[1].progress)
    }

    @Test
    fun `classic rows are untouched when no truth is given`() {
        val classic = scoreboardRows(listOf(game), SportsLiveTab.LIVE_NOW, emptyMap(), ScoresMode.SHOW, emptySet(), now, keepOrder = true)
        // MD3 (#1219): the classic list reads an unmatched listed game Probably live by its own listing, as the truth pass does.
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, classic.single().group)
        assertEquals(GameStatus.ProbablyLive(game.startMs?.takeIf { game.startHasTimeOfDay }), classic.single().status)
    }

    // ---- words ----

    private val chipStrings = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed", chip = chipStrings
    )

    private fun boardRow(item: SportsLiveItem, status: GameStatus, group: ScoreboardGroup = scoreboardGroupOf(status, item)) =
        ScoreboardRow(item, group, chip = null, art = null, firstFollowed = false, secondFollowed = false, probablyEnded = false, status = status)

    @Test
    fun `a probably-live row reads Probably live in grey over Started, or No start time, and never a dot`() {
        val timed = scoreboardStatusLines(boardRow(cricket, GameStatus.ProbablyLive(start)), strings, kickoff = "9:00 AM", nowMs = now)
        assertEquals("Probably live", timed.primary)
        assertEquals("Started " + agendaTimeText(start), timed.secondary)
        assertFalse(timed.live)
        assertTrue(timed.muted)
        val noStart = scoreboardStatusLines(boardRow(untimed, GameStatus.ProbablyLive(null)), strings, kickoff = null, nowMs = now)
        assertEquals("Probably live", noStart.primary)
        assertEquals("No start time", noStart.secondary)
        // Settled in the LIVE lane (its confirmation lapsed): the same words there.
        val lapsed = scoreboardStatusLines(boardRow(game, GameStatus.ProbablyLive(start), ScoreboardGroup.LIVE), strings, kickoff = null, nowMs = now)
        assertEquals("Probably live", lapsed.primary)
        assertFalse(lapsed.live)
    }

    @Test
    fun `a checking row reads its start, Started once past, Checking score with none`() {
        assertEquals(
            "Started " + agendaTimeText(start),
            scoreboardStatusLines(boardRow(game, GameStatus.Checking(start)), strings, kickoff = null, nowMs = now).primary
        )
        assertEquals("Checking score…", scoreboardStatusLines(boardRow(untimed, GameStatus.Checking(null)), strings, kickoff = null, nowMs = now).primary)
        assertFalse(scoreboardStatusLines(boardRow(game, GameStatus.Checking(start)), strings, kickoff = null, nowMs = now).live)
    }

    @Test
    fun `a row ESPN confirmed in the PROBABLY LIVE lane reads LIVE with the dot there`() {
        val lines = scoreboardStatusLines(boardRow(game, GameStatus.Live(inPlay), ScoreboardGroup.PROBABLY_LIVE), strings, kickoff = null, nowMs = now)
        assertEquals("LIVE", lines.primary)
        assertTrue(lines.live)
        // MD3 N1: confirmed with no ESPN game attached is not a confirmation of ours: Probably live, no dot.
        val noEvent = scoreboardStatusLines(boardRow(game, GameStatus.Live(null), ScoreboardGroup.PROBABLY_LIVE), strings, kickoff = null, nowMs = now)
        assertEquals("Probably live", noEvent.primary)
        assertFalse(noEvent.live)
    }

    // ---- counts (D5, §1.7) ----

    @Test
    fun `PROBABLY LIVE counts its probably and checking rows, LIVE only rows that read live`() {
        val confirmedInLane = boardRow(game, GameStatus.Live(inPlay), ScoreboardGroup.PROBABLY_LIVE)
        val lapsedInLive = boardRow(untimed, GameStatus.ProbablyLive(null), ScoreboardGroup.LIVE)
        val rows = listOf(
            lapsedInLive,
            boardRow(cricket, GameStatus.ProbablyLive(start)),
            boardRow(bare, GameStatus.Checking(start)),
            confirmedInLane
        )
        val counts = sportsLiveGroupCounts(rows)
        assertEquals(2, counts[ScoreboardGroup.PROBABLY_LIVE])
        // No LIVE number from a lapsed row: the header then reads plain LIVE, never "LIVE · 0".
        assertNull(counts[ScoreboardGroup.LIVE])
        assertEquals(1, SportsLiveTruthLiveNow.confirmedInPlace(rows))
        assertEquals(0, SportsLiveTruthLiveNow.confirmedInPlace(null))
    }

    // ---- graduation in place ----

    @Test
    fun `graduation in place - a probably row ESPN confirms turns red where it is, the next fresh order moves it`() {
        val shown = listOf(boardRow(game, GameStatus.Live(inPlay)), boardRow(cricket, GameStatus.ProbablyLive(start)))
        // MD3: ESPN's game attached (a confirmation with none reads Probably live, N1).
        val confirmed = boardRow(cricket, GameStatus.Live(inPlay))
        val built = listOf(boardRow(game, GameStatus.Live(inPlay)), confirmed)
        val settled = SportsLiveSettledRows.settle(shown, built)
        assertEquals(listOf(game.streamKey, cricket.streamKey), settled.map { it.item.streamKey })
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, settled[1].group)
        assertEquals(GameStatus.Live(inPlay), settled[1].status)
        assertTrue(settled[1].redLive)
        assertEquals(1, SportsLiveTruthLiveNow.confirmedInPlace(settled))
        // A fresh order (no previous board): as built, in LIVE.
        assertEquals(ScoreboardGroup.LIVE, built[1].group)
    }

    @Test
    fun `a confirmed row whose feed lapses greys in place and is not counted under LIVE`() {
        val shown = listOf(boardRow(game, GameStatus.Live(inPlay)))
        val built = listOf(boardRow(game, GameStatus.ProbablyLive(start)))
        val settled = SportsLiveSettledRows.settle(shown, built).single()
        assertEquals(ScoreboardGroup.LIVE, settled.group)
        assertTrue(settled.status is GameStatus.ProbablyLive)
        assertNull(sportsLiveGroupCounts(listOf(settled))[ScoreboardGroup.LIVE])
    }

    // ---- first cold open (G5) ----

    @Test
    fun `the first cold open waits for checking rows at most one second, and never once a key was pressed`() {
        val first = 10_000L
        // #628 stage A (user 2026-11-29): about 1 s, then the list shows with its statuses filling in place.
        assertEquals(1_000L, SportsLiveTruthLiveNow.SETTLE_MAX_MS)
        assertTrue(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first))
        assertTrue(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first + 999))
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first + 1_000))
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first + 3_000))
        // #628 A2 review B1: a wall clock stepped back never holds (it would until the clock caught up).
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first - 600_000))
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = false, firstBuildAtMs = first, nowMs = first - 1))
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 0, keyPressed = false, firstBuildAtMs = first, nowMs = first))
        assertFalse(SportsLiveTruthLiveNow.settleHolds(checking = 2, keyPressed = true, firstBuildAtMs = first, nowMs = first))
    }

    // ---- why line, scores ----

    @Test
    fun `every why code maps to at most one text, and a covered league never reads no live score feed`() {
        for (why in WhyCode.values()) {
            val text = sportsLiveWhyText(why)
            if (why == WhyCode.ATTACHED || why == WhyCode.CLOSED_WORLD) assertNull("$why", text) else assertNotNull("$why", text)
            if (why != WhyCode.UNCOVERED) assertTrue("$why", text != R.string.sports_live_why_uncovered)
        }
        assertEquals(R.string.sports_live_why_no_match, sportsLiveWhyText(WhyCode.COVERED_NO_MATCH))
        assertEquals(R.string.sports_live_why_unavailable, sportsLiveWhyText(WhyCode.HOLD_EXPIRED))
        assertEquals(R.string.sports_live_why_unavailable, sportsLiveWhyText(WhyCode.SPINE_DOWN))
    }

    @Test
    fun `no stale score of an unconfirmed row reaches the screen, and classic scores pass as they are`() {
        val scores = mapOf(game.streamKey to inPlay, cricket.streamKey to inPlay, untimed.streamKey to inPlay)
        assertSame(scores, sportsLiveTruthScores(scores, null))
        val shown = sportsLiveTruthScores(
            scores,
            mapOf(
                game.streamKey to GameStatus.Live(inPlay),
                cricket.streamKey to GameStatus.ProbablyLive(start),
                untimed.streamKey to GameStatus.Checking(null)
            )
        )
        assertEquals(setOf(game.streamKey), shown.keys)
        val nothingDropped = sportsLiveTruthScores(mapOf(game.streamKey to inPlay), mapOf(cricket.streamKey to GameStatus.ProbablyLive(start)))
        assertEquals(setOf(game.streamKey), nothingDropped.keys)
    }

    // ---- review #528 ----

    @Test
    fun `review M1 - an ended row keeps its first end time and leaves Live now after its linger, as classic`() {
        val finalEvent = spine.copy(state = ScoreState.POST)
        val final = AlertFixtures.final(101, 99)
        fun pass(at: Long, since: Map<String, Long>) = SportsLiveTruthLiveNow.rows(
            listOf(game, cricket),
            snapshot(
                truthGame(game, TruthStatus.Confirmed.Final, WhyCode.ATTACHED, finalEvent),
                truthGame(cricket, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now - MINUTE))
            ),
            mapOf(game.streamKey to final),
            at,
            since
        )
        val first = pass(now, emptyMap())
        assertEquals(now, first.ended.getValue(game.streamKey).endedAtMs)
        assertEquals(now - MINUTE, first.ended.getValue(cricket.streamKey).endedAtMs)
        // A later build keeps the same end times (stable statuses, L1).
        val later = pass(now + 10 * MINUTE, first.endedSince)
        assertEquals(now, later.ended.getValue(game.streamKey).endedAtMs)
        assertEquals(first.statuses[cricket.streamKey], later.statuses[cricket.streamKey])
        // 30 min after the final it is gone; the estimate stays 6 h.
        val gone = pass(now + 30 * MINUTE, later.endedSince)
        assertEquals(setOf(game.streamKey), gone.dropped)
        assertNull(gone.statuses[game.streamKey])
        assertTrue(cricket.streamKey in gone.ended)
        assertTrue(cricket.streamKey in pass(now - MINUTE + 6 * HOUR, gone.endedSince).dropped)
        assertFalse(cricket.streamKey in pass(now - 2 * MINUTE + 6 * HOUR, gone.endedSince).dropped)
    }

    @Test
    fun `review M2 - a probably row that turns Probably ended stays in its lane on a settled list`() {
        val shown = listOf(boardRow(cricket, GameStatus.ProbablyLive(start)), boardRow(game, GameStatus.ProbablyLive(start)))
        val estimate = GameStatus.JustEnded(com.nuvio.tv.core.sportslive.EndedGame(EndedSignal.ESTIMATE, now))
        val built = listOf(boardRow(game, GameStatus.ProbablyLive(start)), boardRow(cricket, estimate))
        val settled = SportsLiveSettledRows.settle(shown, built)
        assertEquals(listOf(cricket.streamKey, game.streamKey), settled.map { it.item.streamKey })
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, settled[0].group)
        assertTrue(settled[0].endedInPlace)
        // An ESPN final never seen in play still leaves at once (#484).
        val final = GameStatus.Final(AlertFixtures.final(101, 99))
        val finalBuilt = listOf(boardRow(game, GameStatus.ProbablyLive(start)), boardRow(cricket, final))
        assertEquals(ScoreboardGroup.JUST_ENDED, SportsLiveSettledRows.settle(shown, finalBuilt).first { it.item == cricket }.group)
    }

    @Test
    fun `review M3 - only games in play by ESPN are counted live, a delay in play is not (MD3 B5)`() {
        val later = AlertFixtures.item(name = "Bulls @ Knicks", isLive = true, startMs = now + 10 * MINUTE)
        val delayed = AlertFixtures.item(name = "Heat @ Magic", isLive = true, startMs = start)
        val rows = SportsLiveTruthLiveNow.rows(
            listOf(game, later, delayed, cricket),
            snapshot(
                truthGame(game, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine),
                truthGame(later, TruthStatus.Probably.NotStarted(now + 10 * MINUTE)),
                truthGame(delayed, TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), WhyCode.ATTACHED, spine),
                truthGame(cricket, TruthStatus.Probably.Live())
            ),
            // ESPN's in-play snapshot of the confirmed game (MD3 N1: a confirmation with no snapshot reads Probably live).
            mapOf(game.streamKey to inPlay),
            now
        )
        // MD3 (design B5): a delay after play started keeps the LIVE lane but is not counted, as the LIVE header.
        assertEquals(setOf(game.streamKey), rows.countedLive)
    }

    @Test
    fun `review L3 - a red or final row keeps only the snapshot of its own event`() {
        val other = inPlay.copy(eventId = "other")
        val shown = sportsLiveTruthScores(
            mapOf(game.streamKey to other, cricket.streamKey to inPlay),
            mapOf(game.streamKey to GameStatus.Live(inPlay), cricket.streamKey to GameStatus.Live(inPlay))
        )
        assertEquals(setOf(cricket.streamKey), shown.keys)
    }

    @Test
    fun `617 - a row not started yet never shows a live or final score, only ESPN's pre-game snapshot`() {
        val pre = AlertFixtures.pre()
        val final = AlertFixtures.final(101, 99)
        val soon = GameStatus.StartingSoon(start, 0 to 15)
        for (status in listOf(GameStatus.Upcoming(start, hasTimeOfDay = true), soon)) {
            assertTrue("$status", sportsLiveTruthHides(inPlay, status))
            assertTrue("$status", sportsLiveTruthHides(final, status))
            // ESPN's PRE carries logos, records and ranks, never a score: kept.
            assertFalse("$status", sportsLiveTruthHides(pre, status))
        }
        // Classic (no truth status) is untouched.
        assertFalse(sportsLiveTruthHides(inPlay, null))
    }

    // ---- live.29 #581 (review #524a L3) ----

    @Test
    fun `live 29 581 - every surface ends a game at the pass's one time, the dual picker too, and drops it alike`() {
        val finalEvent = spine.copy(state = ScoreState.POST)
        val final = AlertFixtures.final(101, 99)
        // The pass first saw the final 20 min ago; the estimate with no time of its own (no link) 10 min ago.
        val truth = snapshot(
            truthGame(game, TruthStatus.Confirmed.Final, WhyCode.ATTACHED, finalEvent).copy(endedAtMs = now - 20 * MINUTE),
            truthGame(cricket, TruthStatus.Probably.Ended(EndSignal.NO_LINK)).copy(endedAtMs = now - 10 * MINUTE)
        )
        fun pass(at: Long, since: Map<String, Long>) =
            SportsLiveTruthLiveNow.rows(listOf(game, cricket), truth, mapOf(game.streamKey to final), at, since)
        // Live now, which saw them first just now, and the dual picker, which keeps no end times of its own.
        val liveNow = pass(now, mapOf(game.streamKey to now, cricket.streamKey to now))
        val picker = pass(now, emptyMap())
        for (rows in listOf(liveNow, picker)) {
            assertEquals(now - 20 * MINUTE, rows.ended.getValue(game.streamKey).endedAtMs)
            assertEquals(now - 10 * MINUTE, rows.ended.getValue(cricket.streamKey).endedAtMs)
        }
        // The picker builds again a minute on: the same statuses, never a fresh end each build.
        assertEquals(picker.statuses, pass(now + MINUTE, emptyMap()).statuses)
        // 30 min after the pass's time the final is gone everywhere.
        assertTrue(game.streamKey in pass(now + 10 * MINUTE, emptyMap()).dropped)
        assertTrue(game.streamKey in pass(now + 10 * MINUTE, liveNow.endedSince).dropped)
        assertFalse(game.streamKey in pass(now + 10 * MINUTE - 1, emptyMap()).dropped)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
