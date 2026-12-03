package com.nuvio.tv.core.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/**
 * #754: the 12-02 burst replayed through the pacer against add-on limiters fitted offline to the two recorded runs
 * (tmp/e754/evidence-754.txt, add-on B only; send time = answer time minus duration; plan-754 rev 3 0a.1). Best fit:
 * a bucket of 4 refilling 60/min where a refused request also costs a token (4 of 63 outcomes mispredicted); next
 * best (5 of 63): capacity 5 at 30 or 60/min, 6 at 20 or 30/min, 7 and 8 at 20/min; plus the strictest mix of all
 * (4 at 20/min). With the pacer's starting values none of them refuses a request, and the opened game goes first.
 */
class AddonPacerBurstReplayTest {

    /** A host's limiter: a bucket of [capacity] refilling [perMin] a minute; a refused request costs [refusedCost]. */
    private class FakeLimiter(val capacity: Int, val perMin: Double, val refusedCost: Double = 1.0) {
        private var tokens = capacity.toDouble()
        private var last = 0L
        var refused = 0

        fun accept(now: Long): Boolean {
            tokens = min(capacity.toDouble(), tokens + (now - last) * perMin / 60_000.0)
            last = now
            return if (tokens >= 1.0) {
                tokens -= 1.0
                true
            } else {
                tokens = maxOf(tokens - refusedCost, -capacity.toDouble())
                refused++
                false
            }
        }

        override fun toString() = "bucket $capacity at $perMin/min"
    }

    private class Sent(val tag: String, val priority: AddonRequestPriority, val at: Long, val accepted: Boolean)

    private class Replay(val sent: List<Sent>, val requestedAt: Map<String, Long>)

    /**
     * The 12-02 sequence: two games' background re-probes (5 listings each) at open, the focused game G prefetched
     * at 0.6 s (FOCUS), Watch on G at 2 s (raised to PLAY), then its two zap neighbours (NEAR, 5 listings each) at 4 s.
     */
    private fun TestScope.replay(limiter: FakeLimiter, fullBucketWatch: Boolean = false): Replay {
        val pacer = AddonHostPacer(nowMs = { testScheduler.currentTime }, random = { 0.5 })
        val sent = mutableListOf<Sent>()
        val requestedAt = HashMap<String, Long>()
        fun request(tag: String, request: AddonPriorityRequest) {
            val handle = AddonPriorityHandle().also { it.join(request) }
            requestedAt[tag] = testScheduler.currentTime
            launch {
                val url = "$HOST/stream/tv/$tag.json"
                pacer.withPermit(url, handle) {
                    val now = testScheduler.currentTime
                    val ok = limiter.accept(now)
                    sent += Sent(tag, request.priority, now, ok)
                    delay(400)
                    pacer.onResponse(url, if (ok) 200 else 429, null, fromCache = false, kind = "stream")
                }
            }
        }
        val game = AddonPriorityRequest(AddonRequestPriority.FOCUS)
        if (fullBucketWatch) {
            game.raiseTo(AddonRequestPriority.PLAY)
            repeat(5) { request("G$it", game) }
        } else {
            repeat(5) { request("R1-$it", AddonPriorityRequest(AddonRequestPriority.BACKGROUND)) }
            repeat(5) { request("R2-$it", AddonPriorityRequest(AddonRequestPriority.BACKGROUND)) }
            advanceTimeBy(600)
            repeat(5) { request("G$it", game) }
            advanceTimeBy(1_400)
            game.raiseTo(AddonRequestPriority.PLAY)
            advanceTimeBy(2_000)
            val near = AddonPriorityRequest(AddonRequestPriority.NEAR)
            repeat(5) { request("N1-$it", near) }
            repeat(5) { request("N2-$it", near) }
        }
        advanceTimeBy(15 * 60_000L)
        return Replay(sent, requestedAt)
    }

