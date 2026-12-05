package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.SportsLiveLiveDuration
import com.nuvio.tv.core.sportslive.SportsLiveOtherEvents
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveStatedDate
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.util.Locale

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
    val notGames: Set<String> = emptySet(),
    /**
     * Card keys back from the player waiting on their first answer ([SpineReturn], plan §1.5, G8): while their boards have
     * not answered, Checking in place (never "silent past the hold"), at most [SportsLiveTruthConfig.checkingMaxMs].
     */
    val resuming: Set<String> = emptySet(),
    /**
     * #596: card keys the repository has given no answer of their own yet (no status, no attach, not confirmed unmatched):
     * a row just demanded (a section open) whose league reads answered (today's board) while its own board (yesterday's,
     * for a late game) has not. Its league answering is no answer for it: Checking while an answer can still come
     * ([inFlight], at most [SportsLiveTruth.UNANSWERED_MAX_MS]; else [SportsLiveTruthConfig.checkingMaxMs], the moment
     * the repository takes to see a row just demanded), then Probably live with the "scores unavailable" reason. #792: the
     * same wait for a row whose league has not answered at all yet (a cold start) while its boards are [inFlight].
     */
    val unanswered: Set<String> = emptySet(),
    /**
     * #596 fix-check F1: the [unanswered] rows whose own boards are being asked now (within the budget, none failing or
     * paused, polled): their answer can still come ([com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.awaiting]).
     */
    val inFlight: Set<String> = emptySet(),
    /**
     * #605: card keys of [rows] the lists place in no sport ([com.nuvio.tv.core.sportslive.SportsLiveUnidentified.isUntagged]:
     * not even by their teams), read by the hub at each pass (it passes again when the team directory or a #168 identity
     * changes), so the pass reads no shared state of its own (review F5).
     */
    val untagged: Set<String> = emptySet()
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

    /** #808: an unconfirmed row with no start the pass calls over (never a final ESPN served). */
    private fun endedUntimed(game: TruthGame): Boolean =
        SportsLiveUnconfirmedCards.UNCONFIRMED_CARD_CAP && !game.startKnown && game.status is TruthStatus.Probably.Ended

    fun compute(inputs: TruthInputs, memory: TruthMemory, config: SportsLiveTruthConfig, nowMs: Long): Result {
        val games = LinkedHashMap<String, TruthGame>()
        val others = LinkedHashSet<String>()
        val channels = LinkedHashSet<String>()
        val leagueStreams = LinkedHashMap<String, MutableSet<String>>()
        val next = Memory(memory)
        for (row in inputs.rows) {
            val key = row.streamKey
            if (row.isChannel) {
                channels += key
                continue
            }
            // Q-G10 (#578): live coverage (RedZone, Court 1, a simulcast) is no game but is live: with the channels. Never
            // a row ESPN serves (a title rule never overrules ESPN). It is still judged for its end (untimed max, cap, dead
            // or no link: review #578 M1), so its game stays in [games] for the clock turns and the link check; Live now
            // reads it as a channel until it ends, then drops it.
            val coverage = key !in inputs.served && isLiveCoverage(row, config.liveCoverageWords)
            when (val verdict = judge(row, inputs, memory, config, nowMs, next, coverage)) {
                is Verdict.Game -> {
                    games[key] = verdict.game
                    if (coverage) {
                        channels += key
                    } else if (endedUntimed(verdict.game)) {
                        // #808 (owner 2026-12-04): an untimed row the pass ends (its untimed max, a dead or no link) is an
                        // Other stream, as classic's capped listings: never Probably ended, then dropped. Its game stays for
                        // the clock turns.
                        others += key
                    }
                }
                Verdict.Other -> {
                    others += key
                    // D6 (#578): a bare league stream ("ISL") by its sport chip, for Live now's "Other streams for your
                    // sports" line; one of no known sport is in no line.
                    if (SportsLiveOtherEvents.isOtherEvent(row)) {
                        SportsLiveSportKind.filterKeyOf(row)?.let { sport -> leagueStreams.getOrPut(sport) { LinkedHashSet() } += key }
                    }
                }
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
            leagueStreams = leagueStreams,
            nextChangeAtMs = TruthMemory.nextWake(nowMs, games.values.flatMap { game -> game.turns.map { it.atMs } })
        )
        // An empty pass (cold open, warming) says nothing about which rows left: the memory stands (review F8).
        return Result(snapshot, if (inputs.rows.isEmpty()) memory else next.build(memory, listed, config, nowMs))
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
        val lastAttachment = HashMap<String, SpineAttachment>()
        val trackedSince = HashMap<String, Long>()
        val untimed = HashMap(previous.firstSeenUntimed)
        /** Event ids served in play by this pass: kept when [wasIn] is capped. */
        val inPlayNow = HashSet<String>()
        /** Rows this pass saw over with no time of their own ([TruthMemory.endedSince]). */
        val endedSince = HashMap<String, Long>()
        /** #793: the over answers served (or kept) this pass ([TruthMemory.servedOver]): listed rows only. */
        val servedOver = HashMap<String, KeptOver>()

        fun build(previous: TruthMemory, listed: Set<String>, config: SportsLiveTruthConfig, nowMs: Long): TruthMemory {
            // An untimed row that left the list keeps its first sighting for two of its maxes (review F8): a row that comes
            // back after a restart or from another scope is still over by its first sighting, never "live again for 4 h".
            untimed.entries.removeAll { (key, at) -> key !in listed && nowMs - at > 2 * config.untimedMaxMs }
            val kept = if (untimed.size <= MAX_UNTIMED) untimed else untimed.entries.sortedByDescending { it.value }
                .take(MAX_UNTIMED).associate { it.key to it.value }
            // Bounded on a TV process that lives for days (review F11): the games still in play or followed are kept.
            if (wasIn.size > MAX_REMEMBERED) wasIn.retainAll(attachedTo.values.toHashSet() + inPlayNow)
            // live.29 #581: a game over that left this pass's rows (another surface's demand) keeps its end time while it
            // could still linger anywhere, so it never gets a fresh one when it comes back.
            for ((key, at) in previous.endedSince) {
                if (key !in listed && key !in endedSince && nowMs - at <= ENDED_KEEP_MS && endedSince.size < MAX_REMEMBERED) endedSince[key] = at
            }
            return previous.copy(
                wasIn = wasIn, trackedSince = trackedSince, firstSeenUntimed = HashMap(kept), attachedTo = attachedTo,
                lastAttachment = lastAttachment, endedSince = endedSince, servedOver = servedOver
            )
        }
    }

    private fun judge(
        row: SportsLiveItem,
        inputs: TruthInputs,
        memory: TruthMemory,
        config: SportsLiveTruthConfig,
        nowMs: Long,
        next: Memory,
        /** Live coverage (Q-G10): the Channels lane wins over "not a game" (fix-check #578 L2). */
        coverage: Boolean = false
    ): Verdict {
        if (row.kind == SportsLiveKind.REPLAY) return Verdict.Skip
        val key = row.streamKey
        val off = inputs.scoresOff
        val fresh = inputs.served[key]?.takeIf { it.state != ScoreState.UNKNOWN }
        // #793: nothing served for it now (the player in front polls no board): the last over answer served stands, never
        // Checking then Probably live. Not under Off, nor for a card listed for a game that starts after that answer.
        // #801: nor across another ESPN event in the attach, nor (a card with no start time of its own, listed on across two
        // games) past the longest linger since ESPN last served it; a timed row has its start guard alone (#873).
        val keptOver = if (fresh != null || off) null else memory.servedOver[key]?.takeIf { kept ->
            inputs.attachments[key]?.let { it.eventId == kept.status.eventId } != false &&
                (SportsLiveEndedGames.timedStart(row)?.let { it <= kept.atMs } ?: (nowMs - kept.lastServedMs <= ENDED_KEEP_MS))
        }
        val served = fresh ?: keptOver?.status
        val inPlay = served != null && served.inPlay()
        // The attach of the very event served (its flow and the statuses' may skew for a moment, review F2); a silent hold,
        // which the repository no longer attaches, keeps the last one (review F10).
        val attachment = if (served != null) {
            inputs.attachments[key]?.takeIf { it.eventId == served.eventId }
                ?: memory.lastAttachment[key]?.takeIf { it.eventId == served.eventId }
                ?: keptOver?.attachment?.takeIf { it.eventId == served.eventId }
        } else {
            inputs.attachments[key] ?: memory.lastAttachment[key]?.takeIf { !off && it.eventId == memory.attachedTo[key] }
        }
        val down = inputs.spineState == SpineState.DOWN
        // A delay or suspension after play started (review D4): ESPN saw it in play, and it may resume.
        val delayedInPlay = served != null && served.state == ScoreState.OFF && served.mayResume && served.eventId in memory.wasIn
        // Only a game last served in play can fall silent (#490); a final or a postponement served is an answer. Under Off
        // no hold runs and a drop is the clock end, so nothing is remembered (review F11).
        if (!off) {
            if (served != null && inPlay) {
                next.attachedTo[key] = served.eventId
                next.wasIn += served.eventId
                next.inPlayNow += served.eventId
                attachment?.let { next.lastAttachment[key] = it }
            } else if (served == null) {
                memory.attachedTo[key]?.let { next.attachedTo[key] = it }
                memory.lastAttachment[key]?.let { next.lastAttachment[key] = it }
            }
            // Kept when the remembered in-play events are capped (review D4).
            if (served != null && delayedInPlay) next.inPlayNow += served.eventId
            // #793: an over answer (a final, or off with no resume; a held final is in play) is kept for the next pass.
            if (served != null && !inPlay && ((served.state == ScoreState.POST && served.isFinal) || (served.state == ScoreState.OFF && !served.mayResume))) {
                val since = memory.servedOver[key]?.takeIf { it.status.eventId == served.eventId }?.atMs ?: nowMs
                val lastServed = if (fresh != null) nowMs else memory.servedOver[key]?.lastServedMs ?: nowMs
                next.servedOver[key] = KeptOver(served, attachment, since, lastServed)
            }
        }
        // ESPN's own kickoff when it gave one (review F1, F4), else the row's.
        val start = served?.startMs ?: SportsLiveEndedGames.timedStart(row)
        val gameKey = attachment?.let { GameKey.espn(it.eventId, it.league, it.leagueSlug) } ?: GameKey.of(row)
        val event = if (served != null && attachment != null) {
            // A held final is still in play: its event never says POST before the picture (review F2).
            val state = if (served.held) ScoreState.IN else served.state
            SpineEvent(served.eventId, attachment.league, state, served.startMs, sides = null, eventName = null)
        } else {
            null
        }
        // A remembered final (device-wide), only when nothing is served (a served game, held or in play, is ESPN's to end:
        // review F1), counted for this profile only after its delay; never under Off (C-start). Step 2 below.
        val finalShownAt = inputs.rememberedFinals[key]?.takeIf { !off && served == null }?.plus(inputs.delayMs)
        // live.29 #581 (review #524a L3): the one end time of a game over ([TruthGame.endedAtMs]), kept by the pass so every
        // surface lingers it alike. A served final: first seen (or remembered); an end with no time of its own: first seen;
        // a remembered final: its release (now or at its turn).
        fun endedAt(status: TruthStatus): Long? = when {
            served != null && status == TruthStatus.Confirmed.Final ->
                (memory.endedSince[key] ?: inputs.rememberedFinals[key]?.plus(inputs.delayMs)?.takeIf { it <= nowMs } ?: nowMs)
                    .also { next.endedSince[key] = it }
            status is TruthStatus.Probably.Ended && status.atMs == null -> (memory.endedSince[key] ?: nowMs).also { next.endedSince[key] = it }
            status is TruthStatus.Probably.Ended -> status.atMs
            else -> finalShownAt
        }
        fun game(status: TruthStatus, why: WhyCode, startMs: Long?, startKnown: Boolean, turns: List<TruthTurn> = emptyList()) =
            Verdict.Game(TruthGame(key, gameKey, GameKey.legacyKeys(row), event, status, why, startMs, startKnown, turns, endedAt(status)))

        // 1. ESPN's served state (a title rule never overrules ESPN). Under DOWN only what can no longer change stands, a
        //    final, a postponement or a cancellation (review F4); in play, scheduled and a delay that may resume are shown
        //    by start time (no red anywhere).
        if (served != null) {
            val status = confirmed(served, next.wasIn)
            val stands = !down || status == TruthStatus.Confirmed.Final || (status is TruthStatus.Confirmed.Off && !status.mayResume)
            if (status != null && stands) return game(status, WhyCode.ATTACHED, start, start != null)
        } else if (!coverage && isNotGame(row, inputs)) {
            return Verdict.Other
        }

        // 2. A remembered final, released for this profile.
        if (finalShownAt != null && nowMs >= finalShownAt) {
            return game(TruthStatus.Confirmed.Final, WhyCode.ATTACHED, start, start != null)
        }

        // 3. Not confirmed: shown by start time.
        val teamless = row.teams == null && row.alternates.all { it.teams == null }
        val leagues = SpineBudget.leaguesOf(listOf(row)).map { it.league }
        val condition = feedCondition(leagues, inputs.feeds)
        // Back from the player, its boards not answered yet (step 5, G8): waiting on an answer, not silent.
        val resuming = served == null && !off && key in inputs.resuming && condition != SpineFeedCondition.ANSWERED
        // ESPN saw it in play and serves it no more past the hold (#490); under Off a drop is the clock end, no silence.
        val holdExpired = served == null && !off && !resuming && memory.attachedTo[key]?.let { it in memory.wasIn } == true
        val covered = !teamless && (leagues.isNotEmpty() || served != null || attachment != null || holdExpired || resuming)
        // The repository keeps its no-match set across a switch to Off (review F11): not read under Off.
        val unmatched = !off && key in inputs.unmatched
        // #596: its league answered, but ESPN gave no answer of its own for this row yet (below). #792: or its league has not
        // answered yet (a cold start's first boards, slow on a TV) while its own boards are being asked: the same wait, never
        // Probably live after the usual moment because the first answers are slow.
        val unanswered = served == null && key in inputs.unanswered && (condition == SpineFeedCondition.ANSWERED ||
            (condition == SpineFeedCondition.WAITING && key in inputs.inFlight))
        val why = when {
            // Before coverage: a piggyback or tennis game (no league of its own) too (review F10).
            holdExpired -> WhyCode.HOLD_EXPIRED
            teamless -> WhyCode.TEAMLESS_EVENT
            !covered -> WhyCode.UNCOVERED
            down -> WhyCode.SPINE_DOWN
            unmatched -> WhyCode.COVERED_NO_MATCH
            condition != SpineFeedCondition.ANSWERED -> WhyCode.SPINE_DOWN
            // #596: ESPN gave no answer of its own for it (yet): we could not check, not "no match".
            unanswered -> WhyCode.SPINE_DOWN
            else -> WhyCode.COVERED_NO_MATCH
        }
        // A covered league that has not answered yet: Checking for a moment, counted from when the row first needed an
        // answer (a row not started yet starts nothing, review F9). Never under Off: no wait applies there.
        val checkingUntil = (memory.trackedSince[key] ?: nowMs) + config.checkingMaxMs
        // #596: its league answered, but not for this row yet (a row just demanded, its own day's board still loading):
        // Checking while its answer can still come (review M2: a final must not read Probably live because its own
        // answer was slow), at most UNANSWERED_MAX_MS; with no board of its own being asked (over the budget, failing,
        // paused, never tracked: fix-check F1) only the usual moment. Then Probably live, "scores unavailable". Its league
        // failing, ESPN down and its clock ends (cap, untimed max) and a dead link end it as before.
        val answerBy = (memory.trackedSince[key] ?: nowMs) + if (key in inputs.inFlight) UNANSWERED_MAX_MS else config.checkingMaxMs
        val untilAnswer = covered && unanswered && !down && !holdExpired && !unmatched && !off && nowMs < answerBy
        val waiting = untilAnswer || (covered && served == null && !down && !holdExpired && !unmatched && !off &&
            (condition == SpineFeedCondition.WAITING || resuming) && nowMs < checkingUntil)
        // Kept only while the row goes on waiting: once its feed answers (or under Off) the wait is over, so a later wait
        // (back from the player, Off to Show) gets its own Checking moment (review D3).
        fun track() {
            // Never for a game silent past the hold: no wait applies to it, and a wait started then (the player still on)
            // would already be spent when it comes back resuming (#532 fix-check r3).
            if (covered && served == null && !off && !holdExpired && (condition != SpineFeedCondition.ANSWERED || unanswered)) {
                next.trackedSince[key] = memory.trackedSince[key] ?: nowMs
            }
        }
        // ESPN saw it in play (in play now under DOWN, or silent past the hold): only ESPN or the cap ends it (review F1).
        val seenInPlay = inPlay || holdExpired || delayedInPlay
        // Classic's estimate gate: Off, a league no feed covers, a confirmed no-match, ESPN down.
        val estimable = row.kind == SportsLiveKind.EVENTS && !seenInPlay && (off || !covered || down || unmatched)
        val context = if (teamless) TruthStatus.Probably.Live(row.displayName) else TruthStatus.Probably.Live()
        val finalTurn = finalShownAt?.let { TruthTurn(it, TruthStatus.Confirmed.Final) }

        // #503: listed live by its own mark with its start further ahead than a start is trusted, and no more than the
        // largest zone offset: a zone error. Sticky once seen so (its first sighting is kept), so it never flips to
        // "not started" as its wrong start comes closer (review F3).
        val ahead = start?.minus(nowMs)
        // Sticky by its first sighting (review D2): as the wrong start comes closer, and past it, it stays what it was
        // seen as, so it never flips to "not started" nor comes back live once its untimed max ended it. A row first
        // seen untimed that later gets a start inside the trusted window (or a day ahead) is no suspect.
        val firstUntimed = memory.firstSeenUntimed[key]
        val sticky = firstUntimed != null && start != null &&
            start - firstUntimed > config.startAheadTrustMs && start - firstUntimed <= ZONE_MAX_MS
        val zoneSuspect = served == null && row.isLive && !row.liveByClock && ahead != null &&
            ((ahead > config.startAheadTrustMs && ahead <= ZONE_MAX_MS) || sticky)
        if (start == null || zoneSuspect) {
            if (!row.isLive && !inPlay) return Verdict.Skip
            // #605 (user 2026-11-26): no start and no sport anywhere on the row: an Other stream from its first sighting, like a
            // channel-like row (#487). Never Probably live, no timer, no guessed ESPN match; a row ESPN serves or saw in play
            // keeps ESPN's rules. Precise tagging of such rows is live.33.
            // Review F6: one ESPN saw in play (its attach not kept, back from the player) keeps ESPN's rules too.
            if (start == null && !coverage && served == null && attachment == null && !holdExpired && key !in memory.attachedTo &&
                noSport(row, inputs)
            ) {
                return Verdict.Other
            }
            // A covered league answered without it and it has no start at all: not a game by D1 (closed world). A zone
            // suspect has two sides and a start: never (review F3).
            val closed = config.closedWorldLeagues?.let { set -> leagues.any { it.path in set } } ?: true
            if (start == null && covered && unmatched && closed && !down && !holdExpired) return Verdict.Other
            track()
            // #751: a covered row with no start that ESPN gave no answer of its own (never matched nor confirmed unmatched: its
            // board over the budget or not asked yet), ESPN up and its boards not failing, nothing served or seen in play: an
            // Other stream once [SportsLiveTruthConfig.startlessAnswerMaxMs] has passed since it first needed an answer, never
            // Probably live for its whole untimed max while Results may show ESPN's final. Its first need stays kept ([track]).
            val unplaced = start == null && covered && !coverage && served == null && attachment == null && !holdExpired &&
                !resuming && key !in memory.attachedTo && !down && !off && !unmatched && condition != SpineFeedCondition.FAILING &&
                (unanswered || condition == SpineFeedCondition.WAITING)
            val neutralAt = (memory.trackedSince[key] ?: nowMs) + config.startlessAnswerMaxMs
            if (unplaced && nowMs >= neutralAt) return Verdict.Other
            val first = next.untimed.getOrPut(key) { nowMs }
            val end = first + config.untimedMaxMs
            val ends = listOf(end to TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, end))
            val untimedWhy = when (why) {
                WhyCode.TEAMLESS_EVENT, WhyCode.SPINE_DOWN, WhyCode.HOLD_EXPIRED -> why
                else -> if (zoneSuspect) WhyCode.ZONE_SUSPECT else WhyCode.NO_START
            }
            val (status, turns) = live(context, ends, row, inputs, nowMs, waiting, checkingUntil, resuming, untilAnswer, answerBy)
            // #751: a wake at that moment (the status it has then), so the pass that makes it an Other stream runs on time.
            val ended = turns.any { it.atMs <= neutralAt && it.status is TruthStatus.Probably.Ended }
            val wake = if (unplaced && status !is TruthStatus.Probably.Ended && !ended) {
                listOf(TruthTurn(neutralAt, turns.lastOrNull { it.atMs <= neutralAt }?.status ?: status))
            } else {
                emptyList()
            }
            return game(status, untimedWhy, null, startKnown = false, turns = withFinal((turns + wake).sortedBy { it.atMs }, finalTurn))
        }

        val cap = capOf(row, attachment, leagues, config)
        val length = if (estimable) SportsLiveGameLength.of(row) else null
        val ends = buildList<Pair<Long, TruthStatus.Probably.Ended>> {
            if (length != null) add(start + length to TruthStatus.Probably.Ended(EndSignal.OVERDUE, start + length))
            if (key !in inputs.recentLinks) add(start + cap to TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, start + cap))
        }.sortedBy { it.first }
        val endTurns = ends.take(1).map { TruthTurn(it.first, it.second) }
        if (start > nowMs && !inPlay) {
            // Not started yet. Listed live early, or live by its clock alone (a timed row with no mark: review F7), it
            // turns Probably live at its start, then ends by the clock.
            val kickoff = row.isLive || (row.liveByClock && !SportsLiveStatedDate.notNow(row.meta.name, start))
            val turns = if (kickoff) listOf(TruthTurn(start, context)) + endTurns else emptyList()
            return game(TruthStatus.Probably.NotStarted(start), why, start, true, withFinal(turns, finalTurn))
        }
        // Live by its listing, by its clock (a row the lists have not reclocked yet), or by ESPN under DOWN.
        val clockLive = row.liveByClock && !SportsLiveStatedDate.notNow(row.meta.name, nowMs)
        if (!row.isLive && !clockLive && !inPlay) {
            // Its start passed and nobody lists it live: a late start, still waiting.
            return game(TruthStatus.Probably.NotStarted(start), why, start, true, withFinal(emptyList(), finalTurn))
        }
        track()
        val (status, turns) = live(context, ends, row, inputs, nowMs, waiting, checkingUntil, resuming, untilAnswer, answerBy)
        return game(status, why, start, true, withFinal(turns, finalTurn))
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
        checkingUntil: Long,
        resuming: Boolean = false,
        untilAnswer: Boolean = false,
        answerBy: Long = checkingUntil
    ): Pair<TruthStatus, List<TruthTurn>> {
        val key = row.streamKey
        // Back from the player (#532 review F3): ESPN saw it in play, so it waits on ESPN's answer first, even past its
        // cap; after the wait, whatever end has passed by then (else Probably live, then its next end).
        if (resuming && waiting) {
            val after = ends.firstOrNull { checkingUntil >= it.first }?.second ?: context
            val later = if (after === context) ends.firstOrNull { it.first > checkingUntil }?.let { listOf(TruthTurn(it.first, it.second)) }.orEmpty() else emptyList()
            return TruthStatus.Checking(checkingUntil) to listOf(TruthTurn(checkingUntil, after)) + later
        }
        inputs.deadLinks[key]?.let { return TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, it) to emptyList() }
        if (key in inputs.noLinks) return TruthStatus.Probably.Ended(EndSignal.NO_LINK) to emptyList()
        ends.firstOrNull { nowMs >= it.first }?.let { return it.second to emptyList() }
        val endTurns = ends.take(1).map { TruthTurn(it.first, it.second) }
        // #596: no answer of its own yet: Checking until one comes, at most until [answerBy], then Probably live (or its
        // clock end, if that comes first).
        if (untilAnswer) {
            val turns = if (endTurns.firstOrNull()?.let { it.atMs <= answerBy } == true) endTurns else listOf(TruthTurn(answerBy, context)) + endTurns
            return TruthStatus.Checking(answerBy) to turns
        }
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
     * #605: no source of [row] names a sport, and the lists place it in none ([TruthInputs.untagged]: its league or sport
     * inferred from its teams). Its sport word counts only when it is its own (not a catch-all, nor just its
     * catalog's name: [SportsLiveTeams.knownSport]); its title, genres, description or catalog naming any sport, ours or
     * another ("Handball", "Volleyball": [SportsLiveSportKind.namesOtherSport]), a single-sport catalog, or its teams or
     * title telling one (cricket sides, a wrestling show) make it a game of that sport.
     */
    private fun noSport(row: SportsLiveItem, inputs: TruthInputs): Boolean = (listOf(row) + row.alternates).all { source ->
        val texts = listOf(source.meta.name, source.meta.description) + source.meta.genres + source.catalogName
        SportsLiveTeams.knownSport(source) == null &&
            texts.none { SportsLiveSportKind.namesOtherSport(it) } &&
            (listOf(source.meta.name, source.meta.description) + source.meta.genres).none { SportsLiveSportKind.of(it) != null } &&
            SportsLiveSportKind.single(source.catalogName) == null &&
            SportsLiveSportKind.fromTeamsOrTitle(source) == null
    } && row.streamKey in inputs.untagged

    /**
     * Not a game (plan §2.4): a listing that is no event of its own ("BKFC", "ATP"), every source's title saying so (a
     * season, a show), or a stateful no-game verdict. Never asked for a row ESPN serves.
     */
    private fun isNotGame(row: SportsLiveItem, inputs: TruthInputs): Boolean {
        if (SportsLiveOtherEvents.isOtherEvent(row)) return true
        // Per source, as Live now's Other streams decide (review F13): every source's title, or its no-game verdict.
        val sources = (listOf(row) + row.alternates).filter { !it.isChannel }
        return sources.isNotEmpty() && sources.all { it.streamKey in inputs.notGames || SportsLiveOtherStreams.isNotGameTitle(it) }
    }

    /**
     * Live coverage rather than one game (plan §2.4, Q-G10): a teamless listing whose title holds one of [words] as whole
     * words; a word ending in " #" needs a number there ("court #": "Court 1", never "Food Court"). Case and punctuation
     * aside.
     */
    internal fun isLiveCoverage(row: SportsLiveItem, words: List<String>): Boolean {
        if (row.isChannel || row.kind == SportsLiveKind.REPLAY || words.isEmpty()) return false
        if (row.teams != null || row.alternates.any { it.teams != null }) return false
        return coverageTitle(row.displayName, words)
    }

    internal fun coverageTitle(title: String, words: List<String>): Boolean {
        val text = " " + normalise(title) + " "
        return coverageMatchers(words).any { match -> match(text) }
    }

    private fun normalise(text: String): String = NON_WORD.replace(text.lowercase(Locale.ROOT), " ").trim().replace(SPACES, " ")

    /** [words] as matchers, built once per word list (review #578 L3): a whole word, or one followed by a number (" #"). */
    private fun coverageMatchers(words: List<String>): List<(String) -> Boolean> {
        lastMatchers?.let { (list, matchers) -> if (list === words) return matchers }
        val matchers = words.mapNotNull { raw ->
            val word = normalise(raw).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (raw.trimEnd().endsWith("#")) {
                val regex = Regex(" " + Regex.escape(word) + """ \d+ """)
                ({ text: String -> regex.containsMatchIn(text) })
            } else {
                ({ text: String -> " $word " in text })
            }
        }
        lastMatchers = words to matchers
        return matchers
    }

    private val NON_WORD = Regex("""[^\p{L}\p{N}-]+""")
    private val SPACES = Regex(" +")
    @Volatile
    private var lastMatchers: Pair<List<String>, List<(String) -> Boolean>>? = null

    /**
     * An unattached card's boards for the truth pass (review F6): answered only when every league it routes to answered;
     * any failing, failing; else (one still waiting, or paused since the player) waiting. A league not asked yet waits.
     * Not [SpineFeedCondition.merge], whose any-answer rule is right for a league's own days, not for a card's leagues.
     */
    private fun feedCondition(leagues: List<EspnLeague>, feeds: Map<EspnLeague, SpineFeedCondition>): SpineFeedCondition {
        val each = leagues.map { feeds[it] ?: SpineFeedCondition.WAITING }
        return when {
            each.isEmpty() -> SpineFeedCondition.WAITING
            SpineFeedCondition.FAILING in each -> SpineFeedCondition.FAILING
            each.all { it == SpineFeedCondition.ANSWERED } -> SpineFeedCondition.ANSWERED
            else -> SpineFeedCondition.WAITING
        }
    }

    /**
     * The longest [row] plausibly stays live: the config's cap for its ESPN sport, else today's limit (#454). The sport is
     * its attached game's, else a league of its own (never soccer/all, which a bare "Football" routes to), else the kind
     * today's limit is read by, a bare "Football" as American football (review F12).
     */
    private fun capOf(row: SportsLiveItem, attachment: SpineAttachment?, leagues: List<EspnLeague>, config: SportsLiveTruthConfig): Long {
        val today = SportsLiveLiveDuration.cardMaxLiveMs(row)
        if (config.sportCapMs.isEmpty()) return today
        val sport = attachment?.league?.sport
            ?: leagues.firstOrNull { it != EspnLeagueMap.SOCCER_ALL }?.sport
            ?: SportsLiveLiveDuration.cardKind(row)?.let(::sportOf)
        return sport?.let { config.sportCapMs[it] } ?: today
    }

    /** ESPN's sport slug for [kind] (the keys of [SportsLiveTruthConfig.sportCapMs]): racing for motorsport, else its name. */
    internal fun sportOf(kind: SportsLiveSportKind): String =
        if (kind == SportsLiveSportKind.MOTORSPORT) "racing" else kind.name.lowercase(Locale.ROOT)

    /** The largest zone offset: a listed start further ahead than this is no zone error (review F3). */
    private const val ZONE_MAX_MS = 14 * 60 * 60_000L

    private const val MAX_REMEMBERED = 2_000

    /** An end time kept for a row that left the pass: the longest linger anywhere (an estimate's, 6 h). */
    private const val ENDED_KEEP_MS = SportsLiveEndedGames.ESTIMATE_LINGER_MS

    /**
     * #596 (fix-check F1): the safety cap on a row's wait for its own answer while its board is being asked: past it, Probably
     * live with "scores unavailable" (a probably with a reason beats a frozen "Checking"; #505's Checking p95 is measured).
     */
    const val UNANSWERED_MAX_MS = 60_000L
}
