package com.nuvio.tv.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Paces add-on requests per host (#754), so we never make an add-on refuse us: a token bucket per host (scheme, host
 * and port; held in memory only and never logged), served by [AddonRequestPriority] and then oldest first.
 *
 * - One token per HTTP request ([withPermit]). PLAY may spend the whole bucket; FOCUS leaves [Config.playReserve]
 *   tokens for PLAY; NEAR and BACKGROUND go only from a full bucket (the host's current capacity), so background
 *   work runs one by one at the refill pace and never bursts. Nothing below PLAY takes the last token (#782),
 *   except essential checks; at capacity 1 one background probe per [Config.recoveryProbeMs] still goes so the
 *   host's bucket can grow back.
 * - Starts conservative ([Config]: 4 at once, then one per 6 s) and learns each host: a refusal (HTTP 429, a 503
 *   with Retry-After, or an add-on's rate-limit notice) halves the refill rate once per refusal episode (floor
 *   1/min) and lowers the capacity by one; accepted requests raise them step by step ([Config.stepUpAfter]).
 *   Quiet time raises nothing.
 * - A host cools down for the whole Retry-After (or a jittered backoff): nothing is sent to it meanwhile; a request
 *   that would wait longer than [Config.inSearchWaitMs] is not sent ([Outcome.NotSent], unknown, never empty).
 * - For [Config.pauseAfterRefusalMs] after a refusal (or while far more is sent than accepted), only PLAY and the
 *   essential checks are sent to that host: prefetch gives way first.
 * - A request whose search has no caller left, or that falls out of the bounded BACKGROUND queue, is not sent
 *   ([Reason.DEFERRED]), so a search always finishes on time.
 *
 * Off ([enabled] false) it sends everything at once: the process-wide [shared] pacer is switched on by the
 * application, so unit tests of other code are never paced.
 */
class AddonHostPacer(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val random: () -> Double = { Math.random() },
    val config: Config = Config(),
    private val log: (() -> String) -> Unit = {}
) {
    data class Config(
        val capacity: Int = 4,
        val refillPerMin: Double = 10.0,
        val floorPerMin: Double = 1.0,
        val ceilingPerMin: Double = 20.0,
        val maxCapacity: Int = 5,
        val playReserve: Int = 2,
        val playSpacingMs: Long = 150L,
        val otherSpacingMs: Long = 250L,
        val nearWaitLimitMs: Long = 20_000L,
        val essentialWaitLimitMs: Long = 30_000L,
        val pauseAfterRefusalMs: Long = 5 * 60_000L,
        val selfLimitWindowMs: Long = 2 * 60_000L,
        val backgroundQueueBound: Int = 6,
        val stepUpAfter: Int = 10,
        val capacityUpAfter: Int = 20,
        val inSearchWaitMs: Long = 3_000L,
        /** Automatic retries to a host stay within this share of its requests over [selfLimitWindowMs] (A2). */
        val retryBudgetShare: Double = 0.1,
        val backoffBaseMs: Long = 1_000L,
        val backoffCapMs: Long = 20_000L,
        val backoffMinMs: Long = 1_000L,
        val pollMs: Long = 500L,
        /** At capacity 1 one request below PLAY may take the only token this often, so accepted answers can regrow the host (#782 F2). */
        val recoveryProbeMs: Long = 2 * 60_000L
    )

    sealed interface Outcome<out T> {
        /** Sent after [waitedMs] in the queue; [value] is the request's answer. */
        data class Sent<T>(val value: T, val waitedMs: Long) : Outcome<T>

        /** Not sent: the host is cooling down until [untilMs] ([Reason.RATE_LIMITED]) or it was [Reason.DEFERRED]. */
        data class NotSent(val reason: Reason, val untilMs: Long? = null) : Outcome<Nothing>
    }

    enum class Reason { RATE_LIMITED, DEFERRED }

    /** One host's counts for the report and the nightly (#754); [label] is an add-on name, never the host. */
    data class HostStats(
        val label: String,
        val sent: Int,
        val refused: Int,
        val cacheHits: Int,
        val notSentCooling: Int,
        val deferred: Int,
        val byKind: Map<String, Int>,
        val playWaitP50Ms: Long?,
        val playWaitP95Ms: Long?,
        val refillPerMin: Double,
        val capacity: Int
    )

    @Volatile
    var enabled: Boolean = true

    private class Waiter(val handle: AddonPriorityHandle, val enqueuedAt: Long, val seq: Long) {
        var dropped = false
    }

    private inner class Host(var label: String?) {
        var capacity = config.capacity
        var ratePerMin = config.refillPerMin
        var tokens = config.capacity.toDouble()
        var lastRefill = nowMs()
        var lastStart = Long.MIN_VALUE / 2
        var lastPlayStart = Long.MIN_VALUE / 2
        var lastRecoveryProbe = Long.MIN_VALUE / 2
        var coolUntil = 0L
        var episode = false
        var refusalsInEpisode = 0
        var okStreak = 0
        var capStreak = 0
        var lastRefusal = Long.MIN_VALUE / 2
        val sendTimes = ArrayDeque<Long>()
        val acceptTimes = ArrayDeque<Long>()
        val refusalTimes = ArrayDeque<Long>()
        val retryTimes = ArrayDeque<Long>()
        val waiters = ArrayList<Waiter>()
        val outstanding = ArrayList<String>()
        var sent = 0
        var refused = 0
        var cacheHits = 0
        var notSentCooling = 0
        var deferred = 0
        val byKind = HashMap<String, Int>()
        val playWaits = ArrayDeque<Long>()
    }

    private sealed interface Decision {
        data object Take : Decision
        data class Wait(val ms: Long) : Decision
        data class Stop(val reason: Reason, val untilMs: Long?) : Decision
    }

    private val hosts = HashMap<String, Host>()
    private val signal = MutableStateFlow(0L)
    private var seq = 0L

    /** Names the add-on behind [url]'s host, for the counts and log lines (never the host itself). */
    fun label(url: String, name: String) {
        val key = keyOf(url) ?: return
        synchronized(this) { host(key).label = name }
    }

    /**
     * Runs [block] (one HTTP request to [url]) when the pacer lets it go, at the priority of [handle]; or does not
     * run it ([Outcome.NotSent]). A cancelled wait leaves the queue and spends no token.
     */
    suspend fun <T> withPermit(url: String, handle: AddonPriorityHandle, block: suspend () -> T): Outcome<T> {
        if (!enabled) return Outcome.Sent(block(), 0L)
        val key = keyOf(url) ?: return Outcome.Sent(block(), 0L)
        val waiter = enqueue(key, handle)
        var taken = false
        try {
            while (true) {
                val seen = signal.value
                when (val decision = decide(key, waiter, url)) {
                    Decision.Take -> {
                        taken = true
                        poke() // the next waiter's spacing starts now
                        break
                    }
                    is Decision.Wait -> withTimeoutOrNull(decision.ms) { signal.first { it != seen } }
                    is Decision.Stop -> return Outcome.NotSent(decision.reason, decision.untilMs)
                }
            }
        } finally {
            if (!taken) {
                synchronized(this) { hosts[key]?.waiters?.remove(waiter) }
                poke()
            }
        }
        val waited = nowMs() - waiter.enqueuedAt
        return try {
            Outcome.Sent(block(), waited)
        } finally {
            synchronized(this) { hosts[key]?.outstanding?.remove(url) }
        }
    }

    /**
     * What a response to [url] says (#754; the observing interceptor calls it): a cached answer refunds its token; a
     * 429 (or a 503 with Retry-After) starts a cool-down and, once per episode, slows the host; an accepted request
     * counts towards speeding it up again. [kind] is the request's resource kind, for the counts.
     */
    fun onResponse(url: String, code: Int, retryAfter: String?, fromCache: Boolean, kind: String = "other") {
        if (!enabled) return
        val key = keyOf(url) ?: return
        val now = nowMs()
        synchronized(this) {
            val host = host(key)
            host.byKind[kind] = (host.byKind[kind] ?: 0) + 1
            if (fromCache) {
                host.cacheHits++
                if (host.outstanding.remove(url)) host.tokens = min(host.capacity.toDouble(), host.tokens + 1)
            } else if (code == 429 || (code == 503 && !retryAfter.isNullOrBlank())) {
                host.refused++
                noteRefusal(host, now, parseRetryAfterMs(retryAfter, now))
            } else if (code in 200..499 && url in host.outstanding) {
                // #754 S2: only a request the pacer sent is evidence; catalogs and meta pages never raise the rate.
                noteAccepted(host, now)
            }
        }
        poke()
    }

    /**
     * The request to [url] was refused (HTTP 429) and the interceptor did not see it (no Retry-After known): the same
     * as [onResponse] with a 429, unless a refusal of that host was noted in the last 2 s.
     */
    fun noteRefusedUnlessSeen(url: String) {
        if (!enabled) return
        val key = keyOf(url) ?: return
        val now = nowMs()
        synchronized(this) {
            val host = host(key)
            if (now - host.lastRefusal < 2_000L) return
            host.refused++
            noteRefusal(host, now, null)
        }
        poke()
    }

    /** An add-on behind [url] said, in its answer, that it is rate-limited for [minutes]: a refusal of [minutes]. */
    fun coolDown(url: String, minutes: Int) {
        if (!enabled || minutes <= 0) return
        val key = keyOf(url) ?: return
        val now = nowMs()
        synchronized(this) { noteRefusal(host(key), now, minutes * 60_000L) }
        poke()
    }

    /**
     * Whether one more automatic retry may go to [url]'s host (#754 A2, 3.4; Google SRE's retry budget): retries stay
     * within [Config.retryBudgetShare] of the requests sent there over the last 2 min, at least one. Counts the retry
     * when it may go. Beyond the budget nothing is retried automatically; the next real ask still goes.
     */
    fun tryRetry(url: String): Boolean {
        if (!enabled) return true
        val key = keyOf(url) ?: return true
        val now = nowMs()
        return synchronized(this) {
            val host = host(key)
            while (host.sendTimes.isNotEmpty() && now - host.sendTimes.first() > config.selfLimitWindowMs) host.sendTimes.removeFirst()
            while (host.retryTimes.isNotEmpty() && now - host.retryTimes.first() > config.selfLimitWindowMs) host.retryTimes.removeFirst()
            val budget = max(1, (host.sendTimes.size * config.retryBudgetShare).toInt())
            (host.retryTimes.size < budget).also { allowed ->
                if (allowed) host.retryTimes.addLast(now)
                else log { "pace retryBudget spent source=${host.label ?: "addon"}" }
            }
        }
    }

    /** The jittered wait before the one retry of a server error without Retry-After: 1-2 s (#754 A2, 3.4). */
    fun serverErrorBackoffMs(): Long = 1_000L + (random() * 1_000L).toLong()

    /** When [url]'s host may be asked again, or null when it is not cooling down. */
    fun coolingUntil(url: String): Long? {
        if (!enabled) return null
        val key = keyOf(url) ?: return null
        return synchronized(this) { hosts[key]?.coolUntil?.takeIf { it > nowMs() } }
    }

    /** How long [url]'s host still cools down, in ms; 0 when it does not. */
    fun coolingLeftMs(url: String): Long = coolingUntil(url)?.let { max(0L, it - nowMs()) } ?: 0L

    /** Every host's counts, by add-on label. */
    fun stats(): List<HostStats> = synchronized(this) {
        hosts.values.map { host ->
            val waits = host.playWaits.sorted()
            HostStats(
                label = host.label ?: "addon",
                sent = host.sent,
                refused = host.refused,
                cacheHits = host.cacheHits,
                notSentCooling = host.notSentCooling,
                deferred = host.deferred,
                byKind = HashMap(host.byKind),
                playWaitP50Ms = waits.getOrNull(waits.size / 2),
                playWaitP95Ms = waits.getOrNull(((waits.size - 1) * 95) / 100),
                refillPerMin = host.ratePerMin,
                capacity = host.capacity
            )
        }
    }

    internal fun clear() {
        synchronized(this) { hosts.clear() }
        poke()
    }

    private fun enqueue(key: String, handle: AddonPriorityHandle): Waiter {
        val now = nowMs()
        val waiter = synchronized(this) {
            val host = host(key)
            val waiter = Waiter(handle, now, seq++)
            host.waiters += waiter
            // #109: scrolling past many cards never queues many background searches: the oldest are dropped.
            val background = host.waiters.filter { !it.dropped && it.handle.current == AddonRequestPriority.BACKGROUND && !it.handle.essential }
            if (background.size > config.backgroundQueueBound) {
                background.take(background.size - config.backgroundQueueBound).forEach { it.dropped = true }
            }
            waiter
        }
        poke()
        return waiter
    }

    private fun decide(key: String, waiter: Waiter, url: String): Decision = synchronized(this) {
        val host = host(key)
        val now = nowMs()
        refill(host, now)
        fun stop(reason: Reason, until: Long? = null): Decision {
            host.waiters.remove(waiter)
            if (reason == Reason.DEFERRED) host.deferred++ else host.notSentCooling++
            log { "pace notSent=${reason.name.lowercase()} source=${host.label ?: "addon"}" }
            return Decision.Stop(reason, until)
        }
        if (waiter.dropped || !waiter.handle.hasCallers) return stop(Reason.DEFERRED)
        if (now < host.coolUntil) {
            val left = host.coolUntil - now
            return if (left <= config.inSearchWaitMs) Decision.Wait(left) else stop(Reason.RATE_LIMITED, host.coolUntil)
        }
        val priority = effectivePriority(waiter, now)
        if (priority != AddonRequestPriority.PLAY && !waiter.handle.essential && paused(host, now)) return stop(Reason.DEFERRED)
        var need = threshold(priority, host, waiter.handle.essential)
        // #782: at capacity 1 work below PLAY can never leave PLAY a token: not sent (unknown), instead of waiting forever.
        // F2: except one probe per recoveryProbeMs, from a full bucket, so a host stuck at 1 can regrow.
        var recovery = false
        if (need > host.capacity) {
            if (host.capacity == 1 && host.tokens >= 1.0 && now - host.lastRecoveryProbe >= config.recoveryProbeMs) {
                need = 1.0
                recovery = true
            } else return stop(Reason.DEFERRED)
        }
        val better = host.waiters.any { other ->
            other !== waiter && !other.dropped && other.handle.hasCallers && rank(other, now) < rank(waiter, now)
        }
        if (better) return Decision.Wait(config.pollMs)
        // #109: PLAY is spaced from PLAY only, so a background send never delays a start; the rest from every send.
        val spaceLeft = if (priority == AddonRequestPriority.PLAY) host.lastPlayStart + config.playSpacingMs - now
        else host.lastStart + config.otherSpacingMs - now
        if (host.tokens >= need && spaceLeft <= 0) {
            host.tokens -= 1.0
            host.lastStart = now
            if (recovery) host.lastRecoveryProbe = now
            if (priority == AddonRequestPriority.PLAY) host.lastPlayStart = now
            host.waiters.remove(waiter)
            host.outstanding += url
            host.sent++
            host.sendTimes.addLast(now)
            val waited = now - waiter.enqueuedAt
            if (priority == AddonRequestPriority.PLAY) {
                host.playWaits.addLast(waited)
                while (host.playWaits.size > 200) host.playWaits.removeFirst()
            }
            log {
                "pace send prio=${priority.name.lowercase()} wait=$waited tokens=${"%.1f".format(Locale.US, host.tokens)} " +
                    "rate=${"%.1f".format(Locale.US, host.ratePerMin)} source=${host.label ?: "addon"}"
            }
            return Decision.Take
        }
        val perMs = host.ratePerMin / 60_000.0
        val tokenWait = if (host.tokens >= need) 0L else ceil((need - host.tokens) / perMs).toLong()
        Decision.Wait(max(1L, max(spaceLeft, tokenWait)).coerceAtMost(config.pollMs))
    }

    private fun rank(waiter: Waiter, now: Long): Long =
        effectivePriority(waiter, now).ordinal.toLong() * (Long.MAX_VALUE / 8) + waiter.seq

    private fun effectivePriority(waiter: Waiter, now: Long): AddonRequestPriority {
        val current = waiter.handle.current
        val waited = now - waiter.enqueuedAt
        return when {
            current.ordinal <= AddonRequestPriority.FOCUS.ordinal -> current
            waiter.handle.essential && waited >= config.essentialWaitLimitMs -> AddonRequestPriority.FOCUS
            current == AddonRequestPriority.NEAR && waited >= config.nearWaitLimitMs -> AddonRequestPriority.FOCUS
            else -> current
        }
    }

    /**
     * Tokens a request needs before it may take one. #782: work below PLAY never takes a host's last token, so a start
     * arriving next never waits a refill (12-60 s after refusals) behind work it outranks. Only an [essential] check
     * may (it matters at capacity 1 only): ended games must leave Live on time (#754 F4).
     */
    private fun threshold(priority: AddonRequestPriority, host: Host, essential: Boolean): Double {
        if (priority == AddonRequestPriority.PLAY) return 1.0
        val need = if (priority == AddonRequestPriority.FOCUS) min(1 + config.playReserve, host.capacity) else host.capacity
        return (if (essential) need else max(2, need)).toDouble()
    }

    private fun paused(host: Host, now: Long): Boolean {
        if (now - host.lastRefusal < config.pauseAfterRefusalMs) return true
        // Google SRE: answered requests more than twice the accepted ones over the window.
        while (host.sendTimes.isNotEmpty() && now - host.sendTimes.first() > config.selfLimitWindowMs) host.sendTimes.removeFirst()
        while (host.acceptTimes.isNotEmpty() && now - host.acceptTimes.first() > config.selfLimitWindowMs) host.acceptTimes.removeFirst()
        while (host.refusalTimes.isNotEmpty() && now - host.refusalTimes.first() > config.selfLimitWindowMs) host.refusalTimes.removeFirst()
        val answered = host.acceptTimes.size + host.refusalTimes.size
        return answered >= 4 && answered > 2 * host.acceptTimes.size
    }

    private fun refill(host: Host, now: Long) {
        val elapsed = now - host.lastRefill
        if (elapsed <= 0) return
        host.tokens = min(host.capacity.toDouble(), host.tokens + elapsed * host.ratePerMin / 60_000.0)
        host.lastRefill = now
    }

    private fun noteRefusal(host: Host, now: Long, waitMs: Long?) {
        refill(host, now)
        host.lastRefusal = now
        host.refusalTimes.addLast(now)
        host.refusalsInEpisode++
        val wait = waitMs ?: run {
            val ceilingMs = min(config.backoffCapMs.toDouble(), config.backoffBaseMs * 2.0.pow(host.refusalsInEpisode - 1))
            max(config.backoffMinMs, (random() * ceilingMs).toLong())
        }
        host.coolUntil = max(host.coolUntil, now + wait)
        if (!host.episode) {
            // One halving per refusal episode (F2): requests already in flight are refused together.
            host.episode = true
            host.ratePerMin = max(config.floorPerMin, host.ratePerMin / 2)
            host.capacity = max(1, host.capacity - 1)
            host.tokens = min(host.tokens, host.capacity.toDouble())
        }
        host.okStreak = 0
        host.capStreak = 0
        log {
            "addon429 wait=$wait rate=${"%.1f".format(Locale.US, host.ratePerMin)} cap=${host.capacity} " +
                "episodeRefusals=${host.refusalsInEpisode} source=${host.label ?: "addon"}"
        }
    }

    private fun noteAccepted(host: Host, now: Long) {
        host.acceptTimes.addLast(now)
        if (host.episode) {
            if (now < host.coolUntil) return
            host.episode = false
            host.refusalsInEpisode = 0
        }
        host.okStreak++
        if (host.okStreak >= config.stepUpAfter) {
            host.okStreak = 0
            host.ratePerMin = min(config.ceilingPerMin, max(host.ratePerMin + 1, host.ratePerMin * 1.25))
        }
        host.capStreak++
        if (host.capStreak >= config.capacityUpAfter) {
            host.capStreak = 0
            host.capacity = min(config.maxCapacity, host.capacity + 1)
        }
    }

    private fun host(key: String): Host = hosts.getOrPut(key) { Host(null) }

    private fun poke() = signal.update { it + 1 }

    companion object {
        /** The process-wide pacer; off until the application switches it on (unit tests of other code are not paced). */
        val shared = AddonHostPacer(log = { message -> com.nuvio.tv.core.sportslive.SportsLiveDebugTiming.log(message) })
            .also { it.enabled = false }

        /** [url]'s host key: scheme, host and port; null when it is not an absolute url. Never logged. */
        fun keyOf(url: String): String? = try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val port = if (uri.port >= 0) uri.port else if (scheme == "https") 443 else 80
            "$scheme://$host:$port"
        } catch (_: Exception) {
            null
        }

        /** Retry-After in ms from [now]: whole seconds, or an HTTP date; null when missing or unreadable. Never capped. */
        fun parseRetryAfterMs(value: String?, now: Long): Long? {
            val text = value?.trim().orEmpty()
            if (text.isEmpty()) return null
            text.toLongOrNull()?.let { return if (it < 0) null else it * 1_000L }
            return try {
                val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                format.parse(text)?.time?.let { max(0L, it - now) }
            } catch (_: Exception) {
                null
            }
        }
    }
}
