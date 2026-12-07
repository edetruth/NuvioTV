package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(listOf("SportsLiveNavGraph.kt"), filesWith(Regex("""hiltViewModel<SportsLiveFaceViewModel>""")))
        assertEquals(listOf("SportsLiveNavGraph.kt"), filesWith(Regex("""SportsLiveFace\.(CLASSIC|MATCHDAY) ->""")))
        assertEquals(
            listOf("SportsLiveMatchdayFace.kt", "SportsLiveNavGraph.kt"),
            filesWith(Regex("""(?<!fun )\bSportsLiveClassicFace\("""))
        )
    }

    @Test
    fun `the preview cannot be available while Matchday still draws Classic`() {
        val matchday = java.io.File(root, "ui/screens/sportslive/SportsLiveMatchdayFace.kt").readText()
        val stillClassic = Regex("""(?<!fun )\bSportsLiveClassicFace\(""").containsMatchIn(matchday)
        if (SportsLiveFace.MATCHDAY_PREVIEW) assertFalse("M3 must replace the Classic call before the preview is on", stillClassic)
        else assertTrue(stillClassic)
    }
}
