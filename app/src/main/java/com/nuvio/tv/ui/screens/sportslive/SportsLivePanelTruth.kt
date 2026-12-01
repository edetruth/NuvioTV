package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * The live games panel's games cut for grouping (classic: [com.nuvio.tv.core.sportslive.LiveNowSplit]): still [live],
 * [justEnded] (the strip, in list order) with their [ended] verdicts, the [finished] card keys of every game listed (not
 * counted on the chips, passed over by CH±), and the [scores] the rows may draw.
 */
internal data class PanelSplit(
    val live: List<SportsLiveItem>,
    val justEnded: List<SportsLiveItem>,
    val ended: Map<String, EndedGame>,
    val finished: Set<String>,
    val scores: Map<String, ScoreSnapshot>,
    /** #659 (review): classic, games whose ESPN match has not started ([LiveNowSplit.notStarted]): listed, never counted live. */
    val notStarted: Set<String> = emptySet()
)

/**
 * live.29 step 7b (#524; spec player-panel "ESPN-first panel"): the panel's [list] (under its chip; [all] every game it
 * lists) cut by the truth pass's [rows] (Live now's one producer, [SportsLiveTruthLiveNow.rows], made over [all]), so a game
 * reads the same status and counts the same in the panel, on Live now and on Home (#496):
 * - an ESPN final or Probably ended game goes to Just ended (its linger as on Live now), a game past its linger or one the
 *   pass calls no game (Live now's Other streams) leaves the panel;
 * - postponed or cancelled games stay listed (Not playing) and count as finished, as classic;
 * - only the snapshots the pass confirms are drawn ([sportsLiveTruthScores]): no score of a probably live or waiting game.
 * Probably live and Checking games stay in [live]: listed and zapped to, never counted live (the caller's `uncounted`).
 */
internal fun panelTruthSplit(
    list: List<SportsLiveItem>,
    all: List<SportsLiveItem>,
    rows: SportsLiveTruthRows,
    scores: Map<String, ScoreSnapshot>
): PanelSplit {
    // Live coverage (step 6b, Q-G10) leaves the panel as Other streams do.
    val gone = rows.dropped + rows.otherStreams + rows.coverage
    val live = list.filter { it.streamKey !in rows.ended && it.streamKey !in gone }
    val justEnded = list.filter { it.streamKey in rows.ended && it.streamKey !in gone }
    val finished = all.mapNotNullTo(HashSet()) { item ->
        item.streamKey.takeIf { it in rows.ended || it in gone || it in rows.notPlaying }
    }
    return PanelSplit(
        live = live,
        justEnded = justEnded,
        ended = justEnded.mapNotNull { item -> rows.ended[item.streamKey]?.let { item.streamKey to it } }.toMap(),
        finished = finished,
        scores = sportsLiveTruthScores(scores, rows.statuses)
    )
}

/**
 * live.29 step 7b (§1.7): the games of [all] the panel's chips leave out of their counts under the ESPN-first list: every
 * game but those Live now counts live ([SportsLiveTruthRows.countedLive]: in play by ESPN, or a delay after play
 * started). So a chip never counts a probably live, waiting or not-started game, and its "live" number is Live now's.
 * Channels are not games: counted as before.
 */
internal fun panelTruthUncounted(all: List<SportsLiveItem>, rows: SportsLiveTruthRows): Set<String> =
    all.mapNotNullTo(HashSet()) { item -> item.streamKey.takeIf { !item.isChannel && it !in rows.countedLive } }

/**
 * live.29 #581 (review #524a L4): the games the panel hands the truth pass (its PANEL demand and Live now's one producer):
 * [all] it lists, plus the game playing ([playing]) when no card of [all] plays it (its own key or a merged card's
 * source), so a game started from Upcoming, the Game page or Your teams outside the panel's lists is judged too and Now
 * playing reads the truth pass, never the classic rules. A channel is never judged.
 */
internal fun panelTruthItems(all: List<SportsLiveItem>, playing: SportsLiveItem?): List<SportsLiveItem> =
    if (playing == null || playing.isChannel || panelCardOf(all, playing.streamKey) != null) all else all + playing

/** The card key whose truth status Now playing reads ([panelTruthItems]): the card of [all] that plays [playingKey], else its own. */
internal fun panelPlayingTruthKey(all: List<SportsLiveItem>, playingKey: String): String =
    panelCardOf(all, playingKey)?.streamKey ?: playingKey

private fun panelCardOf(all: List<SportsLiveItem>, key: String): SportsLiveItem? =
    all.firstOrNull { it.streamKey == key } ?: all.firstOrNull { card -> card.alternates.any { it.streamKey == key } }
