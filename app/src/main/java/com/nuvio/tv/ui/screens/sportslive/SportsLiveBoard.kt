package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.BigGameReasonKind
import com.nuvio.tv.core.sportslive.scores.TeamStanding
import com.nuvio.tv.core.sportslive.scores.StandingsRepository
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.BigGame
import androidx.compose.runtime.Immutable
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveChannelList
import com.nuvio.tv.core.sportslive.SportsLiveChannelLists
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.WhyTag
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.core.sportslive.scores.GameDay
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/** The scores, setting and reveals the screen has: what the Scoreboard and drawn cards read. */
data class SportsLiveBoardScores(
    val scores: Map<String, ScoreSnapshot> = emptyMap(),
    val mode: ScoresMode? = null,
    val revealed: Set<String> = emptySet(),
    /** Spoiler protection (#151): a Just ended game's kept final is stamped with it too. */
    val protection: SpoilerProtection = SpoilerProtection(),
    /** Replays of games saved for later, by card key: listed first under Saved for later (#151). */
    val savedReplays: Set<String> = emptySet(),
    /** Replays' own ESPN games, by card key: the day a replay is listed under (BUG14, [GameDay]). */
    val replayMatches: Map<String, ScoreSnapshot> = emptyMap()
)

/**
 * Everything one build of a [SportsLiveBoard] reads; equal inputs give an equal board, so a focus move
 * (which changes the selection, not these) builds nothing.
 */
data class SportsLiveBoardInputs(
    val tab: SportsLiveTab,
    val filter: String?,
    val items: List<SportsLiveItem>,
    val scores: SportsLiveBoardScores,
    /** Live now's Just ended verdicts (#60); empty on other tabs. */
    val ended: Map<String, EndedGame>,
    /** Live now's "no streams yet" cards by card key (#145): drawn dimmed; empty on other tabs. */
    val noStreams: Set<String> = emptySet(),
    /** Live now's cards the score feeds confirmed they do not have (#215, [listedLiveOnly]); empty on other tabs. */
    val unmatched: Set<String> = emptySet(),
    /** Live now's cards waiting for their feed's first answer (live.28, [SportsLiveUiState.awaitingScore]); empty on other tabs. */
    val awaiting: Set<String> = emptySet(),
    /** Live now's excitement badges by card key (#43, Scores shown); empty otherwise. */
    val excitement: Map<String, WhyTag>,
    val followed: List<FollowedTeam>,
    /** The view model's clock, to the minute. */
    val clockMs: Long,
    /** Learned logos' revision (#66): the drawn cards are built again when it moves. */
    val logoRevision: Int,
    /** Standings by league (#137): Upcoming's big games read them; empty on the other tabs. */
    val standings: Map<EspnLeague, Map<String, TeamStanding>> = emptyMap(),
    /** Channels' favorites, recent plays, browse view and countries (phases 1 and 2); none on the other tabs. */
    val channelLists: SportsLiveChannelLists = SportsLiveChannelLists.NONE,
    /** Live now's listings that are no game (H) among [items], by card key: LIVE only when ESPN has them in play. */
    val otherEvents: Set<String> = emptySet(),
    /** Live now's More live view is open: [items] are its games, each by its group key (the list's sections). */
    val moreLive: Map<String, String> = emptyMap(),
    /** That view is All sports (My sports ▾): every live game, a view of its own apart from More live's. */
    val moreLiveAll: Boolean = false,
    /** live.24: Upcoming's later dates not sorted yet: their day tabs show ahead of their games. Empty on other tabs. */
    val pendingDates: List<LocalDate> = emptyList(),
    /** Live now's list is settled (live.26, [SportsLiveSettledRows]): the board keeps the shown board's rows in place. */
    val settled: Boolean = false,
    /** Live now's layout epoch ([SportsLiveUiState.liveNowEpoch]): it settles only on a board of the same one. */
    val settleEpoch: Int = 0,
    /** live.29 step 6: Live now's statuses from the truth pass (the ESPN-first list), by card key; empty under classic. */
    val truth: Map<String, GameStatus> = emptyMap(),
    /** live.29 step 6: why each of them reads so ([SportsLiveTruthRows.why]); empty under classic. */
    val why: Map<String, WhyCode> = emptyMap(),
    /**
     * I2 (#1265): Live now's rows this visit's add-on list has not answered yet, by card key ([SportsLiveCalmOpen.answered]):
     * r3, their status is gated in the build ([groupPanelRows], [com.nuvio.tv.core.sportslive.savedAs]), no "No streams".
     * Empty: all answered.
     */
    val unanswered: Set<String> = emptySet(),
    /** I2 (#1265): no row is answered yet (the saved list, or a board kept from before this visit). */
    val unansweredAll: Boolean = false
)

