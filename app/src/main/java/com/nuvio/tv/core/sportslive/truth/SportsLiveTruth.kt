package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.SportsLiveLiveDuration
import com.nuvio.tv.core.sportslive.SportsLiveOtherEvents
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind

/**
 * What the truth pass reads for one profile at one moment (plan §1.2). Everything ESPN says comes in SERVED: after the
 * score delay, the watched game's hold and mask (F2), and the #490 hold ([com.nuvio.tv.core.sportslive.scores.SpineHold]),
 * so a status never runs ahead of the picture or the chip.
 */
data class TruthInputs(
    val profileId: Int?,
    /** The bounded rows (plan §5): live-listed rows and upcoming rows inside the spine window; merged cards, primaries only. */
    val rows: List<SportsLiveItem>,
    /** Card key → served status, through [com.nuvio.tv.core.sportslive.scores.SpineHold.apply] (its memory is the pass's). */
    val served: Map<String, SpineStatus> = emptyMap(),
    /** Card key → the one attach ([com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.attachments]). */
    val attachments: Map<String, SpineAttachment> = emptyMap(),
    /** How each league's ESPN board stands ([com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.spineFeeds]). */
    val feeds: Map<EspnLeague, SpineFeedCondition> = emptyMap(),
    /** Card keys every feed answered afresh without ([com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.unmatched]). */
    val unmatched: Set<String> = emptySet(),
    val spineState: SpineState = SpineState.UP,
    /** Scores Off ("C-start", step 2c): no wait for a feed, no remembered final ever shown, every row may be estimated. */
    val scoresOff: Boolean = false,
    /** The profile's score delay: a remembered final counts only this long after it was first seen (G1). */
    val delayMs: Long = 0L,
    /** Card key → when its final was first seen (remembered finals, device-wide; gated here per profile). */
    val rememberedFinals: Map<String, Long> = emptyMap(),
    /** Card key → when its link check found every link dead. */
    val deadLinks: Map<String, Long> = emptyMap(),
    /** Card keys whose link check found no link at all. */
    val noLinks: Set<String> = emptySet(),
    /** Card keys with links found recently: never ended by the sport cap. */
    val recentLinks: Set<String> = emptySet(),
    /** Card keys a stateful check found no game ([com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames]): Other streams. */
    val notGames: Set<String> = emptySet()
)

/**
 * live.29 step 4: the one truth pass (plan §1.4). Pure: the same inputs, memory, config and clock give the same snapshot.
 *
 * Red LIVE ([TruthStatus.Confirmed.Live]) comes only from a served IN (or a final the delay still holds back, G1) while the
 * spine is not DOWN; nothing else, and no clock turn, ever makes a row red. Every other row is shown by its start time:
 * Checking (a covered league not answered yet, at most [SportsLiveTruthConfig.checkingMaxMs]), Probably live, Probably
 * not started, Probably ended. Each clock-driven change is a [TruthTurn] on its row, and the snapshot's
 * [TruthSnapshot.nextChangeAtMs] is the next one: the hub wakes once then, and a pass with no turns ahead wants no wake.
 *
 * Rows it does not judge (a row neither listed live nor timed, a replay) are in no set: Upcoming's own rules keep them.
 */
object SportsLiveTruth {

    /** The pass's snapshot and the memory to hand to the next pass. */
    data class Result(val snapshot: TruthSnapshot, val memory: TruthMemory)

    /** Kept first sightings of untimed rows, at most (persisted beside the list snapshot). */
    const val MAX_UNTIMED = 2_000

    fun compute(inputs: TruthInputs, memory: TruthMemory, config: SportsLiveTruthConfig, nowMs: Long): Result {
        val games = LinkedHashMap<String, TruthGame>()
        val others = LinkedHashSet<String>()
        val channels = LinkedHashSet<String>()
        val next = Memory(memory)
        for (row in inputs.rows) {
            val key = row.streamKey
            if (row.isChannel) {
                channels += key
                continue
            }
            when (val verdict = judge(row, inputs, memory, config, nowMs, next)) {
                is Verdict.Game -> games[key] = verdict.game
                Verdict.Other -> others += key
                Verdict.Skip -> Unit
            }
        }
        val listed = inputs.rows.mapTo(HashSet()) { it.streamKey }
        val snapshot = TruthSnapshot(
            builtAtMs = nowMs,
            profileId = inputs.profileId,
            spineState = inputs.spineState,
            games = games,
            otherStreams = others,
            channels = channels,
            nextChangeAtMs = TruthMemory.nextWake(nowMs, games.values.flatMap { game -> game.turns.map { it.atMs } })
        )
        return Result(snapshot, next.build(memory, listed, config, nowMs))
    }

