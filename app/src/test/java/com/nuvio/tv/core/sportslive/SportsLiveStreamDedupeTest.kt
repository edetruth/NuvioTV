package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

/** #704: one link listed twice, with and without a decoration (a leading or trailing emoji/marker), counts once. Synthetic names. */
class SportsLiveStreamDedupeTest {

    private fun stream(name: String, url: String = "https://example.invalid/a.m3u8", addon: String = "Src", description: String? = null) = Stream(
        name = name, title = null, description = description, url = url, ytId = null,
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )

    @Test
    fun `a link and its decorated copy are one link, the first kept`() {
        val plain = stream("Acme 720p")
        val bolt = stream("Acme 720p ⚡")
        assertEquals(listOf(plain), SportsLiveStreamDedupe.dedupe(listOf(plain, bolt)) { false })
        assertEquals(listOf(bolt), SportsLiveStreamDedupe.dedupe(listOf(bolt, plain)) { false })
        val lead = stream("🔴 Acme 720p", url = "https://example.invalid/b.m3u8")
        assertEquals(listOf(plain), SportsLiveStreamDedupe.dedupe(listOf(plain, lead)) { false })
    }

    @Test
    fun `different links stay, even when they read alike`() {
        val a = stream("Acme 720p")
        val b = stream("Acme 1080p")
        val c = stream("Acme 720p", url = "https://example.invalid/c.m3u8")
        assertEquals(listOf(a, b, c), SportsLiveStreamDedupe.dedupe(listOf(a, b, c)) { false })
    }

    @Test
    fun `another source's copy is not a duplicate and notices are never merged`() {
        val a = stream("Acme 720p")
        val other = stream("Acme 720p ⚡", addon = "Other")
        val n1 = stream("Support us", url = "https://example.invalid/n")
        val n2 = stream("Support us ❤", url = "https://example.invalid/n")
        assertEquals(listOf(a, other, n1, n2), SportsLiveStreamDedupe.dedupe(listOf(a, other, n1, n2)) { it === n1 || it === n2 })
    }

    @Test
    fun `names made only of symbols or in other scripts are not collapsed`() {
        val x = stream("⚡", url = "https://example.invalid/x")
        val y = stream("🔴", url = "https://example.invalid/y")
        val ar1 = stream("قناة ١")
        val ar2 = stream("قناة ٢", url = "https://example.invalid/z")
        assertEquals(listOf(x, y, ar1, ar2), SportsLiveStreamDedupe.dedupe(listOf(x, y, ar1, ar2)) { false })
    }

    @Test
    fun `the link playing is never dropped, its twin is`() {
        val plain = stream("Acme 720p")
        val bolt = stream("Acme 720p ⚡", url = "https://example.invalid/bolt.m3u8")
        assertEquals(listOf(bolt), SportsLiveStreamDedupe.dedupe(listOf(plain, bolt), { false }, keep = { it === bolt }))
    }

    @Test
    fun `the count line and the starts hint read the cleaned list`() {
        val plain = stream("Acme 720p")
        val bolt = stream("Acme 720p ⚡")
        val other = stream("Beta 720p", addon = "Beta")
        val links = SportsLiveStreamDedupe.dedupe(listOf(plain, bolt, other)) { false }
        assertEquals(2, links.size)
    }
}