/**
 * The inputs of [tab]'s board with [filter] over [items], as the view model builds them from [state] and the screen's
 * [scores] (live.23 RC upshift): the one place they are made, so Upcoming built ahead ([SportsLiveViewModel] prewarm)
 * reads what its normal build reads (scores, followed teams, standings) and lays out the same sections.
 */
internal fun sportsLiveBoardInputsOf(
    state: SportsLiveUiState,
    tab: SportsLiveTab,
    filter: String?,
    items: List<SportsLiveItem>,
    scores: SportsLiveBoardScores,
    followed: List<FollowedTeam>,
    logoRevision: Int,
    standings: Map<EspnLeague, Map<String, TeamStanding>>,
    channelLists: SportsLiveChannelLists,
    unmatched: Set<String>
): SportsLiveBoardInputs {
    val live = tab == SportsLiveTab.LIVE_NOW
    return SportsLiveBoardInputs(
        tab = tab,
        filter = filter,
        items = items,
        // #562: under the ESPN-first list the rows read the very scores the state's statuses were built from, never the
        // screen's fresher copy (a row's status, lane and score from one answer).
        // Review M1: stamped with the protection now (a Watch later applies at once, not at the next build).
        scores = state.truthScores?.let { scores.copy(scores = sportsLiveTruthScores(sportsLiveProtectedNow(it, scores.protection), state.truthStatuses)) } ?: scores,
        ended = if (live) state.justEnded else emptyMap(),
        noStreams = if (live) state.noStreams else emptySet(),
        unmatched = if (live) unmatched else emptySet(),
        awaiting = if (live) state.awaitingScore else emptySet(),
        excitement = if (live) state.whyTags else emptyMap(),
        otherEvents = if (live && state.moreLiveOpen) state.moreLiveOther else emptySet(),
        moreLive = if (live && state.moreLiveOpen) state.moreLiveGroupOf else emptyMap(),
        moreLiveAll = live && state.moreLiveAll,
        followed = followed,
        clockMs = state.nowMs / SPORTS_LIVE_BOARD_MINUTE_MS * SPORTS_LIVE_BOARD_MINUTE_MS,
        logoRevision = logoRevision,
        // Upcoming's big games (#137) read them.
        standings = if (tab == SportsLiveTab.UPCOMING) standings else emptyMap(),
        pendingDates = if (tab == SportsLiveTab.UPCOMING) state.upcomingPendingDates else emptyList(),
        channelLists = if (tab == SportsLiveTab.CHANNELS) channelLists else SportsLiveChannelLists.NONE,
        settled = live && state.liveNowSettled && !state.moreLiveOpen,
        settleEpoch = if (live) state.liveNowEpoch else 0,
        truth = if (live) state.truthStatuses.orEmpty() else emptyMap(),
        why = if (live) state.truthWhy else emptyMap(),
        // I2 (#1265): rows no load of this visit answers for read Checking (gated in groupPanelRows).
        unanswered = if (live) state.liveNowUnansweredKeys else emptySet(),
        unansweredAll = live && state.liveNowUnanswered
    )
}

