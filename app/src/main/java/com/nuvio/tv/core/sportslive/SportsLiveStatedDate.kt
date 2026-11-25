package com.nuvio.tv.core.sportslive

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * live.29 step 3: a title that states its own date ("Liverpool - Newcastle United (2026-01-31 19:00:00)", nightly
 * 2026-11-25) is a listing of that day: when that day is not now it never counts as live, whatever its catalog or
 * marker says. The zone of a stated clock is unknown, so "now" is generous: a stated clock read as UTC may be off by
 * [EARLIEST_ZONE_MS] one way and [LATEST_ZONE_MS] the other, plus [LONGEST_GAME_MS] of play; a stated day alone is
 * now when it is within a day of today (UTC).
 */
object SportsLiveStatedDate {

    // "2026-01-31", "2026-01-31 19:00", "2026-01-31T19:00:00": not part of a longer number.
    private val ISO = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?:[ T](\d{2}):(\d{2})(?::\d{2})?)?(?!\d)""")

    private const val HOUR_MS = 60 * 60_000L
    /** A stated clock east of UTC: the real start is up to this much earlier than the clock read as UTC (UTC+14). */
    private const val EARLIEST_ZONE_MS = 14 * HOUR_MS
    /** A stated clock west of UTC: the real start is up to this much later (UTC-12). */
    private const val LATEST_ZONE_MS = 12 * HOUR_MS
    /** The longest a game plays past its start (cricket and doubleheaders aside, the sport caps are shorter). */
    private const val LONGEST_GAME_MS = 6 * HOUR_MS

    // Bucketing reads a title's stated date on every pass (review #527 F7/F8): each title is read once.
    private val statedMemo = Memo(4_096) { title: String -> statedUncached(title) }

    /** The start [title] states, read as UTC: (epoch ms, whether a clock was given); null when it states no real date. */
    internal fun stated(title: String): Pair<Long, Boolean>? = statedMemo(title)

    private fun statedUncached(title: String): Pair<Long, Boolean>? {
        if ('-' !in title || title.none(Char::isDigit)) return null
        val match = ISO.find(title) ?: return null
        val (year, month, day, hour, minute) = match.destructured
        return runCatching {
            val date = LocalDate.of(year.toInt(), month.toInt(), day.toInt())
            if (hour.isEmpty()) {
                date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() to false
            } else {
                LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour.toInt(), minute.toInt())
                    .toInstant(ZoneOffset.UTC).toEpochMilli() to true
            }
        }.getOrNull()
    }

    /** Review #527 F7: [title] states a date that cannot be now at [nowMs] and lies before it (a past listing). */
    fun isPast(title: String, nowMs: Long): Boolean {
        val (at, _) = stated(title) ?: return false
        return at < nowMs && notNow(title, nowMs)
    }

    /** True when [title] states a date (and clock) that cannot be now at [nowMs] in any zone. */
    fun notNow(title: String, nowMs: Long): Boolean {
        val (at, clock) = stated(title) ?: return false
        if (clock) return nowMs < at - EARLIEST_ZONE_MS || nowMs > at + LATEST_ZONE_MS + LONGEST_GAME_MS
        val statedDay = LocalDate.ofEpochDay(Math.floorDiv(at, 24 * HOUR_MS))
        val today = LocalDate.ofEpochDay(Math.floorDiv(nowMs, 24 * HOUR_MS))
        return abs(ChronoUnit.DAYS.between(today, statedDay)) > 1
    }
}
