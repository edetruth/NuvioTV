package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.network.AddonHostPacer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #109, #733: stream hosts get their own limiter: one request at a time per host, a 429 starts a cool-down. */
class SportsLiveHostLimiterTest {
    private var now = 1_700_000_000_000L
    private val limiter = SportsLiveHostLimiter { now }
    private val a = "https://a.example.invalid/live/index.m3u8"
    private val b = "https://b.example.invalid/live/index.m3u8"

    @Test
    fun `one request in flight per host and other hosts are not held`() = runTest {
        var inFlight = 0
        var peak = 0
        val release = CompletableDeferred<Unit>()
        val first = async { limiter.withHost(a) { inFlight++; peak = maxOf(peak, inFlight); release.await(); inFlight--; 1 } }
        val second = async { limiter.withHost(a) { inFlight++; peak = maxOf(peak, inFlight); inFlight--; 2 } }
        val other = async { limiter.withHost(b) { 3 } }
        delay(10)
        assertEquals(3, other.await())
        assertFalse(second.isCompleted)
        release.complete(Unit)
        assertEquals(1, first.await())
        assertEquals(2, second.await())
        assertEquals(1, peak)
    }

    @Test
    fun `host 429 starts a cool-down and nothing is sent until it ends`() = runTest {
        assertEquals(1, limiter.withHost(a) { limiter.noteResponse(a, 429, "10"); 1 })
        var sent = 0
        assertNull(limiter.withHost(a) { sent++ })
        now += 9_999L
        assertNull(limiter.withHost(a) { sent++ })
        assertEquals(0, sent)
        now += 1L
        assertEquals(7, limiter.withHost(a) { 7 })
    }

    @Test
    fun `retry after is capped at 120 s and a 429 without one waits 30 s`() = runTest {
        limiter.noteResponse(a, 429, "3600")
        now += SportsLiveHostLimiter.MAX_COOLDOWN_MS - 1
        assertTrue(limiter.isCooling(a))
        now += 1
        assertFalse(limiter.isCooling(a))
        limiter.noteResponse(b, 429, null)
        now += SportsLiveHostLimiter.DEFAULT_COOLDOWN_MS - 1
        assertTrue(limiter.isCooling(b))
        now += 1
        assertFalse(limiter.isCooling(b))
    }

    @Test
    fun `only a 429 cools a host down`() = runTest {
        for (code in listOf(200, 403, 404, 500, 503)) limiter.noteResponse(a, code, "60")
        assertFalse(limiter.isCooling(a))
    }

    @Test
    fun `a cool-down that starts while a request waits its turn stops that request`() = runTest {
        val release = CompletableDeferred<Unit>()
        val first = async { limiter.withHost(a) { release.await(); limiter.noteResponse(a, 429, "30"); 1 } }
        var sent = 0
        val waiting = async { limiter.withHost(a) { sent++ } }
        delay(10)
        release.complete(Unit)
        assertEquals(1, first.await())
        assertNull(waiting.await())
        assertEquals(0, sent)
    }

    @Test
    fun `the turn is released when a request is cancelled`() = runTest {
        val job = launch { limiter.withHost(a) { delay(1_000_000) } }
        delay(10)
        job.cancel()
        job.join()
        assertEquals(5, limiter.withHost(a) { 5 })
    }

    @Test
    fun `the host limiter is separate from the add-on pacer`() = runTest {
        val pacer = AddonHostPacer(nowMs = { now })
        limiter.noteResponse(a, 429, "60")
        assertTrue(limiter.isCooling(a))
        assertNull(pacer.coolingUntil(a))
        pacer.coolDown(b, 1)
        assertFalse(limiter.isCooling(b))
    }
}
