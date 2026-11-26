package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab

/**
 * live.29 step 9 (#534): the classic Live Now projection of a nightly series, from the app's own code: describe (raw
 * metas, [NightlySeriesFormat.items]), the bucketer (reclock, the #485 merge rule, the live/upcoming split),
 * [ScoreMatcher] on the step's ESPN boards, and the Other streams split. One label per row per step ([rows]); the parity script runs this on the live.28 tag and on the branch
 * over the same series and diffs the two outputs (plan §3: identical except a named list per step).
 *
 * Live.28-compatible on purpose (see [NightlySeriesFormat]). ESPN's part is the classic rule as the nightly states it
 * (live.28: ESPN only subtracts): a final is FINAL (Just ended), a postponement OFF, a later scheduled start UPCOMING;
 * stateful no-game verdicts are not replayed (no verdict store in a series).
 */
internal object NightlyClassic {
    const val LIVE = "LIVE"
    const val FINAL = "FINAL"
    const val OFF = "OFF"
    const val UPCOMING = "UPCOMING"
    const val OTHER = "OTHER"
    const val CHANNEL = "CHANNEL"
    const val NONE = "NONE"
    /** An alternate copy merged into the primary whose key follows. */
    const val MERGED = "MERGED>"

    /** The classic label of every row of [step], by row key. */
    fun labels(step: NightlySeriesFormat.Step, matcher: ScoreMatcher): Map<String, String> {
        val items = NightlySeriesFormat.items(step)
        val order = items.map { it.addonId }.distinct()
        val live = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order)
        val upcoming = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
        val matched = SportsLiveMatchedEvents()
        val events = HashMap<String, NightlySeriesFormat.Event>()
        for (card in live) {
            if (card.isChannel) continue
            val event = NightlySeriesFormat.attach(step, card, matcher) ?: continue
            events[card.streamKey] = event
            matched.record((listOf(card) + card.alternates).map { it.streamKey }, NightlySeriesFormat.snapshot(event), step.atMs)
        }
        val (games, others) = SportsLiveOtherStreams.split(live, step.atMs, SportsLiveNoEspnGames(), matched)
        val out = HashMap<String, String>()
        fun put(card: SportsLiveItem, label: String) {
            out[card.streamKey] = label
            for (copy in card.alternates) out[copy.streamKey] = MERGED + card.meta.id
        }
        for (card in upcoming) put(card, UPCOMING)
        for (card in others) put(card, OTHER)
        for (card in games) put(card, if (card.isChannel) CHANNEL else espn(events[card.streamKey], step.atMs))
        return items.associate { item -> item.meta.id to (out[item.streamKey] ?: NONE) }
    }

    private fun espn(event: NightlySeriesFormat.Event?, nowMs: Long): String = when {
        event == null -> LIVE
        event.state == ScoreState.POST && event.isFinal -> FINAL
        event.state == ScoreState.OFF -> OFF
        event.state == ScoreState.PRE && event.startMs != null && event.startMs > nowMs -> UPCOMING
        else -> LIVE
    }

    /** The per-row output the parity diff reads: `atMs<TAB>key<TAB>label`, by step then key. */
    fun rows(series: NightlySeriesFormat.Series): String {
        val matcher = ScoreMatcher({ series.zone })
        val out = StringBuilder("# classic rows: atMs, key, label\n")
        val pre = series.steps.sumOf { it.rows.size }
        val all = pre + series.steps.sumOf { it.metas.size }
        // The parity diff prints these notes: what the comparison cannot see.
        if (pre > 0) out.append("# note: $pre of $all row-steps pre-described, describe not replayed for them\n")
        out.append("# note: the ESPN subtraction (Just ended, postponed, later start) is this harness's rule on both sides\n")
        for (step in series.steps) {
            for ((key, label) in labels(step, matcher).toSortedMap()) {
                out.append(step.atMs).append('\t').append(key).append('\t').append(label).append('\n')
            }
        }
        return out.toString()
    }
}