    /**
     * [snapshot] read at [nowMs] ([TruthSnapshot.at]): each row's due turns applied, and a [TruthStatus.Confirmed.Live] no
     * pass refreshed for two holds (the hub stopped: a TV process lives for days) turned Checking for
     * [SportsLiveTruthConfig.checkingMaxMs], then Probably live (HOLD_EXPIRED), in place. Never makes a row red.
     */
    fun at(snapshot: TruthSnapshot, nowMs: Long, config: SportsLiveTruthConfig): TruthSnapshot {
        if (nowMs <= snapshot.builtAtMs) return snapshot
        val staleAfter = snapshot.builtAtMs + 2 * config.liveHoldMs
        var changed = false
        val games = snapshot.games.mapValues { (_, game) ->
            aged(game, nowMs, staleAfter, config).also { if (it !== game) changed = true }
        }
        if (!changed) return snapshot
        val next = TruthMemory.nextWake(nowMs, games.values.flatMap { game -> game.turns.map { it.atMs } })
        return snapshot.copy(games = games, nextChangeAtMs = next)
    }

    private fun aged(game: TruthGame, nowMs: Long, staleAfter: Long, config: SportsLiveTruthConfig): TruthGame {
        if (game.status == TruthStatus.Confirmed.Live) {
            if (nowMs <= staleAfter) return game
            val until = staleAfter + config.checkingMaxMs
            val later = TruthStatus.Probably.Live()
            return if (nowMs < until) {
                game.copy(status = TruthStatus.Checking(until), why = WhyCode.HOLD_EXPIRED, turns = listOf(TruthTurn(until, later)))
            } else {
                game.copy(status = later, why = WhyCode.HOLD_EXPIRED, turns = emptyList())
            }
        }
        val due = game.turns.lastOrNull { it.atMs <= nowMs } ?: return game
        return game.copy(status = due.status, turns = game.turns.filter { it.atMs > nowMs })
    }

    private sealed interface Verdict {
        data class Game(val game: TruthGame) : Verdict
        data object Other : Verdict
        data object Skip : Verdict
    }

    /** The memory the pass builds as it goes; [build] prunes it to the rows still listed. */
    private class Memory(previous: TruthMemory) {
        val wasIn = HashSet(previous.wasIn)
        val attachedTo = HashMap<String, String>()
        val trackedSince = HashMap<String, Long>()
        val untimed = HashMap(previous.firstSeenUntimed)

        fun build(previous: TruthMemory, listed: Set<String>, config: SportsLiveTruthConfig, nowMs: Long): TruthMemory {
            // An untimed row that left the list keeps its first sighting while it could still be live, so leaving and
            // coming back (a catalog refresh, a restart) never makes it "live again for 4 h".
            untimed.entries.removeAll { (key, at) -> key !in listed && nowMs - at > config.untimedMaxMs }
            val kept = if (untimed.size <= MAX_UNTIMED) untimed else untimed.entries.sortedByDescending { it.value }
                .take(MAX_UNTIMED).associate { it.key to it.value }
            return previous.copy(wasIn = wasIn, trackedSince = trackedSince, firstSeenUntimed = HashMap(kept), attachedTo = attachedTo)
        }
    }

