package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.network.AddonHostPacer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps link checks polite to stream hosts (#109, #733). Separate from the add-on pacer ([AddonHostPacer]): a stream
 * host is not an add-on, and its limits are its own.
 * - One request in flight per host ([withHost]); the others wait their turn (cancellable, the waiting counts against
 *   the caller's own time limit).
 * - A refusal (HTTP 429, noted with [noteResponse]) starts a cool-down of its Retry-After, at most [MAX_COOLDOWN_MS]
 *   ([DEFAULT_COOLDOWN_MS] when it gave none). Nothing is sent to that host meanwhile: [withHost] answers null, which
 *   every caller reads as "no verdict" (never dead, never "Offline"), and a caller never retries in a loop.
 * - The link that is playing is never checked through here: only the checkers (prober, manifest fetcher) call it.
 *
 * A host is keyed by scheme, host and port, held in memory only and never logged.
 */
class SportsLiveHostLimiter(private val nowMs: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        const val MAX_COOLDOWN_MS = 120_000L
        const val DEFAULT_COOLDOWN_MS = 30_000L

        /** The process-wide one the checkers use. */
        val shared = SportsLiveHostLimiter()
    }

    private class Host {
        val turn = Mutex()
        @Volatile var coolUntil = 0L
    }

    private val hosts = HashMap<String, Host>()

    private fun host(url: String): Host = synchronized(hosts) {
        hosts.getOrPut(AddonHostPacer.keyOf(url) ?: url) { Host() }
    }

    /**
     * Runs [block] (one request to [url]) when the host has no other request in flight; null, without running it, when
     * the host is cooling down (also when the cool-down began while this call waited its turn).
     */
    suspend fun <T> withHost(url: String, block: suspend () -> T): T? {
        val host = host(url)
        if (nowMs() < host.coolUntil) return null
        return host.turn.withLock {
            if (nowMs() < host.coolUntil) null else block()
        }
    }

    /** What [url]'s host answered: a 429 starts the cool-down; anything else changes nothing. */
    fun noteResponse(url: String, code: Int, retryAfter: String?) {
        if (code != 429) return
        val host = host(url)
        val now = nowMs()
        val wait = min(MAX_COOLDOWN_MS, AddonHostPacer.parseRetryAfterMs(retryAfter, now) ?: DEFAULT_COOLDOWN_MS)
        host.coolUntil = max(host.coolUntil, now + wait)
    }

    /** Whether [url]'s host is cooling down now. */
    fun isCooling(url: String): Boolean = nowMs() < host(url).coolUntil
}
