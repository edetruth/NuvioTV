package com.nuvio.tv.core.sportslive

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * live.29 step 3: what addons wrap around a game's title that is no part of either side, removed before the title is
 * split into sides ([SportsLiveTeams.parse]). Ideas from the Teamarr research (docs/design/research-teamarr-*.md); our
 * own code and word lists. Plain string work first; a regex runs only when a cheap check says it may apply (#152).
 * - Text that was UTF-8 read as Latin-1 ("MÃ¼nchen") is read again as UTF-8 ([repairMojibake]), only when the whole
 *   title then decodes cleanly.
 * - A non-English live marker before the title ("EN DIRECTO", "AO VIVO", "DIRETTA", "DIREKT").
 * - A catch-up recording's "start: ... stop: ..." tail.
 * - A UK kick-off clock after the game (": Kick-off 7.45pm", "KO 19:45").
 * - A date/time tail after " @ " or " at " ("Ohio State at Wisconsin Fri @ Sep 11 8:00PM ET"): never a side.
 */
object SportsLiveTitleNoise {

    fun clean(title: String): String {
        var text = repairMojibake(title)
        text = withoutLiveWords(text)
        text = withoutCatchUp(text)
        text = withoutKickOff(text)
        text = withoutDateTail(text)
        if (SportsLiveTitleCleanup.on) text = withoutGluedDateTail(text)
        return text
    }

    /**
     * [text] read again as UTF-8 when it is UTF-8 that was read as Latin-1 ("MÃ¼nchen" → "München"): only when it has a
     * lead byte followed by a continuation byte, every character fits in Latin-1, and the bytes decode as UTF-8 with
     * no error. Otherwise [text] itself ("Atlético", whose é is no UTF-8 lead, is never touched).
     */
    fun repairMojibake(text: String): String {
        if (!looksDoubleEncoded(text) || text.any { it.code > 0xFF }) return text
        val bytes = ByteArray(text.length) { text[it].code.toByte() }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val fixed = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            // Review #527 F11: a real repair yields Latin letters (ü, é, ø...); anything else ("MALMÖ" + a no-break space
            // read as Hebrew) means the text was fine as it was.
            if (fixed.all { it.code < 0x80 || it == '\u00A0' || (it.code in 0xC0..0x24F && it.isLetter()) }) fixed else text
        } catch (e: CharacterCodingException) {
            text
        }
    }

    // A UTF-8 lead byte (0xC2-0xF4) read as a Latin-1 letter, followed by a continuation byte (0x80-0xBF).
    private fun looksDoubleEncoded(text: String): Boolean {
        for (i in 0 until text.length - 1) {
            if (text[i].code in 0xC2..0xF4 && text[i + 1].code in 0x80..0xBF) return true
        }
        return false
    }

    // Live markers in other languages; English "LIVE:" is SportsLiveTeams' own rule (a club may be named "Live Oak").
    private val LIVE_WORDS = listOf("en directo", "en vivo", "ao vivo", "en direct", "directo", "diretta", "direkt", "em direto")
    // Review #527 F13: a bracketed marker's closing "]" or ")" goes with it ("[EN DIRECTO] Real Madrid vs Barcelona").
    private val MARKER_PUNCTUATION = charArrayOf(':', '|', '-', '\u2013', '\u2014', '\u2022', '\u00B7', ']', ')')

    /** [text] without a leading non-English live marker (at most an emoji or bullet before it), and the punctuation after it. */
    fun withoutLiveWords(text: String): String {
        val trimmed = text.trimStart()
        val start = trimmed.indexOfFirst(Char::isLetter)
        if (start < 0 || start > 4) return text
        val word = LIVE_WORDS.firstOrNull { trimmed.regionMatches(start, it, 0, it.length, ignoreCase = true) } ?: return text
        val end = start + word.length
        // A whole word: "Directorio" is no marker.
        if (end < trimmed.length && trimmed[end].isLetterOrDigit()) return text
        val rest = trimmed.substring(end).trimStart().trimStart(*MARKER_PUNCTUATION).trim()
        return rest.ifEmpty { text }
    }

    private val CATCH_UP = Regex("""\s+(?:start|stop):\s*\d.*$""", RegexOption.IGNORE_CASE)

    /** [text] without a catch-up recording's "start:2026-11-25 20:00 stop:..." tail. */
    fun withoutCatchUp(text: String): String {
        if (!text.contains("start:", ignoreCase = true) && !text.contains("stop:", ignoreCase = true)) return text
        return text.replace(CATCH_UP, "").trim().ifEmpty { text }
    }

    private val KICK_OFF = Regex(
        """[\s:,|(\-]*\b(?:kick[\s-]?off|k\.?o\.?)\s*:?\s*\d{1,2}(?:[.:]\d{2})?\s*(?:am|pm)?\)?\s*$""",
        RegexOption.IGNORE_CASE
    )

    /** [text] without a trailing UK kick-off clock (": Kick-off 7.45pm", "(KO 19:45)"). */
    fun withoutKickOff(text: String): String {
        val lower = text.lowercase()
        // Review #527 F13: "KO 19:45", "KO: 19:45", "KO:19:45", "K.O. 19:45".
        if (!lower.contains("kick") && !lower.contains("ko ") && !lower.contains("ko:") && !lower.contains("k.o")) return text
        return text.replace(KICK_OFF, "").trim().ifEmpty { text }
    }

    /**
     * [text] without date/time tails written after " @ " or " at " ("... @ Sep 11 8:00PM ET", "... at 20:00"), each
     * one only when every word after it is a date, time, weekday or zone and one has a digit; then a weekday left at
     * the end ("Wisconsin Fri"). "Storm @ Sun" (the Connecticut Sun) is a game: no digit; "Sun" counts as a weekday only
     * before a comma or a month.
     */
    fun withoutDateTail(text: String): String {
        var result = text
        var cut = false
        while (true) {
            val at = maxOf(result.lastIndexOf(" @ "), result.lastIndexOf(" at ", ignoreCase = true))
            if (at <= 0) break
            val separatorLength = if (result.startsWith(" @ ", at)) 3 else 4
            val tail = result.substring(at + separatorLength)
            if (!isDateTimeTail(tail)) break
            result = result.substring(0, at).trimEnd()
            cut = true
        }
        if (!cut) return text
        // A weekday written before the cut tail ("Wisconsin Fri @ Sep 11").
        val lastSpace = result.lastIndexOf(' ')
        if (lastSpace > 0 && result.substring(lastSpace + 1).trimEnd(',', '.').lowercase() in WEEKDAYS) {
            result = result.substring(0, lastSpace).trimEnd()
        }
        return result.ifEmpty { text }
    }

    private val WEEKDAYS = setOf(
        "mon", "monday", "tue", "tues", "tuesday", "wed", "wednesday", "thu", "thur", "thurs", "thursday", "fri", "friday",
        "sat", "saturday", "sunday"
    )
    private val MONTHS = setOf(
        "jan", "january", "feb", "february", "mar", "march", "apr", "april", "may", "jun", "june", "jul", "july", "aug",
        "august", "sep", "sept", "september", "oct", "october", "nov", "november", "dec", "december"
    )
    private val ZONES = setOf(
        "et", "est", "edt", "ct", "cst", "cdt", "mt", "mst", "mdt", "pt", "pst", "pdt", "gmt", "bst", "utc", "cet", "cest",
        "uk", "ist", "aest", "aedt", "am", "pm", "today", "tonight", "tomorrow"
    )
    private val NUMBER = Regex("""\d{1,4}(?:st|nd|rd|th)?""")
    private val CLOCK = Regex("""\d{1,2}(?:[:.]\d{2}){1,2}(?:am|pm)?|\d{1,2}(?:am|pm)""")
    private val NUMERIC_DATE = Regex("""\d{1,4}[-/.]\d{1,2}(?:[-/.]\d{1,4})?""")

    internal fun isDateTimeTail(tail: String): Boolean {
        val tokens = tail.split(' ', '\t').filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.none { token -> token.any(Char::isDigit) }) return false
        return tokens.indices.all { index -> isDateWord(tokens, index) }
    }

    // A date, time, weekday or zone word of [tokens] at [index], as [isDateTimeTail] reads a tail.
    private fun isDateWord(tokens: List<String>, index: Int): Boolean {
        val raw = tokens[index]
        val token = bare(raw)
        return when {
            token.isEmpty() -> true
            token in WEEKDAYS || token in MONTHS || token in ZONES -> true
            // "Sun" the weekday only before a comma or a month ("Sun, Sep 11"; "Sun Sep 11").
            token == "sun" -> raw.endsWith(',') || bare(tokens.getOrNull(index + 1) ?: "") in MONTHS
            NUMBER.matches(token) || CLOCK.matches(token) || NUMERIC_DATE.matches(token) -> true
            else -> false
        }
    }

    private fun bare(raw: String): String = raw.trim('(', ')', ',', '.').lowercase()

    // Review 682t1 B2: a month word or a "Sun" with no comma at [index] that another month follows is a name, not the date
    // ("Connecticut Sun Aug 15", "Smith vs May Nov 29"): one date has one month. #1130: a month word that a weekday or a
    // numeric date follows is a name too ("Smith vs May Sat 7:00PM"): a date writes neither after its month.
    private fun isNameBeforeDate(tokens: List<String>, index: Int): Boolean {
        val token = bare(tokens[index])
        val nameLike = token in MONTHS || (token == "sun" && !tokens[index].endsWith(','))
        if (!nameLike) return false
        val next = bare(tokens.getOrNull(index + 1) ?: "")
        if (token in MONTHS && (next in WEEKDAYS || next == "sun" || NUMERIC_DATE.matches(next))) return true
        return (index + 1 until tokens.size).any { bare(tokens[it]) in MONTHS }
    }

    // A plain number at [index] that is no day of a date: a club's own number ("Racing 92", "Schalke 04 Sep 27"). A day is
    // 1-31 written before its month with no day after the month ("27 SEP 3:00PM").
    private fun isClubNumber(tokens: List<String>, index: Int): Boolean {
        val token = bare(tokens[index])
        if (token.isEmpty() || !token.all(Char::isDigit)) return false
        val value = token.toIntOrNull() ?: return true
        // A year ("2026 Dec 07") is part of the date.
        if (token.length == 4 && value in 1900..2099) return false
        if (value !in 1..31) return true
        val month = bare(tokens.getOrNull(index + 1) ?: "")
        val after = bare(tokens.getOrNull(index + 2) ?: "")
        val dayAfterMonth = after.isNotEmpty() && after.length <= 2 && after.all(Char::isDigit)
        return month !in MONTHS || dayAfterMonth
    }

    /**
     * live.36 T1 (#984 step 2, [SportsLiveTitleCleanup]): [text] without a date and time glued to its end with no "@" or
     * "at" ("Lamar vs VCU Dec 07 7:00PM ET", "IOWA vs MICHIGAN STATE OCT 19 7:00 PM ET"): the longest run of date/time
     * words at the end, only when it holds a clock AND a month or a weekday, so a club's number ("Racing 92", "Hannover
     * 96") or a bare clock is never cut. The run never begins with a zone word, so a side named by one ("UK" for
     * Kentucky) stays.
     */
    internal fun withoutGluedDateTail(text: String): String {
        if (text.none(Char::isDigit)) return text
        val tokens = text.trimEnd().split(' ', '	')
        var start = tokens.size
        while (start > 0 && isDateWord(tokens, start - 1)) start--
        while (start < tokens.size && bare(tokens[start]).let { it.isEmpty() || it in ZONES || isClubNumber(tokens, start) || isNameBeforeDate(tokens, start) }) start++
        if (start == 0 || start == tokens.size) return text
        val run = tokens.subList(start, tokens.size).map(::bare)
        if (run.none { CLOCK.matches(it) } || run.none { it in MONTHS || it in WEEKDAYS || it == "sun" }) return text
        return tokens.subList(0, start).joinToString(" ").trimEnd().ifEmpty { text }
    }
}