    private fun judge(
        row: SportsLiveItem,
        inputs: TruthInputs,
        memory: TruthMemory,
        config: SportsLiveTruthConfig,
        nowMs: Long,
        next: Memory
    ): Verdict {
        if (row.kind == SportsLiveKind.REPLAY) return Verdict.Skip
        val key = row.streamKey
        val served = inputs.served[key]?.takeIf { it.state != ScoreState.UNKNOWN }
        val attachment = inputs.attachments[key]
        val down = inputs.spineState == SpineState.DOWN
        if (served != null) {
            // Only a game last served in play can fall silent (#490); a final or a postponement served is an answer.
            if (served.inPlay()) {
                next.attachedTo[key] = served.eventId
                next.wasIn += served.eventId
            }
        } else {
            memory.attachedTo[key]?.let { next.attachedTo[key] = it }
        }
        val timedStart = SportsLiveEndedGames.timedStart(row)
        val gameKey = attachment?.let { GameKey.espn(it.eventId, it.league, it.leagueSlug) } ?: GameKey.of(row)
        val event = if (served != null && attachment != null) {
            SpineEvent(served.eventId, attachment.league, served.state, served.startMs, sides = null, eventName = null)
        } else {
            null
        }
        fun game(status: TruthStatus, why: WhyCode, startMs: Long?, startKnown: Boolean, turns: List<TruthTurn> = emptyList()) =
            Verdict.Game(TruthGame(key, gameKey, GameKey.legacyKeys(row), event, status, why, startMs, startKnown, turns))

        // 1. ESPN's served state (a title rule never overrules ESPN). Under DOWN only red is withheld (no red anywhere);
        //    a served PRE, final or postponement is still ESPN's last word.
        if (served != null) {
            confirmed(served, next.wasIn)?.takeUnless { down && it == TruthStatus.Confirmed.Live }?.let { status ->
                val start = served.startMs ?: timedStart
                return game(status, WhyCode.ATTACHED, start, start != null)
            }
        } else if (isNotGame(row, inputs)) {
            return Verdict.Other
        }

        // 2. A remembered final (device-wide), counted for this profile only after its delay; never under Off (C-start).
        val finalAt = inputs.rememberedFinals[key]?.takeIf { !inputs.scoresOff }
        val finalShownAt = finalAt?.plus(inputs.delayMs)
        if (finalShownAt != null && nowMs >= finalShownAt) {
            return game(TruthStatus.Confirmed.Final, WhyCode.ATTACHED, timedStart, timedStart != null)
        }

        // 3. Not confirmed: shown by start time.
        val teamless = row.teams == null && row.alternates.all { it.teams == null }
        val leagues = SpineBudget.leaguesOf(listOf(row)).map { it.league }
        val covered = !teamless && (leagues.isNotEmpty() || served != null || attachment != null)
        if (covered) next.trackedSince[key] = memory.trackedSince[key] ?: nowMs
        // ESPN saw it in play and serves it no more past the hold (#490); under Off a drop is the clock end, no silence.
        val holdExpired = served == null && !inputs.scoresOff && memory.attachedTo[key]?.let { it in memory.wasIn } == true
        val condition = SpineFeedCondition.merge(leagues.mapNotNull { inputs.feeds[it] })
        val unmatched = key in inputs.unmatched
        val why = when {
            teamless -> WhyCode.TEAMLESS_EVENT
            !covered -> WhyCode.UNCOVERED
            down -> WhyCode.SPINE_DOWN
            holdExpired -> WhyCode.HOLD_EXPIRED
            unmatched -> WhyCode.COVERED_NO_MATCH
            condition == SpineFeedCondition.FAILING || condition == SpineFeedCondition.WAITING -> WhyCode.SPINE_DOWN
            else -> WhyCode.COVERED_NO_MATCH
        }
        // A covered league that has not answered yet: Checking for a moment (never under Off: no wait applies there).
        val checkingUntil = (next.trackedSince[key] ?: nowMs) + config.checkingMaxMs
        val waiting = covered && served == null && !down && !holdExpired && !unmatched && !inputs.scoresOff &&
            condition == SpineFeedCondition.WAITING && nowMs < checkingUntil
        // Classic's estimate gate: Off, a league no feed covers, a confirmed no-match, ESPN down; never a game ESPN saw in play.
        val estimable = row.kind == SportsLiveKind.EVENTS &&
            (inputs.scoresOff || (!holdExpired && (!covered || down || unmatched)))
        val context = if (teamless) TruthStatus.Probably.Live(row.displayName) else TruthStatus.Probably.Live()
        val listedLive = row.isLive
        val finalTurn = finalShownAt?.let { TruthTurn(it, TruthStatus.Confirmed.Final) }

        val zoneSuspect = timedStart != null && timedStart > nowMs && listedLive && !row.liveByClock &&
            timedStart - nowMs >= config.zoneSuspectMinMs && timedStart % config.zoneSuspectStepMs == 0L
        if (timedStart == null || zoneSuspect) {
            if (!listedLive) return Verdict.Skip
            // A covered league answered without it and it has no timed start: not a game by D1 (closed world).
            val closed = config.closedWorldLeagues?.let { set -> leagues.any { it.path in set } } ?: true
            if (covered && unmatched && closed && !down && !holdExpired) return Verdict.Other
            val first = next.untimed.getOrPut(key) { nowMs }
            val ends = listOf(first + config.untimedMaxMs to TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, first + config.untimedMaxMs))
            val untimedWhy = when (why) {
                WhyCode.TEAMLESS_EVENT, WhyCode.SPINE_DOWN, WhyCode.HOLD_EXPIRED -> why
                else -> if (zoneSuspect) WhyCode.ZONE_SUSPECT else WhyCode.NO_START
            }
            val (status, turns) = live(context, ends, row, inputs, nowMs, waiting, checkingUntil)
            return game(status, untimedWhy, null, startKnown = false, turns = withFinal(turns, finalTurn))
        }

