package com.nuvio.tv.core.sportslive.truth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * live.29 prevention level 2 (plan §1.6): a ratchet on the places that decide a game's status by themselves. Counts, per
 * file under `ui/` and `core/sportslive/alerts/`, the uses of `.isLive`, `ScoreState.` and `SportsLiveEndedGames.` in
 * code (comment lines and text after `//` are not counted) against the baseline in
 * `src/test/resources/sportslive/status-ratchet.tsv` (live.28's counts).
 *
 * It fails when a file adds a use, a new file has one, or a file now has fewer than its baseline: each migration step
 * (6-8) moves its readers to the truth pass and lowers its files' lines in the same change. After step 8 only the classic
 * producers (deleted in live.30) and named exceptions are left.
 */
class SportsLiveStatusRatchetTest {

    private val patterns = listOf(Regex("""\.isLive\b"""), Regex("""ScoreState\."""), Regex("""SportsLiveEndedGames\."""))
    private val roots = listOf("com/nuvio/tv/ui", "com/nuvio/tv/core/sportslive/alerts")

    @Test
    fun `no file decides status by itself beyond the baseline`() {
        val source = File("src/main/java")
        assertTrue("run from the app module", source.isDirectory)
        val baselineFile = File("src/test/resources/sportslive/status-ratchet.tsv")
        assertTrue("baseline missing", baselineFile.isFile)
        val baseline = baselineFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line -> line.substringBefore('\t') to line.substringAfter('\t').trim().toInt() }

        val counts = roots.flatMap { root ->
            File(source, root).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }.associate { file -> file.relativeTo(source).invariantSeparatorsPath to count(file) }.filterValues { it > 0 }
        assertTrue("found ${counts.size} files with uses", counts.size > 10)

        val problems = ArrayList<String>()
        for ((path, n) in counts.toSortedMap()) {
            val allowed = baseline[path]
            when {
                allowed == null -> problems += "$path: $n new status reads (read the truth snapshot instead)"
                n > allowed -> problems += "$path: $n > baseline $allowed (read the truth snapshot instead)"
                n < allowed -> problems += "$path: $n < baseline $allowed (lower its line in status-ratchet.tsv)"
            }
        }
        for (path in baseline.keys - counts.keys) problems += "$path: no reads left (remove its line from status-ratchet.tsv)"
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    /** Uses in [file]'s code: not on comment lines, not after `//`. */
    private fun count(file: File): Int = file.readLines().sumOf { raw ->
        val line = raw.trim()
        if (line.startsWith("*") || line.startsWith("/*") || line.startsWith("//")) return@sumOf 0
        val code = line.substringBefore("//")
        patterns.sumOf { it.findAll(code).count() }
    }
}
