package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineStatus

/**
 * live.29 "Trust what's live" (#367): the types of the one truth pass (plan `plan-live29-espn-first.md` §1). The pass
 * itself (step 4), its hub (step 5) and the surfaces (steps 6-8) build on these; nothing reads them under the classic
 * Live Now yet.
 *
 * Red dot, red bar, score slot and the word LIVE only for [TruthStatus.Confirmed.Live].
 */
sealed interface TruthStatus {
    /** ESPN's served (delayed, watch-masked) state of the game the row is attached to. */
    sealed interface Confirmed : TruthStatus {
        data object Live : Confirmed
        data object Pre : Confirmed
        data object Final : Confirmed
        /**
         * Postponed, cancelled, delayed or suspended; [mayResume]: delayed/suspended (it can still be played today).
         * [wasIn]: seen in play before (a delay in play reads "Delayed" under LIVE; a pre-game delay under Starting soon).
         */
        data class Off(val text: String?, val mayResume: Boolean, val wasIn: Boolean = false) : Confirmed
    }

    /** A covered league that has not answered yet, for at most [SportsLiveTruthConfig.checkingMaxMs]. Never counted live. */
    data class Checking(val untilMs: Long) : TruthStatus

    /** Not confirmed by ESPN; shown by start time. */
    sealed interface Probably : TruthStatus {
        /** [eventContext]: a teamless event's name ("UFC 310", "Brazilian Grand Prix"); null for a two-sided game. */
        data class Live(val eventContext: String? = null) : Probably
        /** [atMs]: when it was thought over (the threshold passed, or the dead link's check); null when not known. */
        data class Ended(val signal: EndSignal, val atMs: Long? = null) : Probably
        data class NotStarted(val startMs: Long) : Probably
    }
}

/** Why an unconfirmed row is thought over. */
enum class EndSignal { SPORT_CAP, OVERDUE, NO_LINK, DEAD_LINK, UNTIMED_MAX }

/**
 * Why a row has its status (plan §1.4, G3): picks the stage line and More… "Why probably?" text. Every code maps to one
 * text; a covered league never reads "No live score feed for this league".
 */
enum class WhyCode {
    /** Attached to an ESPN game: its served state. */
    ATTACHED,
    /** No ESPN feed covers the league. */
    UNCOVERED,
    /** A covered league answered without the game; two sides and a timed start in range (D1, #488). */
    COVERED_NO_MATCH,
    /** A covered league answered without it, and it is not a game by the D1 rule: Other streams. */
    CLOSED_WORLD,
    /** Last seen in play, its feed silent longer than [SportsLiveTruthConfig.liveHoldMs] (#490). */
    HOLD_EXPIRED,
    /** ESPN unreachable (#489): covered rows by the uncovered rules. */
    SPINE_DOWN,
    /** A teamless known event (race, fight card, golf round): never Confirmed in live.29. */
    TEAMLESS_EVENT,
    /** Listed live with no start time. */
    NO_START,
    /** Listed live with a start an exact 15-minute multiple ahead (zone error suspect, #503). */
    ZONE_SUSPECT
}

/** The spine's health (#489): UP, WARMING (nothing answered yet), DEGRADED (some feeds fail), DOWN (all fail for a while). */
enum class SpineState { UP, WARMING, DEGRADED, DOWN }

/** One session of a multi-session event (a race weekend's practice, a golf round); filled in step 10 (#368). */
data class SpineSession(val name: String, val state: ScoreState, val startMs: Long?)

/**
 * One ESPN schedule entry of the spine (league x ESPN day). [sides] null for a teamless event; [sessions] null until
 * step 10 fills them.
 */
data class SpineEvent(
    val eventId: String,
    val league: EspnLeague,
    val state: ScoreState,
    val startMs: Long?,
    val sides: Pair<String, String>?,
    val eventName: String?,
    val sessions: List<SpineSession>? = null
)

/** One row's truth. [primaryKey] is its UI identity, stable for the session; [gameKey] is for dedupe and marks only. */
data class TruthGame(
    val primaryKey: String,
    val gameKey: GameKey,
    val legacyKeys: Set<String>,
    val event: SpineEvent?,
    val status: TruthStatus,
    val why: WhyCode,
    val startMs: Long?,
    val startKnown: Boolean,
    /**
     * What the clock alone turns this status into, earliest first, each strictly later than the pass that built it
     * ([TruthSnapshot.at] applies the ones due). Never [TruthStatus.Confirmed.Live]: only a served IN is red.
     */
    val turns: List<TruthTurn> = emptyList(),
    /**
     * live.29 #581 (review #524a L3): when the game was first seen over, the one end time every surface's linger counts from
     * (Live now's rows, the panel, Home, the dual picker): an ESPN final's first sighting by the pass (or the
     * remembered final's time), a remembered final's release for this profile (also while its [turns] still hold it back),
     * a Probably ended with no time of its own ([TruthStatus.Probably.Ended.atMs] null) first seen. Null otherwise.
     */
    val endedAtMs: Long? = null
)

