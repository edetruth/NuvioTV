package com.nuvio.tv.core.sportslive

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

/** A parsed start; [hasTimeOfDay] is false when the source was a bare date (start = midnight UTC). */
data class SportsLiveStart(val startMs: Long, val hasTimeOfDay: Boolean)

/** Turns the start-time strings sports addons put in releaseInfo/released into epoch millis. */
object SportsLiveTimeParser {
    // e.g. "15 Nov 2026 13:00 UTC" once the "·" separator is normalized away.
    private val dayMonthYearUtc: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d MMM yyyy HH:mm 'UTC'")
        .toFormatter(Locale.ENGLISH)
    // e.g. "2026-11-15 21:56 UTC" (Nebula Sports).
    private val isoDateTimeUtc: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ENGLISH)
    private val bareDate: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH)
    private val whitespace = Regex("\\s+")

    /** Start of the event in epoch millis, or null when neither field holds a recognizable time. */
    @Suppress("UNUSED_PARAMETER") // part of the agreed interface; no format here is relative to now
    fun parseStartMs(releaseInfo: String?, released: String?, nowMs: Long): Long? =
        parseStart(releaseInfo, released)?.startMs

    fun parseStart(releaseInfo: String?, released: String?): SportsLiveStart? = starts(releaseInfo to released)

    /**
     * #546: one add-on puts the time of the request in `released` on live rows without a kickoff, so the value differs on
     * every fetch and always sits at "now". A start taken from `released` alone ([releaseInfo] gives none) with a
     * fraction of a second in it (the request clock's milliseconds; a kickoff is listed on a whole second, #694's
     * "01:01:20.000Z" too) that lies within [REQUEST_TIME_WINDOW_MS] before [nowMs] (or at most [REQUEST_CLOCK_SKEW_MS]
     * after it: clock skew) is that request time, never a start. A whole-second start is a real kickoff at any distance
     * from now, before, at and after it (#694, RC3 review B1), and a start further in the future is never dropped.
     */
    fun parseStart(releaseInfo: String?, released: String?, nowMs: Long): SportsLiveStart? {
        val start = parseStart(releaseInfo, released) ?: return null
        val fromReleased = parseStart(releaseInfo, null) == null
        val requestTime = fromReleased && start.hasTimeOfDay && start.startMs % 1_000L != 0L &&
            start.startMs - nowMs <= REQUEST_CLOCK_SKEW_MS && nowMs - start.startMs <= REQUEST_TIME_WINDOW_MS
        return if (requestTime) null else start
    }

    private const val REQUEST_TIME_WINDOW_MS = 30 * 60_000L
    private const val REQUEST_CLOCK_SKEW_MS = 2 * 60_000L

    // Every card's start is parsed on each load, from the same few thousand strings (#152).
    private val starts = Memo(8_192) { (releaseInfo, released): Pair<String?, String?> -> parseStartUncached(releaseInfo, released) }

    private fun parseStartUncached(releaseInfo: String?, released: String?): SportsLiveStart? {
        val info = releaseInfo?.let(::normalize).orEmpty()
        val iso = released?.trim().orEmpty()
        return parseOrNull(info, hasTimeOfDay = true) {
            LocalDateTime.parse(it, dayMonthYearUtc).toInstant(ZoneOffset.UTC).toEpochMilli()
        } ?: parseOrNull(info, hasTimeOfDay = true) {
            LocalDateTime.parse(it, isoDateTimeUtc).toInstant(ZoneOffset.UTC).toEpochMilli()
        } ?: parseOrNull(iso, hasTimeOfDay = true) {
            // ISO-8601 with "Z" or a numeric offset and any fraction length.
            OffsetDateTime.parse(it).toInstant().toEpochMilli()
        } ?: parseOrNull(info, hasTimeOfDay = false) {
            LocalDate.parse(it, bareDate).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    }

    private fun normalize(text: String): String =
        text.replace("Â·", " ").replace("·", " ").replace(whitespace, " ").trim()

    private inline fun parseOrNull(text: String, hasTimeOfDay: Boolean, parse: (String) -> Long): SportsLiveStart? {
        if (text.isEmpty()) return null
        return try {
            SportsLiveStart(parse(text), hasTimeOfDay)
        } catch (e: DateTimeParseException) {
            null
        }
    }
}
