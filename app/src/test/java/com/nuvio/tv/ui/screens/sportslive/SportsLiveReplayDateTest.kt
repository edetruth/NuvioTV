package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** #761: a replay's More... menu said 12/1/26 where the Replays list said Wed 2 Dec; the toast text was clipped. */
class SportsLiveReplayDateTest {
    private val eastern = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, eastern).toInstant().toEpochMilli()

    private fun replay(startMs: Long, timed: Boolean = true) =
        AlertFixtures.item(name = "Barcelona vs Atletico Madrid", id = "r761", sport = "Football", startMs = startMs)
            .copy(kind = SportsLiveKind.REPLAY, startHasTimeOfDay = timed)

    // The addon's bare date 2026-12-02, sent as midnight UTC: the evening of the 1st in New York.
    private val bareDate = LocalDate.of(2026, 12, 2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun `a bare-date replay is on the day the list files it under in every zone`() {
        listOf("America/New_York", "UTC", "Europe/Madrid", "Asia/Tokyo").map(ZoneId::of).forEach { zone ->
            assertEquals(LocalDate.of(2026, 12, 2), replayListDay(replay(bareDate), null, now, zone))
        }
    }

    @Test
    fun `the menu names the replay's day by the list's own day, never the evening before`() {
        val item = replay(bareDate)
        val day = replayListDay(item, null, now, eastern)
        val label = replayWhenLabel(item, now, day, "Today", "Yesterday", eastern, Locale.US)
        assertEquals("Yesterday", label)
        assertTrue(!label!!.contains("12/1"))
        // Two days back it is the list's date format, "Wed 2 Dec", not a numeric date.
        val later = now + 24 * 3_600_000L
        assertEquals("Wed 2 Dec", replayWhenLabel(item, later, replayListDay(item, null, later, eastern), "Today", "Yesterday", eastern, Locale.US))
    }

    @Test
    fun `a replay dated ahead reads as today as the list files it`() {
        val ahead = ZonedDateTime.of(2026, 12, 9, 20, 0, 0, 0, eastern).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 3), replayListDay(replay(ahead), null, now, eastern))
    }

    @Test
    fun `the game screen's day is the list's day and wording for an ESPN start`() {
        // 8:30 PM New York on 2 Dec is 01:30 UTC on the 3rd: each zone's own day, in the list's format.
        val start = ZonedDateTime.of(2026, 12, 2, 20, 30, 0, 0, eastern).toInstant().toEpochMilli()
        assertEquals("Wed 2 Dec", gameDayText(start, eastern, Locale.US))
        assertEquals("Thu 3 Dec", gameDayText(start, ZoneOffset.UTC, Locale.US))
        assertEquals(agendaDateText(replayListDay(replay(start), null, now + 5 * 86_400_000L, eastern)!!, Locale.US), gameDayText(start, eastern, Locale.US))
    }

    @Test
    fun `the day and time are joined by a spaced middle dot`() {
        val start = ZonedDateTime.of(2026, 12, 2, 20, 30, 0, 0, eastern).toInstant().toEpochMilli()
        val label = replayWhenLabel(replay(start), now, null, "Today", "Yesterday", eastern, Locale.US)
        assertEquals("Yesterday · 8:30 PM", label)
        // The source file itself is valid UTF-8 (a lone 0xB7 byte once replaced the separator).
        val roots = listOf("src/main/java/com/nuvio/tv", "app/src/main/java/com/nuvio/tv").map(::File).first { it.exists() }
        val bytes = File(roots, "ui/screens/sportslive/SportsLiveAgendaView.kt").readBytes()
        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes))
    }

    @Test
    fun `the toast wraps its title and line instead of clipping one line`() {
        assertTrue(SportsLiveTokens.Toast.MaxLines >= 2)
        val roots = listOf("src/main/java/com/nuvio/tv", "app/src/main/java/com/nuvio/tv").map(::File).first { it.exists() }
        val card = File(roots, "ui/screens/sportslive/SportsLiveToastHost.kt").readText()
        val body = card.substringAfter("fun SportsLiveToastCard").substringBefore("fun SportsLiveToastFrame")
        assertTrue("toast text must wrap", !body.contains("softWrap = false") && !body.contains("maxLines = 1"))
    }
}
