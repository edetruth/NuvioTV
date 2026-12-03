package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveDupes
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.squareup.moshi.JsonReader
import okio.Buffer

/**
 * The live.29 truth thresholds (plan §2.5), every default today's value; the feed lab tunes them. An optional bundled
 * `assets/sportslive/truth-config.json` (`{"v":1, ...}`) may override some: a bad file, another version or a value out
 * of range gives the defaults ([parse]). Nothing reads this under the classic Live Now; step 3 moves the matcher onto it.
 */
data class SportsLiveTruthConfig(
    /** The matcher's window around a timed card's start. */
    val matcherWindowMs: Long = ScoreMatcher.WINDOW_MS,
    val matcherStrong: Int = ScoreMatcher.STRONG,
    val matcherWeak: Int = ScoreMatcher.WEAK,
    val matcherMinScore: Int = ScoreMatcher.MIN_TOTAL,
    val matcherBothStrong: Int = ScoreMatcher.BOTH_STRONG,
    val matcherTieBreakMs: Long = ScoreMatcher.TIE_BREAK_MS,
    /** Step 3's margin veto (best − second below this: abstain). 1: only an exact tie abstains. */
    val marginMin: Int = 1,
    /** Teamless series recognised as events (step 3). */
    val series: List<String> = DEFAULT_SERIES,
    /** Unattached two-sided copies merge within this of each other's start (#485). */
    val mergeWindowMs: Long = SportsLiveDupes.WINDOW_MS,
    val mergeOverlapMin: Double = 0.6,
    /** A sport's cap past its start (ESPN sport → ms); a sport not listed keeps SportsLiveLiveDuration's. */
    val sportCapMs: Map<String, Long> = emptyMap(),
    /** An untimed live row is thought over this long after it was first seen. */
    val untimedMaxMs: Long = 4 * HOUR_MS,
    /**
     * #751: a covered live row with no start that ESPN has given no answer of its own (never matched, never confirmed
     * unmatched: its board over the budget or not asked) reads as an Other stream this long after it first needed one,
     * never Probably live for its whole [untimedMaxMs].
     */
    val startlessAnswerMaxMs: Long = 5 * MINUTE_MS,
    /** An unconfirmed live row whose own start is at most this far ahead is "not started yet". */
    val startAheadTrustMs: Long = 3 * HOUR_MS,
    /** #503: a start ahead by a multiple of this (and at least [zoneSuspectMinMs]) is a zone error suspect. */
    val zoneSuspectStepMs: Long = 15 * MINUTE_MS,
    val zoneSuspectMinMs: Long = HOUR_MS,
    /** A covered row waits at most this long for its league's first answer (G14). */
    val checkingMaxMs: Long = 4_000L,
    /** A game last served IN stays confirmed this long while its feed is silent or failing (#490). */
    val liveHoldMs: Long = 3 * MINUTE_MS,
    /** Back from the player: the game just watched keeps its status until the first answer, at most this long (G8). */
    val returnGraceMs: Long = 10_000L,
    /** Every ESPN feed in use failing this long: the spine is DOWN (#489). Two missed live polls. */
    val spineDownAfterMs: Long = MINUTE_MS,
    /** Leagues a no-match means "not a game" in (closed world); null: every mapped league. */
    val closedWorldLeagues: Set<String>? = null,
    /** Feeds polled at once, at most (#494, D4). */
    val maxFeeds: Int = LiveScoresRepository.MAX_FEEDS,
    /** Live-coverage stream words (RedZone, Court 1, ...): Live Now's Channels lane (G10). */
    val liveCoverageWords: List<String> = DEFAULT_LIVE_COVERAGE_WORDS
) {
    companion object {
        private const val MINUTE_MS = 60_000L
        private const val HOUR_MS = 60 * MINUTE_MS
        const val VERSION = 1

        val DEFAULT_SERIES = listOf(
            "f1", "motogp", "nascar-cup", "nascar-xfinity", "indycar", "ufc", "pfl", "pga", "lpga", "liv"
        )
        /** Whole words; " #" at the end needs a number there ([SportsLiveTruth.isLiveCoverage]). */
        val DEFAULT_LIVE_COVERAGE_WORDS = listOf(
            "redzone", "red zone", "simulcast", "multiplex", "whip-around", "whiparound", "court #", "centre court",
            "center court", "table #", "featured groups", "featured group"
        )

        val DEFAULT = SportsLiveTruthConfig()

        /**
         * [text]'s overrides of [DEFAULT]: only `"v": 1` files; unknown names are skipped; a duration or count that is not
         * positive keeps its default. Null, unreadable or another version: [DEFAULT].
         */
        fun parse(text: String?): SportsLiveTruthConfig {
            if (text.isNullOrBlank()) return DEFAULT
            return try {
                read(text)
            } catch (e: Exception) {
                DEFAULT
            }
        }

        private fun read(text: String): SportsLiveTruthConfig {
            val r = JsonReader.of(Buffer().writeUtf8(text))
            val longs = HashMap<String, Long>()
            val ints = HashMap<String, Int>()
            val lists = HashMap<String, List<String>>()
            var mergeOverlap: Double? = null
            var caps: Map<String, Long>? = null
            var version: Int? = null
            r.beginObject()
            while (r.hasNext()) {
                val name = r.nextName()
                // A field written as null keeps its default; the rest of the file still counts (review S10).
                if (r.peek() == JsonReader.Token.NULL) {
                    r.nextNull<Unit>()
                    continue
                }
                when (name) {
                    "v" -> version = r.nextInt()
                    in LONG_FIELDS -> longs[name] = r.nextLong()
                    in INT_FIELDS -> ints[name] = r.nextInt()
                    in LIST_FIELDS -> lists[name] = strings(r)
                    "mergeOverlapMin" -> mergeOverlap = r.nextDouble()
                    "sportCapMs" -> caps = longMap(r)
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (version != VERSION) return DEFAULT
            fun long(name: String, default: Long) = longs[name]?.takeIf { it > 0 } ?: default
            fun int(name: String, default: Int) = ints[name]?.takeIf { it > 0 } ?: default
            fun list(name: String, default: List<String>) = lists[name]?.takeIf { it.isNotEmpty() } ?: default
            val d = DEFAULT
            return d.copy(
                matcherWindowMs = long("matcherWindowMs", d.matcherWindowMs),
                matcherStrong = int("matcherStrong", d.matcherStrong),
                matcherWeak = int("matcherWeak", d.matcherWeak),
                matcherMinScore = int("matcherMinScore", d.matcherMinScore),
                matcherBothStrong = int("matcherBothStrong", d.matcherBothStrong),
                matcherTieBreakMs = long("matcherTieBreakMs", d.matcherTieBreakMs),
                marginMin = int("marginMin", d.marginMin),
                series = list("series", d.series),
                mergeWindowMs = long("mergeWindowMs", d.mergeWindowMs),
                mergeOverlapMin = mergeOverlap?.takeIf { it > 0.0 && it <= 1.0 } ?: d.mergeOverlapMin,
                sportCapMs = caps?.filterValues { it > 0 } ?: d.sportCapMs,
                untimedMaxMs = long("untimedMaxMs", d.untimedMaxMs),
                startlessAnswerMaxMs = long("startlessAnswerMaxMs", d.startlessAnswerMaxMs),
                startAheadTrustMs = long("startAheadTrustMs", d.startAheadTrustMs),
                zoneSuspectStepMs = long("zoneSuspectStepMs", d.zoneSuspectStepMs),
                zoneSuspectMinMs = long("zoneSuspectMinMs", d.zoneSuspectMinMs),
                checkingMaxMs = long("checkingMaxMs", d.checkingMaxMs),
                liveHoldMs = long("liveHoldMs", d.liveHoldMs),
                returnGraceMs = long("returnGraceMs", d.returnGraceMs),
                spineDownAfterMs = long("spineDownAfterMs", d.spineDownAfterMs),
                closedWorldLeagues = lists["closedWorldLeagues"]?.toSet() ?: d.closedWorldLeagues,
                maxFeeds = int("maxFeeds", d.maxFeeds),
                liveCoverageWords = list("liveCoverageWords", d.liveCoverageWords)
            )
        }

        private val LONG_FIELDS = setOf(
            "matcherWindowMs", "matcherTieBreakMs", "mergeWindowMs", "untimedMaxMs", "startAheadTrustMs", "zoneSuspectStepMs",
            "zoneSuspectMinMs", "checkingMaxMs", "liveHoldMs", "returnGraceMs", "spineDownAfterMs", "startlessAnswerMaxMs"
        )
        private val INT_FIELDS = setOf("matcherStrong", "matcherWeak", "matcherMinScore", "matcherBothStrong", "marginMin", "maxFeeds")
        private val LIST_FIELDS = setOf("series", "closedWorldLeagues", "liveCoverageWords")

        private fun strings(r: JsonReader): List<String> {
            val out = ArrayList<String>()
            r.beginArray()
            while (r.hasNext()) {
                if (r.peek() == JsonReader.Token.NULL) r.nextNull<Unit>() else out += r.nextString()
            }
            r.endArray()
            return out
        }

        private fun longMap(r: JsonReader): Map<String, Long> {
            val out = HashMap<String, Long>()
            r.beginObject()
            while (r.hasNext()) {
                val sport = r.nextName()
                if (r.peek() == JsonReader.Token.NULL) r.nextNull<Unit>() else out[sport] = r.nextLong()
            }
            r.endObject()
            return out
        }
    }
}
