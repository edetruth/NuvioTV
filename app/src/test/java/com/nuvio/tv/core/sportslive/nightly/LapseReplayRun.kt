package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveHomeLiveNow
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #886 live.35 B2: the match lapse over a whole night. One match store and one cap rule for every step (NightlyClassic makes
 * a new store each step). Skipped unless NUVIO_REPLAY_SERIES and NUVIO_REPLAY_OUT are set; writes `lapse-replay.txt` (counts
 * and card keys only; private, never in a repo).
 */
class LapseReplayRun {
    @Test
    fun run() {
        val series = System.getenv("NUVIO_REPLAY_SERIES")?.takeIf { it.isNotBlank() }
        val out = System.getenv("NUVIO_REPLAY_OUT")?.takeIf { it.isNotBlank() }
        assumeTrue("lapse replay: NUVIO_REPLAY_SERIES and NUVIO_REPLAY_OUT unset", series != null && out != null)
        val parsed = NightlySeriesFormat.parse(File(series!!).readText(Charsets.UTF_8))
        val matcher = ScoreMatcher({ parsed.zone })
        val matched = SportsLiveMatchedEvents()
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val none = SportsLiveMatchedEvents()
        val lastConfirmed = HashMap<String, Long>()
        var cardSteps = 0
        var inPlayOther = 0
        var liveSteps = 0
        var held = 0
        var heldPastLapse = 0
        var otherSteps = 0
        val bySport = sortedMapOf<String, IntArray>()
        val offenders = sortedSetOf<String>()
        for (step in parsed.steps) {
            val items = NightlySeriesFormat.items(step)
            val order = items.map { it.addonId }.distinct()
            val live = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order)
            val inPlay = HashSet<String>()
            for (card in live) {
                if (card.isChannel) continue
                val event = NightlySeriesFormat.attach(step, card, matcher) ?: continue
                val keys = (listOf(card) + card.alternates).map { it.streamKey }
                matched.record(keys, NightlySeriesFormat.snapshot(event), step.atMs)
                keys.forEach { lastConfirmed[it] = step.atMs }
                if (event.state == ScoreState.IN) inPlay += card.streamKey
            }
            val (games, others) = SportsLiveOtherStreams.split(live, step.atMs, SportsLiveNoEspnGames(), matched, rule)
            cardSteps += live.size
            otherSteps += others.size
            inPlayOther += others.count { it.streamKey in inPlay }
            for (card in games) {
                if (card.isChannel || card.startMs != null) continue
                liveSteps++
                val sport = (SportsLiveHomeLiveNow.infer(card).sport ?: "unknown").lowercase()
                bySport.getOrPut(sport) { IntArray(3) }[0]++
                if (card.streamKey in inPlay) continue
                // Kept by a standing match only (the rule alone would cap it).
                val cappedAlone = rule.capped(card, step.atMs, none)
                if (!cappedAlone) continue
                held++
                bySport.getValue(sport)[1]++
                val last = (listOf(card) + card.alternates).maxOfOrNull { lastConfirmed[it.streamKey] ?: Long.MIN_VALUE } ?: Long.MIN_VALUE
                val until = maxOf(EspnDay.startMs(EspnDay.of(last).plusDays(1)), last + SportsLiveNoEspnGames.ACROSS_MIDNIGHT_MS)
                if (step.atMs >= until) {
                    heldPastLapse++
                    bySport.getValue(sport)[2]++
                    offenders += card.streamKey.hashCode().toString(16)
                }
            }
        }
        val text = buildString {
            appendLine("steps=${parsed.steps.size} liveCardSteps=$cardSteps otherCardSteps=$otherSteps")
            appendLine("in-play (ESPN) cards put in Other streams: $inPlayOther   [pass: 0]")
            appendLine("untimed LIVE card-steps=$liveSteps; kept by a match alone (past cap)=$held; of those past the match's end=$heldPastLapse   [pass: 0]")
            appendLine("per sport (untimed LIVE steps, kept-by-match steps, past-lapse steps):")
            for ((sport, c) in bySport) appendLine("  $sport ${c[0]} ${c[1]} ${c[2]}")
            appendLine("distinct offenders (hashes): ${offenders.size}")
        }
        File(out!!).parentFile?.mkdirs()
        File(out).writeText(text, Charsets.UTF_8)
    }
}
