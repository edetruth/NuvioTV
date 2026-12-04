package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.CachedSourceIdentity
import com.nuvio.tv.ui.screens.player.findCachedSourceRefreshCandidate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * #721 round 3: ONE guard where an external link is actually opened (the sinks). Whatever automatic path reaches a
 * sink, an external (nuvio:// page) link is never opened on its own for Sports & Live playback; a user's own pick
 * still opens it, and any other content is unchanged.
 */
class SportsLiveAutoExternalSinkTest {

    @Before
    fun setUp() = SportsLiveExtraSources.reset()

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    @Test
    fun `an automatic external start is refused for Sports and Live whatever the caller`() {
        SportsLiveExtraSources.markSportsPlayback("game-1")
        assertTrue(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = false, "game-1"))
        // A replay folder's episode: the video id or the content id carries the mark.
        assertTrue(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = false, null, "game-1"))
        assertTrue(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = false, "tt0000001", "game-1"))
    }

    @Test
    fun `the user's own pick of an external link still opens it`() {
        SportsLiveExtraSources.markSportsPlayback("game-1")
        assertFalse(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = true, "game-1"))
    }

    @Test
    fun `other content and playable links are unchanged`() {
        SportsLiveExtraSources.markSportsPlayback("game-1")
        assertFalse(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = false, "tt0000001", "tt0000001-1-2"))
        assertFalse(sportsLiveRefusesAutoExternal(isExternal = true, userPicked = false, null))
        assertFalse(sportsLiveRefusesAutoExternal(isExternal = false, userPicked = false, "game-1"))
    }

    @Test
    fun `an expired link refresh never picks an external entry of the same addon`() {
        val page = stream("Page", url = null).copy(externalUrl = "nuvio://page/example")
        val fresh = stream("Link", url = "https://one.example.invalid/new.m3u8")
        val identity = CachedSourceIdentity(addonName = "one", streamName = "Page", infoHash = null, filename = null, bingeGroup = null)
        val failed = "https://one.example.invalid/old.m3u8?token=expired"
        assertEquals(fresh, findCachedSourceRefreshCandidate(listOf(page, fresh), failed, identity))
        assertEquals(null, findCachedSourceRefreshCandidate(listOf(page), failed, identity))
    }

    @Test
    fun `both player sinks check the guard before opening an external link`() {
        val text = source("ui/screens/player/PlayerRuntimeControllerStreams.kt")
        val sink = text.substringAfter("fun PlayerRuntimeController.openExternalStreamInBrowser(")
            .substringBefore("Intent.ACTION_VIEW")
        assertTrue("the player sink does not check the guard", sink.contains("sportsLiveRefusesAutoExternal("))
        assertTrue("the guard is not checked first", sink.indexOf("sportsLiveRefusesAutoExternal(") < sink.indexOf("getStreamUrl()"))
        // The sink is private: its only callers are the two switches, and each hands its user-pick flag on.
        assertEquals(2, Regex("""openExternalStreamInBrowser\(stream = stream, fromEpisodePanel = (true|false), userPicked = userPicked\)""").findAll(text).count())
        assertEquals(3, Regex("""openExternalStreamInBrowser\(""").findAll(text).count())
    }

    @Test
    fun `the Stream screen sink refuses an automatic external start`() {
        val text = source("ui/screens/stream/StreamScreen.kt")
        val sink = text.substringAfter("fun openExternalInBrowser(").substringBefore("Intent.ACTION_VIEW")
        assertTrue("the Stream screen sink does not check the guard", sink.contains("sportsLiveRefusesAutoExternal("))
        val auto = text.substringAfter("fun routeAutoPlay(").substringBefore("BackHandler")
        assertFalse("auto-play claims a user pick", auto.contains("userPicked = true"))
    }

    @Test
    fun `only the user's own picks are marked as user picks`() {
        val events = source("ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt")
        assertTrue(events.contains("switchToEpisodeStream(event.stream, userPicked = true)"))
        assertTrue(events.contains("switchToSourceStream(event.stream, userPicked = true)"))
        val player = listOf(
            "PlayerRuntimeControllerExpiredLinkRefresh.kt", "PlayerRuntimeControllerSourceFallback.kt",
            "PlayerRuntimeControllerSportsFailover.kt", "PlayerRuntimeControllerStreamFallback.kt", "PlayerRuntimeControllerUsenet.kt"
        ).joinToString("\n") { source("ui/screens/player/$it") }
        assertFalse("an automatic path claims a user pick", player.contains("userPicked = true"))
        val screen = source("ui/screens/stream/StreamScreen.kt")
        // onStreamSelected and onSharedStreamSelected: the list picks (a torrent's P2P consent re-route is never external).
        assertEquals(2, Regex("""routePlayback\(\w+, userPicked = true\)""").findAll(screen).count())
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
