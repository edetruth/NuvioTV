package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.HeldFinal
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #650/#651: a held final is held on every surface. Live now and every surface fed by the live scores read the score
 * delay itself; every surface that fetches finals from ESPN apart from them reads the one held-final gate
 * ([com.nuvio.tv.core.sportslive.scores.ResultsRepository.heldFinals], which takes Live now's own hold) and the one page
 * rule ([HeldFinal]: only a Reveal pressed on the page shows a held final, never the state it was opened with).
 *
 * The source guard: every file that reads a final-bearing source ([FINAL_SOURCES]) is classified in [CLASSIFIED]; a new
 * one fails here until it is routed through the gate and classified. The page tables pin the rule per mode.
 */
class SportsLiveHeldFinalGuardTest {

    @Test
    fun `every reader of finals fetched apart from the live scores is classified and goes through the held-final gate`() {
        val root = File(MAIN)
        assertTrue("run from the app module", root.isDirectory)
        val readers = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name !in SOURCE_FILES }
            .filter { file -> codeLines(file.readText()).any { line -> FINAL_SOURCES.any { Regex("""\b$it\b""").containsMatchIn(line) } } }
            .map { it.name }
            .toSortedSet()
        assertEquals("classify each new reader of finals in CLASSIFIED (and route it through the gate)", CLASSIFIED.keys.toSortedSet(), readers)
        val problems = ArrayList<String>()
        for ((name, kind) in CLASSIFIED) {
            val code = codeLines(fileNamed(root, name).readText()).joinToString("\n")
            when (kind) {
                Kind.PAGE -> {
                    if (!code.contains("results::heldFinals")) problems += "$name: does not read ResultsRepository.heldFinals"
                    if (!code.contains("HeldFinal.hides(")) problems += "$name: does not hide held finals through HeldFinal.hides"
                    // #651: never "held && !revealed" (the Reveal the page was opened with).
                    if (code.lines().any(::gatesHeldOnInheritedReveal)) problems += "$name: held final gated on the inherited Reveal"
                }
                Kind.GATE_INSIDE -> if (!Regex("""results\.(load|loadOther|catchUpDay)\(""").containsMatchIn(code)) problems += "$name: reads no gated ResultsRepository call"
                Kind.LIVE_SNAPSHOT -> if (!code.contains("GameInfoBuilder.of(")) problems += "$name: no longer gated by the delayed snapshot"
            }
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `the gate reads Live now's own hold, and Live now's hold covers the score delay and the game being watched`() {
        val results = codeLines(File(SCORES, "ResultsRepository.kt").readText()).joinToString("\n")
        val held = results.substringAfter("private suspend fun held(").substringBefore("\n    }\n")
        assertTrue("held() reads the live scores' hold", held.contains("liveWithheld("))
        listOf("fun load(", "fun loadOther(", "fun catchUpDay(", "fun heldFinals(").forEach { name ->
            val body = results.substringAfter(name).substringBefore("\n    }\n")
            assertTrue("$name goes through held()", Regex("""\bheld\(""").containsMatchIn(body))
        }
        val live = codeLines(File(SCORES, "LiveScoresRepository.kt").readText()).joinToString("\n")
        val withheld = live.substringAfter("fun withheldResults(").substringBefore("\n    }\n")
        assertTrue(withheld.contains("scoreDelay.finalsDue"))
        assertTrue(withheld.contains("ScoreWatch.watchedEvents("))
        // Owner 2026-12-03: Real-time scores hold nothing.
        assertTrue(withheld.contains("if (realTime) return@withLock emptyMap()"))
    }

    @Test
    fun `the guard's pattern catches a held final gated on the inherited Reveal`() {
        assertTrue(gatesHeldOnInheritedReveal("spoilerProtected || (heldBack && !revealed)"))
        assertTrue(gatesHeldOnInheritedReveal("(game.eventId in held || game.eventId in inPlay) && !revealed"))
        assertTrue(gatesHeldOnInheritedReveal("private fun held(event: ScoreSnapshot): Boolean = event.eventId in inPlay && !revealed"))
        assertFalse(gatesHeldOnInheritedReveal("HeldFinal.hides(heldBack, revealedHere = revealedHere)"))
        assertFalse(gatesHeldOnInheritedReveal("if (!revealed) load()"))
    }

    /** A line that hides a held (or still in play) final behind `!revealed`, the Reveal the page may have inherited (#651). */
    private fun gatesHeldOnInheritedReveal(line: String): Boolean =
        Regex("""!revealed\b""").containsMatchIn(line) && Regex("""\b(held\w*|inPlay)\b""").containsMatchIn(line)

    @Test
    fun `HeldFinal hides a held final until a Reveal pressed on the page`() {
        assertTrue(HeldFinal.hides(held = true, revealedHere = false))
        assertFalse(HeldFinal.hides(held = true, revealedHere = true))
        assertFalse(HeldFinal.hides(held = false, revealedHere = false))
        assertFalse(HeldFinal.hides(held = false, revealedHere = true))
    }

    @Test
    fun `Game page - a held final hides in every mode whatever the page was opened with, until its own Reveal`() {
        for (mode in ScoresMode.entries) for (openedRevealed in listOf(false, true)) for (safe in listOf(false, true)) {
            for (held in listOf(false, true)) for (revealedHere in listOf(false, true)) {
                // Pressing Reveal here also reveals the page (revealGatedLoad), whatever it was opened with.
                val revealed = openedRevealed || revealedHere
                val case = "$mode, opened revealed $openedRevealed, safe $safe, held $held, Reveal here $revealedHere"
                val state = SportsLiveGameUiState(
                    mode = mode, revealed = revealed, spoilerSafe = safe, heldBack = held, revealedHere = revealedHere, settled = true
                )
                val unheld = state.copy(heldBack = false)
                assertEquals(case, unheld.showsScore && !(held && !revealedHere), state.showsScore)
            }
        }
        // #651, the reported case: Scores Show, opened revealed (every Game stats entry), held: hidden.
        assertFalse(SportsLiveGameUiState(mode = ScoresMode.SHOW, revealed = true, heldBack = true, settled = true).showsScore)
    }

    @Test
    fun `Team page - a held last result hides in every mode until the page's Reveal`() {
        val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.state == ScoreState.POST && it.isFinal }
        for (mode in ScoresMode.entries) for (revealed in listOf(false, true)) for (held in listOf(false, true)) for (focused in listOf(false, true)) {
            val case = "$mode, revealed $revealed, held $held, focused $focused"
            val state = SportsLiveTeamUiState(mode = mode, revealed = revealed, inPlay = if (held) setOf(event.eventId) else emptySet())
            val shown = state.showsResult(event, if (focused) setOf(event.eventId) else emptySet())
            val unheld = state.copy(inPlay = emptySet()).showsResult(event, if (focused) setOf(event.eventId) else emptySet())
            assertEquals(case, unheld && !(held && !revealed), shown)
        }
    }

    private enum class Kind {
        /** A page fetching finals itself: reads [ResultsRepository.heldFinals] and hides through [HeldFinal.hides]. */
        PAGE,
        /** Reads finals only through a ResultsRepository call that applies the gate inside (load, loadOther, catchUpDay). */
        GATE_INSIDE,
        /** Reads a summary only beside the live scores' delayed snapshot (leaders only when its score is the snapshot's). */
        LIVE_SNAPSHOT
    }

    private fun codeLines(text: String): List<String> =
        text.lines().filterNot { it.trimStart().let { line -> line.startsWith("*") || line.startsWith("//") || line.startsWith("/*") } }

    private fun fileNamed(root: File, name: String): File =
        root.walkTopDown().first { it.isFile && it.name == name }

    private companion object {
        const val MAIN = "src/main/java/com/nuvio/tv"
        const val SCORES = "src/main/java/com/nuvio/tv/core/sportslive/scores"

        /** The sources that serve finals apart from the live scores (and so apart from the score delay). */
        val FINAL_SOURCES = listOf("TeamPageRepository", "PlayerCardRepository", "GameSummaryRepository", "ResultsRepository")

        /** Where they are declared (and wired: ScoresModule). */
        val SOURCE_FILES = setOf(
            "TeamPageRepository.kt", "PlayerCardRepository.kt", "GameSummaryRepository.kt", "ResultsRepository.kt", "ScoresModule.kt"
        )

        val CLASSIFIED = mapOf(
            "SportsLiveTeamViewModel.kt" to Kind.PAGE,
            "SportsLivePlayerCardViewModel.kt" to Kind.PAGE,
            "SportsLiveGameViewModel.kt" to Kind.PAGE,
            "SportsLiveResultsViewModel.kt" to Kind.GATE_INSIDE,
            "CatchUpRepository.kt" to Kind.GATE_INSIDE,
            "SportsLiveGameInfo.kt" to Kind.LIVE_SNAPSHOT
        )
    }
}
