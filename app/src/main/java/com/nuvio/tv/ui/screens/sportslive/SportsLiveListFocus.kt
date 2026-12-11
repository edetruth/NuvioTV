package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.ui.focus.FocusRequester
import com.nuvio.tv.core.sportslive.SportsLiveCarriers
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * The card a move into the list (Down from the tab or filter row, OK on a tab or chip) lands on:
 * the last focused card when it is on screen, else the first card on screen, else the first card.
 * Only a card on screen is composed, so only such a card can take focus; aiming at one scrolled
 * away would leave focus stuck where it was.
 */
fun sportsLiveListEntryKey(keys: List<String>, focusedKey: String?, visibleIndices: List<Int>): String? {
    val focusedIndex = focusedKey?.let(keys::indexOf) ?: -1
    if (focusedIndex >= 0 && focusedIndex in visibleIndices) return focusedKey
    val firstVisible = visibleIndices.filter { it in keys.indices }.minOrNull()
    return firstVisible?.let(keys::get) ?: keys.firstOrNull()
}

/**
 * #692: whether the "N new / N confirmed" line, just added above row 0, is scrolled into view. Only while the list is at
 * its top and no row has focus yet; once a row has focus, revealing it would push that row down (nothing moves above
 * focus), so the line stays above the viewport and Up reaches it.
 */
fun sportsLiveRevealNewRowsLine(hasLine: Boolean, firstVisibleIndex: Int, listHasFocus: Boolean): Boolean =
    hasLine && firstVisibleIndex <= 1 && !listHasFocus

/**
 * RC3 review B2 (#692): where Up goes from a row onto the line or card of the list above it ([target]). The "N new" line
 * goes in above the viewport while a row has focus, and an item off screen is not composed: its requester has no node to
 * focus. On screen ([onScreen]): [target]. Off screen: the default search, which composes the item above in the list,
 * scrolls it in and focuses it, never a requester with nothing behind it.
 */
fun sportsLiveUpInList(target: FocusRequester, onScreen: Boolean): FocusRequester =
    if (onScreen) target else FocusRequester.Default

/**
 * [current] with the focused card ([focusedId]) kept when the list no longer has it (#145): a load or a
 * verdict never takes the card from under the user. It goes back where it was in [previous], after the
 * nearest card before it still listed (first when none is); it leaves on the next build once focus moves.
 * An emptied list (a profile switch, every catalog gone) keeps nothing. #785: a card a merge folded into another card
 * of [current] is not gone: that card is its game, so it is never added back as a second row of the game.
 */
fun sportsLiveKeepFocused(previous: List<SportsLiveItem>, current: List<SportsLiveItem>, focusedId: String?): List<SportsLiveItem> {
    if (focusedId == null || current.isEmpty() || current.any { it.id == focusedId }) return current
    val index = previous.indexOfFirst { it.id == focusedId }
    if (index < 0) return current
    if (SportsLiveCarriers(current).of(previous[index]) != null) return current
    val listed = current.mapTo(HashSet()) { it.id }
    val before = previous.subList(0, index).lastOrNull { it.id in listed }
    val at = if (before == null) 0 else current.indexOfFirst { it.id == before.id } + 1
    return current.toMutableList().apply { add(at, previous[index]) }
}

/**
 * Live now while the user browses it (F6, extended by TV QA BUG7 / Q5: "rows never re-order under focus"): [previous]
 * as shown, in its order and with its count, each row refreshed from [current] (its score, its state) and a row a load
 * dropped kept in place; the rows [current] adds are held back ([SportsLiveFrozenList.heldBack]) for the "N new" on
 * Refresh, which shows them. The list changes only when the user asks, or once they leave it. Nothing shown yet (the
 * first load) or an emptied list: [current] as it is. #785: a row a merge folded into another card is that card
 * ([sportsLiveCarried]), never kept as a second row of the game.
 */
fun sportsLiveFreeze(previous: List<SportsLiveItem>, current: List<SportsLiveItem>): SportsLiveFrozenList {
    if (previous.isEmpty() || current.isEmpty()) return SportsLiveFrozenList(current, emptyList())
    val shown = sportsLiveCarried(previous, current).map { (row, card) -> card ?: row }
    val shownIds = shown.mapTo(HashSet()) { it.id }
    return SportsLiveFrozenList(shown, current.filter { it.id !in shownIds })
}

/**
 * Live now once shown this visit (J1, live.23: "4 games, then 33 arrive and the rows reshuffle"): [previous]'s rows still
 * in [current], in [previous]'s order and refreshed from [current]; a row a load dropped goes; the rows [current] adds
 * wait ([SportsLiveFrozenList.heldBack]) for "N new". Nothing shown yet, nothing of it left, or an emptied list:
 * [current] as it is. #785: a row a merge folded into another card is that card ([sportsLiveCarried]): the game stays,
 * once, instead of leaving while its card waits for "N new".
 */
