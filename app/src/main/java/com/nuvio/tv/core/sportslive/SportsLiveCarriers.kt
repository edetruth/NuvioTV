package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * #785 (one game, one row): the cards of a new build by every source they carry ([sourceKeys]: a card's
 * [SportsLiveItem.streamKey] and its merged copies'). A list that keeps rows from an earlier build (Live now while
 * browsed or once shown, the focused card, the mini player's game, the open player panel) finds a kept row's game here:
 * a copy a later merge folded into another card IS that card, never a second row of the game beside it.
 */
class SportsLiveCarriers(cards: List<SportsLiveItem>) {
    private val bySource = HashMap<String, SportsLiveItem>(cards.size * 2).apply {
        for (card in cards) for (key in sourceKeys(card)) putIfAbsent(key, card)
    }

    /** The card carrying the source [key], as itself or as a merged copy; null when none does. */
    fun ofKey(key: String): SportsLiveItem? = bySource[key]

    /** The card carrying [row]'s game: its own source first, then its merged copies'; null when none does. */
    fun of(row: SportsLiveItem): SportsLiveItem? = sourceKeys(row).firstNotNullOfOrNull { bySource[it] }

    companion object {
        /** [item]'s sources: its own stream key, then its merged copies'. */
        fun sourceKeys(item: SportsLiveItem): List<String> =
            if (item.alternates.isEmpty()) listOf(item.streamKey) else listOf(item.streamKey) + item.alternates.map { it.streamKey }
    }
}
