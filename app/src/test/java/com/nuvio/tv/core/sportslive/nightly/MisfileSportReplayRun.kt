package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #988: the sport a merged card carries when its copies disagree (an add-on filing one game under two sports), and the
 * game it attaches to, per step and card. PC/Mac only, skipped unless NUVIO_NIGHTLY_SERIES and NUVIO_NIGHTLY_OUT are set;
 * writes `misfile-replay.tsv` (one row per step and merged card that has alternates): the card's sport, each copy's
 * sport, the attached event and its sport. No network.
 */
class MisfileSportReplayRun {
    @Test
    fun run() {
        val series = System.getenv("NUVIO_NIGHTLY_SERIES")?.takeIf { it.isNotBlank() }
        val out = System.getenv("NUVIO_NIGHTLY_OUT")?.takeIf { it.isNotBlank() }
        assumeTrue("misfile replay: env unset", series != null && out != null)
        val parsed = NightlySeriesFormat.parse(File(series!!).readText(Charsets.UTF_8))
        val matcher = ScoreMatcher({ parsed.zone })
        val sb = StringBuilder("step\tcard\ttitle\tsport\tcopies\tevent\teventLeague\n")
        parsed.steps.forEachIndexed { index, step ->
            val items = NightlySeriesFormat.items(step)
            val order = items.map { it.addonId }.distinct()
            val windowEnd = EspnDay.startMs(EspnDay.of(step.atMs).plusDays(2))
            fun cardsOf(): List<SportsLiveItem> =
                SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order) +
                    SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                        .filter { it.startMs != null && it.startMs < windowEnd }
            // The app's two builds: the first list has no matches; the score repository then records every source of a
            // matched card against its game, and the next list is built with them (live.23).
            SportsLiveMatchedEvents.shared.clear()
            for (card in cardsOf()) {
                if (card.isChannel) continue
                NightlySeriesFormat.attach(step, card, matcher)?.let { event ->
                    SportsLiveMatchedEvents.shared.record((listOf(card) + card.alternates).map { it.streamKey }, NightlySeriesFormat.snapshot(event), step.atMs)
                }
            }
            val cards = cardsOf()
            for (card in cards) {
                if (card.isChannel || card.alternates.isEmpty()) continue
                val event = NightlySeriesFormat.attach(step, card, matcher)
                val copies = (listOf(card) + card.alternates).joinToString("|") {
                    "${it.addonId.takeLast(6)}:${SportsLiveTeams.knownSport(it) ?: "-"}"
                }
                sb.append("$index\t${card.meta.id}\t${card.meta.name.replace('\t', ' ')}\t${SportsLiveTeams.knownSport(card) ?: "-"}")
                    .append("\t$copies\t${event?.id ?: "-"}\t${event?.league?.path ?: "-"}\n")
            }
        }
        File(out!!).mkdirs()
        File(out, "misfile-replay.tsv").writeText(sb.toString(), Charsets.UTF_8)
    }
}
