package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Stream
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

/**
 * A start time the streams themselves name (#666): when EVERY stream's text carries an explicitly zoned time later than
 * now and they agree, the stream picker shows "Starts <local time> (from the stream)". Only explicit zones count
 * ("UTC", "ET", "CST", "+01:00"); a time without a zone or a date is not read. Display only: never decides a status.
 */
object SportsLiveStreamStart {
    /** Streams naming times further apart than this disagree. */
    const val AGREE_MS = 15 * 60_000L

    private const val TIME = """(\d{1,2}):(\d{2})\s*([AaPp][Mm])?"""
    private const val ZONE = """\s*(UTC[+-]\d{1,2}(?::?\d{2})?|GMT[+-]\d{1,2}(?::?\d{2})?|[+-]\d{2}:?\d{2}|[A-Z]{1,4})(?![A-Za-z0-9])"""
    private const val SEP = """(?:\s*[,@|-]\s*|\s+)(?:at\s+)?"""
    private const val ORD = """(?:st|nd|rd|th)?"""

    private val isoDate = Regex("""(?<![\d-])(\d{4})-(\d{2})-(\d{2})$SEP$TIME$ZONE""")
    private val dayMonth = Regex("""(?<!\d)(\d{1,2})$ORD\s+([A-Za-z]{3,9})\.?(?:,?\s+(\d{4}))?$SEP$TIME$ZONE""")
    private val monthDay = Regex("""(?<![A-Za-z])([A-Za-z]{3,9})\.?\s+(\d{1,2})$ORD(?:,?\s+(\d{4}))?$SEP$TIME$ZONE""")

    private val fixedZones: Map<String, ZoneOffset> = mapOf(
        "UTC" to 0, "GMT" to 0, "Z" to 0, "UT" to 0, "WET" to 0, "WEST" to 1, "BST" to 1,
        "CET" to 1, "CEST" to 2, "EET" to 2, "EEST" to 3, "MSK" to 3, "SAST" to 2,
        "EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7,
        "BRT" to -3, "ART" to -3, "JST" to 9, "KST" to 9, "AEST" to 10, "AEDT" to 11
    ).mapValues { ZoneOffset.ofHours(it.value) }

    // "ET" and friends follow daylight saving. CST is read as US Central, as in the source that prompted this.
    private val regionZones = mapOf(
        "ET" to "America/New_York", "CT" to "America/Chicago", "MT" to "America/Denver", "PT" to "America/Los_Angeles"
    )

    /** Every explicitly zoned date + time in [text], as epoch milliseconds; none when it names none. */
    fun zonedTimes(text: String, nowMs: Long): List<Long> {
        val found = ArrayList<Pair<Int, Long>>()
        isoDate.findAll(text).forEach { m ->
            val g = m.groupValues
            build(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4], g[5], g[6], g[7], nowMs)?.let { found += m.range.first to it }
        }
        dayMonth.findAll(text).forEach { m ->
            val g = m.groupValues
            val month = monthOf(g[2]) ?: return@forEach
            build(g[3].toIntOrNull(), month, g[1].toInt(), g[4], g[5], g[6], g[7], nowMs)?.let { found += m.range.first to it }
        }
        monthDay.findAll(text).forEach { m ->
            val g = m.groupValues
            val month = monthOf(g[1]) ?: return@forEach
            build(g[3].toIntOrNull(), month, g[2].toInt(), g[4], g[5], g[6], g[7], nowMs)?.let { found += m.range.first to it }
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    /**
     * The start every stream agrees on, or null: each of [streams] (notices already removed) must carry at least one
     * zoned time, all of them later than [nowMs] and within [AGREE_MS] of each other; the earliest is returned.
     */
    fun startMs(streams: List<Stream>, nowMs: Long): Long? {
        if (streams.isEmpty()) return null
        val all = ArrayList<Long>()
        for (stream in streams) {
            val text = listOfNotNull(stream.title, stream.name, stream.description).joinToString("\n")
            val times = zonedTimes(text, nowMs)
            if (times.isEmpty()) return null
            all += times
        }
        val first = all.minOrNull() ?: return null
        val last = all.maxOrNull() ?: return null
        if (first <= nowMs || last - first > AGREE_MS) return null
        return first
    }

    /** [startMs] as the card pill words it in [zone]: the time today, [tomorrow] of it, a weekday or short date and time. */
    fun label(startMs: Long, nowMs: Long, zone: ZoneId, locale: Locale, tomorrow: (time: String) -> String): String =
        when (val pill = SportsLivePillTime.of(startMs, hasTimeOfDay = true, nowMs, zone, locale)) {
            is SportsLivePillTime.Today -> pill.time
            is SportsLivePillTime.Tomorrow -> tomorrow(pill.time)
            is SportsLivePillTime.Other -> pill.text
        }

    private fun monthOf(word: String): Int? {
        val w = word.lowercase(Locale.ROOT)
        if (w.length < 3) return null
        // "Nov", "Novem", "November"; not "Monday", "Sat" or "Novel".
        return Month.values().firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(w) }?.value
    }

    private fun build(year: Int?, month: Int, day: Int, hh: String, mm: String, ampm: String, zone: String, nowMs: Long): Long? {
        var hour = hh.toInt()
        val minute = mm.toInt()
        if (minute > 59) return null
        if (ampm.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (ampm.equals("pm", ignoreCase = true)) 12 else 0
        } else if (hour > 23) return null
        val zoneId = zoneOf(zone) ?: return null
        return try {
            fun at(y: Int) = LocalDateTime.of(y, month, day, hour, minute).atZone(zoneId).toInstant().toEpochMilli()
            if (year != null) {
                at(year)
            } else {
                // No year: the one (this, last or next) that lands nearest to now.
                val thisYear = Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC).year
                (thisYear - 1..thisYear + 1).map { at(it) }.minByOrNull { abs(it - nowMs) }
            }
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun zoneOf(token: String): ZoneId? {
        fixedZones[token]?.let { return it }
        regionZones[token]?.let { return ZoneId.of(it) }
        val offset = token.removePrefix("UTC").removePrefix("GMT")
        if (offset.isEmpty() || (offset[0] != '+' && offset[0] != '-')) return null
        val sign = if (offset[0] == '-') -1 else 1
        val digits = offset.drop(1).replace(":", "")
        val (h, m) = when (digits.length) {
            1, 2 -> digits.toInt() to 0
            3 -> digits.take(1).toInt() to digits.drop(1).toInt()
            4 -> digits.take(2).toInt() to digits.drop(2).toInt()
            else -> return null
        }
        if (h > 14 || m > 59) return null
        return ZoneOffset.ofHoursMinutes(sign * h, sign * m)
    }
}
