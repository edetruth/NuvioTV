package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.LabelTone
import com.nuvio.tv.core.sportslive.LabelWord
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.WhyKind
import com.nuvio.tv.core.sportslive.scores.WhyTag
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.matchday.MatchdayTier
import com.nuvio.tv.ui.screens.sportslive.matchday.matchdayTierOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * I2 (#1265) guard "no mark from saved data": a row this visit's add-on list has not answered, or one whose score is a copy
 * kept from before the app closed, never reads LIVE, Probably live, Final, Probably ended or an off word, never red, never
 * counted, and draws no score, clock, progress, excitement or "No streams" on Classic, its counts or Matchday. Cases C1-C3,
 * C8, C9 of the plan comment on #1265; r3 (K1-K5): the gate is in the build ([groupPanelRows]), and an ESPN answer of
 * this session (a confirmed live game, a final, a postponement) is kept.
 */
class SportsLiveSavedMarksGuardTest {

    private val pacersEvent = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }

    private fun item(name: String, startMs: Long? = NOW - HOUR) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse(name)
    )

    private val inPlay: ScoreSnapshot = pacersEvent.copy(
        state = ScoreState.IN, isFinal = false, clockText = "4:12 - 4th", startMs = NOW - HOUR, timeValid = true,
        home = pacersEvent.home.copy(score = 80), away = pacersEvent.away.copy(score = 88)
    )
    private val final: ScoreSnapshot = inPlay.copy(state = ScoreState.POST, isFinal = true, clockText = null)

    private val pacers = item("Pacers @ 76ers")
    private val unmatched = item("Virginia vs North Carolina")

    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
        chip = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    )

    private val forbidden = setOf(LabelWord.LIVE, LabelWord.PROBABLY_LIVE, LabelWord.FINAL, LabelWord.PROBABLY_ENDED, LabelWord.OFF_WORD)

    /** Every status a row can carry, each with the marks a fresh build would draw for it. */
    private val statuses: List<GameStatus> = listOf(
        GameStatus.Live(inPlay),
        GameStatus.Live(null),
        GameStatus.ProbablyLive(NOW - HOUR),
        GameStatus.ProbablyLive(null),
        GameStatus.Final(final),
        GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, NOW - MINUTE, final)),
        GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW - MINUTE)),
        GameStatus.Postponed("Delayed", mayResume = true),
        GameStatus.Postponed("Postponed"),
        GameStatus.Checking(NOW - HOUR)
    )

    private val soon = item("Celtics @ Knicks", startMs = NOW + 30 * MINUTE)

    private fun board(
        mode: ScoresMode?,
        scores: Map<String, ScoreSnapshot> = mapOf(pacers.streamKey to inPlay),
        unanswered: Set<String> = emptySet(),
        all: Boolean = false,
        ended: Map<String, EndedGame> = emptyMap(),
        items: List<SportsLiveItem> = listOf(pacers, unmatched),
        truth: Map<String, GameStatus> = emptyMap()
    ) = SportsLiveBoard.build(
        SportsLiveBoardInputs(
            tab = SportsLiveTab.LIVE_NOW,
            filter = null,
            items = items,
            scores = SportsLiveBoardScores(scores = if (mode == ScoresMode.OFF) emptyMap() else scores, mode = mode),
            ended = ended,
            noStreams = setOf(unmatched.streamKey),
            excitement = mapOf(pacers.streamKey to WhyTag(WhyKind.CLOSE_LATE, 2)),
            followed = emptyList(),
            clockMs = NOW,
            logoRevision = 0,
            truth = truth,
            unanswered = unanswered,
            unansweredAll = all
        )
    )

    private fun SportsLiveBoard.rowOf(item: SportsLiveItem): ScoreboardRow = rows!!.first { it.item.streamKey == item.streamKey }

    private fun assertNoMark(row: ScoreboardRow, case: String) {
        val label = row.label
        assertFalse("$case: word ${label.word}", label.word in forbidden)
        assertNotEquals("$case: red", LabelTone.RED, label.tone)
        assertFalse("$case: counted", label.counted)
        assertFalse("$case: redLive", row.redLive)
        assertNull("$case: chip", row.chip)
        assertNull("$case: progress", row.progress)
        assertNull("$case: excitement", row.excitement)
        assertNull("$case: tennis", row.tennis)
        assertFalse("$case: no streams", row.noStreams)
        assertFalse("$case: close game", row.closeGame)
        assertFalse("$case: probably ended", row.probablyEnded)
        assertFalse("$case: listed live", row.listedOnly)
        assertFalse("$case: revealable", row.revealable)
        // r2 (Opus B3, Gemini B1): never under Just ended or Not playing, never in their counts or the Timeline's FINAL block.
        assertFalse("$case: group ${row.group}", row.group.over)
        assertNotEquals("$case: stage tier", MatchdayTier.LIVE, matchdayTierOf(row))
        val lines = scoreboardStatusLines(row, strings, kickoff = "7:00 PM", nowMs = NOW)
        assertFalse("$case: live line", lines.live)
        assertFalse("$case: line ${lines.primary}", lines.primary in setOf("LIVE", "Final", "FT", "Probably ended", "Probably live", "Postponed", "Delayed", "Score hidden"))
        assertFalse("$case: second line ${lines.secondary}", lines.secondary in setOf("Score hidden", "4th"))
    }

    /** One header per group: the rows come group by group, in group order (the list draws a header at each change). */
    private fun assertGroupedOnce(rows: List<ScoreboardRow>) {
        val groups = rows.map { it.group }
        assertEquals("sorted $groups", groups.sortedBy { it.ordinal }, groups)
        assertEquals("one run per group $groups", groups.distinct().size, groups.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    /** A status built from the listing alone (no ESPN answer of this session): the ones an unanswered row may not draw. */
    private fun listingOnly(status: GameStatus): Boolean = when (status) {
        is GameStatus.ProbablyLive, is GameStatus.Checking -> true
        is GameStatus.Live -> status.event == null
        is GameStatus.JustEnded -> status.ended.event == null
        else -> false
    }

    @Test
    fun `C1 K1 an unanswered row of every status in the board build draws no mark from the listing and keeps this session's ESPN answer`() {
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            for (status in statuses) {
                val board = board(mode, truth = mapOf(pacers.streamKey to status), unanswered = setOf(pacers.streamKey, unmatched.streamKey))
                val row = board.rowOf(pacers)
                if (listingOnly(status)) {
                    assertNoMark(row, "$status $mode")
                    assertEquals("$status $mode", 0, sportsLiveGroupCounts(board.rows!!)[ScoreboardGroup.LIVE] ?: 0)
                } else {
                    assertEquals("$status $mode", status, row.status)
                }
                assertNoMark(board.rowOf(unmatched), "unmatched beside $status $mode")
                assertGroupedOnce(board.rows!!)
            }
        }
    }

    @Test
    fun `C1 an unanswered game whose final was remembered from an earlier run reads Checking at its start, never Final`() {
        val remembered = mapOf(pacers.streamKey to EndedGame(EndedSignal.FINAL, NOW - MINUTE, event = null, graced = false))
        val board = board(ScoresMode.SHOW, scores = emptyMap(), ended = remembered, unanswered = setOf(pacers.streamKey))
        val row = board.rowOf(pacers)
        assertEquals(GameStatus.Checking(NOW - HOUR), row.status)
        assertNoMark(row, "remembered final")
    }

    // C2 (a score saved before the app closed draws nothing) is the repository's since r2: it never serves one, for every
    // surface (LiveScoresRepositoryTest `R1` `R2` `R3`).

    @Test
    fun `C3 K2 a whole board not answered counts only this session's ESPN game live and gives Matchday no stage from the listing`() {
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED)) {
            val rows = board(mode, all = true).rows!!
            assertEquals(1, sportsLiveGroupCounts(rows)[ScoreboardGroup.LIVE] ?: 0)
            assertTrue(rows.single { it.item.streamKey == pacers.streamKey }.redLive)
            assertNoMark(rows.single { it.item.streamKey == unmatched.streamKey }, "unmatched $mode")
            assertGroupedOnce(rows)
        }
        // Under Off nothing is answered by ESPN: no row is live.
        val off = board(ScoresMode.OFF, all = true).rows!!
        assertEquals(0, sportsLiveGroupCounts(off)[ScoreboardGroup.LIVE] ?: 0)
        assertTrue(off.none { matchdayTierOf(it) == MatchdayTier.LIVE })
        off.forEach { assertNoMark(it, "${it.item.meta.name} off") }
    }

    @Test
    fun `C8 K3 a board not answered keeps rows titles teams and art, and the answered build brings the listing's marks back`() {
        val answered = board(ScoresMode.SHOW, scores = emptyMap())
        val unanswered = board(ScoresMode.SHOW, scores = emptyMap(), all = true)
        assertEquals(answered.items, unanswered.items)
        assertEquals(answered.rows!!.map { it.item }, unanswered.rows!!.map { it.item })
        assertEquals(answered.rows!!.map { it.art }, unanswered.rows!!.map { it.art })
        unanswered.rows!!.forEach { assertNoMark(it, "unanswered ${it.item.meta.name}") }
        assertEquals(GameStatus.Checking(NOW - HOUR), unanswered.rowOf(pacers).status)
        // After the transition (this visit's list answered): the listing's word again.
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), answered.rowOf(pacers).status)
        assertTrue(answered.rowOf(unmatched).noStreams)
    }

    @Test
    fun `R6 K4 an unanswered board keeps a fresh final under Just ended, moves a remembered one out, and the answered build puts it back`() {
        val remembered = mapOf(pacers.streamKey to EndedGame(EndedSignal.FINAL, NOW - MINUTE, event = null, graced = false))
        val blanked = board(ScoresMode.SHOW, scores = emptyMap(), ended = remembered, all = true)
        blanked.rows!!.forEach { assertNoMark(it, "blanked ${it.item.meta.name}") }
        assertEquals(0, sportsLiveGroupCounts(blanked.rows!!)[ScoreboardGroup.JUST_ENDED] ?: 0)
        assertEquals(GameStatus.Checking(NOW - HOUR), blanked.rowOf(pacers).status)
        // After the transition (this visit's list answered): back under Just ended.
        val answered = board(ScoresMode.SHOW, scores = emptyMap(), ended = remembered)
        assertEquals(ScoreboardGroup.JUST_ENDED, answered.rowOf(pacers).group)
        // This session's ESPN final is an answer: under Just ended, unanswered or not.
        val fresh = mapOf(pacers.streamKey to EndedGame(EndedSignal.FINAL, NOW - MINUTE, final))
        val freshBoard = board(ScoresMode.SHOW, scores = mapOf(pacers.streamKey to final), ended = fresh, all = true)
        assertEquals(ScoreboardGroup.JUST_ENDED, freshBoard.rowOf(pacers).group)
        assertEquals(1, sportsLiveGroupCounts(freshBoard.rows!!)[ScoreboardGroup.JUST_ENDED])
    }

    @Test
    fun `K5 a fresh ESPN final on an unanswered board reads Just ended, sorted, with one header per group`() {
        val fresh = mapOf(pacers.streamKey to EndedGame(EndedSignal.FINAL, NOW - MINUTE, final))
        val board = board(
            ScoresMode.SHOW, scores = mapOf(pacers.streamKey to final), ended = fresh, all = true,
            items = listOf(unmatched, soon, pacers)
        )
        val rows = board.rows!!
        assertGroupedOnce(rows)
        assertEquals(GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, NOW - MINUTE, final)), board.rowOf(pacers).status)
        assertEquals(ScoreboardGroup.JUST_ENDED, board.rowOf(pacers).group)
        val counts = sportsLiveGroupCounts(rows)
        assertEquals(1, counts[ScoreboardGroup.JUST_ENDED])
        assertEquals(1, counts[ScoreboardGroup.PROBABLY_LIVE])
        assertNoMark(board.rowOf(unmatched), "unmatched")
    }

    @Test
    fun `C9 an answered row with a fresh score keeps its LIVE and score`() {
        val board = board(ScoresMode.SHOW, unanswered = setOf(unmatched.streamKey))
        val row = board.rowOf(pacers)
        assertTrue(row.redLive)
        assertTrue(row.chip is ScoreChip.Live)
        assertEquals(WhyTag(WhyKind.CLOSE_LATE, 2), row.excitement)
        assertNoMark(board.rowOf(unmatched), "unanswered neighbour")
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
