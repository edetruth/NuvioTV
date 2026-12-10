package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveDupes
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import kotlin.math.abs
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #682: a PC-only dump of how the app merges copies of one game and matches cards to ESPN over feed-lab series
 * (lab-to-series.py), to compare two code versions (old vs new name cleanup) on real listings
 * (tools/nightly/dupe-replay-compare.py). Skipped unless [ENV_SERIES] (series files, comma separated) and [ENV_OUT] (an
 * output file outside the repo) are set. Per step: each Live now / Upcoming row's merged copies (`G`), its ESPN event
 * (`A`: the leagues its sources route to; a card no source gives a league is tried on every event within the matcher's
 * window, both sides STRONG, the pair in one sport only, as the app's no-sport path), and the merge near misses (`M`,
 * [SportsLiveDupes.nearMisses]); titles (`T`) and events (`E`) once. Holds listing text: keep it out of the repo.
 */
class DuplicateReplayRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("duplicate replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        dump(series!!, out!!)
        // #930: the same series without the feed-tag cut (the rest of the cleanup as it is), for the diff of the cut alone.
        System.getenv(ENV_TAGS_OFF_OUT)?.takeIf { it.isNotBlank() }?.let { tagsOffOut ->
            SportsLiveTitleCleanup.feedTags = false
            try {
                dump(series, tagsOffOut)
            } finally {
                SportsLiveTitleCleanup.feedTags = true
            }
        }
        // live.36 T1 (#1094): the same series again with the title cleanup switched on, for the OFF / ON diff.
        val v2Out = System.getenv(ENV_V2_OUT)?.takeIf { it.isNotBlank() } ?: return
        val was = SportsLiveTitleCleanup.on
        SportsLiveTitleCleanup.on = true
        try {
            dump(series, v2Out)
        } finally {
            SportsLiveTitleCleanup.on = was
        }
    }

    private fun dump(series: String, out: String) {
        val titles = HashMap<String, String>()
        val events = HashMap<String, String>()
        File(out).bufferedWriter(Charsets.UTF_8).use { writer ->
            for (path in series.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val name = File(path).nameWithoutExtension
                val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
                val matcher = ScoreMatcher({ parsed.zone })
                val strict = ScoreMatcher({ parsed.zone }, minScore = ScoreMatcher.BOTH_STRONG)
                for (step in parsed.steps) {
                    val items = NightlySeriesFormat.items(step)
                    val order = items.map { it.addonId }.distinct()
                    val live = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order)
                    val upcoming = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                    for ((a, b) in SportsLiveDupes.nearMisses(live + upcoming, parsed.zone)) {
                        writer.write("M\t$name\t${step.atMs}\t${a.meta.id}\t${b.meta.id}\t${clean(a.meta.name)}\t${clean(b.meta.name)}\n")
                    }
                    val snapshots = step.events.map(NightlySeriesFormat::snapshot)
                    for (card in (live + upcoming).distinctBy { it.meta.id }) {
                        val copies = listOf(card) + card.alternates
                        for (copy in copies) titles.getOrPut(copy.meta.id) { "${copy.addonId}\t${copy.meta.name.replace('\t', ' ')}" }
                        if (card.alternates.isNotEmpty()) {
                            writer.write("G\t$name\t${step.atMs}\t${card.meta.id}\t${copies.map { it.meta.id }.sorted().joinToString(",")}\t${copies.joinToString(SEP) { clean(it.meta.name) }}\n")
                        }
                        if (card.isChannel) continue
                        val event = NightlySeriesFormat.attach(step, card, matcher) ?: noSportMatch(step, card, strict, snapshots)
                        if (event != null) events.getOrPut(event.id) { "${event.league.path}\t${event.home}\t${event.away}" }
                        writer.write("A\t$name\t${step.atMs}\t${card.meta.id}\t${event?.id ?: "-"}\t${clean(card.meta.name)}\n")
                    }
                }
            }
            for ((id, title) in titles) writer.write("T\t$id\t$title\n")
            for ((id, event) in events) writer.write("E\t$id\t$event\n")
        }
    }

    // The app's no-sport path ([LiveScoresRepository]'s piggyback, without the team lists the replay lacks): a timed card no
    // source routes to a league, on the step's events within the matcher's window, both sides STRONG, never a pair that
    // meets in two sports there.
    private fun noSportMatch(
        step: NightlySeriesFormat.Step,
        card: SportsLiveItem,
        strict: ScoreMatcher,
        snapshots: List<ScoreSnapshot>
    ): NightlySeriesFormat.Event? {
        val routed = (listOf(card) + card.alternates).flatMap { EspnLeagueMap.leaguesFor(it) }
        if (routed.isNotEmpty()) return null
        val scoreCard = ScoreCard.from(card) ?: return null
        val start = scoreCard.startMs?.takeIf { scoreCard.hasTimeOfDay } ?: return null
        val near = snapshots.filter { it.startMs != null && abs(it.startMs - start) <= WINDOW_MS }
        if (near.isEmpty() || strict.meetsInSeveralSports(scoreCard, near)) return null
        val hit = strict.match(scoreCard, near, step.atMs) ?: return null
        return step.events.firstOrNull { it.id == hit.eventId }
    }

    // Titles as listed at the step: add-ons reuse ids for other games over a day.
    private fun clean(text: String): String = text.replace('\t', ' ').replace('\n', ' ').replace(SEP, " ")

    private companion object {
        const val SEP = " || "
        const val ENV_SERIES = "NUVIO_REPLAY_SERIES"
        const val ENV_OUT = "NUVIO_REPLAY_OUT"
        const val ENV_V2_OUT = "NUVIO_REPLAY_V2_OUT"
        const val ENV_TAGS_OFF_OUT = "NUVIO_REPLAY_TAGS_OFF_OUT"
        const val WINDOW_MS = 3 * 60 * 60_000L
    }
}
