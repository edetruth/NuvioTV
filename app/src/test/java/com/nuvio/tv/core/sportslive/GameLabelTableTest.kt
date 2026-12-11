package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** MD3 (#1219, #1252): design md3-one-wording section 8, one case per state row. */
class GameLabelTableTest {

    private val inPlay: ScoreSnapshot =
        EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909986" }
            .let { it.copy(state = ScoreState.IN, startMs = NOW - HOUR, timeValid = true) }

    private fun item(startMs: Long? = NOW - HOUR, isLive: Boolean = true) = SportsLiveItem(
        meta = MetaPreview(
            id = "Lakers @ Suns", type = ContentType.UNKNOWN, rawType = "sport", name = "Lakers @ Suns", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = isLive, isChannel = false,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse("Lakers @ Suns")
    )

    private val red = GameLabel(LabelWord.LIVE, LabelTone.RED, counted = true, liveLane = true)
    private val probably = GameLabel(LabelWord.PROBABLY_LIVE, LabelTone.GREY, counted = false, liveLane = false)

    @Test
    fun `row 1 confirmed live reads red LIVE counted in every Scores mode that has data`() {
        assertEquals(red, gameLabelOf(GameStatus.Live(inPlay), ScoresMode.SHOW))
        // Hide until focused changes only the chip, never the label (Q3).
        assertEquals(red, gameLabelOf(GameStatus.Live(inPlay), ScoresMode.HIDE_UNTIL_FOCUSED))
    }

    @Test
    fun `row 2 a classic listed live game ESPN did not match is Probably live at the source`() {
        val status = GameStatus.of(item(), null, null, NOW)
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), status)
        assertEquals(probably, gameLabelOf(status, ScoresMode.SHOW))
        assertEquals(GameStatus.ProbablyLive(null), GameStatus.of(item(startMs = null), null, null, NOW))
    }

    @Test
    fun `row 2 N1 a truth live game with no attached event is never red or counted`() {
        assertEquals(probably, gameLabelOf(GameStatus.Live(null), ScoresMode.SHOW))
        assertNotEquals(LabelTone.RED, gameLabelOf(GameStatus.Live(null), ScoresMode.HIDE_UNTIL_FOCUSED).tone)
    }

    @Test
    fun `row 3 Checking is plain and never red or counted`() {
        val label = gameLabelOf(GameStatus.Checking(NOW - HOUR), ScoresMode.SHOW)
        assertEquals(GameLabel(LabelWord.CHECKING, LabelTone.PLAIN, counted = false, liveLane = false), label)
        assertEquals(label, gameLabelOf(GameStatus.Checking(null), ScoresMode.SHOW))
    }

    @Test
    fun `row 3 awaiting swaps a Probably live status to Checking and back once the feed answers`() {
        val probablyLive = GameStatus.ProbablyLive(NOW - HOUR)
        assertEquals(GameStatus.Checking(NOW - HOUR), awaitingAs(probablyLive, awaiting = true))
        // The state after the transition: the key leaves the awaiting set, the row reads Probably live again.
        assertEquals(probablyLive, awaitingAs(probablyLive, awaiting = false))
        // A confirmed game is never waiting.
        assertEquals(GameStatus.Live(inPlay), awaitingAs(GameStatus.Live(inPlay), awaiting = true))
    }

    @Test
    fun `row 4 scheduled games never read live even when listed live`() {
        val soon = GameStatus.of(item(startMs = NOW + HOUR), null, null, NOW)
        assertEquals(GameLabel(LabelWord.SCHEDULED, LabelTone.PLAIN, counted = false, liveLane = false), gameLabelOf(soon, ScoresMode.SHOW))
        assertEquals(LabelWord.SCHEDULED, gameLabelOf(GameStatus.Upcoming(null, hasTimeOfDay = false)).word)
        // ESPN pre-game past its start (row 5).
        val pre = inPlay.copy(state = ScoreState.PRE)
        assertEquals(LabelWord.SCHEDULED, gameLabelOf(GameStatus.of(item(), pre, null, NOW)).word)
    }

    @Test
    fun `row 7 Scores Off keeps an unconfirmed game in the LIVE lane plain and not counted`() {
        val status = GameStatus.of(item(), null, null, NOW)
        assertEquals(GameLabel(LabelWord.PROBABLY_LIVE, LabelTone.PLAIN, counted = false, liveLane = true), gameLabelOf(status, ScoresMode.OFF))
        // The state after switching Off back to Show: grey, its own lane.
        assertEquals(probably, gameLabelOf(status, ScoresMode.SHOW))
    }

    @Test
    fun `row 10 a delay reads its word plain never counted and keeps the live lane only after play started`() {
        assertEquals(GameLabel(LabelWord.OFF_WORD, LabelTone.PLAIN, counted = false, liveLane = true), gameLabelOf(GameStatus.Postponed("Delayed", mayResume = true)))
        assertFalse(gameLabelOf(GameStatus.Postponed("Delayed", mayResume = true, wasIn = false)).liveLane)
        assertFalse(gameLabelOf(GameStatus.Postponed("Postponed")).liveLane)
    }

    @Test
    fun `rows 8 9 11 finals probably ended and channels`() {
        val ended = EndedGame(EndedSignal.FINAL, NOW, null, graced = false)
        assertEquals(LabelWord.FINAL, gameLabelOf(GameStatus.JustEnded(ended)).word)
        assertEquals(LabelWord.FINAL, gameLabelOf(GameStatus.Final(inPlay.copy(state = ScoreState.POST))).word)
        assertEquals(LabelWord.PROBABLY_ENDED, gameLabelOf(GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW))).word)
        assertEquals(LabelTone.ENDED, gameLabelOf(GameStatus.JustEnded(ended)).tone)
        assertEquals(GameLabel(LabelWord.NONE, LabelTone.PLAIN, counted = false, liveLane = false), gameLabelOf(GameStatus.Channel))
    }

    @Test
    fun `rows 12 13 graduation turns red in place and demotion turns grey`() {
        val before = GameStatus.ProbablyLive(NOW - HOUR)
        assertEquals(probably, gameLabelOf(before, ScoresMode.SHOW))
        assertEquals(red, gameLabelOf(GameStatus.Live(inPlay), ScoresMode.SHOW))
        assertEquals(probably, gameLabelOf(before, ScoresMode.SHOW))
    }

    @Test
    fun `no status but confirmed live is ever red or counted`() {
        val all = listOf(
            GameStatus.Live(null), GameStatus.ProbablyLive(null), GameStatus.Checking(null), GameStatus.StartingSoon(NOW, null),
            GameStatus.Upcoming(null, false), GameStatus.Postponed("Delayed", mayResume = true), GameStatus.Channel,
            GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW))
        )
        for (mode in listOf(null, ScoresMode.SHOW, ScoresMode.HIDE_UNTIL_FOCUSED, ScoresMode.OFF)) {
            for (status in all) {
                val label = gameLabelOf(status, mode)
                assertNotEquals("$status $mode", LabelTone.RED, label.tone)
                assertFalse("$status $mode", label.counted)
            }
        }
    }

    @Test
    fun `C4 K6 savedAs reads Checking for a status built from the listing alone, an ESPN answer and schedule statuses as they are (1265)`() {
        val final = inPlay.copy(state = ScoreState.POST, isFinal = true)
        val start = NOW - HOUR
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.Live(null), start))
        assertEquals(GameStatus.Checking(null), savedAs(GameStatus.Live(null)))
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.ProbablyLive(start)))
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.ProbablyLive(null), start))
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, NOW)), start))
        // A final remembered from an earlier run carries no ESPN game: not this session's answer.
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, NOW, null, graced = false)), start))
        // r3: ESPN's answer (served this session only, the repository never serves a disk copy) is kept.
        for (answer in listOf(
            GameStatus.Live(inPlay), GameStatus.Final(final), GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, NOW, final)),
            GameStatus.Postponed("Delayed", mayResume = true), GameStatus.Postponed("Postponed")
        )) {
            assertEquals(answer, savedAs(answer, start))
        }
        val soon = GameStatus.StartingSoon(NOW + HOUR, 1 to 0)
        val later = GameStatus.Upcoming(NOW + 5 * HOUR, hasTimeOfDay = true)
        assertEquals(soon, savedAs(soon))
        assertEquals(later, savedAs(later))
        assertEquals(GameStatus.Channel, savedAs(GameStatus.Channel))
        assertEquals(GameStatus.Checking(start), savedAs(GameStatus.Checking(start)))
        for (status in listOf(GameStatus.Live(null), GameStatus.ProbablyLive(start))) {
            val label = gameLabelOf(savedAs(status), ScoresMode.OFF)
            assertEquals(LabelWord.CHECKING, label.word)
            assertFalse(label.counted)
        }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 60 * 60 * 1000L
    }
}