private const val SPORTS_LIVE_BOARD_MINUTE_MS = 60_000L

/**
 * #562 review M1: a state build's [scores] (stamped with the protection of its own inputs) as protected by [protection] now
 * as well: a game saved for later (or any protection added) hides its score at once, never at the next build. Only adds
 * protection: a reveal shows at the next build (the safe way), and a protection not read yet never unstamps a hidden score.
 */
internal fun sportsLiveProtectedNow(scores: Map<String, ScoreSnapshot>, protection: SpoilerProtection): Map<String, ScoreSnapshot> {
    if (scores.values.none { !it.spoilerProtected && protection.protects(it) }) return scores
    return scores.mapValues { (_, event) -> if (!event.spoilerProtected && protection.protects(event)) event.copy(spoilerProtected = true) else event }
}

/**
 * What the list draws for one tab and filter (#71): the items in the order shown, the Scoreboard's rows
 * (Live now and Upcoming, V2: one view per tab) and each card's drawn art. Built in the view model on its
 * compute dispatcher, never in composition, so a large list (60 games on Upcoming) opens without holding
 * the main thread.
 */
@Immutable
data class SportsLiveBoard(
    val tab: SportsLiveTab,
    val filter: String?,
    val items: List<SportsLiveItem>,
    /** The list's rows: the Scoreboard's (Live now, Upcoming), Channels' by region, Replays' (V2 P4); null for Results. */
    val rows: List<ScoreboardRow>?,
    /** Each item's drawn card by `addonId|id` (null: the addon's art). */
    val arts: Map<String, GameArt?>,
    /** Upcoming's Agenda (V2, P3) or Replays' days (P4): [rows] by day; null on the other tabs. */
    val agenda: SportsLiveAgenda? = null,
    /** Channels (phase 2): its view, counts and countries; null on the other tabs. */
    val channels: SportsLiveChannelSummary? = null,
    /** Live now's More live view: [rows] are its games, by sport ([ScoreboardRow.section]). */
    val moreLive: Boolean = false,
    /** That view is All sports' ([SportsLiveBoardInputs.moreLiveAll]). */
    val moreLiveAll: Boolean = false,
    /** Live now's layout epoch it was built in ([SportsLiveBoardInputs.settleEpoch]). */
    val settleEpoch: Int = 0,
    /** #610 review F1: when the view model built it (0: unknown); a Live now board over 90 s old is not drawn. */
    val builtAtMs: Long = 0L,
    /** M2 (#266): the Scores mode it was built under (null: unknown); Matchday refuses a board built under another one. */
    val mode: ScoresMode? = null,
    /** #954: the my-teams switches it was built under ([SpoilerStamp]); both on while they were not read (no score was served). */
    val myTeams: Boolean = false,
    val myTeamsResults: Boolean = false,
    /** I2 (#1265): built with every row unanswered ([SportsLiveBoardInputs.unansweredAll]): drawable over a stale state. */
    val unansweredAll: Boolean = false
) {
    /** True when this board shows [tab] with [filter]. */
    fun shows(tab: SportsLiveTab, filter: String?): Boolean = this.tab == tab && this.filter == filter

    val rowOf: Map<String, ScoreboardRow> by lazy { rows?.associateBy { it.item.streamKey }.orEmpty() }

    companion object {
        /** The tabs drawn from Scoreboard rows (V2, #132): Live now, and Upcoming (as its Agenda). */
        fun isScoreboard(tab: SportsLiveTab): Boolean = tab == SportsLiveTab.LIVE_NOW || tab == SportsLiveTab.UPCOMING

        /**
         * Upcoming's big games (#137): each row with a strict ESPN match rated ([BigGame]) from its ranks, records,
         * channel and note, and its league's standings; a big one carries its rating (the badge, Games to watch).
         */
        internal fun withBigGames(
            rows: List<ScoreboardRow>,
            scores: Map<String, ScoreSnapshot>,
            standings: Map<EspnLeague, Map<String, TeamStanding>>
        ): List<ScoreboardRow> = rows.map { row ->
            val event = ScoreChips.matchedEvent(row.item, scores[row.item.streamKey])?.takeIf { it.state == ScoreState.PRE }
                ?: return@map row
            val rating = BigGame.rate(event, standings[StandingsRepository.leagueOf(event)].orEmpty(), followed = row.followed)
            if (!rating.isBig) return@map row
            // The records read in the card's own order, as its two names above them.
            val homeFirst = ScoreChips.firstIsHome(row.item, event) == true
            val reasons = if (!homeFirst) rating.reasons else rating.reasons.map { reason ->
                val text = reason.text
                if (reason.kind == BigGameReasonKind.RECORDS && text != null) reason.copy(text = text.split(" vs ").reversed().joinToString(" vs ")) else reason
            }
            row.copy(bigGame = rating.copy(reasons = reasons, eventId = event.eventId))
        }

        /** Live now's rows (M4-A, #1293): each with a strict ESPN match carries its [BigGame.pregameScore] for Matchday. */
        internal fun withPregameRatings(rows: List<ScoreboardRow>, scores: Map<String, ScoreSnapshot>): List<ScoreboardRow> = rows.map { row ->
            val event = ScoreChips.matchedEvent(row.item, scores[row.item.streamKey]) ?: return@map row
            val rating = BigGame.pregameScore(event)
            if (rating == 0.0) row else row.copy(pregameRating = rating)
        }

        /**
         * Builds the board for [inputs]: pure but for [channelDead] (Channels' Popular now leaves out channels whose
         * links all failed this session), and slow for a large list, so callers run it off the main thread.
         */
        fun build(
            inputs: SportsLiveBoardInputs,
            zone: ZoneId = ZoneId.systemDefault(),
            channelDead: (SportsLiveItem) -> Boolean = SportsLiveChannelList::deadByMarks
        ): SportsLiveBoard {
            val tab = inputs.tab
            val channelView = if (tab == SportsLiveTab.CHANNELS) {
                channelBoard(
                    items = inputs.items,
                    lists = inputs.channelLists,
                    sections = inputs.filter == null,
                    nowMs = inputs.clockMs,
                    followed = inputs.followed,
                    dead = channelDead
                )
            } else {
                null
            }
            val scores = inputs.scores
            // Live now (J2): its games come in importance order, kept inside each status group.
            val liveNow = tab == SportsLiveTab.LIVE_NOW
            // I2 (#1265 r3): "No streams" comes from ended verdicts, which may be estimates: not on an unanswered row.
            val noStreams = if (inputs.unansweredAll) emptySet() else inputs.noStreams - inputs.unanswered
            val builtRows = if (liveNow && inputs.moreLive.isNotEmpty()) {
                // #215: More live's games ESPN confirmed it does not have read "Listed live" too; its listings that are
                // no game already show no LIVE unless ESPN has them in play (H), so this never touches them.
                moreLiveRows(inputs.items, inputs.moreLive, inputs.otherEvents, scores, inputs.clockMs, inputs.truth, inputs.unanswered, inputs.unansweredAll)
                    .let { built -> withListedLive(built, scoresOn = scores.mode != null && scores.mode != ScoresMode.OFF, unmatched = inputs.unmatched) }
                    .let { built -> withAwaitingScore(built, inputs.awaiting) }
            } else if (isScoreboard(tab)) {
                scoreboardRows(
                    items = inputs.items,
                    tab = tab,
                    scores = scores.scores,
                    mode = scores.mode,
                    revealed = scores.revealed,
                    nowMs = inputs.clockMs,
                    ended = inputs.ended.mapValues { (_, ended) -> ended.event?.let { ended.copy(event = scores.protection.stamp(it)) } ?: ended },
                    followsSide = { item, side ->
                        // #212: with the card's strict ESPN game, ESPN ids decide which side a followed team is.
                        val event = ScoreChips.matchedEvent(item, scores.scores[item.streamKey])
                        inputs.followed.any { TeamFollows.followsCardSide(it, side, item, event) }
                    },
                    excitement = inputs.excitement,
                    keepOrder = liveNow,
                    truth = if (liveNow) inputs.truth else emptyMap(),
                    unanswered = inputs.unanswered,
                    unansweredAll = inputs.unansweredAll
                ).map { row -> if (row.item.streamKey in noStreams) row.copy(noStreams = true) else row }
                    .let { built -> withListedLive(built, scoresOn = scores.mode != null && scores.mode != ScoresMode.OFF, unmatched = inputs.unmatched) }
                    .let { built -> withAwaitingScore(built, inputs.awaiting) }
                    .let { built -> if (tab == SportsLiveTab.UPCOMING) withBigGames(built, scores.scores, inputs.standings) else built }
                    .let { built -> if (liveNow) withPregameRatings(built, scores.scores) else built }
            } else {
                when (tab) {
                    // Channels (phases 1 and 2): Favorites, Recent and Popular now, or the browse view; Replays under
                    // their spoiler-free titles, by day (V2 P4).
                    SportsLiveTab.CHANNELS -> channelView?.rows
                    SportsLiveTab.REPLAYS -> replayRows(inputs.items)
                    else -> null
                }
            }
            // live.29 step 6: each truth row carries why it reads so (the stage's why line).
            val rows = if (inputs.why.isEmpty()) builtRows else builtRows?.map { row -> inputs.why[row.item.streamKey]?.let { row.copy(why = it) } ?: row }
            val agenda = when {
                rows == null -> null
                tab == SportsLiveTab.UPCOMING -> SportsLiveAgenda.of(rows, inputs.clockMs, zone, inputs.pendingDates)
                tab == SportsLiveTab.REPLAYS -> SportsLiveAgenda.ofReplays(rows, inputs.clockMs, zone, scores.savedReplays) {
                    scores.replayMatches[it.streamKey] ?: scores.scores[it.streamKey]
                }
                else -> null
            }
            val items = agenda?.items ?: rows?.map { it.item } ?: inputs.items
            // The cards' drawn art; a row already carries its own.
            val arts = HashMap<String, GameArt?>(items.size * 2)
            rows?.forEach { arts[it.item.streamKey] = it.art }
            for (item in items) {
                if (item.streamKey !in arts) arts[item.streamKey] = GameArt.of(item, scores.scores[item.streamKey])
            }
            // #954: nothing read yet. The default counted as "both off" would refuse the first board of a cold open.
            val unread = scores.protection == SpoilerProtection()
            return SportsLiveBoard(
                tab = tab, filter = inputs.filter, items = items, rows = rows, arts = arts, agenda = agenda, channels = channelView?.summary,
                moreLive = liveNow && inputs.moreLive.isNotEmpty(),
                moreLiveAll = liveNow && inputs.moreLive.isNotEmpty() && inputs.moreLiveAll,
                settleEpoch = inputs.settleEpoch, mode = inputs.scores.mode,
                myTeams = unread || scores.protection.myTeams, myTeamsResults = unread || scores.protection.myTeamsResults,
                unansweredAll = inputs.unansweredAll
            )
        }
    }
}

