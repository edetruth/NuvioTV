package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * #580 (decision #487, design call): under the ESPN-first list Home's Live now row lists the games ESPN serves in play
 * first, "Probably live" after and everything else (not started, postponed, probably ended, channels) last, each tier in
 * the feed's importance order. The order is recomputed only while the row is NOT focused ([HomeViewModel.liveNowRowFocused]):
 * while it holds focus the last order is kept, so a card never moves under focus (a re-sort on every confirmation would
 * move cards under focus, as Live now's graduation in place avoids). A game that arrives while focused joins at the end.
 * The order belongs to one profile; another profile's is never applied.
 */
internal data class HomeRowOrder(val profileId: Any?, val keys: List<String>)

/** The keys of [order] when it was made for [profile]; else null (the feed's own order). */
internal fun homeRowOrderKeysFor(order: HomeRowOrder?, profile: Any?): List<String>? =
    order?.takeIf { it.profileId == profile }?.keys

/**
 * Card keys of [items], tiered: [countedLive] (ESPN in play, a delay after play started), then [probablyLive], then the
 * rest; each tier keeps [items]' own (importance) order.
 */
internal fun homeConfirmedFirstKeys(items: List<SportsLiveItem>, countedLive: Set<String>, probablyLive: Set<String>): List<String> {
    val keys = items.map { it.streamKey }
    return keys.filter { it in countedLive } +
        keys.filter { it !in countedLive && it in probablyLive } +
        keys.filter { it !in countedLive && it !in probablyLive }
}

/** [items] in the kept [order]; a card the order does not know joins at the end in its own order. Null order: as is. */
internal fun homeApplyRowOrder(items: List<SportsLiveItem>, order: List<String>?): List<SportsLiveItem> {
    if (order == null) return items
    val rank = HashMap<String, Int>(order.size)
    order.forEachIndexed { index, key -> rank.putIfAbsent(key, index) }
    // sortedBy is stable: unknown cards (rank = size) keep their own order at the end.
    return items.sortedBy { rank[it.streamKey] ?: order.size }
}
