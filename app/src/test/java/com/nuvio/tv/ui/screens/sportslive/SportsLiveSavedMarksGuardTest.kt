package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.LabelTone
import com.nuvio.tv.core.sportslive.LabelWord
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.ChipScore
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * I2 (#1265) guard "no mark from saved data": a row this visit's add-on list has not answered, or one whose score is a copy
 * kept from before the app closed, never reads LIVE, Probably live, Final, Probably ended or an off word, never red, never
 * counted, and draws no score, clock, progress, excitement or "No streams" on Classic, its counts or Matchday. Cases C1-C3,
 * C8, C9 of the plan comment on #1265.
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

    private fun markedRow(status: GameStatus, scoresOff: Boolean) = ScoreboardRow(
        item = pacers,
        // r2: the group a fresh build gives the status (an ended game under Just ended, a postponed one under Not playing).
        group = scoreboardGroupOf(status, pacers, SportsLiveTab.LIVE_NOW, if (scoresOff) ScoresMode.OFF else ScoresMode.SHOW),
        chip = ScoreChip.Live("4:12 - 4th", ChipScore(80, 88)),
        art = null,
        firstFollowed = false,
        secondFollowed = false,
        probablyEnded = true,
        status = status,
        progress = 0.9f,
        excitement = WhyTag(WhyKind.CLOSE_LATE, 2),
        noStreams = true,
        closeGame = true,
        listedOnly = true,
        revealable = true,
        scoresOff = scoresOff
    )

    private fun board(
        mode: ScoresMode?,
        scores: Map<String, ScoreSnapshot> = mapOf(pacers.streamKey to inPlay),
        unanswered: Set<String> = emptySet(),
        all: Boolean = false,
        ended: Map<String, EndedGame> = emptyMap()
    ) = SportsLiveBoard.build(
        SportsLiveBoardInputs(
            tab = SportsLiveTab.LIVE_NOW,
            filter = null,
            items = listOf(pacers, unmatched),
            scores = SportsLiveBoardScores(scores = if (mode == ScoresMode.OFF) emptyMap() else scores, mode = mode),
            ended = ended,
            noStreams = setOf(unmatched.streamKey),
            excitement = mapOf(pacers.streamKey to WhyTag(WhyKind.CLOSE_LATE, 2)),
            followed = emptyList(),
            clockMs = NOW,
            logoRevision = 0,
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

    @Test
    fun `C1 an unanswered row of every status under Show Hide and Off draws no mark`() {
        for (off in listOf(false, true)) {
            for (status in statuses) {
                val row = withUnanswered(
                    listOf(markedRow(status, off)), setOf(pacers.streamKey), all = false,
                    tab = SportsLiveTab.LIVE_NOW, mode = if (off) ScoresMode.OFF else ScoresMode.SHOW
                ).single()
                assertNoMark(row, "$status off=$off")
                assertEquals(0, sportsLiveGroupCounts(listOf(row))[ScoreboardGroup.LIVE] ?: 0)
            }
        }
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            val board = board(mode, unanswered = setOf(pacers.streamKey, unmatched.streamKey))
            board.rows!!.forEach { assertNoMark(it, "${it.item.meta.name} $mode") }
        }
    }

    @Test
    fun `C1 an unanswered ended game reads Checking at its start, never Final`() {
        val board = board(ScoresMode.SHOW, scores = mapOf(pacers.streamKey to final), unanswered = setOf(pacers.streamKey))
        val row = board.rowOf(pacers)
        assertEquals(GameStatus.Checking(NOW - HOUR), row.status)
        assertNoMark(row, "final")
    }

    // C2 (a score saved before the app closed draws nothing past its pre-game) is the repository's since r2: it never
    // serves one, for every surface (LiveScoresRepositoryTest `R1` `R3`).

    @Test
    fun `C3 a whole board not answered counts no game live and gives Matchday no stage`() {
        for (mode in listOf(ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            val rows = board(mode, all = true).rows!!
            assertEquals(0, sportsLiveGroupCounts(rows)[ScoreboardGroup.LIVE] ?: 0)
            assertTrue(rows.none { matchdayTierOf(it) == MatchdayTier.LIVE })
            rows.forEach { assertNoMark(it, "${it.item.meta.name} $mode") }
        }
    }

    @Test
    fun `C8 a blanked board keeps rows order titles teams and art, and the answered build brings the marks back`() {
        val fresh = board(ScoresMode.SHOW)
        val blanked = fresh.blankedForVisit()
        assertEquals(fresh.items, blanked.items)
        assertEquals(fresh.rows!!.map { it.item }, blanked.rows!!.map { it.item })
        assertEquals(fresh.rows!!.map { it.art }, blanked.rows!!.map { it.art })
        assertEquals(fresh.rows!!.map { it.group }, blanked.rows!!.map { it.group })
        assertSame(fresh.arts, blanked.arts)
        blanked.rows!!.forEach { assertNoMark(it, "blanked ${it.item.meta.name}") }
        assertEquals(0, sportsLiveGroupCounts(blanked.rows!!)[ScoreboardGroup.LIVE] ?: 0)
        // After the transition (this visit's list answered): the fresh build reads its marks again.
        val answered = board(ScoresMode.SHOW)
        assertTrue(answered.rowOf(pacers).redLive)
        assertEquals(1, sportsLiveGroupCounts(answered.rows!!)[ScoreboardGroup.LIVE])
    }

    @Test
    fun `R6 a blanked board moves an ended row out of Just ended, and the answered build puts it back`() {
        val ended = mapOf(pacers.streamKey to EndedGame(EndedSignal.FINAL, NOW - MINUTE, final))
        val fresh = board(ScoresMode.SHOW, scores = mapOf(pacers.streamKey to final), ended = ended)
        assertEquals(ScoreboardGroup.JUST_ENDED, fresh.rowOf(pacers).group)
        val blanked = fresh.blankedForVisit()
        blanked.rows!!.forEach { assertNoMark(it, "blanked ${it.item.meta.name}") }
        assertEquals(0, sportsLiveGroupCounts(blanked.rows!!)[ScoreboardGroup.JUST_ENDED] ?: 0)
        assertEquals(GameStatus.Checking(NOW - HOUR), blanked.rowOf(pacers).status)
        // After the transition (this visit's list answered): back under Just ended.
        val answered = board(ScoresMode.SHOW, scores = mapOf(pacers.streamKey to final), ended = ended)
        assertEquals(ScoreboardGroup.JUST_ENDED, answered.rowOf(pacers).group)
        assertEquals(1, sportsLiveGroupCounts(answered.rows!!)[ScoreboardGroup.JUST_ENDED])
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