/**
 * The More live view's rows (user 2026-11-21): [items] in their order (group by group), each under its sport
 * ([ScoreboardRow.section] = its group key in [groupOf]). A listing that is no game ([otherEvents], H) says LIVE only when
 * ESPN has it in play; otherwise it shows no status (the addon's own LIVE is not trusted for these).
 */
internal fun moreLiveRows(
    items: List<SportsLiveItem>,
    groupOf: Map<String, String>,
    otherEvents: Set<String>,
    scores: SportsLiveBoardScores,
    nowMs: Long,
    /** live.29 step 6: the truth pass's statuses (the ESPN-first list); empty under classic. */
    truth: Map<String, GameStatus> = emptyMap(),
    /** I2 (#1265 r3): as [scoreboardRows]' (gated in [groupPanelRows]). */
    unanswered: Set<String> = emptySet(),
    unansweredAll: Boolean = false
): List<ScoreboardRow> {
    val index = items.withIndex().associate { (i, item) -> item.streamKey to i }
    return scoreboardRows(
        items = items,
        tab = SportsLiveTab.LIVE_NOW,
        scores = scores.scores,
        mode = scores.mode,
        revealed = scores.revealed,
        nowMs = nowMs,
        keepOrder = true,
        truth = truth,
        unanswered = unanswered,
        unansweredAll = unansweredAll
    ).sortedBy { index[it.item.streamKey] ?: Int.MAX_VALUE }.map { row ->
        val key = row.item.streamKey
        val status = row.status
        val unconfirmed = key in otherEvents && !(status is GameStatus.Live && status.event != null)
        val shown = if (unconfirmed) {
            row.copy(status = GameStatus.Upcoming(null, hasTimeOfDay = false), group = ScoreboardGroup.STARTING_SOON, chip = null, progress = null, revealable = false)
        } else {
            row
        }
        shown.copy(section = groupOf[key])
    }
}

