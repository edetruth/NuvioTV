package com.nuvio.tv.data.repository

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #754 A2 (F3): the two upstream list screens (the player's Sources search, the Stream screen) follow a sports
 * listing's top-ups through one fork-owned wrapper line each. Fails when an upstream merge drops or moves them.
 */
class StreamSearchTopUpGuardTest {

    @Test
    fun `the player's sources search and the stream screen keep their top-up wrapper line`() {
        val sites = mapOf(
            "src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerStreams.kt" to
                ").withSportsLiveTopUps(type, vid).withSportsLiveExtras(contentId, refresh = forceRefresh).collect {",
            "src/main/java/com/nuvio/tv/ui/screens/stream/StreamScreenViewModel.kt" to
                ").withSportsLiveTopUps(contentType, videoId).collect { result ->"
        )
        sites.forEach { (path, line) ->
            assertTrue("$path lost its top-up wrapper line", File(path).readText().contains(line))
        }
    }
}
