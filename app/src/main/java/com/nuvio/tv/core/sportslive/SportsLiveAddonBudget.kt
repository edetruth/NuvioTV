package com.nuvio.tv.core.sportslive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The concurrency side of the add-on budget (#109). Pacing itself (tokens per host, priorities, cool-downs) is
 * [com.nuvio.tv.core.network.AddonHostPacer]'s (#754); this holds what it does not: how many catalog loads one add-on
 * gets at once. An add-on is keyed by its base url ([SportsLiveSourceCooldown.keyOf]), in memory only, never logged.
 */
class SportsLiveAddonBudget {
    companion object {
        /** Catalog loads in flight per add-on (#109 item 3). */
        const val CATALOG_FAN_OUT = 4

        val shared = SportsLiveAddonBudget()
    }

    private val slots = HashMap<String, Semaphore>()

    /**
     * Runs [block] (one catalog load of the add-on at [baseUrl]) once fewer than [CATALOG_FAN_OUT] of that add-on's are
     * running. Another add-on's loads never wait for it. Cancelling, or [block] ending any way, frees the slot.
     */
    suspend fun <T> catalogSlot(baseUrl: String, block: suspend () -> T): T {
        val semaphore = synchronized(slots) { slots.getOrPut(SportsLiveSourceCooldown.keyOf(baseUrl)) { Semaphore(CATALOG_FAN_OUT) } }
        return semaphore.withPermit { block() }
    }
}

/**
 * A queue for background work (#109 item 4): [concurrency] run, at most [bound] wait, and a newer arrival drops the
 * oldest waiter, so scrolling past 50 cards never queues 50 searches. A dropped job is not run ([run] answers null).
 */
class SportsLiveDropOldestGate(private val concurrency: Int, private val bound: Int) {
    private val lock = Any()
    private var running = 0
    private val queue = ArrayDeque<CompletableDeferred<Boolean>>()

    /** Runs [block] when a slot is free; null when this job was dropped from the queue before it got one. */
    suspend fun <T> run(block: suspend () -> T): T? {
        val waiter = CompletableDeferred<Boolean>()
        val immediate = synchronized(lock) {
            if (running < concurrency) {
                running++
                true
            } else {
                queue.addLast(waiter)
                if (queue.size > bound) queue.removeFirst().complete(false)
                false
            }
        }
        if (!immediate) {
            val granted = try {
                waiter.await()
            } catch (e: CancellationException) {
                // Still queued: leave. Already handed a slot (completed under the lock): give it back.
                val handedOver = synchronized(lock) { !queue.remove(waiter) && waiter.isCompleted && waiter.getCompleted() }
                if (handedOver) release()
                throw e
            }
            if (!granted) return null
        }
        try {
            return block()
        } finally {
            release()
        }
    }

    private fun release() {
        synchronized(lock) {
            val next = queue.removeFirstOrNull()
            if (next == null) running-- else next.complete(true) // the slot passes on
        }
    }
}
