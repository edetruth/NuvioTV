package com.nuvio.tv.core.sportslive

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsLiveTimeParserTest {
    private val now = Instant.parse("2026-11-15T14:30:00Z").toEpochMilli()
    private val thirteenUtc = Instant.parse("2026-11-15T13:00:00Z").toEpochMilli() // 1794747600000

    @Test
    fun `LIVE returns null`() {
        assertNull(SportsLiveTimeParser.parseStartMs("LIVE", null, now))
    }

    @Test
    fun `parses day month year dot time UTC`() {
        assertEquals(thirteenUtc, SportsLiveTimeParser.parseStartMs("15 Nov 2026 · 13:00 UTC", null, now))
    }

    @Test
    fun `parses mojibake separator`() {
        assertEquals(thirteenUtc, SportsLiveTimeParser.parseStartMs("15 Nov 2026 Â· 13:00 UTC", null, now))
    }

    @Test
    fun `parses year month day time UTC with a time of day`() {
        assertEquals(
            SportsLiveStart(Instant.parse("2026-11-15T21:56:00Z").toEpochMilli(), hasTimeOfDay = true),
            SportsLiveTimeParser.parseStart("2026-11-15 21:56 UTC", null)
        )
    }

    @Test
    fun `parses ISO released when releaseInfo is a bare date`() {
        assertEquals(
            Instant.parse("2026-11-14T00:00:00.000Z").toEpochMilli(),
            SportsLiveTimeParser.parseStartMs("2026-11-14", "2026-11-14T00:00:00.000Z", now)
        )
        assertEquals(
            Instant.parse("2026-11-14T19:45:00Z").toEpochMilli(),
            SportsLiveTimeParser.parseStartMs("2026-11-14", "2026-11-14T19:45:00Z", now)
        )
    }

    @Test
    fun `parses ISO released with a numeric offset and any fraction length`() {
        assertEquals(
            Instant.parse("2026-11-14T00:00:00Z").toEpochMilli(),
            SportsLiveTimeParser.parseStartMs(null, "2026-11-14T00:00:00+00:00", now)
        )
        assertEquals(
            Instant.parse("2026-11-14T18:45:00.123456Z").toEpochMilli(),
            SportsLiveTimeParser.parseStartMs(null, "2026-11-14T20:45:00.123456+02:00", now)
        )
    }

    @Test
    fun `bare date without released gives midnight UTC`() {
        assertEquals(
            Instant.parse("2026-11-14T00:00:00Z").toEpochMilli(),
            SportsLiveTimeParser.parseStartMs("2026-11-14", null, now)
        )
    }

    @Test
    fun `parseStart reports whether a time of day was present`() {
        assertEquals(SportsLiveStart(thirteenUtc, hasTimeOfDay = true), SportsLiveTimeParser.parseStart("15 Nov 2026 · 13:00 UTC", null))
        assertEquals(true, SportsLiveTimeParser.parseStart("2026-11-14", "2026-11-14T19:45:00Z")?.hasTimeOfDay)
        assertEquals(
            SportsLiveStart(Instant.parse("2026-11-14T00:00:00Z").toEpochMilli(), hasTimeOfDay = false),
            SportsLiveTimeParser.parseStart("2026-11-14", null)
        )
        assertNull(SportsLiveTimeParser.parseStart("TBD", null))
    }

    @Test
    fun `garbage returns null`() {
        assertNull(SportsLiveTimeParser.parseStartMs("Season 2", null, now))
        assertNull(SportsLiveTimeParser.parseStartMs("", null, now))
        assertNull(SportsLiveTimeParser.parseStartMs("   ", null, now))
        assertNull(SportsLiveTimeParser.parseStartMs(null, null, now))
    }

    // #694 / #546: a start in `released` is a request time only with milliseconds in it and at or just before now.
    private val kickoff = Instant.parse("2026-12-02T01:01:20Z").toEpochMilli() // 7:01:20 PM CST, whole minute is not 20 s
    private fun parseAt(released: String, nowMs: Long) = SportsLiveTimeParser.parseStart("TBD", released, nowMs)?.startMs

    @Test
    fun `a future start with seconds is kept (listing 21 min before kickoff)`() {
        val now = Instant.parse("2026-12-02T00:40:00Z").toEpochMilli()
        assertEquals(kickoff, parseAt("2026-12-02T01:01:20Z", now))
    }

    @Test
    fun `a future start with seconds is kept 3 min and 29 min before kickoff`() {
        assertEquals(kickoff, parseAt("2026-12-02T01:01:20Z", kickoff - 3 * 60_000L))
        assertEquals(kickoff, parseAt("2026-12-02T01:01:20Z", kickoff - 29 * 60_000L))
    }

    // The request clock's stamp: the same second as the kickoff above, with milliseconds (#546's add-on).
    private val stamp = "2026-12-02T01:01:20.345Z"
    private val stampMs = Instant.parse(stamp).toEpochMilli()

    @Test
    fun `a request time at now or just before now is dropped`() {
        assertNull(parseAt(stamp, stampMs))
        assertNull(parseAt(stamp, stampMs + 5_000L)) // fetched 5 s ago
        assertNull(parseAt(stamp, stampMs + 10 * 60_000L)) // cached 10 min
    }

    @Test
    fun `request time boundaries - 2 min clock skew and 30 min age`() {
        assertNull(parseAt(stamp, stampMs - 2 * 60_000L)) // stamp exactly 2 min ahead: skew
        assertEquals(stampMs, parseAt(stamp, stampMs - 2 * 60_000L - 1L)) // just beyond: a start
        assertNull(parseAt(stamp, stampMs + 30 * 60_000L)) // exactly 30 min old: request time
        assertEquals(stampMs, parseAt(stamp, stampMs + 30 * 60_000L + 1L)) // older: a start
    }

    @Test
    fun `a whole-second kickoff is kept just before, at and after kickoff (RC3 review B1)`() {
        for (offset in listOf(-2 * 60_000L, -60_000L, -1_000L, 0L, 20_000L, 5 * 60_000L, 29 * 60_000L, 30 * 60_000L)) {
            assertEquals("now = kickoff + $offset ms", kickoff, parseAt("2026-12-02T01:01:20Z", kickoff + offset))
            assertEquals("now = kickoff + $offset ms", kickoff, parseAt("2026-12-02T01:01:20.000Z", kickoff + offset))
        }
    }

    @Test
    fun `a whole minute start is never a request time`() {
        val k = Instant.parse("2026-12-02T01:00:00Z").toEpochMilli()
        assertEquals(k, parseAt("2026-12-02T01:00:00Z", k))
    }
}