/**
 * #793: an over answer served for a row ([status]), its attach ([attachment]) and when the pass first saw it ([atMs]).
 * #801: [lastServedMs] is the last pass ESPN served it fresh (the age bound of a start-less row counts from there).
 */
data class KeptOver(val status: SpineStatus, val attachment: SpineAttachment?, val atMs: Long, val lastServedMs: Long = atMs)

/** At [atMs] the row's status becomes [status], by the clock alone. */
data class TruthTurn(val atMs: Long, val status: TruthStatus)

/**
 * The truth pass's output for one profile, read through `at(nowMs)` (step 4). [nextChangeAtMs]: when a status turns by
 * the clock alone; always later than [builtAtMs] by at least [TruthMemory.MIN_WAKE_MS], null when nothing will.
 */
data class TruthSnapshot(
    val builtAtMs: Long,
    val profileId: Int?,
    val spineState: SpineState,
    val games: Map<String, TruthGame>,
    val otherStreams: Set<String> = emptySet(),
    val channels: Set<String> = emptySet(),
    val leagueStreams: Map<String, Set<String>> = emptyMap(),
    val nextChangeAtMs: Long? = null
) {
    /**
     * This snapshot read at [nowMs] (plan §1.5, F8): the clock turns that are due applied, and a confirmed live game
     * no pass refreshed for two holds aged out (Checking, then Probably live in place). Cheap and pure: every surface reads
     * through it, so a snapshot that stopped hours ago never paints a stale red. See [SportsLiveTruth.at].
     */
    fun at(nowMs: Long, config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT): TruthSnapshot =
        SportsLiveTruth.at(this, nowMs, config)

    companion object {
        /** Before anything is known (cold open, a profile switch). */
        fun warming(nowMs: Long, profileId: Int?) = TruthSnapshot(nowMs, profileId, SpineState.WARMING, emptyMap())
    }
}

/**
 * What the truth pass remembers between runs, per profile (F11). Only [firstSeenUntimed] is kept on disk (step 4), so an
 * untimed row is not "live again for 4 h" after every restart; the rest rebuilds from the first answers.
 */
data class TruthMemory(
    /** Event id → when its served state was last IN. */
    val lastInAt: Map<String, Long> = emptyMap(),
    /** Event ids once seen IN (a later OFF is "Delayed" in play, not a pre-game delay). */
    val wasIn: Set<String> = emptySet(),
    /** Stream key → when a covered row was first tracked (for [TruthStatus.Checking]). */
    val trackedSince: Map<String, Long> = emptyMap(),
    /** Stream key → when an untimed live row was first seen (for [SportsLiveTruthConfig.untimedMaxMs]). */
    val firstSeenUntimed: Map<String, Long> = emptyMap(),
    /** Stream key → the ESPN event it was last served IN on, while the row is listed (a silence past the hold: #490). */
    val attachedTo: Map<String, String> = emptyMap(),
    /**
     * Stream key → its last attach while served in play (review F10): a silent hold, whose card the repository no longer
     * attaches, keeps its GameKey and event.
     */
    val lastAttachment: Map<String, SpineAttachment> = emptyMap(),
    /** Stream key → when the pass first saw it over with no time of its own ([TruthGame.endedAtMs], live.29 #581). */
    val endedSince: Map<String, Long> = emptyMap(),
    /**
     * #793: stream key -> the last over answer the pass was served for it (an ESPN final, or postponed/cancelled with no
     * resume). Judged from while nothing is served for the row (the player in front polls no board): a final is never
     * forgotten into Probably live. Kept only while the row is listed and not under Off; any new answer replaces it.
     */
    val servedOver: Map<String, KeptOver> = emptyMap()
) {
    companion object {
        /** The least wait before a clock-driven change: a wake never re-arms at once (the #419 class). */
        const val MIN_WAKE_MS = 1_000L

        /**
         * The next wake among [candidates] (when statuses turn), keeping only those strictly later than [nowMs] and
         * flooring at [nowMs] + [MIN_WAKE_MS]; null when none is ahead (nothing more to do: no further work).
         */
        fun nextWake(nowMs: Long, candidates: Iterable<Long?>): Long? =
            candidates.filterNotNull().filter { it > nowMs }.minOrNull()?.coerceAtLeast(nowMs + MIN_WAKE_MS)

        /** [firstSeenUntimed] as stored text, one "atMs,key" line each (the key last: it may hold commas). */
        fun encodeUntimed(firstSeenUntimed: Map<String, Long>): String =
            firstSeenUntimed.entries.filter { '\n' !in it.key && '\r' !in it.key }.joinToString("\n") { (key, at) -> "$at,$key" }

        /** Reads [encodeUntimed]'s text; a line it cannot read is skipped. */
        fun decodeUntimed(stored: String?): Map<String, Long> =
            stored.orEmpty().lineSequence().mapNotNull { line ->
                val at = line.substringBefore(',', "").toLongOrNull() ?: return@mapNotNull null
                val key = line.substringAfter(',', "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                key to at
            }.toMap()

        /** The memory a cold open starts from: only the untimed rows' first sightings survive a restart (F11). */
        fun restored(stored: String?): TruthMemory = TruthMemory(firstSeenUntimed = decodeUntimed(stored))
    }
}