        val cap = capOf(row, attachment?.league ?: leagues.firstOrNull(), config)
        val length = if (estimable) SportsLiveGameLength.of(row) else null
        val ends = buildList<Pair<Long, TruthStatus.Probably.Ended>> {
            if (length != null) add(timedStart + length to TruthStatus.Probably.Ended(EndSignal.OVERDUE, timedStart + length))
            if (key !in inputs.recentLinks) add(timedStart + cap to TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, timedStart + cap))
        }.sortedBy { it.first }
        if (timedStart > nowMs) {
            // Not started yet: listed live early, it turns Probably live at its start (then ends by the clock).
            val turns = if (listedLive) listOf(TruthTurn(timedStart, context)) + ends.map { TruthTurn(it.first, it.second) } else emptyList()
            return game(TruthStatus.Probably.NotStarted(timedStart), why, timedStart, true, withFinal(turns, finalTurn))
        }
        // Its start passed and nobody lists it live: a late start, still waiting.
        if (!listedLive) return game(TruthStatus.Probably.NotStarted(timedStart), why, timedStart, true, withFinal(emptyList(), finalTurn))
        val (status, turns) = live(context, ends, row, inputs, nowMs, waiting, checkingUntil)
        return game(status, why, timedStart, true, withFinal(turns, finalTurn))
    }

    /**
     * A row thought live by its listing: ended once the first of [ends] has passed (or its link check says so), else
     * Probably live ([context]) with its ends as turns; while its covered league has not answered, Checking first.
     */
    private fun live(
        context: TruthStatus.Probably.Live,
        ends: List<Pair<Long, TruthStatus.Probably.Ended>>,
        row: SportsLiveItem,
        inputs: TruthInputs,
        nowMs: Long,
        waiting: Boolean,
        checkingUntil: Long
    ): Pair<TruthStatus, List<TruthTurn>> {
        val key = row.streamKey
        inputs.deadLinks[key]?.let { return TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, it) to emptyList() }
        if (key in inputs.noLinks) return TruthStatus.Probably.Ended(EndSignal.NO_LINK) to emptyList()
        ends.firstOrNull { nowMs >= it.first }?.let { return it.second to emptyList() }
        val endTurns = ends.take(1).map { TruthTurn(it.first, it.second) }
        if (waiting && (endTurns.isEmpty() || checkingUntil < endTurns.first().atMs)) {
            return TruthStatus.Checking(checkingUntil) to listOf(TruthTurn(checkingUntil, context)) + endTurns
        }
        return context to endTurns
    }

    /** [turns] with a remembered final's release, earliest first; a final ends every later turn. */
    private fun withFinal(turns: List<TruthTurn>, final: TruthTurn?): List<TruthTurn> {
        final ?: return turns
        return turns.filter { it.atMs < final.atMs } + final
    }

    /** ESPN's served [status] as a confirmed status, or null for a state it does not name (a POST it does not call final). */
    private fun confirmed(status: SpineStatus, wasIn: Set<String>): TruthStatus.Confirmed? = when {
        status.inPlay() -> TruthStatus.Confirmed.Live
        status.state == ScoreState.PRE -> TruthStatus.Confirmed.Pre
        status.state == ScoreState.POST && status.isFinal -> TruthStatus.Confirmed.Final
        status.state == ScoreState.OFF -> TruthStatus.Confirmed.Off(status.offText, status.mayResume, wasIn = status.eventId in wasIn)
        else -> null
    }

    private fun SpineStatus.inPlay(): Boolean = state == ScoreState.IN || held

    /**
     * Not a game (plan §2.4): a listing that is no event of its own ("BKFC", "ATP"), every source's title saying so (a
     * season, a show), or a stateful no-game verdict. Never asked for a row ESPN serves.
     */
    private fun isNotGame(row: SportsLiveItem, inputs: TruthInputs): Boolean {
        if (row.streamKey in inputs.notGames || SportsLiveOtherEvents.isOtherEvent(row)) return true
        val sources = (listOf(row) + row.alternates).filter { !it.isChannel }
        return sources.isNotEmpty() && sources.all { SportsLiveOtherStreams.isNotGameTitle(it) }
    }

    /** The longest [row] plausibly stays live: the config's cap for its ESPN sport, else today's limit (#454). */
    private fun capOf(row: SportsLiveItem, league: EspnLeague?, config: SportsLiveTruthConfig): Long =
        league?.let { config.sportCapMs[it.sport] } ?: SportsLiveLiveDuration.cardMaxLiveMs(row)
}
