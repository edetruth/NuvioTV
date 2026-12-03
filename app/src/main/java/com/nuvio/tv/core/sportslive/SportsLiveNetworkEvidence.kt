package com.nuvio.tv.core.sportslive

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.util.concurrent.ConcurrentHashMap

/**
 * Is the network demonstrably up (#755)? A DNS failure only says "this host does not exist" when the device can resolve
 * other hosts: offline, or with DNS down, every host fails to resolve and that must never read as a dead link
 * ([SportsLiveLinkVerdict.answer]). Online means the device has a validated connection AND at least one host other than
 * the failing one answered (any HTTP answer, e.g. the ESPN feed) within [RECENT_MS]. Anything less: no verdict.
 * In memory only; only host names are held, never urls.
 */
object SportsLiveNetworkEvidence {
    const val RECENT_MS = 5 * 60_000L

    /** Not installed (no context yet) means not validated: UNKNOWN is the safe side. */
    @Volatile
    internal var validated: () -> Boolean = { false }

    @Volatile
    internal var nowMs: () -> Long = System::currentTimeMillis

    private val resolved = ConcurrentHashMap<String, Long>()

    /** Reads the device's validated state from [context]'s connectivity service. Called once at app start. */
    fun install(context: Context) {
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        validated = {
            runCatching {
                val caps = manager.getNetworkCapabilities(manager.activeNetwork)
                caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.getOrDefault(false)
        }
    }

    /** [host] answered (any HTTP status): its name resolved just now. */
    fun recordResolved(host: String?) {
        if (host.isNullOrBlank()) return
        val now = nowMs()
        resolved[host.lowercase()] = now
        if (resolved.size > 64) resolved.entries.removeIf { now - it.value > RECENT_MS }
    }

    /** True when a DNS failure for [host] (null: unknown) means the host does not exist rather than "we are offline". */
    fun dnsFailureMeansDead(host: String?): Boolean {
        if (!validated()) return false
        val now = nowMs()
        val self = host?.lowercase()
        return resolved.any { (h, at) -> h != self && now - at in 0..RECENT_MS }
    }

    internal fun resetForTest(validated: () -> Boolean = { false }, nowMs: () -> Long = System::currentTimeMillis) {
        resolved.clear()
        this.validated = validated
        this.nowMs = nowMs
    }
}
