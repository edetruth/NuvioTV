package com.nuvio.tv.core.sportslive.nightly

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * live.29 step 9 (#534): the series replay on the PC only. Skipped unless [ENV_SERIES] (a series file, see
 * [NightlySeriesFormat]) and [ENV_OUT] (the nightly reports folder) are set; writes `series-report.txt` there. No network.
 * Run: `./gradlew :app:testFullDebugUnitTest --tests '*NightlySeriesRun*' --rerun` (with the nightly's Gradle start:
 * `--tests '*NightlyAccuracyRun*' --tests '*NightlySeriesRun*'`).
 */
class NightlySeriesRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("series replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val parsed = NightlySeriesFormat.parse(File(series!!).readText(Charsets.UTF_8))
        File(out!!).mkdirs()
        File(out, "series-report.txt").writeText(NightlySeries.report(parsed), Charsets.UTF_8)
    }

    private companion object {
        const val ENV_SERIES = "NUVIO_NIGHTLY_SERIES"
        const val ENV_OUT = "NUVIO_NIGHTLY_OUT"
    }
}
