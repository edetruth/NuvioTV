package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #739: one rule hides every score the player draws while the viewer is behind live ([com.nuvio.tv.core.sportslive.scores.ScoreWatch.isBehind]).
 * A source guard: the player's view model reads the Scores setting through the player's own mode, never the raw one, for
 * the banner and the panel; each of the three players reports the pause; the alert engine drops score toasts behind live.
 */
class SportsLiveBehindLiveGuardTest {
    private fun src(path: String) = File("src/main/java/com/nuvio/tv/$path").also { assertTrue("run from the app module: $path", it.isFile) }.readText()

    @Test
    fun `the player's banner and panel read the player mode, not the raw Scores setting`() {
        val text = src("ui/screens/sportslive/SportsLiveZapViewModel.kt")
        assertTrue(text.contains("combine(liveScores.mode, shownMode)"))
        assertTrue(text.contains("shownMode.map<ScoresMode, ScoresMode?>"))
        assertTrue(text.contains("if (hidden) return@collect"))
        // #739 B3: status never reads the drawn mode: only ScoreWatch.playerMode's one call site makes it.
        assertTrue(Regex("ScoreWatch::playerMode").findAll(text).count() == 1)
        assertTrue(!text.contains("playerMode.map") && !text.contains("playerMode,"))
    }

    @Test
    fun `1063 the panel's status builders take the real Scores mode, the drawn mode only as shown`() {
        val text = src("ui/screens/sportslive/SportsLiveZapViewModel.kt")
        val drawn = Regex("""\b(shownScoresMode|current\.shownMode)\b""")
        var calls = 0
        Regex("""\b(groupPanelRows|panelBoards)\(""").findAll(text).forEach { call ->
            // The call's arguments, up to its closing parenthesis.
            var depth = 1
            var at = call.range.last + 1
            while (depth > 0) {
                when (text[at]) { '(' -> depth++; ')' -> depth-- }
                at++
            }
            val args = text.substring(call.range.last + 1, at - 1)
            calls++
            drawn.findAll(args).forEach { use ->
                assertTrue("${call.value} takes the drawn mode outside shown = : $args", args.substring(0, use.range.first).trimEnd().endsWith("shown ="))
            }
            assertTrue("${call.value} draws without the player's mode: $args", Regex("""shown = (shownScoresMode|current\.shownMode)""").containsMatchIn(args))
        }
        assertTrue(calls >= 4)
    }

    @Test
    fun `1079 the overlay holds a pending end card behind live and the stopped card draws in the player mode`() {
        val overlay = src("ui/screens/player/SportsLiveZapOverlay.kt")
        assertTrue(Regex("""val endShown = [^\n]*!endCardHeld""").containsMatchIn(overlay))
    }

    @Test
    fun `1085 the end card is drawn as the viewer is now and the Dual strip and picker draw the player's mode`() {
        val overlay = src("ui/screens/player/SportsLiveZapOverlay.kt")
        assertTrue(overlay.contains("endCard?.drawnBehind(playerBehind)?.let { card ->"))
        val dual = src("ui/screens/sportslive/dual/SportsLiveDualScreen.kt")
        assertTrue(dual.contains("val drawnMode = scoresMode?.let { ScoreWatch.playerMode(it, scoresBehind) }"))
        assertTrue(dual.contains("DualScoreStrip.of(pane.item, snapshot, drawnMode,"))
        callArgs(dual, Regex("""rememberDualPickerBoards\(""")).forEach { args ->
            assertTrue("the Dual picker draws the raw Scores mode: $args", args.contains("drawn = drawnMode"))
        }
        assertTrue(src("ui/screens/sportslive/SportsLiveZapViewModel.kt").contains("_endCard.value?.drawnBehind(WatchingNow.shared.behindNow)"))
    }

    /** The arguments of each call [call] matches in [text], up to its closing parenthesis. */
    private fun callArgs(text: String, call: Regex): List<String> = call.findAll(text).map { match ->
        var depth = 1
        var at = match.range.last + 1
        while (depth > 0) {
            when (text[at]) { '(' -> depth++; ')' -> depth-- }
            at++
        }
        text.substring(match.range.last + 1, at - 1)
    }.toList()

    @Test
    fun `1082 1083 every end card is drawn in the player's mode, Box score only under a known mode`() {
        val playerMode = "ScoreWatch.playerMode("
        var built = 0
        File("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            callArgs(text, Regex("""(?<![\w.])SportsLiveEndCard\(""")).filterNot { it.trimStart().startsWith("val ") }.forEach { args ->
                built++
                val mode = Regex("""\bmode = ([^\n]*)""").find(args)?.groupValues?.get(1)?.trimEnd(',', ' ')
                assertTrue("${file.name}: an end card without its mode: $args", mode != null)
                // Through the player's mode, inline or through a val that is.
                val drawn = mode!!.contains(playerMode) ||
                    Regex("""val ${Regex.escape(mode)} = [^\n]*${Regex.escape(playerMode)}""").containsMatchIn(text)
                assertTrue("${file.name}: an end card drawn with the raw Scores mode ($mode)", drawn)
                val boxScore = Regex("""\bboxScore = ([^\n]*)""").find(args)!!.groupValues[1]
                assertTrue("${file.name}: Box score under an unknown mode ($boxScore)", boxScore.startsWith("false") || boxScore.contains("$mode != null"))
            }
            // A card redrawn with the latest score keeps the player's mode (its declaration aside).
            callArgs(text, Regex("""(?<!fun DualPane)\.withLatestEndScore\(""")).forEach { args ->
                assertTrue("${file.name}: an end card redrawn with the raw Scores mode: $args", args.contains(playerMode))
            }
        }
        assertTrue("the full player's and the dual panes' end cards", built >= 2)
    }

    @Test
    fun `all three players report a pause and the alerts drop score toasts behind live`() {
        assertTrue(src("ui/screens/player/SportsLiveZapOverlay.kt").contains("onPaused = viewModel::onPaused"))
        assertTrue(src("ui/screens/sportslive/dual/DualPlayers.kt").contains("onPaused(item, !player.playWhenReady)"))
        assertTrue(src("ui/screens/sportslive/mini/SportsLiveMiniPlayerHost.kt").contains("WatchingNow.shared.paused(MINI_WATCH_OWNER"))
        assertTrue(src("core/sportslive/alerts/SportsLiveAlerts.kt").contains("watching.value.scoresBehind"))
        assertTrue(src("core/sportslive/alerts/SportsLiveAlertEngine.kt").contains("watching.scoresBehind"))
    }
}
