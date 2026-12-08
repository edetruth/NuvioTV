package com.nuvio.tv.ui.screens.sportslive.matchday

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #317 (M2): source checks that the Matchday look stays in our own files, reads no raw score, and has one score feed. */
class MatchdaySeamTest {
    private val main = java.io.File("src/main/java/com/nuvio/tv")
    private val sources = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `Matchday is named only in our own files`() {
        val outside = sources.filter { file ->
            val ours = file.name.startsWith("SportsLive") || file.invariantSeparatorsPath.contains("/sportslive/matchday/")
            !ours && Regex("""Matchday""", RegexOption.IGNORE_CASE).containsMatchIn(file.readText())
        }.map { it.name }
        assertEquals(emptyList<String>(), outside)
    }

    @Test
    fun `Matchday UI never reads a raw score`() {
        // The face file too, and the score maps: a raw read need not name ScoreSnapshot (feed.scores[...], truthScores).
        val ui = sources.filter {
            (it.invariantSeparatorsPath.contains("/sportslive/matchday/") && it.name != "MatchdayHub.kt") || it.name == "SportsLiveMatchdayFace.kt"
        }
        assertTrue("the face file must be scanned", ui.any { it.name == "SportsLiveMatchdayFace.kt" })
        val raw = ui.filter {
            Regex("""ScoreSnapshot|\.event\b|truthScores|truthStatuses|\bscores\s*\[|\.scores\b""").containsMatchIn(it.readText())
        }.map { it.name }
        assertEquals(emptyList<String>(), raw)
        assertTrue("the hub file must exist", sources.any { it.name == "MatchdayHub.kt" })
    }

    @Test
    fun `Matchday creates no player`() {
        // #322 #714: the stage is a poster, so no protected game can play by itself. live.37 (autoplay) must change this knowingly.
        val player = Regex(
            """ExoPlayer|PlayerView|PlayerSurface|MediaPlayer|VideoView|SurfaceView|TextureView|LightPlayer|media3|sportslive\.preview|SportsLivePreview"""
        )
        val preview = sources.filter { it.invariantSeparatorsPath.contains("/sportslive/preview/") }
        assertTrue("the guard must know a player when it sees one", preview.any { player.containsMatchIn(it.readText()) })
        val ui = sources.filter { it.invariantSeparatorsPath.contains("/sportslive/matchday/") || it.name == "SportsLiveMatchdayFace.kt" }
        assertTrue("the face file must be scanned", ui.any { it.name == "SportsLiveMatchdayFace.kt" })
        assertEquals(emptyList<String>(), ui.filter { player.containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test
    fun `one score feed`() {
        val calls = sources.flatMap { file ->
            Regex("""(?<!fun )\bsetBoardScores\(""").findAll(file.readText()).map { file.name }.toList()
        }
        assertEquals(listOf("SportsLiveScores.kt"), calls)
    }

    @Test
    fun `the Matchday screen keeps the section's contract`() {
        // #262 M3-B: the contract items a Compose test cannot reach on the JVM (KDoc of SportsLiveMatchdayFace).
        val screen = sources.single { it.name == "MatchdayScreen.kt" }.readText()
        val needed = listOf(
            "SportsLiveMiniPlacement.enterSection", "SportsLiveMiniPlacement.leaveSection", "setAwaitingStage(false)",
            "onScreenVisible(true)", "onScreenVisible(false)", "SportsLivePlayHost(", "startZapSession(",
            "rememberSportsLiveScoreFeed(", "PublishSportsLiveBoardScores(viewModel, feed)", "matchdayEntrySteps(",
            "onScreenEntered(", "onLiveNowDrawn(", "onLiveNowFullyDrawn(", "setBrowsing(", "matchdayHubOf(", "holder.update(",
            // M3-C: state, focus and the profile that drops the held layout (#990).
            "matchdayScreenStateOf(", "matchdayFocusOf(", "activeProfileId", "profileId)"
        )
        assertEquals(emptyList<String>(), needed.filter { it !in screen })
        assertTrue("plain hiltViewModel only", Regex("""hiltViewModel\(\)""").findAll(screen).count() == 3)
    }
}
