package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.AttachKind
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveNextGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * #793 (TV pass #790): with a player in front nobody polls, the repository drops its served statuses and the truth pass
 * forgot a final it had served: the game read Checking, then Probably live after 4 s, and the end card offered it as
 * Up next while Live now listed it under Just ended. The pass keeps the last over answer it was served (a final, a
 * postponement or cancellation) while nothing is served for the row. Inputs as the hub hands them then: nothing served,
 * no attach, the boards paused, the row unanswered.
 */
class SportsLiveTruthKeptOverTest {

    private val busy = ZonedDateTime.of(2026, 12, 4, 0, 30, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli()
    private val config = SportsLiveTruthConfig.DEFAULT

    private fun row(name: String = "Trail Blazers @ Jazz", start: Long = busy - 3 * HOUR) =
        AlertFixtures.item(name = name, id = name, startMs = start, isLive = true, sport = "Basketball")

    private val game = row()
    private val other = row(name = "Riverside @ Irvine", start = busy - HOUR)

    private fun served(state: ScoreState, final: Boolean = false, held: Boolean = false, offText: String? = null, mayResume: Boolean = false) =
        SpineStatus("e1", state, held, busy - 3 * HOUR, mayResume, kept = false, isFinal = final, offText = offText)

    private fun leagues(item: SportsLiveItem): List<EspnLeague> = SpineBudget.leaguesOf(listOf(item)).map { it.league }

    /** Live now on screen: ESPN serves [status] for [game]. */
    private fun answered(status: SpineStatus, rows: List<SportsLiveItem> = listOf(game)) = TruthInputs(
        profileId = 1, rows = rows, served = mapOf(game.streamKey to status),
        attachments = mapOf(game.streamKey to SpineAttachment("e1", EspnLeagueMap.NBA, AttachKind.FEED)),
        feeds = leagues(game).associateWith { SpineFeedCondition.ANSWERED }
    )

    /** The player in front: nothing served, no attach, the boards answered before and polled no more. */
    private fun unpolled(rows: List<SportsLiveItem> = listOf(game), off: Boolean = false) = TruthInputs(
        profileId = 1, rows = rows,
        feeds = leagues(game).associateWith { SpineFeedCondition.PAUSED },
        unanswered = rows.mapTo(HashSet()) { it.streamKey },
        scoresOff = off
    )

    private fun pass(inputs: TruthInputs, nowMs: Long, memory: TruthMemory = TruthMemory()) =
        SportsLiveTruth.compute(inputs, memory, config, nowMs)

    private fun SportsLiveTruth.Result.of(item: SportsLiveItem): TruthGame =
        snapshot.games[item.streamKey] ?: throw AssertionError("no game for ${item.streamKey}")

    @Test
    fun `a served final stays final while nobody polls, and Up next passes it over`() {
        val seen = pass(answered(served(ScoreState.POST, final = true)), busy)
        assertEquals(TruthStatus.Confirmed.Final, seen.of(game).status)
        val gameKey = seen.of(game).gameKey

        // The TV's order: the player starts, the next pass has nothing served; 4 s and 2 min on.
        val first = pass(unpolled(listOf(game, other)), busy + SECOND, seen.memory)
        val later = pass(unpolled(listOf(game, other)), busy + 5 * SECOND, first.memory)
        val longAfter = pass(unpolled(listOf(game, other)), busy + 2 * MINUTE, later.memory)
        for (result in listOf(first, later, longAfter)) {
            val kept = result.of(game)
            assertEquals(TruthStatus.Confirmed.Final, kept.status)
            // Its one end time (the linger) and its identity stay as first seen.
            assertEquals(busy, kept.endedAtMs)
            assertEquals(gameKey, kept.gameKey)
            assertEquals(TruthStatus.Confirmed.Final, result.snapshot.at(busy + 3 * MINUTE).games.getValue(game.streamKey).status)
        }

        // Every next-game offer reads the over set from this one snapshot (SportsLiveTruthOver).
        val over = SportsLiveTruthOver.sourceKeys(listOf(game, other), longAfter.snapshot)
        assertTrue(game.streamKey in over)
        val playing = row(name = "Kings @ Suns", start = busy - HOUR)
        assertNull(SportsLiveNextGame.pick(playing, listOf(playing, game), emptyMap(), over, emptySet(), truthOver = true))
    }

    @Test
    fun `a postponement served is kept too, a delay that may resume is not`() {
        val postponed = pass(answered(served(ScoreState.OFF, offText = "Postponed")), busy)
        val kept = pass(unpolled(), busy + 10 * SECOND, pass(unpolled(), busy + SECOND, postponed.memory).memory)
        assertEquals(TruthStatus.Confirmed.Off("Postponed", mayResume = false, wasIn = false), kept.of(game).status)

        val delayed = pass(answered(served(ScoreState.OFF, offText = "Rain Delay", mayResume = true)), busy)
        val after = pass(unpolled(), busy + 10 * SECOND, pass(unpolled(), busy + SECOND, delayed.memory).memory)
        assertTrue(after.of(game).status !is TruthStatus.Confirmed)
    }

    @Test
    fun `a fresh answer always wins over the kept final`() {
        val seen = pass(answered(served(ScoreState.POST, final = true)), busy)
        val away = pass(unpolled(), busy + SECOND, seen.memory)
        val back = pass(answered(served(ScoreState.IN)), busy + 2 * SECOND, away.memory)
        assertEquals(TruthStatus.Confirmed.Live, back.of(game).status)
        // Not kept any more once ESPN said otherwise.
        assertNotEquals(TruthStatus.Confirmed.Final, pass(unpolled(), busy + 3 * SECOND, back.memory).of(game).status)
    }

    @Test
    fun `a held final is in play and never kept, so no result shows early`() {
        val held = pass(answered(served(ScoreState.POST, final = true, held = true)), busy)
        assertEquals(TruthStatus.Confirmed.Live, held.of(game).status)
        val away = pass(unpolled(), busy + 10 * SECOND, pass(unpolled(), busy + SECOND, held.memory).memory)
        assertNotEquals(TruthStatus.Confirmed.Final, away.of(game).status)
    }

    @Test
    fun `never under Scores Off, and a row that left the list or a reused key with a later start does not inherit it`() {
        val seen = pass(answered(served(ScoreState.POST, final = true)), busy)
        assertNotEquals(TruthStatus.Confirmed.Final, pass(unpolled(off = true), busy + SECOND, seen.memory).of(game).status)

        val unlisted = pass(unpolled(listOf(other)), busy + SECOND, seen.memory)
        assertNotEquals(TruthStatus.Confirmed.Final, pass(unpolled(), busy + 2 * SECOND, unlisted.memory).of(game).status)

        // The same card key listed again for a game that starts after that final.
        val reused = row(start = busy + HOUR)
        assertEquals(game.streamKey, reused.streamKey)
        assertNotEquals(TruthStatus.Confirmed.Final, pass(unpolled(listOf(reused)), busy + 2 * HOUR, seen.memory).of(reused).status)
    }

    /** #801: a card with no start time of its own, listed on the same key across two games. */
    private val startless = AlertFixtures.item(name = "Trail Blazers @ Jazz", startMs = null, isLive = true, sport = "Basketball")

    private fun startlessInputs(served: SpineStatus? = null, attach: SpineAttachment? = null) = TruthInputs(
        profileId = 1, rows = listOf(startless),
        served = served?.let { mapOf(startless.streamKey to it) } ?: emptyMap(),
        attachments = attach?.let { mapOf(startless.streamKey to it) } ?: emptyMap(),
        feeds = leagues(startless).associateWith { if (served != null) SpineFeedCondition.ANSWERED else SpineFeedCondition.PAUSED },
        unanswered = if (served != null) emptySet() else setOf(startless.streamKey)
    )

    @Test
    fun `a startless row keeps the final while nobody polls, but not past the longest linger`() {
        val seen = pass(startlessInputs(served(ScoreState.POST, final = true), SpineAttachment("e1", EspnLeagueMap.NBA, AttachKind.FEED)), busy)
        assertEquals(TruthStatus.Confirmed.Final, seen.of(startless).status)
        val soon = pass(startlessInputs(), busy + 5 * HOUR, seen.memory)
        assertEquals(TruthStatus.Confirmed.Final, soon.of(startless).status)
        // The same card still listed the next day for the next game: yesterday's final is not its answer.
        val nextDay = pass(startlessInputs(), busy + 24 * HOUR, seen.memory)
        assertNotEquals(TruthStatus.Confirmed.Final, nextDay.of(startless).status)
    }

    @Test
    fun `a startless row never keeps a final across another ESPN event in the attach`() {
        val seen = pass(startlessInputs(served(ScoreState.POST, final = true), SpineAttachment("e1", EspnLeagueMap.NBA, AttachKind.FEED)), busy)
        val other = pass(startlessInputs(attach = SpineAttachment("e2", EspnLeagueMap.NBA, AttachKind.FEED)), busy + SECOND, seen.memory)
        assertNotEquals(TruthStatus.Confirmed.Final, other.of(startless).status)
        // Event B served in play: its status at once.
        val live = pass(
            startlessInputs(SpineStatus("e2", ScoreState.IN, false, busy + MINUTE, false, kept = false, isFinal = false), SpineAttachment("e2", EspnLeagueMap.NBA, AttachKind.FEED)),
            busy + 2 * SECOND, other.memory
        )
        assertEquals(TruthStatus.Confirmed.Live, live.of(startless).status)
    }

    @Test
    fun `a timed row keeps its final through an unpolled gap hours after the first serve`() {
        val seen = pass(answered(served(ScoreState.POST, final = true)), busy)
        val away = pass(unpolled(), busy + 7 * HOUR, seen.memory)
        assertEquals(TruthStatus.Confirmed.Final, away.of(game).status)
        assertEquals(busy, away.of(game).endedAtMs)
    }

    @Test
    fun `a startless final served until now stays final for the unpolled gap, the age counts from the last serve`() {
        val attach = SpineAttachment("e1", EspnLeagueMap.NBA, AttachKind.FEED)
        var memory = TruthMemory()
        for (h in 0..7) memory = pass(startlessInputs(served(ScoreState.POST, final = true), attach), busy + h * HOUR, memory).memory
        val away = pass(startlessInputs(), busy + 7 * HOUR + MINUTE, memory)
        assertEquals(TruthStatus.Confirmed.Final, away.of(startless).status)
    }

    private companion object {
        const val SECOND = 1_000L
        const val MINUTE = 60 * SECOND
        const val HOUR = 60 * MINUTE
    }
}
