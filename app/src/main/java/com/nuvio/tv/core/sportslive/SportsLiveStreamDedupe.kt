package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Stream
import java.util.Locale

/**
 * #704: a source sometimes lists one link twice, plain and with a decoration (a leading or trailing emoji or marker:
 * "720p" and "720p [bolt]"). The picker counts and the "all links agree" hint read the list after this, so a doubled link
 * counts once. Two links are the same when they come from one source and their text is the same once decorations
 * (symbols, emoji, joiners) are removed, and they either name one target or are written differently only by a decoration.
 * Links written exactly alike with different targets stay (two real servers), as do notices, other sources' copies and
 * names with nothing but symbols or no letter to compare. The first copy is kept.
 */
object SportsLiveStreamDedupe {

    fun dedupe(streams: List<Stream>, keep: (Stream) -> Boolean = { false }, isNotice: (Stream) -> Boolean): List<Stream> {
        val kept = ArrayList<Stream>(streams.size)
        val byKey = HashMap<String, MutableList<Stream>>()
        // [keep] (the link playing) is never dropped: its twins are, whichever comes first.
        val keepers = streams.filter { !isNotice(it) && keep(it) }
        for (stream in keepers) textKey(stream)?.let { byKey.getOrPut(it) { mutableListOf() } += stream }
        for (stream in streams) {
            if (isNotice(stream) || stream in keepers) {
                kept += stream
                continue
            }
            val key = textKey(stream)
            val twins = key?.let { byKey[it] }
            if (key != null && twins != null && twins.any { isCopy(it, stream) }) continue
            kept += stream
            if (key != null) byKey.getOrPut(key) { mutableListOf() } += stream
        }
        return if (kept.size == streams.size) streams else kept
    }

    private fun isCopy(kept: Stream, stream: Stream): Boolean =
        target(kept) == target(stream).takeIf { it.isNotEmpty() } || rawText(kept) != rawText(stream)

    private fun target(s: Stream): String =
        listOfNotNull(s.url, s.externalUrl, s.infoHash, s.ytId).joinToString("|").trim()

    private fun rawText(s: Stream): String = listOfNotNull(s.name, s.title, s.description).joinToString("\n")

    /** The source plus the undecorated text, or null when no letter or digit is left to compare. */
    private fun textKey(s: Stream): String? {
        val text = undecorated(rawText(s))
        return if (text.any(Char::isLetterOrDigit)) "${s.addonName}\u0000$text" else null
    }

    private fun undecorated(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val decoration = type == Character.OTHER_SYMBOL.toInt() || type == Character.MODIFIER_SYMBOL.toInt() ||
                type == Character.FORMAT.toInt() || cp in 0xFE00..0xFE0F
            sb.appendCodePoint(if (decoration) ' '.code else cp)
        }
        return sb.toString().lowercase(Locale.ROOT).split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString(" ")
            .trim { !it.isLetterOrDigit() }
    }
}
