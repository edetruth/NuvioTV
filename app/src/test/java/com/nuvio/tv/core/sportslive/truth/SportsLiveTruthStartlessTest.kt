package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.AttachKind
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #751: a live-listed row with no start that ESPN gives no answer of its own (its board over the feed budget or never
 * asked: never matched, never confirmed unmatched) read "Probably live" for its whole untimed max (4 h, again after every
 * restart) while Results showed ESPN's final. It now waits as before (Checking, then Probably live) and is an Other stream
 * once [SportsLiveTruthConfig.startlessAnswerMaxMs] has passed since it first needed an answer; ESPN's answer (its final)
 * wins at any time; ESPN down, failing boards, Scores Off and channels keep their own rules.
 */
class SportsLiveTruthStartlessTest {

    private val config = SportsLiveTruthConfig.DEFAULT
    private val t0 = AlertFixtures.START + 6 * HOUR
    private val bound = config.startlessAnswerMaxMs

    private val barca: SportsLiveItem =
        AlertFixtures.item(name = "Barcelona vs Atletico Madrid", startMs = null, isLive = true, sport = "Soccer")

    private fun inputs(
        item: SportsLiveItem = barca,
        condition: SpineFeedCondition = SpineFeedCondition.ANSWERED,
        more: TruthInputs.() -> TruthInputs = { this }
    ) = TruthInputs(
        profileId = 1, rows = listOf(item),
        feeds = SpineBudget.leaguesOf(listOf(item)).map { it.league }.associateWith { condition },
        unanswered = setOf(item.streamKey)
    ).more()

    /** Passes at each of [times], each with the memory the one before left. */
    private fun passes(inputs: TruthInputs, vararg times: Long): List<SportsLiveTruth.Result> {
        var memory = TruthMemory()
        return times.map { at -> SportsLiveTruth.compute(inputs, memory, config, at).also { memory = it.memory } }
    }

    @Test
    fun `an unanswered startless row waits, reads Probably live, then is an Other stream after the bound`() {
        assertTrue(SpineBudget.leaguesOf(listOf(barca)).isNotEmpty())
        val asked = inputs { copy(inFlight = setOf(barca.streamKey)) }
        val (open, slow, due, later) = passes(asked, t0, t0 + SportsLiveTruth.UNANSWERED_MAX_MS, t0 + bound, t0 + bound + 10 * MIN)
        assertTrue(open.snapshot.games.getValue(barca.streamKey).status is TruthStatus.Checking)
        val probably = slow.snapshot.games.getValue(barca.streamKey)
        assertTrue(probably.status is TruthStatus.Probably.Live)
        // A wake at the bound (the status it has then), so the pass that ends it runs on time.
        assertEquals(listOf(t0 + bound), probably.turns.filter { it.status is TruthStatus.Probably.Live }.map { it.atMs })
        assertEquals(t0 + bound, slow.snapshot.nextChangeAtMs)
        for (result in listOf(due, later)) {
            assertTrue(barca.streamKey in result.snapshot.otherStreams)
            assertFalse(barca.streamKey in result.snapshot.games)
        }
    }

    @Test
    fun `a row whose league was never asked (over the budget) ends the same way`() {
        val (_, probably, due) = passes(inputs(condition = SpineFeedCondition.WAITING), t0, t0 + config.checkingMaxMs, t0 + bound)
        assertTrue(probably.snapshot.games.getValue(barca.streamKey).status is TruthStatus.Probably.Live)
        assertTrue(barca.streamKey in due.snapshot.otherStreams)
    }

    @Test
    fun `ESPN's final for it is a Final at any time, never an Other stream`() {
        val final = SpineStatus("fcb", ScoreState.POST, false, AlertFixtures.START, false, kept = false, silent = false, isFinal = true, offText = null)
        val answered = inputs {
            copy(
                served = mapOf(barca.streamKey to final),
                attachments = mapOf(barca.streamKey to SpineAttachment("fcb", EspnLeagueMap.SOCCER_ALL, AttachKind.FEED)),
                unanswered = emptySet()
            )
        }
        for (result in passes(answered, t0, t0 + bound, t0 + 3 * HOUR)) {
            assertEquals(TruthStatus.Confirmed.Final, result.snapshot.games.getValue(barca.streamKey).status)
        }
    }

    @Test
    fun `ESPN down, its boards failing or Scores Off keep it Probably live`() {
        val down = passes(inputs { copy(spineState = SpineState.DOWN) }, t0, t0 + bound).last()
        assertTrue(down.snapshot.games.getValue(barca.streamKey).status is TruthStatus.Probably.Live)
        val failing = passes(inputs(condition = SpineFeedCondition.FAILING), t0, t0 + bound).last()
        assertTrue(failing.snapshot.games.getValue(barca.streamKey).status is TruthStatus.Probably.Live)
        val off = passes(inputs { copy(scoresOff = true) }, t0, t0 + bound).last()
        assertTrue(off.snapshot.games.getValue(barca.streamKey).status is TruthStatus.Probably.Live)
    }

    @Test
    fun `a 24-7 channel stays a channel`() {
        val channel = AlertFixtures.item(name = "Example Sports 1", startMs = null, isLive = true, sport = "Soccer", isChannel = true)
        for (result in passes(inputs(item = channel), t0, t0 + bound, t0 + 3 * HOUR)) {
            assertTrue(channel.streamKey in result.snapshot.channels)
            assertFalse(channel.streamKey in result.snapshot.otherStreams)
        }
    }

    @Test
    fun `a timed row is not this rule's`() {
        val timed = AlertFixtures.item(name = "Barcelona vs Atletico Madrid", startMs = t0 - HOUR, isLive = true, sport = "Soccer")
        val result = passes(inputs(item = timed), t0, t0 + bound).last()
        assertTrue(result.snapshot.games.getValue(timed.streamKey).status is TruthStatus.Probably.Live)
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
