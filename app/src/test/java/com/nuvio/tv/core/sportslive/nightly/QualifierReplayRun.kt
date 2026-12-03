package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveSquad
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #683 item 2: a PC-only dump of what the app merges and matches over feed-lab series (lab-to-series.py), to compare two
 * code versions (old vs new women's/youth/reserve rules) on real listings. Skipped unless [ENV_SERIES] (series files,
 * comma separated) and [ENV_OUT] (an output file outside the repo) are set. Every [ENV_STRIDE]th step (default 4): each
 * Live now / Upcoming card's merged copies (`G`) and its matched ESPN event (`A`); titles (`T`) and events (`E`) once; and
 * a census of every side name (`Q`) and listing text (`L`) that reads as a squad ([SportsLiveSquad]). #740: a matched card whose
 * orientation with its squad ([ScoreChips.firstIsHome]) differs from its side names' alone (`O`: bare, then with the card).
 * The output holds listing text: keep it out of the repo and out of public reports.
 */
class QualifierReplayRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("qualifier replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val stride = System.getenv(ENV_STRIDE)?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        val titles = HashMap<String, String>()
        val events = HashMap<String, String>()
        val squads = HashMap<String, String>()
        val listings = HashMap<String, String>()
        File(out!!).bufferedWriter(Charsets.UTF_8).use { writer ->
            for (path in series!!.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val name = File(path).nameWithoutExtension
                val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
                val matcher = ScoreMatcher({ parsed.zone })
                parsed.steps.forEachIndexed { index, step ->
                    if (index % stride != 0) return@forEachIndexed
                    val items = NightlySeriesFormat.items(step)
                    val order = items.map { it.addonId }.distinct()
                    val cards = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order) +
                        SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                    for (card in cards.distinctBy { it.meta.id }) {
                        val copies = listOf(card) + card.alternates
                        for (copy in copies) {
                            titles.getOrPut(copy.meta.id) { copy.meta.name.replace('\t', ' ') }
                            val teams = copy.teams ?: continue
                            for (side in listOf(teams.home, teams.away)) {
                                SportsLiveSquad.split(side).qualifier?.let { squads.getOrPut(side.replace('\t', ' ')) { it } }
                            }
                            val text = (listOfNotNull(copy.sport, copy.catalogName) + copy.meta.genres).joinToString(" | ")
                            SportsLiveSquad.ofCompetition(text)?.let { listings.getOrPut(text.replace('\t', ' ')) { it } }
                        }
                        if (card.alternates.isNotEmpty()) {
                            writer.write("G\t$name\t${step.atMs}\t${card.meta.id}\t${copies.map { it.meta.id }.sorted().joinToString(",")}\n")
                        }
                        if (card.isChannel) continue
                        val event = NightlySeriesFormat.attach(step, card, matcher)
                        if (event != null) events.getOrPut(event.id) { "${event.league.path}\t${event.home}\t${event.away}" }
                        writer.write("A\t$name\t${step.atMs}\t${card.meta.id}\t${event?.id ?: "-"}\n")
                        if (event != null) {
                            val snapshot = NightlySeriesFormat.snapshot(event)
                            val bare = ScoreChips.orderedSides(card)?.let { (first, second) -> ScoreMatcher.firstIsHome(first, second, snapshot) }
                            val withCard = ScoreChips.firstIsHome(card, snapshot)
                            if (bare != withCard) writer.write("O\t$name\t${step.atMs}\t${card.meta.id}\t$bare\t$withCard\n")
                        }
                    }
                }
            }
            for ((id, title) in titles) writer.write("T\t$id\t$title\n")
            for ((id, event) in events) writer.write("E\t$id\t$event\n")
            for ((side, q) in squads) writer.write("Q\t$q\t$side\n")
            for ((text, q) in listings) writer.write("L\t$q\t$text\n")
        }
    }

    private companion object {
        const val ENV_SERIES = "NUVIO_REPLAY_SERIES"
        const val ENV_OUT = "NUVIO_REPLAY_OUT"
        const val ENV_STRIDE = "NUVIO_REPLAY_STRIDE"
    }
}
