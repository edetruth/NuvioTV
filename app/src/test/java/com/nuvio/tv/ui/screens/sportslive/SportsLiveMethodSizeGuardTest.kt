package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #115 S2a: a cheap source guard so the section's composables never grow back past the size ART compiles. A method of
 * 16,383 dex code units or more is never JIT- or AOT-compiled (it always runs interpreted); `SportsLiveContent` was
 * 27,395 before its menu and content branches moved to SportsLiveSectionMenu.kt / SportsLiveSectionBodies.kt.
 *
 * Lines are a stand-in for dex size (the verifier measures the APK with the dexdump command in tasks/plan-115-split.md
 * once per merge). Ceilings: `SportsLiveContent` at most its line count after S2a (lower it when S2b shrinks it, never
 * raise it), every other top-level composable under `ui/screens/sportslive` at most [MAX_LINES]. Over a ceiling: move
 * a branch out into its own composable, as S2a did.
 */
class SportsLiveMethodSizeGuardTest {

    @Test
    fun `SportsLiveContent stays at or under its S2a size`() {
        val content = composables().filter { it.name == "SportsLiveContent" }
        assertEquals("one SportsLiveContent", 1, content.size)
        val lines = content.single().lines
        assertTrue(
            "SportsLiveContent is $lines lines, over its ceiling $CONTENT_MAX_LINES: move a branch out (#115 S2a) instead of growing it",
            lines <= CONTENT_MAX_LINES
        )
    }

    @Test
    fun `no other section composable grows past the ceiling`() {
        val all = composables()
        assertTrue("found ${all.size} composables", all.size > 100)
        val over = all.filter { it.name != "SportsLiveContent" && it.lines > MAX_LINES }
            .map { "${it.path} ${it.name}: ${it.lines} lines > $MAX_LINES" }
        assertEquals(over.joinToString("\n"), 0, over.size)
    }

    @Test
    fun `the moved branches stay out of SportsLiveContent`() {
        val screen = File(ROOT, "SportsLiveScreen.kt").readText()
        for (name in listOf("SportsLiveCardMenuHost", "SportsLiveReplaysBody", "SportsLiveUpcomingBody", "SportsLiveLiveNowBody")) {
            assertTrue("$name is called from SportsLiveScreen.kt", Regex("""\b$name\(""").containsMatchIn(screen))
            assertTrue("$name is not declared in SportsLiveScreen.kt", !Regex("""fun $name\(""").containsMatchIn(screen))
        }
        assertTrue("no local ResumeRow", !screen.contains("fun ResumeRow("))
        assertTrue("no local YourTeamsStrip", !screen.contains("fun YourTeamsStrip("))
    }

    private data class Composable(val path: String, val name: String, val lines: Int)

    /** Top-level `@Composable fun`s: from the `fun` line to the closing brace in column 0. */
    private fun composables(): List<Composable> {
        val root = File(ROOT)
        assertTrue("run from the app module", root.isDirectory)
        val found = ArrayList<Composable>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { i, line ->
                val name = FUN.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
                var j = i - 1
                var composable = false
                while (j >= 0 && lines[j].startsWith("@")) {
                    if (lines[j].startsWith("@Composable")) composable = true
                    j--
                }
                if (!composable) return@forEachIndexed
                var end = i
                while (end < lines.size && lines[end] != "}") end++
                found += Composable(file.relativeTo(root).invariantSeparatorsPath, name, end - i + 1)
            }
        }
        return found
    }

    private companion object {
        const val ROOT = "src/main/java/com/nuvio/tv/ui/screens/sportslive"
        val FUN = Regex("""^(?:(?:private|internal|public)\s+)?fun\s+(?:<[^>]+>\s+)?([A-Za-z0-9_]+)\s*\(""")

        /** SportsLiveContent after #115 S2a (1,475 lines, under 12,000 dex code units). Lower only. */
        const val CONTENT_MAX_LINES = 1_475

        /** Every other section composable (the largest after S2a: SportsLiveResultsView, 521 lines). */
        const val MAX_LINES = 600
    }
}
