package com.nuvio.tv.core.network

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/** #109: zapping steadily is up to 100 lookups a minute; the add-on still sees only what its bucket allows. */
class AddonPacerZapStormTest {
    private fun TestScope.pacer() = AddonHostPacer(nowMs = { testScheduler.currentTime })

    @Test
    fun `zap storm stays within budget`() = runTest {
        val pacer = pacer()
        val sentAt = mutableListOf<Long>()
        repeat(100) { i ->
            launch {
                val play = AddonPriorityHandle.play()
                pacer.withPermit("https://addon.example.invalid/stream/tv/$i.json", play) { sentAt += currentTime }
            }
        }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        // One minute: the bucket (4) plus one refill per 6 s (10/min) is the most one add-on can have been sent.
        assertTrue("sent ${sentAt.size}", sentAt.size <= 4 + 10 + 1)
        advanceTimeBy(20 * 60_000)
    }

    @Test
    fun `each add-on has its own budget in a storm`() = runTest {
        val pacer = pacer()
        val sent = HashMap<String, Int>()
        listOf("a", "b", "c").forEach { host ->
            repeat(30) { i ->
                launch {
                    pacer.withPermit("https://$host.example.invalid/stream/tv/$i.json", AddonPriorityHandle.play()) { sent[host] = (sent[host] ?: 0) + 1 }
                }
            }
        }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue("sent $sent", sent.values.all { it in 10..15 })
        advanceTimeBy(20 * 60_000)
    }
}