/**
 * This board with [previous]'s row instances wherever a row did not change (#143). A score poll builds every row of the
 * tab again, and the list tells a row's change by its instance, so keeping the equal ones lets only the rows whose game
 * moved draw again. Only for the same tab and filter; the Agenda's rows are left as built.
 */
internal fun SportsLiveBoard.reusingRows(previous: SportsLiveBoard?): SportsLiveBoard {
    val built = rows ?: return this
    val before = previous?.takeIf { it.tab == tab && it.filter == filter }?.rows
    if (before.isNullOrEmpty()) return this
    val beforeByKey = HashMap<String, ScoreboardRow>(before.size * 2)
    before.forEach { beforeByKey[it.item.streamKey] = it }
    var reused = 0
    val rows = built.map { row ->
        val kept = beforeByKey[row.item.streamKey]?.takeIf { it == row }
        if (kept != null) reused++
        kept ?: row
    }
    if (reused == 0) return this
    // Nothing changed at all: the same list too.
    val sameList = rows.size == before.size && rows.indices.all { rows[it] === before[it] }
    return copy(rows = if (sameList) before else rows)
}

/**
 * How the shown board is shared: as `WhileSubscribed(stopTimeoutMs)`, and while nothing watches, a held Live now board
 * is dropped [maxAgeMs] after the screen stopped watching (live.24 RC review H2): back from the player, the screen
 * draws its skeleton until the fresh board, never the scores, clocks and LIVE marks from before the game. Other tabs'
 * boards are kept (they show no live score), as [SportsLiveBoardCache.instantFor] does for tab switches.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun keptBoardSharing(stopTimeoutMs: Long, maxAgeMs: Long, holdsLiveNow: () -> Boolean): SharingStarted =
    object : SharingStarted {
        override fun command(subscriptionCount: StateFlow<Int>): Flow<SharingCommand> = subscriptionCount
            .map { it > 0 }
            .distinctUntilChanged()
            .transformLatest { watched ->
                if (watched) {
                    emit(SharingCommand.START)
                    return@transformLatest
                }
                delay(stopTimeoutMs)
                emit(SharingCommand.STOP)
                if (holdsLiveNow()) {
                    delay((maxAgeMs - stopTimeoutMs).coerceAtLeast(0L))
                    emit(SharingCommand.STOP_AND_RESET_REPLAY_CACHE)
                }
            }
            .dropWhile { it != SharingCommand.START }
            .distinctUntilChanged()
    }

/**
 * The boards last built for each view (#143: tab, filter and Channels' browse view), with the inputs each was built
 * from. A tab opened again shows its last board at once ([shownFor]) while the fresh one is built, and builds nothing
 * when its inputs did not change ([reusable]). Bounded to the [maxViews] views used last; thread-safe.
 */
