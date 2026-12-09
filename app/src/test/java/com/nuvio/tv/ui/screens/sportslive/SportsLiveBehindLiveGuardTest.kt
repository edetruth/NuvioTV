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
        assertTrue(Regex("""val endShown = [^
]*!endCardHeld""").containsMatchIn(overlay))
        val viewModel = src("ui/screens/sportslive/SportsLiveZapViewModel.kt")
        assertTrue(viewModel.contains("val drawnMode = nowMode?.let { ScoreWatch.playerMode(it, scoresHidden.value) }"))
        assertTrue(!viewModel.contains("mode = nowMode,") && !viewModel.contains("boxScore = nowMode"))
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
