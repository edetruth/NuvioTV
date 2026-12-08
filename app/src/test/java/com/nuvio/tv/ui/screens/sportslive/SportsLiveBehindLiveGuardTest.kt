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
    fun `all three players report a pause and the alerts drop score toasts behind live`() {
        assertTrue(src("ui/screens/player/SportsLiveZapOverlay.kt").contains("onPaused = viewModel::onPaused"))
        assertTrue(src("ui/screens/sportslive/dual/DualPlayers.kt").contains("onPaused(item, !player.playWhenReady)"))
        assertTrue(src("ui/screens/sportslive/mini/SportsLiveMiniPlayerHost.kt").contains("WatchingNow.shared.paused(MINI_WATCH_OWNER"))
        assertTrue(src("core/sportslive/alerts/SportsLiveAlerts.kt").contains("watching.value.scoresBehind"))
        assertTrue(src("core/sportslive/alerts/SportsLiveAlertEngine.kt").contains("watching.scoresBehind"))
    }
}
