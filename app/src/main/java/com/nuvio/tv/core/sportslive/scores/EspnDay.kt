package com.nuvio.tv.core.sportslive.scores

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ESPN's day (live.29, #491, #122): ESPN files every scoreboard under its US Eastern date, whatever the device's zone.
 * The one place that says so; every "which ESPN day is it" question goes through [of]. The device's own day plays no
 * part in which scoreboard is asked for.
 */
object EspnDay {
    /** US Eastern, the zone ESPN's scoreboard dates are in. */
    val ZONE: ZoneId = ZoneId.of("America/New_York")

    /** ESPN's day at [ms]. */
    fun of(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZONE).toLocalDate()

    /** When ESPN's [day] begins (US Eastern midnight, DST-aware). */
    fun startMs(day: LocalDate): Long = day.atStartOfDay(ZONE).toInstant().toEpochMilli()

    /**
     * The live.29 spine's window at [nowMs] (#491): ESPN's yesterday, today and tomorrow. Yesterday holds a West-coast
     * game still in play after Eastern midnight; tomorrow, a game listed live early or starting in the next hours.
     */
    fun window(nowMs: Long): List<LocalDate> {
        val today = of(nowMs)
        return listOf(today.minusDays(1), today, today.plusDays(1))
    }
}
