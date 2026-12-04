package com.nuvio.tv.core.network

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #754: the per-host pacer (pure, on the test clock). */
class AddonHostPacerTest {

    private fun TestScope.pacer(config: AddonHostPacer.Config = AddonHostPacer.Config(), random: Double = 0.5) =
        AddonHostPacer(nowMs = { testScheduler.currentTime }, random = { random }, config = config)

    private fun handle(priority: AddonRequestPriority, essential: Boolean = false) =
        AddonPriorityHandle().also { it.join(AddonPriorityRequest(priority, essential)) }

    private suspend fun AddonHostPacer.send(url: String, handle: AddonPriorityHandle, sent: MutableList<Pair<String, Long>>, now: () -> Long, tag: String) =
        withPermit(url, handle) { sent += tag to now() }

    @Test
    fun `play spends the whole bucket at once and then one request per refill`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        val play = handle(AddonRequestPriority.PLAY)
        repeat(5) { i -> launch { pacer.send("$HOST/stream/tv/$i.json", play, sent, { currentTime }, "p$i") } }
        advanceTimeBy(60_000)
        runCurrent()
        val times = sent.map { it.second }
        // 4 tokens at once (150 ms apart), the 5th after one refill (6 s at 10/min).
        assertEquals(listOf(0L, 150L, 300L, 450L), times.take(4))
        assertTrue("fifth at ${times[4]}", times[4] in 5_900L..6_100L)
    }

    @Test
    fun `109 a start is never spaced behind a background send that just went`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        launch { pacer.send("$HOST/meta/series/b.json", handle(AddonRequestPriority.BACKGROUND), sent, { currentTime }, "b") }
        runCurrent()
        launch { pacer.send("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY), sent, { currentTime }, "play") }
        runCurrent()
        assertEquals(listOf("b" to 0L, "play" to 0L), sent)
        // Two starts stay spaced from each other.
        launch { pacer.send("$HOST/stream/tv/p2.json", handle(AddonRequestPriority.PLAY), sent, { currentTime }, "play2") }
        advanceTimeBy(149)
        runCurrent()
        assertEquals(2, sent.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("play2" to 150L, sent.last())
    }

    @Test
    fun `focus cannot take the last two tokens`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        val focus = handle(AddonRequestPriority.FOCUS)
        repeat(4) { i -> launch { pacer.send("$HOST/stream/tv/f$i.json", focus, sent, { currentTime }, "f$i") } }
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, sent.size)
        // OK now still goes at once.
        val play = handle(AddonRequestPriority.PLAY)
        launch { pacer.send("$HOST/stream/tv/p.json", play, sent, { currentTime }, "play") }
        advanceTimeBy(200)
        runCurrent()
        assertEquals("play", sent.last().first)
        advanceTimeBy(120_000)
    }

    @Test
    fun `background goes only from a full bucket, one by one`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        val background = handle(AddonRequestPriority.BACKGROUND)
        repeat(3) { i -> launch { pacer.send("$HOST/stream/tv/b$i.json", background, sent, { currentTime }, "b$i") } }
        advanceTimeBy(30_000)
        runCurrent()
        val times = sent.map { it.second }
        assertEquals(0L, times[0])
        // Each next one waits for the bucket to be full again (one token = 6 s).
        assertTrue("second at ${times[1]}", times[1] in 5_900L..6_600L)
        assertTrue("third at ${times[2]}", times[2] in 11_900L..13_100L)
    }

    @Test
    fun `the opened game goes before queued background and neighbour requests`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        // Empty the bucket first.
        val play = handle(AddonRequestPriority.PLAY)
        repeat(4) { i -> launch { pacer.send("$HOST/stream/tv/x$i.json", play, sent, { currentTime }, "x") } }
        runCurrent()
        advanceTimeBy(1_000)
        val near = handle(AddonRequestPriority.NEAR)
        val background = handle(AddonRequestPriority.BACKGROUND)
        launch { pacer.send("$HOST/stream/tv/n.json", near, sent, { currentTime }, "near") }
        launch { pacer.send("$HOST/stream/tv/b.json", background, sent, { currentTime }, "background") }
        advanceTimeBy(100)
        launch { pacer.send("$HOST/stream/tv/o.json", play, sent, { currentTime }, "opened") }
        advanceTimeBy(120_000)
        runCurrent()
        val order = sent.map { it.first }.filter { it != "x" }
        assertEquals("opened", order.first())
    }

    @Test
    fun `a search whose callers all left sends nothing more`() = runTest {
        val pacer = pacer()
        val handle = AddonPriorityHandle()
        val leave = handle.join(AddonPriorityRequest(AddonRequestPriority.BACKGROUND))
        val sent = mutableListOf<Pair<String, Long>>()
        pacer.send("$HOST/stream/tv/a.json", handle, sent, { currentTime }, "a")
        val second = async { pacer.withPermit("$HOST/stream/tv/b.json", handle) { "sent" } }
        runCurrent()
        leave()
        advanceTimeBy(1_000)
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), second.await())
    }

    @Test
    fun `promotion moves a queued prefetch up when ok joins it`() = runTest {
        val pacer = pacer()
        val sent = mutableListOf<Pair<String, Long>>()
        val request = AddonPriorityRequest(AddonRequestPriority.NEAR)
        val prefetch = AddonPriorityHandle().also { it.join(request) }
        // Bucket not full: NEAR waits.
        pacer.send("$HOST/stream/tv/a.json", handle(AddonRequestPriority.PLAY), sent, { currentTime }, "first")
        launch { pacer.send("$HOST/stream/tv/n.json", prefetch, sent, { currentTime }, "prefetch") }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, sent.size)
        request.raiseTo(AddonRequestPriority.PLAY)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("prefetch", sent.last().first)
    }

    @Test
    fun `retry-after in seconds and as a date is honoured in full, never capped`() = runTest {
        val pacer = pacer()
        pacer.onResponse("$HOST/stream/tv/a.json", 429, "600", fromCache = false)
        assertEquals(600_000L, pacer.coolingLeftMs("$HOST/x"))
        assertEquals(90_000L, AddonHostPacer.parseRetryAfterMs("Thu, 01 Jan 1970 00:01:30 GMT", 0L))
        assertNull(AddonHostPacer.parseRetryAfterMs("soon", 0L))
        // While it cools down for longer than a search may wait, a request is not sent: unknown, never empty.
        val outcome = pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.PLAY)) { "sent" }
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.RATE_LIMITED, 600_000L), outcome)
    }

    @Test
    fun `without retry-after the backoff is jittered and short enough for one retry inside the search`() = runTest {
        val pacer = pacer(random = 0.0)
        pacer.onResponse("$HOST/stream/tv/a.json", 429, null, fromCache = false)
        // Full jitter floored at 1 s.
        assertEquals(1_000L, pacer.coolingLeftMs(HOST))
        val start = currentTime
        val outcome = pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.PLAY)) { currentTime }
        assertTrue(outcome is AddonHostPacer.Outcome.Sent)
        assertTrue(currentTime - start >= 1_000L)
    }

    @Test
    fun `one halving per refusal episode, then step up only after accepted requests`() = runTest {
        val pacer = pacer()
        // Run 1: 4 requests in flight refused within 10 ms.
        repeat(4) { pacer.onResponse("$HOST/stream/tv/$it.json", 429, "2", fromCache = false) }
        var stats = pacer.stats().single()
        assertEquals(5.0, stats.refillPerMin, 0.001)
        assertEquals(3, stats.capacity)
        // Quiet time raises nothing.
        advanceTimeBy(30 * 60_000L)
        assertEquals(5.0, pacer.stats().single().refillPerMin, 0.001)
        // Accepted (paced) requests after the cool-down end the episode and raise the rate step by step.
        repeat(10) { accepted(pacer, "$HOST/stream/tv/ok$it.json") }
        stats = pacer.stats().single()
        assertEquals(6.25, stats.refillPerMin, 0.001)
        // A new refusal (a new episode) halves once more.
        pacer.onResponse("$HOST/stream/tv/z.json", 429, "1", fromCache = false)
        assertEquals(3.125, pacer.stats().single().refillPerMin, 0.001)
    }

    @Test
    fun `accepted catalog requests do not raise the rate or end a refusal episode`() = runTest {
        // #754 S2: a Home load is 10-20 catalog requests per add-on; only paced requests are evidence.
        val pacer = pacer()
        repeat(30) { pacer.onResponse("$HOST/catalog/tv/c$it.json", 200, null, fromCache = false, kind = "catalog") }
        assertEquals(10.0, pacer.stats().single().refillPerMin, 0.001)
        assertEquals(4, pacer.stats().single().capacity)
        pacer.onResponse("$HOST/stream/tv/r.json", 429, "1", fromCache = false)
        advanceTimeBy(2_000)
        repeat(10) { pacer.onResponse("$HOST/catalog/tv/d$it.json", 200, null, fromCache = false, kind = "catalog") }
        // Still the same episode: the next refusal does not halve again.
        pacer.onResponse("$HOST/stream/tv/r2.json", 429, "1", fromCache = false)
        assertEquals(5.0, pacer.stats().single().refillPerMin, 0.001)
    }

    @Test
    fun `the rate never goes under one request a minute`() = runTest {
        val pacer = pacer()
        repeat(10) { episode ->
            pacer.onResponse("$HOST/stream/tv/r$episode.json", 429, "1", fromCache = false)
            advanceTimeBy(2_000)
            accepted(pacer, "$HOST/stream/tv/o$episode.json")
        }
        assertEquals(1.0, pacer.stats().single().refillPerMin, 0.001)
        assertEquals(1, pacer.stats().single().capacity)
    }

    @Test
    fun `after a refusal prefetch to that host pauses for 5 minutes, ok and the essential checks still go`() = runTest {
        val pacer = pacer()
        pacer.onResponse("$HOST/stream/tv/a.json", 429, "2", fromCache = false)
        advanceTimeBy(3_000)
        val focus = pacer.withPermit("$HOST/stream/tv/f.json", handle(AddonRequestPriority.FOCUS)) { "sent" }
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), focus)
        val play = pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { "sent" }
        assertTrue(play is AddonHostPacer.Outcome.Sent)
        // The ended re-probe (essential) is exempt once the host's own cool-down is over.
        val essential = async { pacer.withPermit("$HOST/stream/tv/e.json", handle(AddonRequestPriority.BACKGROUND, essential = true)) { "sent" } }
        advanceTimeBy(60_000)
        assertTrue(essential.await() is AddonHostPacer.Outcome.Sent)
        // Another host is not paused.
        val other = pacer.withPermit("https://other.example.invalid/stream/tv/f.json", handle(AddonRequestPriority.FOCUS)) { "sent" }
        assertTrue(other is AddonHostPacer.Outcome.Sent)
        advanceTimeBy(5 * 60_000L)
        val later = pacer.withPermit("$HOST/stream/tv/f2.json", handle(AddonRequestPriority.FOCUS)) { "sent" }
        assertTrue(later is AddonHostPacer.Outcome.Sent)
    }

    @Test
    fun `782 at capacity one queued background and focus leave the last token and a start goes at once`() = runTest {
        val pacer = pacer()
        downToCapacityOne(pacer)
        // Past the 5-min pause after the refusals, before the 10-min regrow.
        advanceTimeBy(6 * 60_000L)
        val sent = mutableListOf<Pair<String, Long>>()
        val background = async { pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.BACKGROUND)) { sent += "background" to currentTime } }
        val near = async { pacer.withPermit("$HOST/stream/tv/n.json", handle(AddonRequestPriority.NEAR)) { sent += "near" to currentTime } }
        val focus = async { pacer.withPermit("$HOST/stream/tv/f.json", handle(AddonRequestPriority.FOCUS)) { sent += "focus" to currentTime } }
        runCurrent()
        val start = currentTime
        val play = async { pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { sent += "play" to currentTime } }
        runCurrent()
        // The start was not kept behind them for a refill (48 s at this rate): it went at once, they were not sent.
        assertEquals(listOf("play" to start), sent)
        assertTrue(play.await() is AddonHostPacer.Outcome.Sent)
        listOf(background, near, focus).forEach { assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), it.await()) }
    }

    @Test
    fun `782 at capacity one the essential ended re-check still goes`() = runTest {
        // F4 (plan-754): ended games must leave Live on time, so the essential checks keep the only token.
        val pacer = pacer()
        downToCapacityOne(pacer)
        advanceTimeBy(60_000L)
        val start = currentTime
        val outcome = pacer.withPermit("$HOST/stream/tv/e.json", handle(AddonRequestPriority.BACKGROUND, essential = true)) { currentTime }
        assertEquals(AddonHostPacer.Outcome.Sent(start, 0L), outcome)
    }

    @Test
    fun `782 at capacity two a background check still goes from a full bucket and leaves a token`() = runTest {
        val pacer = pacer(AddonHostPacer.Config(capacity = 2))
        val sent = mutableListOf<String>()
        pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.BACKGROUND)) { sent += "background" }
        val play = pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { sent += "play" }
        assertEquals(listOf("background", "play"), sent)
        assertTrue(play is AddonHostPacer.Outcome.Sent)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `782 a host at capacity one regrows to two after 10 minutes without a refusal`() = runTest {
        val pacer = pacer()
        downToCapacityOne(pacer)
        advanceTimeBy(6 * 60_000L)
        val early = pacer.withPermit("$HOST/stream/tv/a.json", handle(AddonRequestPriority.BACKGROUND)) { }
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), early)
        assertEquals(1, pacer.stats().single().capacity)
        advanceTimeBy(5 * 60_000L)
        val later = pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.BACKGROUND)) { }
        assertTrue(later is AddonHostPacer.Outcome.Sent)
        assertEquals(2, pacer.stats().single().capacity)
    }

    @Test
    fun `782 a refusal at capacity one restarts the regrow timer`() = runTest {
        val pacer = pacer()
        downToCapacityOne(pacer)
        advanceTimeBy(8 * 60_000L)
        pacer.onResponse("$HOST/stream/tv/r.json", 429, "2", fromCache = false)
        advanceTimeBy(8 * 60_000L)
        val early = pacer.withPermit("$HOST/stream/tv/a.json", handle(AddonRequestPriority.BACKGROUND)) { }
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), early)
        assertEquals(1, pacer.stats().single().capacity)
        advanceTimeBy(3 * 60_000L)
        val later = pacer.withPermit("$HOST/stream/tv/b.json", handle(AddonRequestPriority.BACKGROUND)) { }
        assertTrue(later is AddonHostPacer.Outcome.Sent)
    }

    @Test
    fun `782 the regrow sends nothing and a start is never delayed by it`() = runTest {
        val pacer = pacer()
        downToCapacityOne(pacer)
        advanceTimeBy(11 * 60_000L)
        val sentBefore = pacer.stats().single().sent
        val start = currentTime
        val play = pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { currentTime }
        assertEquals(AddonHostPacer.Outcome.Sent(start, 0L), play)
        assertEquals(sentBefore + 1, pacer.stats().single().sent)
    }

    @Test
    fun `782 at capacity one a queued start goes before a queued essential check and the check follows`() = runTest {
        val pacer = pacer()
        downToCapacityOne(pacer)
        advanceTimeBy(60_000L)
        // The only token is spent, then both wait for the refill.
        pacer.withPermit("$HOST/stream/tv/first.json", handle(AddonRequestPriority.PLAY)) { }
        val sent = mutableListOf<Pair<String, Long>>()
        val ended = async { pacer.withPermit("$HOST/stream/tv/e.json", handle(AddonRequestPriority.BACKGROUND, essential = true)) { sent += "ended" to currentTime } }
        val play = async { pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { sent += "play" to currentTime } }
        runCurrent()
        assertTrue(sent.isEmpty())
        advanceTimeBy(60_000L)
        assertEquals(listOf("play"), sent.map { it.first })
        advanceTimeBy(120_000L)
        assertTrue(ended.await() is AddonHostPacer.Outcome.Sent)
        assertTrue(play.await() is AddonHostPacer.Outcome.Sent)
        assertEquals("ended", sent.last().first)
    }

    @Test
    fun `782 when the cool-down lifts a queued start goes before queued checks`() = runTest {
        val pacer = pacer()
        pacer.onResponse("$HOST/stream/tv/r.json", 429, "2", fromCache = false)
        val sent = mutableListOf<Pair<String, Long>>()
        val ended = async { pacer.withPermit("$HOST/stream/tv/e.json", handle(AddonRequestPriority.BACKGROUND, essential = true)) { sent += "ended" to currentTime } }
        val kickoff = async { pacer.withPermit("$HOST/stream/tv/k.json", handle(AddonRequestPriority.NEAR, essential = true)) { sent += "kickoff" to currentTime } }
        runCurrent()
        val play = async { pacer.withPermit("$HOST/stream/tv/p.json", handle(AddonRequestPriority.PLAY)) { sent += "play" to currentTime } }
        runCurrent()
        // Nobody is sent while the add-on cools down, a start included (its own 429 holds for every request).
        assertTrue(sent.isEmpty())
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals("play" to 2_000L, sent.first())
        advanceTimeBy(120_000)
        listOf(play, ended, kickoff).forEach { assertTrue(it.await() is AddonHostPacer.Outcome.Sent) }
    }

    @Test
    fun `near waits at most 20 s before it is served as focus`() = runTest {
        val pacer = pacer()
        // Keep the bucket from ever being full: a PLAY request every 6 s.
        val play = handle(AddonRequestPriority.PLAY)
        val sent = mutableListOf<Pair<String, Long>>()
        pacer.send("$HOST/stream/tv/x.json", play, sent, { currentTime }, "x")
        val near = async { pacer.withPermit("$HOST/stream/tv/n.json", handle(AddonRequestPriority.NEAR)) { currentTime } }
        advanceTimeBy(25_000)
        val outcome = near.await()
        assertTrue(outcome is AddonHostPacer.Outcome.Sent)
        // Served as FOCUS (needs 3 of 4 tokens) well before the bucket is full again at 4 tokens... or at 20 s.
        assertTrue(((outcome as AddonHostPacer.Outcome.Sent).value) <= 20_500L)
    }

    @Test
    fun `background beyond the bound of six is dropped oldest first and reports at once`() = runTest {
        val pacer = pacer()
        pacer.send("$HOST/stream/tv/x.json", handle(AddonRequestPriority.PLAY), mutableListOf(), { currentTime }, "x")
        val waits = (0 until 8).map { i ->
            async { pacer.withPermit("$HOST/stream/tv/b$i.json", handle(AddonRequestPriority.BACKGROUND)) { "sent" } }
        }
        advanceTimeBy(1_000)
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), waits[0].await())
        assertEquals(AddonHostPacer.Outcome.NotSent(AddonHostPacer.Reason.DEFERRED), waits[1].await())
        advanceTimeBy(10 * 60_000L)
        assertTrue(waits.drop(2).all { it.await() is AddonHostPacer.Outcome.Sent })
    }

    @Test
    fun `a cancelled wait leaves the queue and spends no token`() = runTest {
        val pacer = pacer()
        val play = handle(AddonRequestPriority.PLAY)
        repeat(4) { pacer.withPermit("$HOST/stream/tv/x$it.json", play) { delay(1) } }
        val waiting = launch { pacer.withPermit("$HOST/stream/tv/w.json", play) { "sent" } }
        advanceTimeBy(1_000)
        waiting.cancel()
        advanceTimeBy(5_500)
        // The token refilled meanwhile is still there for the next request.
        val outcome = pacer.withPermit("$HOST/stream/tv/n.json", play) { currentTime }
        assertTrue(outcome is AddonHostPacer.Outcome.Sent)
        assertTrue((outcome as AddonHostPacer.Outcome.Sent).value <= 7_000L)
    }

    @Test
    fun `an answer from the http cache refunds its token`() = runTest {
        val pacer = pacer()
        val play = handle(AddonRequestPriority.PLAY)
        repeat(4) { i ->
            pacer.withPermit("$HOST/stream/tv/$i.json", play) {
                pacer.onResponse("$HOST/stream/tv/$i.json", 200, null, fromCache = true, kind = "stream")
            }
        }
        // All four came from the cache: the bucket is still full, the fifth goes at once.
        val start = currentTime
        pacer.withPermit("$HOST/stream/tv/5.json", play) { }
        assertTrue(currentTime - start <= 200L)
        assertEquals(4, pacer.stats().single().cacheHits)
    }

    @Test
    fun `automatic retries stay within a tenth of the host's requests over 2 min, at least one`() = runTest {
        // #754 A2 (3.4): a retry budget per host, like Google SRE's; beyond it nothing is retried automatically.
        val pacer = pacer()
        val url = "$HOST/stream/tv/retry.json"
        assertTrue(pacer.tryRetry(url))
        assertFalse(pacer.tryRetry(url))
        val play = handle(AddonRequestPriority.PLAY)
        repeat(20) { i -> launch { pacer.withPermit("$HOST/stream/tv/s$i.json", play) { } } }
        advanceTimeBy(100_000)
        runCurrent()
        // 20 requests in the window: 2 retries, one of them already spent.
        assertTrue(pacer.tryRetry(url))
        assertFalse(pacer.tryRetry(url))
        advanceTimeBy(121_000)
        assertTrue(pacer.tryRetry(url))
        assertTrue("another host has its own budget", pacer.tryRetry("https://other.example.invalid/stream/tv/x.json"))
    }

    @Test
    fun `the key is scheme host and port, and two add-ons on one host share it`() {
        assertEquals("https://a.example.invalid:443", AddonHostPacer.keyOf("https://A.example.invalid/x/manifest.json"))
        assertEquals("http://a.example.invalid:8080", AddonHostPacer.keyOf("http://a.example.invalid:8080/y/stream/tv/1.json"))
        assertEquals(AddonHostPacer.keyOf("https://a.example.invalid/one"), AddonHostPacer.keyOf("https://a.example.invalid/two"))
        assertNull(AddonHostPacer.keyOf("not a url"))
    }

    @Test
    fun `switched off it sends everything at once`() = runTest {
        val pacer = pacer().also { it.enabled = false }
        val play = handle(AddonRequestPriority.BACKGROUND)
        repeat(20) { pacer.withPermit("$HOST/stream/tv/$it.json", play) { } }
        assertEquals(0L, currentTime)
    }

    /** A paced PLAY request to [url] that the host accepts. */
    private suspend fun accepted(pacer: AddonHostPacer, url: String) {
        pacer.withPermit(url, handle(AddonRequestPriority.PLAY)) { pacer.onResponse(url, 200, null, fromCache = false) }
    }

    /** Three refusal episodes, each ended by an accepted request: the host's bucket is down to 1 (rate 1.25/min). */
    private suspend fun TestScope.downToCapacityOne(pacer: AddonHostPacer) {
        repeat(3) { episode ->
            pacer.onResponse("$HOST/stream/tv/r$episode.json", 429, "1", fromCache = false)
            advanceTimeBy(2_000)
            accepted(pacer, "$HOST/stream/tv/o$episode.json")
        }
        assertEquals(1, pacer.stats().single().capacity)
    }

    private companion object {
        const val HOST = "https://addon.example.invalid"
    }
}
