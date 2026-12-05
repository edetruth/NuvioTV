package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

/** #809: in Sports & Live the Now playing mark sits on the exact stream (source label + link), never on a sibling catalog. */
class SportsNowPlayingExactStreamTest {
    private val link = "https://example.invalid/play/1"

    private fun stream(addon: String, url: String = link, name: String? = "Feed", description: String? = "HD") = Stream(
        name = name, title = null, description = description, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )

    private fun find(streams: List<Stream>, addon: String?, url: String? = link, name: String? = "Feed", description: String? = "HD") =
        findCurrentStreamIndex(
            streams = streams, currentStreamInfoHash = null, currentStreamFileIdx = null,
            currentStreamAddonName = addon, currentStreamUrl = url, currentStreamName = name,
            currentStreamDescription = description, currentFilename = null, exactSource = true
        )

    @Test
    fun `now playing only on exact stream`() {
        val streams = listOf(stream("Addon A"), stream("Addon B"), stream("Addon C"))
        assertEquals(1, find(streams, "Addon B"))
    }

    @Test
    fun `sibling catalog entry not claimed`() {
        // The tab of a sibling catalog holds the same link under its own label: it must not be marked.
        assertEquals(-1, find(listOf(stream("Addon A")), "Addon B"))
        assertEquals(-1, find(listOf(stream("Addon A", url = "https://example.invalid/play/2")), "Addon B"))
    }

    @Test
    fun `no remembered source marks nothing`() {
        assertEquals(-1, find(listOf(stream("Addon A")), addon = null))
        assertEquals(-1, find(listOf(stream("Addon A")), addon = ""))
    }

    @Test
    fun `rotated link still matches by text inside the exact source`() {
        val streams = listOf(stream("Addon A", url = "https://example.invalid/play/new"))
        assertEquals(0, find(streams, "Addon A"))
    }

    @Test
    fun `sibling text twin not claimed after a link rotation`() {
        val streams = listOf(stream("Addon A", url = "https://example.invalid/play/new"))
        assertEquals(-1, find(streams, "Addon B"))
    }

    @Test
    fun `non sports behaviour unchanged`() {
        val streams = listOf(stream("Addon A"))
        val i = findCurrentStreamIndex(streams, null, null, "Addon B", link, "Feed", "HD", null)
        assertEquals(0, i)
    }
}
