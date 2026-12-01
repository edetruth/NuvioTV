package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Stream
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsLiveStreamStartTest {
    // Monday 30 Nov 2026, 02:50 Chicago = 08:50Z.
    private val nowMs = utc(2026, 11, 30, 8, 50)

    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun stream(title: String, addon: String = "a") = Stream(
        name = null, title = title, description = null, url = "https://example.invalid/$title",
        ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null,
        addonName = addon, addonLogo = null
    )

    private fun times(text: String) = SportsLiveStreamStart.zonedTimes(text, nowMs)

    @Test
    fun `the reported title parses as central standard time`() {
        assertEquals(listOf(utc(2026, 11, 30, 14, 45)), times("NEXT | MEXICO VS. ARGENTINA | Mon 30 Nov 08:45 CST (MX) | HD"))
    }

    @Test
    fun `utc and gmt and z`() {
        assertEquals(listOf(utc(2026, 12, 1, 20, 0)), times("1 Dec 20:00 UTC"))
        assertEquals(listOf(utc(2026, 12, 1, 20, 0)), times("Dec 1 20:00 GMT"))
        assertEquals(listOf(utc(2026, 12, 1, 20, 0)), times("2026-12-01 20:00Z"))
    }

    @Test
    fun `numeric offsets`() {
        assertEquals(listOf(utc(2026, 12, 1, 19, 0)), times("1 Dec 2026 20:00 +01:00"))
        assertEquals(listOf(utc(2026, 12, 1, 19, 0)), times("2026-12-01 20:00 +0100"))
        assertEquals(listOf(utc(2026, 12, 2, 1, 30)), times("2 Dec 07:00 UTC+5:30"))
    }

    @Test
    fun `eastern time follows daylight saving`() {
        assertEquals(listOf(utc(2026, 12, 1, 1, 0)), times("Nov 30 8:00 PM ET"))
        assertEquals(listOf(utc(2026, 7, 1, 0, 0)), SportsLiveStreamStart.zonedTimes("Jun 30 8:00 PM ET", utc(2026, 6, 29, 12, 0)))
    }

    @Test
    fun `twelve hour clock`() {
        assertEquals(listOf(utc(2026, 12, 1, 0, 15)), times("Dec 1 12:15 AM UTC"))
        assertEquals(listOf(utc(2026, 12, 1, 12, 15)), times("Dec 1 12:15 PM UTC"))
    }

    @Test
    fun `no zone no date or unknown zone means nothing`() {
        assertEquals(emptyList<Long>(), times("Mon 30 Nov 08:45"))
        assertEquals(emptyList<Long>(), times("Starts 20:00 UTC"))
        assertEquals(emptyList<Long>(), times("30 Nov 08:45 XYZ"))
        assertEquals(emptyList<Long>(), times("30 Nov 25:45 UTC"))
        assertEquals(emptyList<Long>(), times("Mexico vs Argentina HD 1080p"))
    }

    @Test
    fun `every stream later than now gives the start`() {
        val s = listOf(stream("A | 30 Nov 15:00 UTC"), stream("B | Mon 30 Nov 09:00 CST", "b"))
        assertEquals(utc(2026, 11, 30, 15, 0), SportsLiveStreamStart.startMs(s, nowMs))
    }

    @Test
    fun `streams within fifteen minutes agree and show the earliest`() {
        val s = listOf(stream("A | 30 Nov 15:10 UTC"), stream("B | 30 Nov 15:00 UTC"), stream("C | 30 Nov 15:15 UTC"))
        assertEquals(utc(2026, 11, 30, 15, 0), SportsLiveStreamStart.startMs(s, nowMs))
    }

    @Test
    fun `a stream without a zoned time shows nothing`() {
        val s = listOf(stream("A | 30 Nov 15:00 UTC"), stream("B | Mexico vs Argentina HD"))
        assertNull(SportsLiveStreamStart.startMs(s, nowMs))
    }

    @Test
    fun `a stream whose time is not later than now shows nothing`() {
        val s = listOf(stream("A | 30 Nov 15:00 UTC"), stream("B | 30 Nov 08:30 UTC"))
        assertNull(SportsLiveStreamStart.startMs(s, nowMs))
        assertNull(SportsLiveStreamStart.startMs(listOf(stream("A | 30 Nov 08:50 UTC")), nowMs))
    }

    @Test
    fun `streams more than fifteen minutes apart show nothing`() {
        val s = listOf(stream("A | 30 Nov 15:00 UTC"), stream("B | 30 Nov 15:16 UTC"))
        assertNull(SportsLiveStreamStart.startMs(s, nowMs))
    }

    @Test
    fun `no streams shows nothing`() {
        assertNull(SportsLiveStreamStart.startMs(emptyList(), nowMs))
    }

    @Test
    fun `one stream with two disagreeing times shows nothing`() {
        assertNull(SportsLiveStreamStart.startMs(listOf(stream("30 Nov 15:00 UTC / 30 Nov 18:00 UTC")), nowMs))
    }

    @Test
    fun `the label is the pill wording in the viewer zone`() {
        val zone = ZoneId.of("America/Chicago")
        fun label(startMs: Long) = SportsLiveStreamStart.label(startMs, nowMs, zone, Locale.US) { "Tomorrow $it" }.replace(' ', ' ')
        assertEquals("8:45 AM", label(utc(2026, 11, 30, 14, 45)))
        assertEquals("Tomorrow 8:45 AM", label(utc(2026, 12, 1, 14, 45)))
    }
}
