package com.nuvio.tv.ui.navigation

import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapTarget
import com.nuvio.tv.ui.screens.sportslive.dual.dualItem
import com.nuvio.tv.ui.screens.stream.StreamPlaybackInfo
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Sports & Live direct Player launch keeps the stream's ClearKey keys and declared type, as the Stream screen's does. */
class SportsLivePlayerRouteDrmTest {

    @Test
    fun `the direct Player route carries clearKeys and streamType`() {
        val keys = "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"
        val playback = StreamPlaybackInfo(
            url = "https://example.invalid/live/1",
            title = "game",
            streamName = "Live",
            year = null,
            isExternal = false,
            isTorrent = false,
            infoHash = null,
            ytId = null,
            headers = null,
            contentId = "a",
            contentType = null,
            contentName = null,
            poster = null,
            backdrop = null,
            logo = null,
            videoId = null,
            season = null,
            episode = null,
            episodeTitle = null,
            bingeGroup = null,
            profileId = 1,
            clearKeys = keys,
            streamType = "hls"
        )
        val route = sportsLiveTargetRoute(SportsLiveZapTarget(dualItem("a"), playback, returnToHomeOnBack = false))
        assertTrue(route, route.startsWith("player/"))
        assertTrue(route, route.contains("&clearKeys=00112233445566778899aabbccddeeff%3Affeeddccbbaa99887766554433221100"))
        assertTrue(route, route.contains("&streamType=hls"))
    }
}
