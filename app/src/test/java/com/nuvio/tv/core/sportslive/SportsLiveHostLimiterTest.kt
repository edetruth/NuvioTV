package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.network.AddonHostPacer
import com.nuvio.tv.core.network.AddonPriorityElement
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonRequestPriority
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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

    private suspend fun <T> asStart(block: suspend () -> T): T =
        withContext(AddonPriorityElement(AddonRequestPriority.PLAY)) { block() }

    @Test
    fun `109 background checks hold the host and a start goes at once`() = runTest {
        val release = CompletableDeferred<Unit>()
        val checks = (1..3).map { async { limiter.withHost(a) { release.await(); it } } }
        runCurrent()
        // A start's probe is sent while the checks hold (and queue for) the host: no wait at all.
        val startedAt = testScheduler.currentTime
        assertEquals(9, asStart { limiter.withHost(a) { 9 } })
        assertEquals(startedAt, testScheduler.currentTime)
        assertFalse(checks.any { it.isCompleted })
        release.complete(Unit)
        assertEquals(listOf(1, 2, 3), checks.map { it.await() })
    }

    @Test
    fun `109 prefetch and check-ahead lanes are background, only PLAY skips the turn`() = runTest {
        val release = CompletableDeferred<Unit>()
        val holder = async { limiter.withHost(a) { release.await() } }
        runCurrent()
        val lanes = listOf(AddonRequestPriority.FOCUS, AddonRequestPriority.NEAR, AddonRequestPriority.BACKGROUND)
            .map { priority -> async(AddonPriorityElement(priority)) { limiter.withHost(a) { priority } } }
        advanceTimeBy(5_000)
        assertFalse(lanes.any { it.isCompleted })
        release.complete(Unit)
        holder.await()
        lanes.forEach { it.await() }
    }

    @Test
    fun `109 a waiting check whose lookup is raised to PLAY goes without the turn`() = runTest {
        val release = CompletableDeferred<Unit>()
        val holder = async { limiter.withHost(a) { release.await() } }
        runCurrent()
        val request = AddonPriorityRequest(AddonRequestPriority.NEAR)
        val raised = async(AddonPriorityElement(request)) { limiter.withHost(a) { 4 } }
        advanceTimeBy(1_000)
        assertFalse(raised.isCompleted)
        request.raiseTo(AddonRequestPriority.PLAY)
        advanceTimeBy(SportsLiveHostLimiter.RAISE_POLL_MS + 1)
        assertTrue(raised.isCompleted)
        assertEquals(4, raised.await())
        assertFalse(holder.isCompleted)
        release.complete(Unit)
    }

    @Test
    fun `109 a start in flight makes background checks wait for it`() = runTest {
        val release = CompletableDeferred<Unit>()
        val start = async { asStart { limiter.withHost(a) { release.await(); 1 } } }
        runCurrent()
        val check = async { limiter.withHost(a) { 2 } }
        advanceTimeBy(1_000)
        assertFalse(check.isCompleted)
        release.complete(Unit)
        assertEquals(1, start.await())
        assertEquals(2, check.await())
    }

    @Test
    fun `109 a start is sent during a cool-down and its 429 still cools the host for background checks`() = runTest {
        limiter.noteResponse(a, 429, "60")
        var sent = 0
        assertEquals(1, asStart { limiter.withHost(a) { sent++; limiter.noteResponse(a, 429, "90"); 1 } })
        assertEquals(1, sent)
        now += 60_000L
        assertNull(limiter.withHost(a) { sent++ })
        now += 30_000L
        assertEquals(2, limiter.withHost(a) { 2 })
    }

    @Test
    fun `109 a url without a host is not limited and keeps no entry`() = runTest {
        limiter.noteResponse("not a url", 429, "60")
        assertEquals(1, limiter.withHost("not a url") { 1 })
        assertFalse(limiter.isCooling("not a url"))
    }

    @Test
    fun `109 an HTTP date Retry-After is read against the wall clock, the cool-down runs on the monotonic one`() = runTest {
        var mono = 5_000L
        val wall = 1_700_000_000_000L
        val clocked = SportsLiveHostLimiter(nowMs = { mono }, wallMs = { wall })
        val format = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
        clocked.noteResponse(a, 429, format.format(java.util.Date(wall + 40_000L)))
        mono += 39_999L
        assertTrue(clocked.isCooling(a))
        mono += 1L
        assertFalse(clocked.isCooling(a))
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
