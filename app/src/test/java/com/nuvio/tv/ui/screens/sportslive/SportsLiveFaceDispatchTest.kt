package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #321: source checks (no Compose test on the JVM) that one place picks the look of the Sports & Live section. */
class SportsLiveFaceDispatchTest {
    private val root = java.io.File("src/main/java/com/nuvio/tv")
    private val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun filesWith(pattern: Regex) = sources.filter { pattern.containsMatchIn(it.readText()) }.map { it.name }.sorted()

    @Test
    fun `only one place draws the section`() {
        val calls = sources.flatMap { file ->
            Regex("""(?<!fun )\bSportsLiveScreen\(""").findAll(file.readText()).map { file.name }.toList()
        }
        assertEquals(listOf("SportsLiveNavGraph.kt"), calls)
    }

    @Test
    fun `only the root destination chooses the face`() {
        // By class name, so a typed `val vm: SportsLiveFaceViewModel = hiltViewModel()` and a direct store injection are seen too.
        assertEquals(listOf("SportsLiveFaceStore.kt", "SportsLiveNavGraph.kt"), filesWith(Regex("""\bSportsLiveFaceViewModel\b""")))
        assertEquals(listOf("SportsLiveActivitySeams.kt", "SportsLiveFaceStore.kt"), filesWith(Regex("""\bSportsLiveFaceStore\b""")))
        assertEquals(listOf("SportsLiveNavGraph.kt"), filesWith(Regex("""SportsLiveFace\.(CLASSIC|MATCHDAY) ->""")))
        assertEquals(
            listOf("SportsLiveMatchdayFace.kt", "SportsLiveNavGraph.kt"),
            filesWith(Regex("""(?<!fun )\bSportsLiveClassicFace\("""))
        )
    }

    @Test
    fun `the Matchday look gets its view models by plain hiltViewModel`() {
        // KDoc contract item 5: a key or another owner would give the look its own engine instead of Classic's shared one.
        val ours = sources.filter {
            it.name == "SportsLiveMatchdayFace.kt" || it.invariantSeparatorsPath.contains("/sportslive/matchday/")
        }
        assertTrue("the Matchday face file must exist", ours.any { it.name == "SportsLiveMatchdayFace.kt" })
        val keyed = ours.filter { Regex("""hiltViewModel\s*(<[^>]*>)?\s*\(\s*[^)\s]""").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals(emptyList<String>(), keyed)
    }

    @Test
    fun `Classic is drawn by the Matchday face only behind the Full guide flag`() {
        val matchday = java.io.File(root, "ui/screens/sportslive/SportsLiveMatchdayFace.kt").readText()
        val calls = Regex("""(?<!fun )\bSportsLiveClassicFace\(""").findAll(matchday).toList()
        assertEquals("one Classic call", 1, calls.size)
        // The call sits inside `if (fullGuide) { ... }` (then the guide's Back handler, #1002) and the other branch draws the Matchday screen.
        val guarded = Regex("""if \(fullGuide\) \{.{0,400}?\bSportsLiveClassicFace\(.{0,500}?\} else \{\s*MatchdayScreen\(""", RegexOption.DOT_MATCHES_ALL)
        assertTrue("Classic only behind the Full guide flag", guarded.containsMatchIn(matchday))
    }
}
