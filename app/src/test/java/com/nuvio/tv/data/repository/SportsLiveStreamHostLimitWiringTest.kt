package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonPriorityElement
import com.nuvio.tv.core.network.AddonRequestPriority
import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.SportsLiveHostLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `host 429 reads as unknown for a background probe, never dead, and the next probe sends nothing`() = runBlocking {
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

    @Test
    fun `109 a start probe is sent during a host cool-down and reads its own answer`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "60"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("plain"))
        val prober = prober()
        assertEquals(ProbeVerdict.UNKNOWN, prober.probe(url.replace(".m3u8", ".ts"), emptyMap()))

        val verdict = withContext(AddonPriorityElement(AddonRequestPriority.PLAY)) { prober.probe(url.replace(".m3u8", ".ts"), emptyMap()) }
        assertEquals(ProbeVerdict.OK, verdict)
        assertEquals(2, server.requestCount)
        // Background checks still leave the host alone.
        assertNull(fetcher().fetch(url, emptyMap()))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `109 a cancelled manifest check frees the host turn at once`() = runBlocking {
        val hang = CountDownLatch(1)
        val calls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (calls.incrementAndGet() == 1) {
                    hang.await(30, TimeUnit.SECONDS) // the host never answers the first check
                    MockResponse().setResponseCode(500)
                } else {
                    MockResponse().setResponseCode(200).setBody("#EXTM3U\n")
                }
        }
        try {
            val fetcher = fetcher()
            val stuck = launch(Dispatchers.IO) { fetcher.fetch(url, emptyMap()) }
            withTimeout(5_000) { while (calls.get() < 1) kotlinx.coroutines.delay(10) }
            val startedAt = System.nanoTime()
            stuck.cancelAndJoin()
            val next = withTimeout(5_000) { fetcher.fetch(url, emptyMap()) }
            val tookMs = (System.nanoTime() - startedAt) / 1_000_000
            assertEquals(200, next!!.code)
            // A blocking read held the turn up to the 8 s read timeout; now it is freed with the cancel.
            assertTrue("took $tookMs ms", tookMs < 3_000)
        } finally {
            hang.countDown()
        }
    }
}
