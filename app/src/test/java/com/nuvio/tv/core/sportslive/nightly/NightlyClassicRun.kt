package com.nuvio.tv.core.sportslive.nightly

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * live.29 step 9 (#534): one side of the classic parity run, on the PC only. Skipped unless [ENV_SERIES] (a series file,
 * [NightlySeriesFormat]) and [ENV_OUT] are set; writes `classic-rows.tsv` there ([NightlyClassic.rows]). No network.
 * tools/nightly/parity-classic.sh runs it on the live.28 tag and on the branch, then diffs the two files.
 */
class NightlyClassicRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("classic parity: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val parsed = NightlySeriesFormat.parse(File(series!!).readText(Charsets.UTF_8))
        File(out!!).mkdirs()
        File(out, "classic-rows.tsv").writeText(NightlyClassic.rows(parsed), Charsets.UTF_8)
    }

    private companion object {
        const val ENV_SERIES = "NUVIO_NIGHTLY_SERIES"
        const val ENV_OUT = "NUVIO_NIGHTLY_OUT"
    }
}
