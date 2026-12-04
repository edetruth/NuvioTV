package com.nuvio.tv.core.sportslive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #109: catalog fan-out per add-on, and the drop-oldest queue for background probes. */
class SportsLiveAddonBudgetTest {
    private val budget = SportsLiveAddonBudget()
    private val a = "https://a.example.invalid/manifest.json"
    private val b = "https://b.example.invalid/manifest.json"

    @Test
    fun `catalog load max 4 per add-on and another add-on is not blocked`() = runTest {
        var inFlight = 0
        var peak = 0
        val gate = CompletableDeferred<Unit>()
        val jobs = List(10) {
            async { budget.catalogSlot(a) { inFlight++; peak = maxOf(peak, inFlight); gate.await(); inFlight-- } }
        }
        delay(10)
        assertEquals(SportsLiveAddonBudget.CATALOG_FAN_OUT, inFlight)
        assertEquals("other", budget.catalogSlot(b) { "other" })
        gate.complete(Unit)
        jobs.forEach { it.await() }
        assertEquals(4, peak)
    }

    @Test
    fun `the slot is released on cancel and on failure`() = runTest {
        val held = List(4) { launch { budget.catalogSlot(a) { delay(1_000_000) } } }
        delay(10)
        held.forEach { it.cancel() }
        held.forEach { it.join() }
        repeat(4) { assertEquals(it, budget.catalogSlot(a) { it }) }
        repeat(8) { runCatching { budget.catalogSlot(a) { error("boom") } } }
        assertEquals(9, budget.catalogSlot(a) { 9 })
    }

    @Test
    fun `the same add-on under another spelling of its url shares its slots`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var started = 0
        val jobs = List(6) { async { budget.catalogSlot(if (it % 2 == 0) a else "$a/") { started++; gate.await() } } }
        delay(10)
        assertEquals(4, started)
        gate.complete(Unit)
        jobs.forEach { it.await() }
    }

    @Test
    fun `probe queue drops oldest beyond 6 and a dropped probe is not run`() = runTest {
        val gate = SportsLiveDropOldestGate(concurrency = 3, bound = 6)
        val hold = CompletableDeferred<Unit>()
        val ran = mutableListOf<Int>()
        val jobs = (1..12).map { n -> async { gate.run { ran += n; hold.await(); n } } }
        delay(10)
        // 1-3 run, 4-12 queued: 4, 5, 6 were dropped, 7-12 wait.
        assertEquals(listOf(1, 2, 3), ran)
        hold.complete(Unit)
        val results = jobs.map { it.await() }
        assertEquals(listOf(1, 2, 3, null, null, null, 7, 8, 9, 10, 11, 12), results)
        assertEquals(listOf(1, 2, 3, 7, 8, 9, 10, 11, 12), ran)
    }

    @Test
    fun `a cancelled waiter or runner frees its place`() = runTest {
        val gate = SportsLiveDropOldestGate(concurrency = 1, bound = 6)
        val runner = launch { gate.run { delay(1_000_000) } }
        delay(10)
        val waiter = launch { gate.run { delay(1_000_000) } }
        delay(10)
        waiter.cancel()
        waiter.join()
        runner.cancel()
        runner.join()
        assertEquals(1, gate.run { 1 })
        assertNull(gate.run { null })
    }
}
