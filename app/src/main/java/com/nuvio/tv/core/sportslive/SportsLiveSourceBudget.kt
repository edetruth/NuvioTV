package com.nuvio.tv.core.sportslive

/**
 * How long a Live now load waits for one addon's catalog (#657). An addon is given [FULL_MS], unless it timed out in
 * [STRIKES] loads in a row (each within [SHORT_FOR_MS] of the one before): then [SHORT_MS], for [SHORT_FOR_MS] from the
 * timeout that began it, so one slow addon stops holding the full list. Past that time it gets one full try again. A load where
 * every catalog of it answered in time gives it its full wait back at once; a timeout under the short wait does not
 * extend it (#687): after [SHORT_FOR_MS] it gets one full try, and only a timeout of that try starts the short wait again.
 *
 * Why these numbers (TV QA #655, onn, 19 addons, 48 catalogs): every other addon answered within 5.6 s (most under 2 s);
 * the slow one took 4.5 s median when it answered, and hit the 15 s limit in 17 of 60 fetches. 6 s keeps every normal
 * answer and the slow addon's usual one, and caps what its bad spells cost.
 *
 * An addon is keyed by its transport base url ([SportsLiveSourceCooldown.keyOf]), held in memory only, never logged.
 * No timer runs: the clock ([nowMs]) is read when a load asks.
 */
class SportsLiveSourceBudget(internal val nowMs: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        /** A catalog's usual wait (the per-catalog timeout before #657). */
        const val FULL_MS = 15_000L

        /**
         * #1172: the wait on a refresh for an addon whose last items are kept to show meanwhile; a cold load has nothing to
         * show instead, so it keeps [FULL_MS].
         */
        const val REFRESH_MS = 8_000L

        /** The wait of an addon that keeps timing out. */
        const val SHORT_MS = 6_000L

        /** Loads in a row with a timeout that make "keeps timing out". */
        const val STRIKES = 2

        /** How long the short wait lasts from the last timeout; also how close two timeouts must be to be in a row. */
        const val SHORT_FOR_MS = 10 * 60_000L
    }

    private class Entry(val strikes: Int, val lastTimeoutAtMs: Long, val shortUntilMs: Long)

    private val entries = HashMap<String, Entry>()

    /** The wait for each catalog of the addon at [baseUrl] now; [refresh]: its last items are kept meanwhile (#1172). */
    fun budgetMs(baseUrl: String, refresh: Boolean = false): Long {
        val full = if (refresh) REFRESH_MS else FULL_MS
        if (baseUrl.isBlank()) return full
        val shortUntil = synchronized(this) { entries[SportsLiveSourceCooldown.keyOf(baseUrl)]?.shortUntilMs ?: 0L }
        return if (shortUntil > nowMs()) SHORT_MS else full
    }

    /**
     * One finished load's answer from the addon at [baseUrl]: whether any of its catalogs [timedOut], and the wait
     * [waitedMs] the load was given (from [budgetMs] when it started). A timeout of a load that ran under the short
     * wait is ignored even if it finishes after the short wait ended, so it cannot skip the full try (#687).
     */
    fun noteLoad(baseUrl: String, timedOut: Boolean, waitedMs: Long = FULL_MS) {
        if (baseUrl.isBlank()) return
        val key = SportsLiveSourceCooldown.keyOf(baseUrl)
        val now = nowMs()
        synchronized(this) {
            if (!timedOut) {
                entries.remove(key)
                return
            }
            if (waitedMs < REFRESH_MS) return
            val current = entries[key]
            // Under the short wait a timeout changes nothing: the short wait ends [SHORT_FOR_MS] after it began, then
            // one full try runs whatever happened meanwhile (#687).
            if (current != null && current.shortUntilMs > now) return
            // A full try right after a short wait that times out starts the short wait again.
            val wasShort = current != null && current.shortUntilMs > 0L && now - current.shortUntilMs <= SHORT_FOR_MS
            val before = current?.takeIf { now - it.lastTimeoutAtMs <= SHORT_FOR_MS }
            val strikes = (before?.strikes ?: 0) + 1
            val shortUntil = if (wasShort || strikes >= STRIKES) now + SHORT_FOR_MS else 0L
            entries[key] = Entry(strikes, now, shortUntil)
        }
    }
}
