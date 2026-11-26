package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * #580 (decision #487, design call): under the ESPN-first list Home's Live now row lists the games ESPN serves in play
 * first and "Probably live" after, but only at a fresh layout (the first settled pass of a Home visit, or of another
 * profile). The order is then frozen: a card never moves while the row is browsed (a re-sort on every confirmation would
 * move cards under focus, as Live now's graduation in place avoids). A game that arrives later joins at the end; a game
 * that goes leaves. The next fresh layout re-sorts. The same row reads the same order after a return to Home within
 * [HOME_LIVE_WORK_MAX_AGE_MS], so a restored focus lands on the same card.
 */
internal data class HomeRowOrder(val profileId: Any?, val keys: List<String>, val atMs: Long)

/** The last frozen order of this process; null before the first. */
@Volatile
internal var lastHomeRowOrder: HomeRowOrder? = null

/** [order] when it was frozen for [profile] and is at most [HOME_LIVE_WORK_MAX_AGE_MS] old at [nowMs]; else null. */
internal fun homeRowOrderFor(order: HomeRowOrder?, profile: Any?, nowMs: Long): HomeRowOrder? =
    order?.takeIf { it.profileId == profile && nowMs - it.atMs in 0..HOME_LIVE_WORK_MAX_AGE_MS }

/** Card keys of [items] with every game not Probably live first and the Probably live ones after, each in its own order. */
internal fun homeConfirmedFirstKeys(items: List<SportsLiveItem>, probablyLive: Set<String>): List<String> {
    val (probably, rest) = items.map { it.streamKey }.partition { it in probablyLive }
    return rest + probably
}

/** [items] in the frozen [order]; a card the order does not know joins at the end in its own order. Null order: as is. */
internal fun homeApplyRowOrder(items: List<SportsLiveItem>, order: List<String>?): List<SportsLiveItem> {
    if (order == null) return items
    val rank = HashMap<String, Int>(order.size)
    order.forEachIndexed { index, key -> rank.putIfAbsent(key, index) }
    // sortedBy is stable: unknown cards (rank = size) keep their own order at the end.
    return items.sortedBy { rank[it.streamKey] ?: order.size }
}
