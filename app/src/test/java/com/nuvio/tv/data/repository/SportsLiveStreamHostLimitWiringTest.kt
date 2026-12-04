package com.nuvio.tv.data.repository

import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.SportsLiveHostLimiter
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** #109, #733: the link checkers ask a stream host through the limiter; a 429 is no verdict and starts a cool-down. */
class SportsLiveStreamHostLimitWiringTest {
    private val server = MockWebServer().apply { start() }
    private val limiter = SportsLiveHostLimiter()
    private val url get() = server.url("/live/index.m3u8").toString()

    @After
    fun close() {
        runCatching { server.shutdown() }
    }

    private fun prober() = SportsLiveLinkProber().also { it.hostLimiter = limiter }

    private fun fetcher() = SportsLiveManifestFetcher().also { it.hostLimiter = limiter }

    @Test
    fun `host 429 reads as unknown for the start probe, never dead, and the next probe sends nothing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30"))
        val prober = prober()

        assertEquals(ProbeVerdict.UNKNOWN, prober.probe(url, emptyMap()))
        assertEquals(1, server.requestCount)
        // No retry loop: during the cool-down the probe says "no verdict" without a request.
        repeat(5) { assertEquals(ProbeVerdict.UNKNOWN, prober.probe(url, emptyMap())) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `host 429 reads as no verdict for the link check and nothing more is sent until the cool-down ends`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        val fetcher = fetcher()

        assertEquals(429, fetcher.fetch(url, emptyMap())!!.code)
        repeat(3) { assertNull(fetcher.fetch(url, emptyMap())) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the prober and the manifest fetcher share one cool-down for a host`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(ProbeVerdict.UNKNOWN, prober().probe(url, emptyMap()))

        assertNull(fetcher().fetch(url, emptyMap()))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `another host is not held by one host's cool-down and a healthy host is asked as before`() = runBlocking {
        MockWebServer().use { other ->
            server.enqueue(MockResponse().setResponseCode(429))
            other.enqueue(MockResponse().setResponseCode(200).setBody("#EXTM3U\n"))
            assertEquals(ProbeVerdict.UNKNOWN, prober().probe(url, emptyMap()))

            assertNotNull(fetcher().fetch(other.url("/a.m3u8").toString(), emptyMap()))
            assertEquals(1, other.requestCount)
        }
    }
}