fun sportsLiveCalm(previous: List<SportsLiveItem>, current: List<SportsLiveItem>): SportsLiveFrozenList {
    if (previous.isEmpty() || current.isEmpty()) return SportsLiveFrozenList(current, emptyList())
    val kept = sportsLiveCarried(previous, current).mapNotNull { it.second }
    if (kept.isEmpty()) return SportsLiveFrozenList(current, emptyList())
    val shownIds = kept.mapTo(HashSet()) { it.id }
    return SportsLiveFrozenList(kept, current.filter { it.id !in shownIds })
}

/**
 * #785 (one game, one row): [previous]'s rows, in order, each with the card of [current] that carries it now: itself
 * (by id, refreshed), else the card a merge folded it into ([SportsLiveCarriers]); null when no card carries it (a load
 * dropped it: the caller keeps or drops it). A card is listed once: in its own place when it was shown as itself, else
 * in the place of the first row it carries; a folded copy beside it leaves.
 */
private fun sportsLiveCarried(previous: List<SportsLiveItem>, current: List<SportsLiveItem>): List<Pair<SportsLiveItem, SportsLiveItem?>> {
    val byId = current.associateBy { it.id }
    val carriers = SportsLiveCarriers(current)
    val ownPlace = previous.mapNotNullTo(HashSet()) { row -> byId[row.id]?.id }
    val placed = HashSet<String>()
    val rows = ArrayList<Pair<SportsLiveItem, SportsLiveItem?>>(previous.size)
    for (row in previous) {
        val own = byId[row.id]
        val card = own ?: carriers.of(row)
        when {
            card == null -> rows += row to null
            own == null && card.id in ownPlace -> Unit
            placed.add(card.id) -> rows += row to card
        }
    }
    return rows
}

/**
 * #657 (owner 2026-11-30): the rows of the addons that answered after Live now's early list ([lateIds]: new rows of the
 * full load that followed it) join [list] as they arrive, but only below the focused row [anchorId], never above it, so
 * no row at or above the focus moves. Each goes right after the nearest row before it in [built] that is shown (first
 * when none). It keeps waiting in [SportsLiveFrozenList.heldBack] for "N new" when its place is at or above the focus,
 * when it is no live row ([built]'s first [liveCount] rows are), or when it is a merged card standing for a row already
 * shown (one of its [SportsLiveItem.alternates] is listed). [anchorId] null: nothing is focused in the list, every late
 * row joins; [anchorId] not in the list (focus somewhere else on the screen): its place is unknown, none joins.
 */
fun sportsLiveLateRows(
    list: SportsLiveFrozenList,
    built: List<SportsLiveItem>,
    liveCount: Int,
    lateIds: Set<String>,
    anchorId: String?
): SportsLiveFrozenList {
    if (lateIds.isEmpty() || list.heldBack.isEmpty()) return list
    if (anchorId != null && list.items.none { it.id == anchorId }) return list
    val items = list.items.toMutableList()
    val listed = items.mapTo(HashSet()) { it.id }
    val waiting = list.heldBack.mapTo(HashSet()) { it.id }
    val joined = HashSet<String>()
    val live = built.subList(0, liveCount.coerceIn(0, built.size))
    live.forEachIndexed { index, item ->
        if (item.id !in lateIds || item.id !in waiting || item.id in listed) return@forEachIndexed
        if (item.alternates.any { it.id in listed }) return@forEachIndexed
        val before = live.subList(0, index).lastOrNull { it.id in listed }
        val at = if (before == null) 0 else items.indexOfFirst { it.id == before.id } + 1
        val anchorAt = anchorId?.let { id -> items.indexOfFirst { it.id == id } } ?: -1
        if (at <= anchorAt) return@forEachIndexed
        items.add(at, item)
        listed += item.id
        joined += item.id
    }
    if (joined.isEmpty()) return list
    return SportsLiveFrozenList(items, list.heldBack.filter { it.id !in joined })
}

/** Live now frozen while browsed: the [items] shown, and the new rows [heldBack] until the user asks for them. */
data class SportsLiveFrozenList(val items: List<SportsLiveItem>, val heldBack: List<SportsLiveItem>)

/**
 * The card that takes [selectedKey]'s place after the list changed under the same tab and filter:
 * [selectedKey] itself while it is still listed; otherwise the nearest card after it in
 * [previousKeys] that is still listed, else the nearest before it, else the first card; null for an
 * empty list. The selection (and the preview) never stays on a card that is no longer listed.
 */