    @Test
    fun `no fitted limiter refuses a request of the 12-02 burst, and the opened game goes before its neighbours`() = runTest {
        for (limiter in fittedLimiters()) {
            val replay = replay(limiter)
            assertEquals("refused by $limiter", 0, limiter.refused)
            val game = replay.sent.filter { it.tag.startsWith("G") }
            val neighbours = replay.sent.filter { it.tag.startsWith("N") }
            assertEquals(5, game.size)
            assertEquals(10, neighbours.size)
            assertTrue("$limiter: every listing of the opened game is sent before any neighbour's", game.maxOf { it.at } < neighbours.minOf { it.at })
            // The first request of the opened game goes within 1 s of its first ask.
            assertTrue("$limiter: first G at ${game.minOf { it.at }}", game.minOf { it.at } - replay.requestedAt.getValue("G0") <= 1_000L)
        }
    }

    @Test
    fun `from a full bucket all listings of an opened game are sent within 10 s, the first within 1 s`() = runTest {
        for (limiter in fittedLimiters()) {
            val start = currentTime
            val replay = replay(limiter, fullBucketWatch = true)
            assertEquals("refused by $limiter", 0, limiter.refused)
            val times = replay.sent.map { it.at - start }
            assertTrue("$limiter: first at ${times.min()}", times.min() <= 1_000L)
            assertTrue("$limiter: last at ${times.max()}", times.max() <= 10_000L)
        }
    }

    @Test
    fun `a host far stricter than any fitted one halves once per episode and prefetch stops for 5 minutes`() = runTest {
        // Published by one add-on host: a bucket refilling 1 a minute (here 2 deep, to force refusals at once).
        val strict = FakeLimiter(capacity = 2, perMin = 1.0, refusedCost = 0.0)
        val pacer = AddonHostPacer(nowMs = { testScheduler.currentTime }, random = { 0.5 })
        val sent = mutableListOf<Sent>()
        fun request(tag: String, request: AddonPriorityRequest) {
            val handle = AddonPriorityHandle().also { it.join(request) }
            launch {
                val url = "$HOST/stream/tv/$tag.json"
                pacer.withPermit(url, handle) {
                    val now = testScheduler.currentTime
                    val ok = strict.accept(now)
                    sent += Sent(tag, request.priority, now, ok)
                    delay(400)
                    pacer.onResponse(url, if (ok) 200 else 429, null, fromCache = false, kind = "stream")
                }
            }
        }
        val play = AddonPriorityRequest(AddonRequestPriority.PLAY)
        repeat(4) { request("G$it", play) }
        advanceTimeBy(2_000)
        // Four sent at once: two refused together, one episode: the rate is halved once (10 -> 5 a minute).
        assertEquals(2, strict.refused)
        assertEquals(5.0, pacer.stats().single().refillPerMin, 0.001)
        val firstRefusal = sent.first { !it.accepted }.at
        val near = AddonPriorityRequest(AddonRequestPriority.NEAR)
        repeat(5) { request("N$it", near) }
        advanceTimeBy(4 * 60_000L)
        // No prefetch goes to a host that refused us in the last 5 minutes: the neighbours are deferred, not sent.
        assertTrue(sent.none { it.tag.startsWith("N") && it.at - firstRefusal < 5 * 60_000L })
        advanceTimeBy(10 * 60_000L)
        // No retry storm: nothing was asked again by the pacer on its own.
        assertEquals(4, sent.size)
    }

    private fun fittedLimiters() = listOf(
        FakeLimiter(4, 60.0),
        FakeLimiter(5, 30.0),
        FakeLimiter(5, 60.0),
        FakeLimiter(6, 20.0),
        FakeLimiter(6, 30.0),
        FakeLimiter(7, 20.0),
        FakeLimiter(8, 20.0),
        FakeLimiter(4, 20.0)
    )

    private companion object {
        const val HOST = "https://addon.example.invalid"
    }
}
