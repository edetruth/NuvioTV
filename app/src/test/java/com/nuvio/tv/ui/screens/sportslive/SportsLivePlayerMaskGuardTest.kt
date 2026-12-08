package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #686: the player keeps the mask it opened with for its whole life ([SportsLiveExtraSources.isMaskedInPlayer]: a watch
 * past half or a reveal never unmasks the unwatched half), while every other screen reads the gate alone
 * ([SportsLiveExtraSources.isSpoilerSafe]). A source guard over the player package: no file there asks the global gate,
 * and every mask helper it calls is asked as the player ([INPLAYER] with `inPlayer = true`); helpers with no player form
 * ([GLOBAL_ONLY]) are never called from it.
 */
class SportsLivePlayerMaskGuardTest {

    @Test
    fun `the player and its panels read only the player's own mask, never the global gate`() {
        val root = File(PLAYER)
        assertTrue("run from the app module", root.isDirectory)
        val found = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            (GLOBAL_ONLY + INPLAYER).forEach { name ->
                Regex("""\b$name\b""").findAll(text).forEach { match ->
                    if (inComment(text, match.range.first) || isDeclaration(text, match.range.first)) return@forEach
                    val where = "${file.name} line ${lineOf(text, match.range.first)}: $name"
                    if (name in GLOBAL_ONLY) {
                        found += where
                    } else {
                        val open = match.range.last + 1
                        if (open >= text.length || text[open] != '(') {
                            found += "$where (passed as a reference)"
                        } else if (!Regex("""inPlayer\s*=\s*true""").containsMatchIn(topLevelArgs(text, open))) {
                            found += "$where (no inPlayer = true)"
                        }
                    }
                }
            }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `a stream list for another episode is masked by that episode, not the outgoing video (#1024)`() {
        val text = File("$PLAYER/PlayerRuntimeControllerStreams.kt").readText()
        fun body(sig: String): String {
            val start = text.lastIndexOf(sig)
            assertTrue("$sig exists", start >= 0)
            val next = Regex("""
(internal |private )?fun """).find(text, start + sig.length)?.range?.first ?: text.length
            return text.substring(start, next)
        }
        listOf("fun PlayerRuntimeController.loadStreamsForEpisode(" to "video.id", "fun PlayerRuntimeController.playNextEpisode(" to "nextVideo.id").forEach { (sig, target) ->
            val calls = Regex("""sportsLiveSpoilerMaskId\(([^)]*)\)""").findAll(body(sig)).toList()
            assertTrue("$sig masks its streams", calls.isNotEmpty())
            calls.forEach { assertTrue("$sig masks by $target, got ${it.value}", it.groupValues[1].contains(target)) }
        }
    }

    @Test
    fun `every place the player changes its video pins the new video, and close unpins all (#1034)`() {
        val missing = ArrayList<String>()
        var assignments = 0
        File(PLAYER).walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { i, line ->
                // An assignment (not a named argument "currentVideoId = x," nor a comparison).
                if (!Regex("""^\s*currentVideoId\s*=[^=]""").containsMatchIn(line) || line.trimEnd().endsWith(",")) return@forEachIndexed
                assignments++
                if (lines.getOrNull(i + 1)?.contains("sportsLiveMaskPins.pin(listOf(currentVideoId))") != true) {
                    missing += "${file.name} line ${i + 1}"
                }
            }
        }
        assertTrue("the player's video changes are found", assignments >= 3)
        assertEquals(emptyList<String>(), missing)
        val controller = File("$PLAYER/PlayerRuntimeController.kt").readText()
        val cleared = controller.substring(controller.indexOf("fun onCleared()")).substringBefore("\n    }")
        assertTrue("onCleared releases every pin", cleared.contains("sportsLiveMaskPins.unpinAll()"))
    }

    @Test
    fun `the guard catches a direct gate read and a helper asked without the player flag`() {
        val text = "val a = SportsLiveExtraSources.spoilerSafeStream(sportsLiveSpoilerMaskId(id, v, inPlayer = true), s)\n"
        val open = text.indexOf("spoilerSafeStream(") + "spoilerSafeStream".length
        // The nested call's flag never counts for the outer one.
        assertTrue(!Regex("""inPlayer\s*=\s*true""").containsMatchIn(topLevelArgs(text, open)))
        assertTrue(inComment("x // isSpoilerSafe(id)", 5))
    }

    // The arguments of the call whose '(' is at [open], without the text of calls nested in them.
    private fun topLevelArgs(text: String, open: Int): String {
        val out = StringBuilder()
        var depth = 0
        var i = open
        while (i < text.length) {
            val c = text[i]
            if (c == '(') depth++
            if (c == ')') {
                depth--
                if (depth == 0) break
            }
            if (depth == 1 && c != '(') out.append(c)
            i++
        }
        return out.toString()
    }

    private fun inComment(text: String, at: Int): Boolean {
        val lineStart = text.lastIndexOf('\n', at - 1) + 1
        val before = text.substring(lineStart, at)
        val trimmed = before.trimStart()
        return before.contains("// ") || trimmed.startsWith("*") || trimmed.startsWith("/*")
    }

    private fun isDeclaration(text: String, at: Int): Boolean = text.substring(maxOf(0, at - 4), at) == "fun "

    private fun lineOf(text: String, at: Int): Int = text.substring(0, at).count { it == '\n' } + 1

    private companion object {
        const val PLAYER = "src/main/java/com/nuvio/tv/ui/screens/player"

        /** The global gate and the helpers built only on it (other screens' masks). */
        val GLOBAL_ONLY = listOf(
            "isSpoilerSafe", "sportsLiveCardPreview", "sportsLiveSuggestionNames", "sportsLiveHeroItems",
            "sportsLiveContinueWatchingItem", "sportsLiveStreamScreenMeta", "sportsLiveStreamScreenOrder",
            "sportsLiveSpoilerSafePlayback", "sportsLiveStreamRoute", "sportsLivePassedPending", "sportsLiveHidesReplayLinks",
            "cachedStreamsFor"
        )

        /** The mask helpers with a player form: called from the player only with `inPlayer = true`. */
        val INPLAYER = listOf(
            "spoilerSafeStream", "spoilerSafeStreams", "spoilerSafeText", "orderGroups", "sportsLiveSpoilerMaskId",
            "sportsLiveDetailMeta", "sportsLiveHidesExtras", "sportsLiveKeepsTracking", "sportsLiveSkipsPostPlayRecommendations",
            "sportsLiveMediaId", "sportsLivePlayerArgs", "availableStreamsFor"
        )
    }
}
