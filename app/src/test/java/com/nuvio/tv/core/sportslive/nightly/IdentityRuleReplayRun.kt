package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #719: a PC/Mac-only replay of the identity rule over feed-lab series (lab-to-series.py), old and new rule in one run.
 * Skipped unless [ENV_SERIES] and [ENV_OUT] are set. Every [ENV_STRIDE]th step, each Live now / Upcoming game card gets an
 * `R` line: series, step, card, path (routed: its sources route to feeds; nosport: the #206 near match and #659 slip,
 * read against every board of the step, as the app reads the boards polled), whether it states its sport, the old rule's
 * event and state (sport treated as stated: ±3 h, ±14 h time-off, a slip served in any state), the new rule's, and the
 * minutes from the listed start to the old event's start. The old rule is the new code with [ScoreCard.sportStated] true,
 * which is exactly the matcher before #719. Inferred sports are not replayed (the lab holds no team lists), and slips are
 * an upper bound (no competition name in the series for the women's/youth check).
 * The output holds listing text: keep it out of the repo and out of public reports.
 */
class IdentityRuleReplayRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("identity replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val stride = System.getenv(ENV_STRIDE)?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        val titles = HashMap<String, String>()
        val events = HashMap<String, String>()
        File(out!!).bufferedWriter(Charsets.UTF_8).use { writer ->
            for (path in series!!.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val name = File(path).nameWithoutExtension
                val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
                val oldMatcher = ScoreMatcher({ parsed.zone })
                val newMatcher = ScoreMatcher({ parsed.zone })
                val oldStrict = ScoreMatcher({ parsed.zone }, minScore = ScoreMatcher.BOTH_STRONG)
                val newStrict = ScoreMatcher({ parsed.zone }, minScore = ScoreMatcher.BOTH_STRONG)
                parsed.steps.forEachIndexed { index, step ->
                    if (index % stride != 0) return@forEachIndexed
                    val items = NightlySeriesFormat.items(step)
                    val order = items.map { it.addonId }.distinct()
                    val cards = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order) +
                        SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                    val all = step.events.map(NightlySeriesFormat::snapshot)
                    for (card in cards.distinctBy { it.meta.id }) {
                        if (card.isChannel) continue
                        val now = ScoreCard.from(card) ?: continue
                        val before = now.copy(sportStated = true)
                        val start = now.startMs?.takeIf { now.hasTimeOfDay }
                        val paths = (listOf(card) + card.alternates).flatMap { EspnLeagueMap.leaguesFor(it) }.mapTo(HashSet()) { it.path }
                        val (route, old, new) = if (paths.isNotEmpty()) {
                            val candidates = all.filter { it.league.path in paths }
                            Triple("routed", oldMatcher.match(before, candidates, step.atMs), newMatcher.match(now, candidates, step.atMs))
                        } else {
                            if (start == null) continue
                            fun near(m: ScoreMatcher, c: ScoreCard) = m.match(c, all, step.atMs)
                                ?.takeIf { it.startMs != null && kotlin.math.abs(it.startMs - start) <= LiveScoresRepository.PIGGYBACK_NEAR_MS }
                            fun slip(c: ScoreCard, ahead: Long, preOnly: Boolean): ScoreSnapshot? {
                                if (!card.isLive || now.sportStated) return null
                                // The series carries no ESPN competition name, so the app's women's/youth check
                                // (ScoreMatcher.uncertainCompetition) can't be read here: slips are an upper bound.
                                val meeting = newMatcher.slippedMeeting(c, all, ahead) ?: return null
                                return meeting.takeIf { !preOnly || it.state == ScoreState.PRE }
                            }
                            Triple(
                                "nosport",
                                near(oldStrict, before) ?: slip(before, LiveScoresRepository.PIGGYBACK_NEAR_MS, preOnly = false),
                                near(newStrict, now) ?: slip(now, ScoreMatcher.TIE_BREAK_MS, preOnly = true)
                            )
                        }
                        if (old == null && new == null) continue
                        titles.getOrPut(card.meta.id) { card.meta.name.replace('\t', ' ') }
                        for (e in listOfNotNull(old, new)) events.getOrPut(e.eventId) { "${e.league.path}\t${e.home.displayName}\t${e.away.displayName}" }
                        val delta = if (old?.startMs != null && start != null) (old.startMs - start) / 60_000L else null
                        writer.write(
                            "R\t$name\t${step.atMs}\t${card.meta.id}\t$route\t${if (now.sportStated) 1 else 0}\t" +
                                "${old?.eventId ?: "-"}\t${old?.state ?: "-"}\t${new?.eventId ?: "-"}\t${new?.state ?: "-"}\t${delta ?: "-"}\n"
                        )
                    }
                }
            }
            for ((id, title) in titles) writer.write("T\t$id\t$title\n")
            for ((id, event) in events) writer.write("E\t$id\t$event\n")
        }
    }

    private companion object {
        const val ENV_SERIES = "NUVIO_REPLAY_SERIES"
        const val ENV_OUT = "NUVIO_REPLAY_OUT"
        const val ENV_STRIDE = "NUVIO_REPLAY_STRIDE"
    }
}
