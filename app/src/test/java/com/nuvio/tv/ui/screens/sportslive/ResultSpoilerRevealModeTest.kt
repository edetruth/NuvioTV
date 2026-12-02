package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.ScoresMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #744: a card's focus reveal belongs to the Scores setting it was made under. Every holder of [ResultSpoilerReveal]
 * (Live Now and Home's cards, Results, the player panel, the Team page, the Player card) passes the setting, so a card
 * focused under Show never shows its final under a later Hide until I reveal.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ResultSpoilerRevealModeTest {

    private val dwell = ResultSpoilerReveal.REVEAL_AFTER_MS

    @Test
    fun `744 - a card focused under Show shows no score after the setting turns to Hide`() = runTest {
        val mode = MutableStateFlow<ScoresMode?>(ScoresMode.SHOW)
        val reveal = ResultSpoilerReveal(backgroundScope, mode)
        runCurrent()
        reveal.onFocus("card")
        advanceTimeBy(2 * dwell); runCurrent()
        assertTrue("a dwell under Show records nothing", reveal.revealed.value.isEmpty())
        mode.value = ScoresMode.HIDE_UNTIL_FOCUSED
        runCurrent()
        assertFalse(ResultSpoilerReveal.showsScore(ScoresMode.HIDE_UNTIL_FOCUSED, reveal.revealed.value, "card"))
    }

    @Test
    fun `744 - a reveal made under Hide is gone after the setting changes and comes back`() = runTest {
        val mode = MutableStateFlow<ScoresMode?>(ScoresMode.HIDE_UNTIL_FOCUSED)
        val reveal = ResultSpoilerReveal(backgroundScope, mode)
        runCurrent()
        reveal.onFocus("card")
        advanceTimeBy(dwell); runCurrent()
        assertEquals(setOf("card"), reveal.revealed.value)
        reveal.add(listOf("chosen"))
        for (other in listOf(ScoresMode.SHOW, ScoresMode.OFF)) {
            mode.value = other
            runCurrent()
            assertTrue("$other empties the set", reveal.revealed.value.isEmpty())
            mode.value = ScoresMode.HIDE_UNTIL_FOCUSED
            runCurrent()
            assertTrue(reveal.revealed.value.isEmpty())
        }
    }

    @Test
    fun `744 - a dwell pending when the setting changes never lands`() = runTest {
        val mode = MutableStateFlow<ScoresMode?>(ScoresMode.HIDE_UNTIL_FOCUSED)
        val reveal = ResultSpoilerReveal(backgroundScope, mode)
        runCurrent()
        reveal.onFocus("card")
        advanceTimeBy(dwell / 2); runCurrent()
        mode.value = ScoresMode.SHOW
        runCurrent()
        mode.value = ScoresMode.HIDE_UNTIL_FOCUSED
        advanceTimeBy(10 * dwell); runCurrent()
        assertTrue(reveal.revealed.value.isEmpty())
    }

    @Test
    fun `744 - before the setting is read a dwell records nothing`() = runTest {
        val mode = MutableStateFlow<ScoresMode?>(null)
        val reveal = ResultSpoilerReveal(backgroundScope, mode)
        runCurrent()
        reveal.onFocus("card")
        advanceTimeBy(2 * dwell); runCurrent()
        assertTrue(reveal.revealed.value.isEmpty())
    }

    @Test
    fun `744 - under Hide a dwell still reveals and stays while the setting holds`() = runTest {
        val mode = MutableStateFlow<ScoresMode?>(ScoresMode.HIDE_UNTIL_FOCUSED)
        val reveal = ResultSpoilerReveal(backgroundScope, mode)
        runCurrent()
        reveal.onFocus("card")
        advanceTimeBy(dwell); runCurrent()
        reveal.onFocus("next")
        mode.value = ScoresMode.HIDE_UNTIL_FOCUSED
        runCurrent()
        assertTrue(ResultSpoilerReveal.showsScore(ScoresMode.HIDE_UNTIL_FOCUSED, reveal.revealed.value, "card"))
    }

    @Test
    fun `744 - every reveal holder in the app is tied to the Scores setting`() {
        val root = java.io.File("src/main/java/com/nuvio/tv")
        assertTrue("run from the app module", root.isDirectory)
        val holders = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> Regex("""ResultSpoilerReveal\(([^)]*)\)""").findAll(file.readText()).map { file.name to it.groupValues[1] } }
            .filterNot { (_, args) -> args.contains("private val scope") }
            .toList()
        assertEquals(
            setOf("SportsLiveScores.kt", "SportsLiveResultsViewModel.kt", "SportsLiveZapViewModel.kt", "SportsLiveTeamViewModel.kt", "SportsLivePlayerCardViewModel.kt"),
            holders.map { it.first }.toSet()
        )
        holders.forEach { (file, args) -> assertTrue("$file passes the mode", args.split(",").size >= 2) }
    }

    /**
     * #744 round 2 (profile switch): every reveal set lives in a screen view model, and a profile switch ends the whole
     * navigation session (its view models cleared), so no set reaches the next profile even when both use Hide. Pins the
     * three facts that guarantee it; if one changes, the reveal sets must also be cleared on a profile change.
     */
    @Test
    fun `744 - a profile switch ends every screen holding a reveal set`() {
        val root = java.io.File("src/main/java/com/nuvio/tv")
        val activity = java.io.File(root, "MainActivity.kt").readText()
        val switch = activity.substringAfter("val handleSwitchProfile = {").substringBefore("}")
        assertTrue("a switch goes back to profile selection, leaving the nav host", switch.contains("hasSelectedProfileThisSession = false"))
        assertTrue(activity.contains("rememberNavSessionViewModelStoreOwner(navController)"))
        val session = java.io.File(root, "ui/navigation/NavSessionViewModelStore.kt").readText()
        assertTrue("leaving the nav host clears its view models", session.contains("holder.endSession()") && session.contains("store?.clear()"))
        // The holders are screen-scoped (plain hiltViewModel() in a destination), never the activity's.
        val holders = listOf("SportsLiveScoresViewModel", "SportsLiveResultsViewModel", "SportsLiveZapViewModel", "SportsLiveTeamViewModel", "SportsLivePlayerCardViewModel")
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().filter { line -> holders.any { "$it = hiltViewModel(" in line || "$it = viewModel(" in line } }.forEach { line ->
                assertTrue("${file.name}: $line", line.contains("hiltViewModel()"))
            }
        }
    }
}
