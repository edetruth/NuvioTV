package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.network.AddonHostPacer
import com.nuvio.tv.core.network.AddonPriorityElement
import com.nuvio.tv.core.network.AddonRequestPriority
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps link checks polite to stream hosts (#109, #733). Separate from the add-on pacer ([AddonHostPacer]): a stream
 * host is not an add-on, and its limits are its own. Two lanes:
 * - A start the user waits on (the coroutine carries an [AddonPriorityElement] at [AddonRequestPriority.PLAY]: OK, a
 *   zap, a prefetch OK joined) is sent at once: it never waits for a host's turn nor for its cool-down, so a start
 *   race never loses time behind background checks. Its answer still counts ([noteResponse]).
 * - Everything else (link checks, ready checks, prefetches, no priority at all) is background: one request in flight
 *   per host, starts included, so a check gives way; the others wait their turn (cancellable; a waiter raised to PLAY
 *   while it waits goes within [RAISE_POLL_MS]). A refusal (HTTP 429) starts a cool-down of its Retry-After, at most
 *   [MAX_COOLDOWN_MS] ([DEFAULT_COOLDOWN_MS] when it gave none); meanwhile nothing background is sent to that host:
 *   [withHost] answers null, which every caller reads as "no verdict" (never dead, never "Offline"), and a caller
 *   never retries in a loop.
 * - The link that is playing is never checked through here: only the checkers (prober, manifest fetcher) call it.
 *
 * A host is keyed by scheme, host and port, held in memory only and never logged. Cool-downs run on [nowMs], a
 * monotonic clock; [wallMs] only reads a Retry-After given as an HTTP date.
 */
class SportsLiveHostLimiter(
    private val wallMs: () -> Long = { System.currentTimeMillis() },
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    companion object {
        const val MAX_COOLDOWN_MS = 120_000L
        const val DEFAULT_COOLDOWN_MS = 30_000L

        /** How soon a waiting check notices that its lookup became a start the user waits on. */
        const val RAISE_POLL_MS = 200L

        /** The process-wide one the checkers use. */
        val shared = SportsLiveHostLimiter()
    }

    private class Host {
        var inFlight = 0
        @Volatile var coolUntil = 0L
        val freed = MutableStateFlow(0L)
    }

    private val hosts = HashMap<String, Host>()

    /** [url]'s host; null when [url] names none (nothing to protect, nothing kept). */
    private fun host(url: String): Host? {
        val key = AddonHostPacer.keyOf(url) ?: return null
        return synchronized(hosts) { hosts.getOrPut(key) { Host() } }
    }

    private suspend fun isStart(): Boolean =
        currentCoroutineContext()[AddonPriorityElement]?.request?.priority == AddonRequestPriority.PLAY

    /**
     * Runs [block] (one request to [url]): a start at once; background work when the host has no other request in
     * flight. Null, without running it, when background work finds the host cooling down (also when the cool-down
     * began while it waited its turn).
     */
    suspend fun <T> withHost(url: String, block: suspend () -> T): T? {
        val host = host(url) ?: return block()
        if (isStart()) return run(host, block)
        while (true) {
            if (nowMs() < host.coolUntil) return null
            val seen = host.freed.value
            val taken = synchronized(host) { (host.inFlight == 0).also { if (it) host.inFlight++ } }
            if (taken) break
            if (isStart()) return run(host, block)
            withTimeoutOrNull(RAISE_POLL_MS) { host.freed.first { it != seen } }
        }
        return release(host) { if (nowMs() < host.coolUntil) null else block() }
    }

    private suspend fun <T> run(host: Host, block: suspend () -> T): T {
        synchronized(host) { host.inFlight++ }
        return release(host, block)
    }

    /** Runs [block] holding one in-flight place already counted on [host], and frees it however [block] ends. */
    private suspend fun <T> release(host: Host, block: suspend () -> T): T = try {
        block()
    } finally {
        synchronized(host) { host.inFlight-- }
        host.freed.update { it + 1 }
    }

    /** What [url]'s host answered: a 429 starts the cool-down; anything else changes nothing. */
    fun noteResponse(url: String, code: Int, retryAfter: String?) {
        if (code != 429) return
        val host = host(url) ?: return
        val wait = min(MAX_COOLDOWN_MS, AddonHostPacer.parseRetryAfterMs(retryAfter, wallMs()) ?: DEFAULT_COOLDOWN_MS)
        val now = nowMs()
        synchronized(host) { host.coolUntil = max(host.coolUntil, now + wait) }
    }

    /** Whether [url]'s host is cooling down now. */
    fun isCooling(url: String): Boolean = host(url)?.let { nowMs() < it.coolUntil } == true
}
