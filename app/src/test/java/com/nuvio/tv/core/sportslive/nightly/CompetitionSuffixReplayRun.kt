package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * live.37 L1 (#787, #1073): the sides a replay card reads from every title of feed-lab series (lab-to-series.py), with the
 * title cleanup OFF and ON, one line per title whose sides, or league, differ (`C`), then the ESPN teams of the series (`E`)
 * to check each cleaned name against. Skipped unless [ENV_SERIES] (comma separated) and [ENV_OUT] (outside the repo) are set.
 * Holds listing text: keep the output out of the repo.
 */
class CompetitionSuffixReplayRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("competition suffix replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val titles = LinkedHashSet<String>()
        val teams = LinkedHashSet<String>()
        for (path in series!!.split(',').map(String::trim).filter(String::isNotEmpty)) {
            val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
            for (step in parsed.steps) {
                NightlySeriesFormat.items(step).filterNot { it.isChannel }.mapTo(titles) { it.meta.name }
                for (event in step.events) {
                    teams += event.home
                    teams += event.away
                }
            }
        }
        val was = SportsLiveTitleCleanup.on
        var changed = 0
        try {
            File(out!!).bufferedWriter(Charsets.UTF_8).use { writer ->
                for (title in titles) {
                    val off = read(title, false)
                    val on = read(title, true)
                    if (off == on) continue
                    changed++
                    writer.write("C\t${title.clean()}\t${off.clean()}\t${on.clean()}\n")
                }
                for (team in teams) writer.write("E\t${team.clean()}\n")
                writer.write("N\t${titles.size}\t$changed\n")
            }
        } finally {
            SportsLiveTitleCleanup.on = was
        }
    }

    private fun read(title: String, on: Boolean): String {
        SportsLiveTitleCleanup.on = on
        // The replay card reads the row's cleaned name, as the Replays tab passes it ([SportsLiveDisplayText.name]).
        val written = SportsLiveTeams.writtenOrder(SportsLiveDisplayText.name(title), withCompetition = true) ?: return "-"
        val first = SportsLiveDisplayText.teamSide(written.first)
        val second = SportsLiveDisplayText.teamSide(written.second)
        val competition = SportsLiveDisplayText.competitionSuffix(written.second)?.second
            ?: SportsLiveDisplayText.competitionSuffix(written.first)?.second
        return "$first | $second | ${competition ?: "-"}"
    }

    private fun String.clean() = replace('\t', ' ').replace('\n', ' ')

    private companion object {
        const val ENV_SERIES = "NUVIO_REPLAY_SERIES"
        const val ENV_OUT = "NUVIO_REPLAY_OUT"
    }
}
