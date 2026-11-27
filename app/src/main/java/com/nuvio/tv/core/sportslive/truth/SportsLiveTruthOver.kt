package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * live.29 #581 (step 7 remainder): which games the next-game pickers pass over under the ESPN-first list (Up next and Next
 * live game on the end card and the player's panel, the panel's dual pick, Second game, the dual panes' Up next and ▲ ▼):
 * only what the truth pass calls over, the same games every list shows over (spec player-cards "Up next under the
 * ESPN-first list"):
 * - an ESPN final ([TruthStatus.Confirmed.Final]);
 * - Probably ended ([TruthStatus.Probably.Ended]: its sport's length or the cap passed, a dead link or no link at all, as
 *   the pass judges them; never for a game ESPN saw in play);
 * - postponed or cancelled ([TruthStatus.Confirmed.Off] that may not resume).
 * Never a game ESPN serves in play (a final the score delay still holds is in play), a delay that may resume, Checking,
 * Probably live or not started. The classic rules (the probe's ended set, dead links, estimates) are not read again.
 */
object SportsLiveTruthOver {

    /** Whether [status] is over for the pickers. */
    fun isOver(status: TruthStatus): Boolean =
        status == TruthStatus.Confirmed.Final ||
            status is TruthStatus.Probably.Ended ||
            (status is TruthStatus.Confirmed.Off && !status.mayResume)

    /**
     * Every source key (a merged card's alternates too) of the cards of [items] that [snapshot] (already read at the
     * clock, [TruthSnapshot.at]) calls over. A card the pass does not judge is not over: it is still waiting for its
     * first answer, as Live now shows it (Checking). #605: a card the pass calls an Other stream (no game, or no sport and
     * no start) is passed over too, as the player panel and Home leave it out.
     */
    fun sourceKeys(items: List<SportsLiveItem>, snapshot: TruthSnapshot): Set<String> =
        items.filter { item -> item.streamKey in snapshot.otherStreams || snapshot.games[item.streamKey]?.status?.let(::isOver) == true }
            .flatMapTo(HashSet()) { item -> (listOf(item) + item.alternates).map { it.streamKey } }
}