internal class SportsLiveBoardCache(
    private val maxViews: Int = MAX_VIEWS,
    private val now: () -> Long = System::currentTimeMillis
) {
    private class Entry(val inputs: SportsLiveBoardInputs, val board: SportsLiveBoard, val builtAtMs: Long)

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > maxViews
    }

    /** The board last built for [inputs]' view, whatever it was built from; null when none (its rows are reused). */
    @Synchronized
    fun shownFor(inputs: SportsLiveBoardInputs): SportsLiveBoard? = entries[viewOf(inputs)]?.board

    /**
     * The board to show at once for [inputs]' view while the fresh one is built ([shownFor]), unless it is Live now's
     * and older than [LIVE_MAX_AGE_MS] (live.23 review H2: a board kept from 20 minutes before showed its scores, clocks
     * and LIVE marks as they were): then none, and the tab waits for its fresh board. Other tabs show no live score.
     */
    @Synchronized
    fun instantFor(inputs: SportsLiveBoardInputs): SportsLiveBoard? {
        val entry = entries[viewOf(inputs)] ?: return null
        if (inputs.tab == SportsLiveTab.LIVE_NOW && now() - entry.builtAtMs > LIVE_MAX_AGE_MS) return null
        return entry.board
    }

    /** The board last built for [inputs]' view when it was built from these very inputs; null otherwise. */
    @Synchronized
    fun reusable(inputs: SportsLiveBoardInputs): SportsLiveBoard? = entries[viewOf(inputs)]?.takeIf { it.inputs == inputs }?.board

    @Synchronized
    fun put(inputs: SportsLiveBoardInputs, board: SportsLiveBoard) {
        entries[viewOf(inputs)] = Entry(inputs, board, now())
    }

    private var scope: Any? = null

    /**
     * What of the spoiler protection a kept board depends on (live.23 review S2): the saved / ended games and "Hide my
     * teams' scores". Not the whole [SpoilerProtection]: its clock changes on every read.
     */
    internal data class ProtectionScope(val games: Set<Pair<String, Long?>>, val myTeams: Boolean) {
        companion object {
            val NONE = ProtectionScope(emptySet(), false)
            fun of(protection: SpoilerProtection) =
                ProtectionScope(protection.games.mapTo(HashSet()) { it.eventId to it.endedAtMs }, protection.myTeams)
        }
    }

    /** Bumped each time the boards are dropped: a board built before it is never put back ([putIfCurrent]). */
    @get:Synchronized
    var generation = 0
        private set

    /**
     * The profile and settings every board was built for (#143): a profile switch, or a change of My sports, the followed
     * teams, the Scores setting, the hidden titles or the spoiler protection ([ProtectionScope]), drops every board, so
     * another profile's or setting's list, or a score just protected, never shows, not even for a moment.
     */
    @Synchronized
    fun scopeTo(next: Any) {
        if (scope != null && scope != next) clear()
        scope = next
    }

    @Synchronized
    fun clear() {
        entries.clear()
        generation++
    }

    /** [put], unless the boards were dropped since [builtIn] (a board built ahead for a profile no longer shown). */
    @Synchronized
    fun putIfCurrent(builtIn: Int, inputs: SportsLiveBoardInputs, board: SportsLiveBoard) {
        if (builtIn == generation) put(inputs, board)
    }

    /** True when a board is held for [tab] with [filter] and no Channels browse view. */
    @Synchronized
    fun has(tab: SportsLiveTab, filter: String?): Boolean = entries.containsKey(viewOf(tab, filter, null))

    /** #608: the board kept for [inputs]' view with the inputs it was built from, when built at most [maxAgeMs] ago. */
    @Synchronized
    fun keptFor(inputs: SportsLiveBoardInputs, maxAgeMs: Long): Pair<SportsLiveBoard, SportsLiveBoardInputs>? =
        entries[viewOf(inputs)]?.takeIf { now() - it.builtAtMs <= maxAgeMs }?.let { it.board to it.inputs }

    companion object {
        const val MAX_VIEWS = 8

        /** Live now's kept board shows at once only this long after it was built ([instantFor]): one poll and a bit. */
        const val LIVE_MAX_AGE_MS = com.nuvio.tv.core.sportslive.SportsLiveCalmOpen.NEW_VISIT_MS

        // Live now's More live view is a view of its own: its board never shows (or lends rows) for the main list.
        fun viewOf(inputs: SportsLiveBoardInputs): String = viewOf(
            inputs.tab,
            inputs.filter,
            inputs.channelLists.browse?.kind?.name ?: (if (inputs.moreLiveAll) ALL_SPORTS_VIEW else MORE_LIVE_VIEW)
                .takeIf { inputs.moreLive.isNotEmpty() || inputs.otherEvents.isNotEmpty() }
        )

        private const val MORE_LIVE_VIEW = "moreLive"

        // All sports (My sports ▾) lists My sports' games too: never More live's board (gemini review #4).
        private const val ALL_SPORTS_VIEW = "allSports"

        private fun viewOf(tab: SportsLiveTab, filter: String?, browse: String?): String = "${tab.name}|${filter.orEmpty()}|${browse.orEmpty()}"
    }
}

