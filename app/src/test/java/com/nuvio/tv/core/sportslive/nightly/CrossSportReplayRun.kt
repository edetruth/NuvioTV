package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.scores.DirectoryTeam
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #1091 replay gate: every merged card whose sport, sport filter, merge or ESPN match differs with the cross-sport rule
 * ([SportsLiveSportInference.crossSport]) on vs off, per step. One build, both sides. Team lists: ESPN's saved NFL, NBA,
 * men's college basketball and Premier League lists; every other inference list from the teams the series' boards name
 * (nickname = last word). Writes NUVIO_REPLAY_OUT: `C` (a card whose sport/filter/event changed), `M` (a merge that
 * differs), `N` (steps, cards). Listing text: stays in the private lab folder. No network.
 */
open class CrossSportReplayRun {
    /** The rule compared: off for the before side, on for the after side (always left on). */
    protected open fun toggle(on: Boolean) {
        SportsLiveSportInference.crossSportOn = on
    }

    /** #1227: one matcher per side, so a pick one side cached never answers the other side's card (its cache skips the rule). */
    protected open val separateMatchers: Boolean = false

    @Test
    fun run() {
        val series = System.getenv("NUVIO_REPLAY_SERIES")?.takeIf { it.isNotBlank() }
        val out = System.getenv("NUVIO_REPLAY_OUT")?.takeIf { it.isNotBlank() }
        assumeTrue("${javaClass.simpleName}: env unset", series != null && out != null)
        val stride = System.getenv("NUVIO_REPLAY_STRIDE")?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        File(out!!).bufferedWriter(Charsets.UTF_8).use { writer ->
            for (path in series!!.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
                load(parsed)
                val onMatcher = ScoreMatcher({ parsed.zone })
                val offMatcher = if (separateMatchers) ScoreMatcher({ parsed.zone }) else onMatcher
                var steps = 0
                var cards = 0
                parsed.steps.forEachIndexed { index, step ->
                    if (index % stride != 0) return@forEachIndexed
                    steps++
                    val items = NightlySeriesFormat.items(step)
                    val order = items.map { it.addonId }.distinct()
                    fun side(on: Boolean): Map<String, Triple<SportsLiveItem, String?, String?>> {
                        toggle(on)
                        try {
                            val list = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order) +
                                SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                            return list.filterNot { it.isChannel }.associate { card ->
                                val shown = SportsLiveSportInference.infer(card, TeamDirectory.shared)
                                val key = (listOf(card) + card.alternates).map { it.meta.id }.sorted().joinToString(",")
                                key to Triple(shown, SportsLiveSportKind.filterKeyOf(shown)?.removePrefix("\u0000"), NightlySeriesFormat.attach(step, shown, if (on) onMatcher else offMatcher)?.id)
                            }
                        } finally {
                            toggle(true)
                        }
                    }
                    val before = side(false)
                    val after = side(true)
                    cards += after.size
                    for (key in before.keys + after.keys) {
                        val b = before[key]
                        val a = after[key]
                        if (b == null || a == null) {
                            val (card, _, event) = (a ?: b)!!
                            writer.write("M\t${step.atMs}\t${if (a == null) "gone" else "new"}\t${card.meta.name.replace('\t', ' ')}\t${event ?: "-"}\t$key\n")
                            continue
                        }
                        if (b.first.sport == a.first.sport && b.second == a.second && b.third == a.third) continue
                        writer.write(
                            "C\t${step.atMs}\t${a.first.meta.name.replace('\t', ' ')}\t${b.first.sport}\t${a.first.sport}\t${b.second}\t${a.second}" +
                                "\t${b.third ?: "-"}\t${a.third ?: "-"}\t$key\n"
                        )
                    }
                }
                writer.write("N\t$steps\t$cards\n")
            }
        }
    }

    private fun load(parsed: NightlySeriesFormat.Series) {
        val saved = mapOf(
            EspnLeagueMap.NFL to "espn_teams_nfl_20261118.json",
            EspnLeagueMap.NBA to "espn_teams_nba_20261118.json",
            EspnLeagueMap.COLLEGE_BASKETBALL to "espn_teams_cbb_20261118.json",
            EspnLeague("soccer", "eng.1") to "espn_teams_eng1_20261118.json"
        )
        val named = HashMap<String, MutableSet<String>>()
        for (step in parsed.steps) for (event in step.events) named.getOrPut(event.league.path) { LinkedHashSet() } += listOf(event.home, event.away)
        val leagues = SportsLiveSportInference.leagues + EspnLeagueMap.COLLEGE_BASKETBALL + EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN +
            EspnLeagueMap.COLLEGE_FOOTBALL
        for (league in leagues.distinct()) {
            val teams = saved[league]?.let { TeamDirectory.parse(EspnFixtures.json(it), EspnFixtures.moshi) }
                ?: named[league.path].orEmpty().mapIndexed { i, name ->
                    val words = name.trim().split(' ')
                    val nickname = words.last()
                    val location = words.dropLast(1).joinToString(" ").ifEmpty { name }
                    DirectoryTeam("${league.league}-$i", name, nickname, null, location, nickname, "https://a.espncdn.com/i/teamlogos/x/500/$i.png")
                }.ifEmpty { listOf(DirectoryTeam("none", "Placeholder", "Placeholder", null, "Nowhere", "Placeholder", "https://a.espncdn.com/i/teamlogos/x/500/0.png")) }
            TeamDirectory.shared.put(league, teams, 1L)
        }
    }
}
