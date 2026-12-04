package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.nextSourceFallbackCandidate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * #721 fix round: every automatic pick that originates from Sports & Live (the content marked at every S&L entry)
 * leaves out nuvio:// page links; the same picks for any other content are unchanged.
 */
class SportsLiveAutoPickOriginTest {

    @Before
    fun setUp() = SportsLiveExtraSources.reset()

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    private val page = stream("Page", null).copy(externalUrl = "nuvio://page/example")
    private val link = stream("Link", "https://one.example.invalid/a.m3u8")
    private val settings = PlayerSettings(
        streamAutoPlayFallbackOnFailure = true,
        streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM
    )

    @Test
    fun `a pick for Sports and Live content never offers a nuvio link`() {
        SportsLiveExtraSources.markSportsPlayback("game-1")
        assertEquals(listOf(link), sportsLiveAutoPickable(listOf(page, link), "game-1"))
        // A replay folder's episode: its video id or its content id carries the mark.
        assertEquals(listOf(link), sportsLiveAutoPickable(listOf(page, link), null, "game-1"))
        assertEquals(link, nextSourceFallbackCandidate(sportsLiveAutoPickable(listOf(page, link), "game-1"), settings, setOf("one"), emptySet(), null, null))
    }

    @Test
    fun `any other content keeps its list and the generic fallback still picks a nuvio link`() {
        SportsLiveExtraSources.markSportsPlayback("game-1")
        assertEquals(listOf(page, link), sportsLiveAutoPickable(listOf(page, link), "tt0000001", "tt0000001-1-2"))
        assertEquals(listOf(page, link), sportsLiveAutoPickable(listOf(page, link), null))
        assertEquals(page, nextSourceFallbackCandidate(sportsLiveAutoPickable(listOf(page, link), "tt0000001"), settings, setOf("one"), emptySet(), null, null))
    }

    @Test
    fun `the Stream screen auto-select, binge fallbacks and source fallback pick through the gate`() {
        assertEveryPickGated("ui/screens/stream/StreamScreenViewModel.kt", expected = 4)
    }

    @Test
    fun `the player next-episode autoplay and its source fallback pick through the gate`() {
        assertEveryPickGated("ui/screens/player/PlayerRuntimeControllerStreams.kt", expected = 4)
    }

    @Test
    fun `an expired link with no fresh copy goes to the Sports and Live recovery before the generic fallback`() {
        val body = source("ui/screens/player/PlayerRuntimeControllerExpiredLinkRefresh.kt")
            .substringAfter("fun PlayerRuntimeController.tryRefreshExpiredLinkAfterError(")
            .substringBefore("internal fun findCachedSourceRefreshCandidate(")
        val sports = body.indexOf("trySportsRecoveryAfterError(")
        val generic = body.indexOf("showErrorUnlessSourceFallback(")
        assertTrue("the sports recovery is not tried", sports >= 0)
        assertTrue("the sports recovery comes after the generic fallback", sports < generic)
    }

    @Test
    fun `the generic source fallback never runs for Sports and Live playback`() {
        val body = source("ui/screens/player/PlayerRuntimeControllerSourceFallback.kt")
            .substringAfter("fun PlayerRuntimeController.tryFallbackToNextSourceAfterError(")
            .substringBefore("sourceFallbackJob = scope.launch")
        assertTrue(body.contains("SportsLiveExtraSources.isSportsPlayback(contentId)) return false"))
    }

    /** Each automatic pick in [path] (selectAutoPlayStream, nextSourceFallbackCandidate) takes a gated list. */
    private fun assertEveryPickGated(path: String, expected: Int) {
        val text = source(path)
        val calls = Regex("""(StreamAutoPlaySelector\.selectAutoPlayStream|nextSourceFallbackCandidate)\(""").findAll(text).toList()
        assertEquals("picks in $path", expected, calls.size)
        calls.forEach { call ->
            val args = text.substring(call.range.last, minOf(text.length, call.range.last + 120))
            assertTrue("ungated pick at ${call.range.first} in $path", args.contains("streams = sportsLiveAutoPickable("))
        }
    }

    private fun source(path: String): String {
        val root = listOf("src/main/java", "app/src/main/java").map(::File).first { it.exists() }
        return File(root, "com/nuvio/tv/$path").readText()
    }

    private fun stream(name: String, url: String?) = Stream(
        name = name,
        title = null,
        description = null,
        url = url,
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = null,
        addonName = "one",
        addonLogo = null
    )
}