fun sportsLiveKeyAfterRemoval(previousKeys: List<String>, currentKeys: List<String>, selectedKey: String?): String? {
    if (currentKeys.isEmpty()) return null
    if (selectedKey == null) return currentKeys.first()
    if (selectedKey in currentKeys) return selectedKey
    val listed = currentKeys.toHashSet()
    val index = previousKeys.indexOf(selectedKey)
    if (index < 0) return currentKeys.first()
    return previousKeys.subList(index + 1, previousKeys.size).firstOrNull { it in listed }
        ?: previousKeys.subList(0, index).lastOrNull { it in listed }
        ?: currentKeys.first()
}

/**
 * #1266: focus on the already selected tab (the tab row, [sameTab]) clears the focused card (BUG8: the tab row shows the
 * list's own first game). Not before the return from another screen ran ([returnHandled] false, [SportsLiveSectionFocusEffects]):
 * back from Details the tab row holds focus while the board is rebuilt, and clearing then lost the card left, so
 * the stage showed the first game (the player return survived on the game played).
 */
internal fun sportsLiveTabFocusClearsCard(sameTab: Boolean, returnHandled: Boolean): Boolean = sameTab && returnHandled

/** What a change of the listed cards (same tab and filter) does to the focused card ([sportsLiveListChange]). */
internal sealed interface SportsLiveListChange {
    /** The list is still being built: no change, the focused card and the list last shown stay. */
    object Wait : SportsLiveListChange

    /** The focused card (or none) stays. */
    object Keep : SportsLiveListChange

    /** The focused card is no longer listed: [key] takes its place (null: the list is empty). */
    data class Move(val key: String?) : SportsLiveListChange
}

/**
 * The focused card [focusedKey] after the list (same tab and filter) went from [shownKeys] to [keys]. A list still being
 * built ([pending], `sportsLiveBoardPending`: back on Live now after more than 90 s the kept board is refused, #610, and
 * the list lists nothing for the whole rebuild) is no change (#1226): read as every card removed, it cleared the card
 * left, so Back put focus on the tab row and the stage on the first row. A card no longer listed hands over to the card
 * a merge folded it into ([carrierOf], #785), else the nearest ([sportsLiveKeyAfterRemoval]).
 */
internal fun sportsLiveListChange(
    shownKeys: List<String>,
    keys: List<String>,
    focusedKey: String?,
    pending: Boolean,
    carrierOf: (String) -> String? = { null }
): SportsLiveListChange {
    if (pending) return SportsLiveListChange.Wait
    if (focusedKey == null || focusedKey in keys) return SportsLiveListChange.Keep
    return SportsLiveListChange.Move(carrierOf(focusedKey) ?: sportsLiveKeyAfterRemoval(shownKeys, keys, focusedKey))
}

/**
 * M3: the row nearest where [goneId] was in [previousIds], among [currentIds]: the closest by distance, the one before
 * it first on a tie. Null when [goneId] was not in [previousIds] or none of its rows is listed.
 */
fun sportsLiveNearestRow(previousIds: List<String>, goneId: String, currentIds: List<String>): String? {
    val index = previousIds.indexOf(goneId)
    if (index < 0) return null
    val listed = currentIds.toHashSet()
    for (distance in 1..previousIds.size) {
        previousIds.getOrNull(index - distance)?.takeIf { it in listed }?.let { return it }
        previousIds.getOrNull(index + distance)?.takeIf { it in listed }?.let { return it }
    }
    return null
}

/**
 * M3 (live.26): Back from the player, focus goes to the row [target] (the game playing now). Compose's focus restorer on
 * the list answers a request from outside the list with the row it remembers (the one played from, before any zap), so
 * focus counts as returned only once [target] itself holds it ([focusedKey]: the focused row while the list holds
 * focus, else null). [request] asks again after each frame ([awaitFrame]), at most [attempts] times; once the list holds
 * focus the next request is a move inside it, which the restorer leaves alone. True when [target] got focus.
 */
suspend fun sportsLiveFocusReturnRow(
    target: String,
    attempts: Int,
    focusedKey: () -> String?,
    request: () -> Unit,
    awaitFrame: suspend () -> Unit
): Boolean {
    repeat(attempts) {
        request()
        awaitFrame()
        if (focusedKey() == target) return true
    }
    return false
}

/**
 * #697 (owner 2026-12-01): a fresh open of Live now starts focus at the top of the list; only a return from a page pushed
 * over it (the player, Game, Details) restores the focused row and scroll. The section's focus and scroll are saved with
 * its back stack entry, which the sidebar's save/restore and a profile switch would also bring back (a row mid-list
 * from the last visit). They are saved under the section's composition key, which includes [epoch]: a fresh open
 * ([bump]: sidebar entry to the section, profile switch) changes it, so nothing is restored; a pop back keeps it.
 */
object SportsLiveFreshOpen {
    @Volatile
    var epoch: Int = 0
        private set

    fun bump() {
        epoch++
    }
}