/**
 * Upcoming's ESPN matches as last seen (live.23 RC, TV report: "coming from Channels back to Upcoming it loads, then
 * shifts to say Games to watch"). The screen tracks scores only for the tab on screen, so on the way back Upcoming's
 * games have no match until their feeds answer again; the board built in that gap lost its big games (Games to watch),
 * ESPN's start times and logos, and the next one put them back above the time slots. Each Upcoming card with no match
 * now is given its last pre-game one, so the board comes back as it was left and later builds only update rows.
 * Pre-game only: no score is ever kept (a game in play or over forgets its card), nothing under Scores Off, and a drop
 * of every board (profile or setting change, [SportsLiveBoardCache.generation]) forgets them all.
 */
internal class SportsLiveKnownMatches(private val max: Int = MAX_KEPT) {
    private val pre = object : LinkedHashMap<String, ScoreSnapshot>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ScoreSnapshot>?): Boolean = size > max
    }
    private var generation = 0

    /** Learns [scores]' pre-game matches, by card key, for the boards of [generation]. */
    @Synchronized
    fun learn(scores: Map<String, ScoreSnapshot>, generation: Int) {
        if (generation != this.generation) {
            pre.clear()
            this.generation = generation
        }
        for ((key, snapshot) in scores) {
            if (snapshot.state == ScoreState.PRE) pre[key] = snapshot else pre.remove(key)
        }
    }

    /** [inputs] with each Upcoming card that has no match now given its last pre-game one; any other board as it is. */
    @Synchronized
    fun fill(inputs: SportsLiveBoardInputs): SportsLiveBoardInputs {
        val scores = inputs.scores
        if (inputs.tab != SportsLiveTab.UPCOMING || scores.mode == null || scores.mode == ScoresMode.OFF || pre.isEmpty()) return inputs
        var filled: HashMap<String, ScoreSnapshot>? = null
        for (item in inputs.items) {
            val key = item.streamKey
            if (key in scores.scores) continue
            val known = pre[key] ?: continue
            val into = filled ?: HashMap(scores.scores).also { filled = it }
            into[key] = known
        }
        return filled?.let { inputs.copy(scores = scores.copy(scores = it)) } ?: inputs
    }

    companion object {
        /** Upcoming holds ~2,500 games on the user's My sports; room for all of them. */
        const val MAX_KEPT = 5_000
    }
}
