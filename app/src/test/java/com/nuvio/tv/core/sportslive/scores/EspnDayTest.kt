package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** live.29 #491: one ESPN-day helper; every former copy agrees with it, around Eastern midnight and DST. */
class EspnDayTest {

    private fun et(y: Int, m: Int, d: Int, h: Int, min: Int) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    @Test
    fun `23_59 ET is still that day and 00_01 ET is the next`() {
        assertEquals(LocalDate.of(2026, 11, 22), EspnDay.of(et(2026, 11, 22, 23, 59)))
        assertEquals(LocalDate.of(2026, 11, 23), EspnDay.of(et(2026, 11, 23, 0, 1)))
    }

    @Test
    fun `the window is ESPN's yesterday today and tomorrow and rolls at Eastern midnight`() {
        assertEquals(
            listOf(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 23)),
            EspnDay.window(et(2026, 11, 22, 23, 55))
        )
        assertEquals(
            listOf(LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 24)),
            EspnDay.window(et(2026, 11, 23, 0, 5))
        )
    }

    @Test
    fun `DST ends and starts move ESPN midnight with Eastern time`() {
        // 2026-11-01: clocks go back at 02:00 EDT. Midnight is still 04:00Z (EDT), the next one 05:00Z (EST).
        assertEquals(Instant.parse("2026-11-01T04:00:00Z").toEpochMilli(), EspnDay.startMs(LocalDate.of(2026, 11, 1)))
        assertEquals(Instant.parse("2026-11-02T05:00:00Z").toEpochMilli(), EspnDay.startMs(LocalDate.of(2026, 11, 2)))
        // 2026-03-08: clocks go forward; 04:59Z is still the 7th in EST.
        assertEquals(LocalDate.of(2026, 3, 7), EspnDay.of(Instant.parse("2026-03-08T04:59:00Z").toEpochMilli()))
        assertEquals(LocalDate.of(2026, 3, 8), EspnDay.of(Instant.parse("2026-03-08T05:00:00Z").toEpochMilli()))
    }

    @Test
    fun `a device in UTC+10 does not change ESPN's day`() {
        // 10:00 on the 23rd in Sydney is 18:00 on the 22nd Eastern.
        val ms = ZonedDateTime.of(2026, 11, 23, 10, 0, 0, 0, ZoneId.of("Australia/Sydney")).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 11, 22), EspnDay.of(ms))
    }

    @Test
    fun `every former copy of the ESPN day agrees with EspnDay`() {
        val instants = listOf(et(2026, 11, 22, 23, 59), et(2026, 11, 23, 0, 1), et(2026, 3, 8, 1, 30), et(2026, 11, 1, 1, 30))
        for (ms in instants) {
            val day = EspnDay.of(ms)
            assertEquals(day, SportsLiveMatchedEvents.espnDay(ms))
            assertEquals(day, EspnFeedHealth.espnToday(ms))
            assertEquals(day, CatchUp.easternDate(ms))
            assertEquals(day, Instant.ofEpochMilli(ms).atZone(SportsResults.EASTERN).toLocalDate())
        }
    }
}
