package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.CalendarSeries
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.screens.collection.FolderDetailUiState
import com.nuvio.tv.ui.screens.collection.FolderTab
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.GridItem
import com.nuvio.tv.ui.screens.home.HeroCarouselRow
import com.nuvio.tv.ui.screens.home.HomeRow
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.ModernHomePresentationState
import com.nuvio.tv.ui.screens.home.ModernPayload
import com.nuvio.tv.ui.screens.home.SportsLiveHomeRow
import com.nuvio.tv.ui.screens.home.buildCarouselRowLookups
import com.nuvio.tv.ui.screens.library.LibraryUiState
import com.nuvio.tv.ui.screens.player.PlayerNavigationArgs
import com.nuvio.tv.ui.screens.search.SearchUiState
import com.nuvio.tv.ui.screens.stream.StreamScreenUiState
import com.nuvio.tv.ui.util.asStable
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update

/*
 * #686 stage C (owner 2026-12-01: EXCLUDE, don't mask). While a replay is hidden for the active profile
 * ([SportsLiveReplayGate.hides], the D1 rule) it is listed nowhere outside Sports & Live: Search, its suggestions and
 * See all, Discover, the Library, folders, Home's rows, hero, grid, Modern presentation and Continue Watching, the
 * ambient slideshow; the launcher's rows leave out a replay any profile hides (D6, [SportsLiveReplayGate.hidesForAnyProfile]).
 * It stays watchable in Sports & Live > Replays. Each list owner keeps what it loaded and publishes it filtered, again on
 * every gate change, keyed by the gate's [SportsLiveReplayGate.stamp] (a read right after a profile switch misses every
 * cache and fails closed, rc3 B9). A list emptied by the filter is dropped (a loading or placeholder row is kept), so no
 * screen waits for a row that will never fill (rc3 B2). Home's own Sports & Live rows are the section's, never filtered.
 * A route built before (an old launcher row, a restored back stack) still opens the Stream screen and players with the
 * replay's text masked and no art ([sportsLiveStreamRoute], [sportsLiveSpoilerSafePlayback], [sportsLivePlayerArgs]).
 * Any other title passes as the same instance.
 */

/** Whether [id] (a title, or a team folder's video) is left out of every list outside Sports & Live for the active profile. */
fun sportsLiveExcluded(id: String?): Boolean = SportsLiveReplayGate.hides(id)

private fun excluded(contentId: String?, videoId: String?): Boolean = sportsLiveExcluded(contentId) || sportsLiveExcluded(videoId)

// Home's own Sports & Live rows (Live now, Catch up): the section's lists, never filtered (rc3 F5).
private fun sectionRow(addonBaseUrl: String): Boolean =
    SportsLiveHomeRow.isLiveNowRow(addonBaseUrl) || SportsLiveCatchUpHomeRow.isCatchUpRow(addonBaseUrl)

/** [row] without hidden replays; the same row when none is in it. */
fun sportsLiveShownRow(row: CatalogRow): CatalogRow {
    if (sectionRow(row.addonBaseUrl)) return row
    val items = row.items.shownOnly { !sportsLiveExcluded(it.id) }
    return if (items === row.items) row else row.copy(items = items)
}

// [rows] without hidden replays; a row the filter emptied is dropped (a loading row is kept: it is still filling).
private fun shownRows(rows: List<CatalogRow>): List<CatalogRow> = rows.shownEachOrDrop { row ->
    val shown = sportsLiveShownRow(row)
    if (shown !== row && shown.items.isEmpty() && !row.isLoading) null else shown
}

/** [items] (cards, hero slides, Discover results) without hidden replays; the same list when none is. */
fun sportsLiveShownItems(items: List<MetaPreview>): List<MetaPreview> = items.shownOnly { !sportsLiveExcluded(it.id) }

/** Whether [item], a Continue Watching or Up next card, is a hidden replay's (by its content or its episode). */
fun sportsLiveExcludedContinueWatching(item: ContinueWatchingItem): Boolean = when (item) {
    is ContinueWatchingItem.InProgress -> excluded(item.progress.contentId, item.progress.videoId)
    is ContinueWatchingItem.NextUp -> excluded(item.info.contentId, item.info.videoId)
}

/** Continue Watching or Up next [items] without a hidden replay's. */
fun sportsLiveShownContinueWatching(items: List<ContinueWatchingItem>): List<ContinueWatchingItem> =
    items.shownOnly { !sportsLiveExcludedContinueWatching(it) }

/**
 * Whether [progress] is left off the launcher (Watch next, the channel): a replay ANY profile hides (D6: the launcher is
 * shared by every profile; before the profiles' rules are read, every known replay).
 */
fun sportsLiveExcludedProgress(progress: WatchProgress): Boolean =
    SportsLiveReplayGate.hidesForAnyProfile(progress.contentId) || SportsLiveReplayGate.hidesForAnyProfile(progress.videoId)

/** The launcher's Watch next and channel rows ([items]) without a replay any profile hides. */
fun sportsLiveShownProgress(items: List<WatchProgress>): List<WatchProgress> = items.shownOnly { !sportsLiveExcludedProgress(it) }

/** The ambient slideshow's [slides] without a hidden replay's ([AmbientSlide.id] is "type:id"). */
fun sportsLiveShownSlides(slides: List<AmbientSlide>): List<AmbientSlide> = slides.shownOnly { !sportsLiveExcludedSlide(it) }

/** Whether [slide] is a hidden replay's (its slide is cleared from the screen at once: rc3 F6, critique B5). */
fun sportsLiveExcludedSlide(slide: AmbientSlide): Boolean = sportsLiveExcluded(slide.id.substringAfter(':'))

/** A map keyed by title id ([previews]: full metas; trailer urls) without a hidden replay's entry. */
fun <V> sportsLiveShownById(previews: Map<String, V>): Map<String, V> =
    if (previews.keys.none(::sportsLiveExcluded)) previews else previews.filterKeys { !sportsLiveExcluded(it) }

/** A single preview (Home's last enriched one): null when it is a hidden replay's. */
fun sportsLiveShownPreview(preview: MetaPreview?): MetaPreview? = preview?.takeUnless { sportsLiveExcluded(it.id) }

/**
 * Search's [state] as its screens read it: results (and so See all) and Discover without hidden replays, suggestions
 * without a title only hidden replays gave ([SportsLiveSuggestionSources]). Discover keeps showing as many cards as it
 * would have: shown ones move up from the pending list when the first slice held hidden replays (rc3 F3).
 */
fun sportsLiveSearchState(state: SearchUiState, suggestions: SportsLiveSuggestionSources): SearchUiState {
    val rows = state.catalogRows.shownEach(::sportsLiveShownRow)
    val discoverShown = sportsLiveShownItems(state.discoverResults)
    val pendingShown = sportsLiveShownItems(state.pendingDiscoverResults)
    val (discover, pending) = if (discoverShown.size == state.discoverResults.size || pendingShown.isEmpty()) {
        discoverShown to pendingShown
    } else {
        val promote = (state.discoverResults.size - discoverShown.size).coerceAtMost(pendingShown.size)
        (discoverShown + pendingShown.take(promote)) to pendingShown.drop(promote)
    }
    val names = suggestions.shown(state.suggestions)
    if (rows === state.catalogRows && discover === state.discoverResults && pending === state.pendingDiscoverResults &&
        names === state.suggestions
    ) return state
    return state.copy(catalogRows = rows, discoverResults = discover, pendingDiscoverResults = pending, suggestions = names)
}

/** Whether Search saves [rows]' query to Recent searches: only when a real result is shown (rc3 F8: never hidden-only). */
fun sportsLiveSearchShowsResults(rows: Collection<CatalogRow>): Boolean =
    rows.any { row -> row.items.any { !it.id.startsWith("__placeholder_") && !sportsLiveExcluded(it.id) } }

/**
 * Which add-on results gave each suggested title, so Search's suggestions (plain titles: the strip and the keyboard's bar)
 * leave out a hidden replay's title on every gate change and bring it back when it is shown again. The ranked list is
 * kept longer than the strip ([POOL] x [max]) and cut to [max] after the filter (rc3 F2). A title whose sources were
 * forgotten (least recently used, over [MAX_NAMES]) is left out (fails closed, rc3 F8).
 */
class SportsLiveSuggestionSources(private val max: Int = Int.MAX_VALUE) {
    private val idsByName = object : LinkedHashMap<String, MutableSet<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableSet<String>>?): Boolean = size > MAX_NAMES
    }

    /** The titles of [items] (one catalog's results; a hidden replay's masked, #117), each remembered with its ids. */
    fun names(items: List<MetaPreview>): List<String> {
        val names = sportsLiveSuggestionNames(items)
        synchronized(idsByName) {
            items.forEachIndexed { index, item -> idsByName.getOrPut(names[index]) { HashSet() }.add(item.id) }
        }
        return names
    }

    /** How many ranked titles Search keeps for a strip of [max]: enough to fill it after hidden replays leave. */
    fun pool(max: Int): Int = max * POOL

    /** [names] without a title only hidden replays gave, at most [max]; the same list when nothing changes. */
    fun shown(names: List<String>): List<String> {
        val kept = names.shownOnly { name ->
            val ids = synchronized(idsByName) { idsByName[name]?.toList() } ?: return@shownOnly false
            ids.isEmpty() || !ids.all(::sportsLiveExcluded)
        }
        return if (kept.size > max) kept.subList(0, max).toList() else kept
    }

    private companion object {
        const val MAX_NAMES = 2_000
        const val POOL = 4
    }
}

/** Library [entries] without hidden replays (counts, type tabs, genre and year chips are built from these: rc3 F1). */
fun sportsLiveShownLibraryEntries(entries: List<LibraryEntry>): List<LibraryEntry> = entries.shownOnly { !sportsLiveExcluded(it.id) }

/**
 * #762, #775: the calendar's [series] (the Calendar screen, its account sync, Home's library premieres) without hidden
 * replays: a hidden team folder (a "series") is left out, and so is a hidden episode (by video id) of any other series;
 * a series the filter left without episodes is dropped. The same list when nothing is hidden.
 */
fun sportsLiveShownCalendarSeries(series: List<CalendarSeries>): List<CalendarSeries> = series.shownEachOrDrop { entry ->
    if (sportsLiveExcluded(entry.contentId)) return@shownEachOrDrop null
    val episodes = entry.episodes.shownOnly { !sportsLiveExcluded(it.videoId) }
    when {
        episodes === entry.episodes -> entry
        episodes.isEmpty() -> null
        else -> entry.copy(episodes = episodes)
    }
}

/** A calendar list ([series]) through [sportsLiveShownCalendarSeries], again on every gate change. */
fun sportsLiveShownCalendar(series: Flow<List<CalendarSeries>>): Flow<List<CalendarSeries>> =
    series.combine(SportsLiveReplayGate.changes) { list, _ -> sportsLiveShownCalendarSeries(list) }

/** The Library's [state] as its screen reads it: its titles without hidden replays, at once on a gate change. */
fun sportsLiveLibraryState(state: LibraryUiState): LibraryUiState {
    val all = sportsLiveShownLibraryEntries(state.allItems)
    val visible = sportsLiveShownLibraryEntries(state.visibleItems)
    if (all === state.allItems && visible === state.visibleItems) return state
    return state.copy(allItems = all, visibleItems = visible)
}

/** A folder's [tabs] without hidden replays (every tab kept, so tab positions do not move). */
fun sportsLiveShownFolderTabs(tabs: List<FolderTab>): List<FolderTab> = tabs.shownEach { tab ->
    val row = tab.catalogRow ?: return@shownEach tab
    val shown = sportsLiveShownRow(row)
    if (shown === row) tab else tab.copy(catalogRow = shown)
}

/**
 * A folder's [state] as its screens read it: tabs and its follow layout's Home state (rows, grid, Modern presentation)
 * without hidden replays, in the same read as the gate change (rc3 B3: no wait for a rebuild).
 */
fun sportsLiveFolderState(state: FolderDetailUiState, home: SportsLiveHomeFilter): FolderDetailUiState {
    val tabs = sportsLiveShownFolderTabs(state.tabs)
    val followLayout = state.followLayoutHomeState?.let(home::apply)
    if (tabs === state.tabs && followLayout === state.followLayoutHomeState) return state
    return state.copy(tabs = tabs, followLayoutHomeState = followLayout)
}

/**
 * Home's published state ([states]: what every Home layout, its Modern presentation pipeline, dialogs and routes read)
 * without hidden replays, again on every gate change.
 */
fun sportsLiveShownHomeState(states: Flow<HomeUiState>): Flow<HomeUiState> {
    val filter = SportsLiveHomeFilter()
    return states.combine(SportsLiveReplayGate.changes) { state, _ -> filter.apply(state) }
}

/** Leaves hidden replays out of a [HomeUiState]; keeps each list's last answer per gate stamp, so a focus move costs nothing. */
class SportsLiveHomeFilter {
    private val rows = Memo<List<CatalogRow>>()
    private val homeRows = Memo<List<HomeRow>>()
    private val hero = Memo<List<MetaPreview>>()
    private val grid = Memo<List<GridItem>>()
    private val continueWatching = Memo<List<ContinueWatchingItem>>()
    private val upcoming = Memo<List<ContinueWatchingItem>>()
    private val presentation = Memo<ModernHomePresentationState>()

    fun apply(state: HomeUiState): HomeUiState = synchronized(this) { applyLocked(state, SportsLiveReplayGate.stamp()) }

    private fun applyLocked(state: HomeUiState, stamp: SportsLiveReplayGate.Stamp): HomeUiState {
        val catalogRows = rows.get(state.catalogRows, stamp, ::shownRows)
        val homeRowsOut = homeRows.get(state.homeRows, stamp) { list ->
            list.shownEachOrDrop { row ->
                if (row !is HomeRow.Catalog) return@shownEachOrDrop row
                val shown = sportsLiveShownRow(row.row)
                when {
                    shown === row.row -> row
                    shown.items.isEmpty() && !row.row.isLoading -> null
                    else -> row.copy(row = shown)
                }
            }
        }
        val heroItems = hero.get(state.heroItems, stamp, ::sportsLiveShownItems)
        val gridItems = grid.get(state.gridItems, stamp, ::shownGrid)
        val cw = continueWatching.get(state.continueWatchingItems, stamp, ::sportsLiveShownContinueWatching)
        val upcomingItems = upcoming.get(state.upcomingItems, stamp, ::sportsLiveShownContinueWatching)
        val modern = presentation.get(state.modernHomePresentation, stamp, ::sportsLiveShownPresentation)
        if (catalogRows === state.catalogRows && homeRowsOut === state.homeRows && heroItems === state.heroItems &&
            gridItems === state.gridItems && cw === state.continueWatchingItems && upcomingItems === state.upcomingItems &&
            modern === state.modernHomePresentation
        ) return state
        return state.copy(
            catalogRows = catalogRows,
            homeRows = homeRowsOut,
            heroItems = heroItems,
            gridItems = gridItems,
            continueWatchingItems = cw,
            upcomingItems = upcomingItems,
            modernHomePresentation = modern
        )
    }

    private class Memo<T : Any> {
        private var input: T? = null
        private var stamp: SportsLiveReplayGate.Stamp? = null
        private var output: T? = null

        fun get(value: T, stamp: SportsLiveReplayGate.Stamp, filter: (T) -> T): T {
            val last = output
            if (last != null && input === value && this.stamp == stamp) return last
            return filter(value).also {
                input = value
                this.stamp = stamp
                output = it
            }
        }
    }
}

// Modern rows the filter dropped (all their cards hidden): the screen moves focus and hero off them (S18).
private val droppedRowKeys = ConcurrentHashMap.newKeySet<String>()

/** Whether the Modern row [key] is gone because every card in it is a hidden replay's (not a row still loading). */
fun sportsLiveRowDropped(key: String?): Boolean = key != null && key in droppedRowKeys

/**
 * A Modern presentation ([presentation]: Home's or a folder's carousel rows) without hidden replays' cards (catalog and
 * Continue Watching), at once on a gate change (no wait for the debounced rebuild: S2, rc3 B3); a row left empty is
 * dropped and the lookups are built again. The same instance when nothing is hidden.
 */
fun sportsLiveShownPresentation(presentation: ModernHomePresentationState): ModernHomePresentationState {
    val rows = presentation.rows.list
    var out: MutableList<HeroCarouselRow>? = null
    for (index in rows.indices) {
        val row = rows[index]
        val items = row.items.list.shownOnly { item ->
            when (val payload = item.payload) {
                is ModernPayload.Catalog -> sectionRow(payload.addonBaseUrl) ||
                    !(sportsLiveExcluded(payload.itemId) || sportsLiveExcluded(item.metaPreview?.id))
                is ModernPayload.ContinueWatching -> !sportsLiveExcludedContinueWatching(payload.item)
                is ModernPayload.CollectionFolder -> true
            }
        }
        if (items === row.items.list) {
            droppedRowKeys.remove(row.key)
            out?.add(row)
            continue
        }
        if (out == null) out = ArrayList<HeroCarouselRow>(rows.size).also { it.addAll(rows.subList(0, index)) }
        if (items.isEmpty() && !row.isLoading) {
            droppedRowKeys.add(row.key)
        } else {
            droppedRowKeys.remove(row.key)
            out.add(row.copy(items = items.asStable()))
        }
    }
    val shown = out ?: return presentation
    return ModernHomePresentationState(rows = shown.asStable(), lookups = buildCarouselRowLookups(shown))
}

// The grid without hidden replays' cards; a section left with no card loses its title and See all too.
private fun shownGrid(items: List<GridItem>): List<GridItem> {
    val hiddenAny = items.any { item ->
        (item is GridItem.Content && !sectionRow(item.addonBaseUrl) && sportsLiveExcluded(item.item.id)) ||
            (item is GridItem.Hero && item.items.any { sportsLiveExcluded(it.id) })
    }
    if (!hiddenAny) return items
    val out = ArrayList<GridItem>(items.size)
    var section = ArrayList<GridItem>()
    var sectionHadCard = false
    var sectionKeepsCard = false
    fun flush() {
        if (!sectionHadCard || sectionKeepsCard) out.addAll(section)
        section = ArrayList()
        sectionHadCard = false
        sectionKeepsCard = false
    }
    for (item in items) {
        when (item) {
            is GridItem.SectionDivider -> {
                flush()
                section.add(item)
            }
            is GridItem.Content -> {
                sectionHadCard = true
                if (sectionRow(item.addonBaseUrl) || !sportsLiveExcluded(item.item.id)) {
                    sectionKeepsCard = true
                    section.add(item)
                }
            }
            is GridItem.SeeAll -> section.add(item)
            is GridItem.Hero -> {
                flush()
                val shown = sportsLiveShownItems(item.items)
                if (shown.isNotEmpty()) out.add(if (shown === item.items) item else item.copy(items = shown))
            }
            else -> {
                flush()
                out.add(item)
            }
        }
    }
    flush()
    return out
}

/** Each gate change from now on (not the current count): an owner that builds something from its loaded data builds it again. */
fun sportsLiveGateChanges(): Flow<Long> = SportsLiveReplayGate.changes.drop(1)

/**
 * [source], a list owner's own state, as its readers see it: [filter] applied to the current value on every read and
 * again on every gate change. The owner keeps what it loaded, so a replay the gate learns later disappears and one shown
 * again comes back, without a reload. The cache is keyed by the gate's [SportsLiveReplayGate.stamp], so a read right after
 * a profile switch is filtered again under the new profile at once (rc3 B9), before the change is published.
 */
fun <T> sportsLiveShownStateFlow(source: StateFlow<T>, filter: (T) -> T): StateFlow<T> = SportsLiveShownState(source, filter)

private class SportsLiveShownState<T>(private val source: StateFlow<T>, private val filter: (T) -> T) : StateFlow<T> {
    private val lock = Any()
    private var input: Any? = NONE
    private var stamp: SportsLiveReplayGate.Stamp? = null
    private var output: Any? = null

    override val value: T
        get() {
            val raw = source.value
            val now = SportsLiveReplayGate.stamp()
            synchronized(lock) {
                @Suppress("UNCHECKED_CAST")
                if (input === raw && stamp == now) return output as T
            }
            val shown = filter(raw)
            synchronized(lock) {
                input = raw
                stamp = now
                output = shown
            }
            return shown
        }

    override val replayCache: List<T> get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        source.combine(SportsLiveReplayGate.changes) { _, _ -> value }.distinctUntilChanged().collect(collector)
        awaitCancellation()
    }

    private companion object {
        val NONE = Any()
    }
}

/**
 * C1 (rc3 B1): the hero slide to show after the slides changed from [before] to [after] (ids), [index] the one shown: the
 * same slide when it is still listed, else the one that took its place (clamped to the new list), so the index is
 * never out of range.
 */
fun sportsLiveHeroIndex(before: List<String>, after: List<String>, index: Int): Int {
    if (after.isEmpty()) return 0
    val same = before.getOrNull(index)?.let(after::indexOf) ?: -1
    return if (same >= 0) same else index.coerceIn(0, after.lastIndex)
}

/** C2: [active], the slide behind the full-page backdrop, only while it is still one of [slides]. */
fun sportsLiveListedSlide(active: MetaPreview?, slides: List<MetaPreview>): MetaPreview? =
    active?.takeIf { a -> slides.any { it.id == a.id } }

/** C8: a remembered focus [index] in a list of [size] (a card may have left): the nearest card, -1 when none. */
fun sportsLiveFocusIndex(index: Int, size: Int): Int = index.coerceAtMost(size - 1)

/**
 * S16/S17/C16: closes what is bound to [id] (a long-press options dialog, focus artwork, a trailer) when [id] becomes a
 * hidden replay, on every gate change (a profile switch, a replay learned while the dialog is open).
 */
@Composable
fun SportsLiveCloseWhenHidden(id: String?, close: () -> Unit) = SportsLiveCloseWhenHidden(id, ::sportsLiveExcluded, close)

/** As above for any [target] (a Continue Watching card: by its content or episode) that [hidden] judges. */
@Composable
fun <T : Any> SportsLiveCloseWhenHidden(target: T?, hidden: (T) -> Boolean, close: () -> Unit) {
    val change by SportsLiveReplayGate.changes.collectAsState()
    LaunchedEffect(target, change) {
        if (target != null && hidden(target)) close()
    }
}

/**
 * D4 (owner #705, count-free): Search's and Discover's no-results [subtitle] with one more line, for a profile whose
 * Sports & Live is on with sports add-ons and whose Scores rule can hide a replay. It never tells whether something was
 * hidden (that would say a game was played).
 */
@Composable
fun sportsLiveNoResultsSubtitle(subtitle: String): String {
    val change = SportsLiveReplayGate.changes.collectAsState().value
    val shows = remember(change) { SportsLiveReplayGate.activeRuleCanHide() }
    return if (shows) subtitle + "\n" + stringResource(R.string.sports_live_replays_only_here) else subtitle
}

/**
 * Stage C review claim 1: art a screen keeps showing after its item left (the Modern Home hero holds its last backdrop
 * until a new non-blank one comes, in the composable and in HeroBackdropState across screens and profiles). Art held from
 * before a gate change (a replay learned, a rule read, a profile switch) stays only while it is still what the screen
 * asks for now ([current]); otherwise it gives way at once, to [current] or to nothing. Art set under the gate's current
 * answers is untouched (the hero's own hold during enrichment and fast scrolling stays as it was).
 */
class SportsLiveHeldArt {
    private var heldUrl: String? = null
    private var heldAt: SportsLiveReplayGate.Stamp? = null

    /** What to show: [held] (the art kept) or [current] (what the screen asks for now), judged under [stamp]. */
    fun shown(held: String?, current: String?, stamp: SportsLiveReplayGate.Stamp = SportsLiveReplayGate.stamp()): String? {
        if (held != heldUrl || heldAt == null) {
            heldUrl = held
            heldAt = stamp
        }
        if (heldAt == stamp || held == current) return held
        heldUrl = current
        heldAt = stamp
        return current
    }
}

/** [SportsLiveHeldArt] for a composable: [held] judged again on every gate change. */
@Composable
fun sportsLiveHeldArt(held: String?, current: String?): String? {
    val changes = remember { SportsLiveReplayGate.changes }
    changes.collectAsState().value
    val art = remember { SportsLiveHeldArt() }
    return art.shown(held, current)
}

/**
 * #1281: a scene a screen settles on and shows again later (Modern Home's stable hero, frozen while the rows scroll or the
 * focus pages fast), kept only under the gate stamp it was settled at. After a gate change (a replay learned, a rule read,
 * a profile switch) it is gone at once and on every later read, and the same scene ([key]) is not settled again until the
 * screen moved on to another one: the screen's list is filtered a moment after the change, so the scene it still shows
 * then may be the replay just hidden. Read and written as `ref[0]`, like the one-slot array it replaces.
 */
class SportsLiveSettledScene<T : Any>(
    private val key: (T) -> Any?,
    private val stamp: () -> SportsLiveReplayGate.Stamp = SportsLiveReplayGate::stamp
) {
    private var value: T? = null
    private var settledAt: SportsLiveReplayGate.Stamp? = null
    // The key of the scene the last gate change withdrew, until another scene is settled.
    private var withdrawn: Any? = null
    private var hasWithdrawn = false

    @Suppress("UNUSED_PARAMETER")
    operator fun get(index: Int): T? {
        val scene = value ?: return null
        if (settledAt == stamp()) return scene
        withdrawn = key(scene)
        hasWithdrawn = true
        value = null
        settledAt = null
        return null
    }

    @Suppress("UNUSED_PARAMETER")
    operator fun set(index: Int, scene: T?) {
        get(0)
        if (scene != null && hasWithdrawn && key(scene) == withdrawn) return
        withdrawn = null
        hasWithdrawn = false
        value = scene
        settledAt = scene?.let { stamp() }
    }

    /** #1281 r2 B1: settles [scene] (as `ref[0] = scene`) and returns what of it may be shown now (`ref[0]`). */
    fun settle(scene: T?): T? {
        this[0] = scene
        return this[0]
    }
}

/**
 * #1281 r2 (review B2): a [SportsLiveSettledScene] whose every judgement also reads [changes] (the gate's change count as
 * Compose state), so a composable or a derivedStateOf around a read is judged again on a gate change instead of keeping
 * the scene it cached before.
 */
fun <T : Any> sportsLiveSettledScene(
    changes: State<Long>,
    key: (T) -> Any?,
    stamp: () -> SportsLiveReplayGate.Stamp = SportsLiveReplayGate::stamp
): SportsLiveSettledScene<T> = SportsLiveSettledScene(key) {
    changes.value
    stamp()
}

/** [sportsLiveSettledScene] for a composable, on the gate's changes. */
@Composable
fun <T : Any> rememberSportsLiveSettledScene(key: (T) -> Any?): SportsLiveSettledScene<T> {
    val changes = SportsLiveReplayGate.changes.collectAsState()
    return remember { sportsLiveSettledScene(changes, key) }
}

/**
 * #1281 r2 (review B1): [value] a composable keeps showing when nothing newer comes (Modern Home's hero title while the
 * focus pages fast), shown only while it was settled under the gate's current answers; after a gate change the same
 * value is not shown again until another one came.
 */
@Composable
fun <T : Any> sportsLiveSettledValue(value: T?): T? = rememberSportsLiveSettledScene<T> { it }.settle(value)

/** HeroBackdropState's last shown art ([url], kept under [stamp]) only while no gate change came since (claim 1). */
fun sportsLiveArtStillShown(url: String?, stamp: SportsLiveReplayGate.Stamp?): String? =
    url?.takeIf { stamp == SportsLiveReplayGate.stamp() }

/** The stamp HeroBackdropState keeps with the art it records. */
fun sportsLiveArtStamp(): SportsLiveReplayGate.Stamp = SportsLiveReplayGate.stamp()

/**
 * Stage C review claim 3: whether See all asks for the next page: its shown cards near their end ([lastVisible] of
 * [total] grid cells) as before, or none shown at all ([shown] 0: a loaded slice of only hidden replays). See all asks
 * again after each page that landed ([sportsLiveSeeAllPagingKey]), so a page the gate empties is followed by the next
 * one until a card shows or the source has no more (a page with nothing new ends the paging, CatalogRow.mergeCatalogPage).
 */
fun sportsLiveWantsNextPage(lastVisible: Int, total: Int, shown: Int): Boolean =
    shown == 0 || (total > 0 && lastVisible >= total - 10)

/**
 * Stage C fix-check B/C: what See all's load-more check restarts on. It moves only when a page lands
 * (CatalogRow.mergeCatalogPage advances currentPage and nextSkip, even for a page the gate empties), never on the
 * loading flag: a failed load leaves it as it was, so an error ends the asking (no retry loop while offline), and a
 * source that never publishes its loading flag (Home) still pages past hidden-only pages.
 */
fun sportsLiveSeeAllPagingKey(row: CatalogRow?): Any? = row?.let { Triple(it.items.size, it.currentPage, it.nextSkip) }

/**
 * Claim 3: Discover with a catalog chosen whose [state] shows no card while the catalog has more (every loaded card a
 * hidden replay): it shows the loading state and asks for the next page by itself, never "No content" with more pages.
 */
fun sportsLiveDiscoverKeepsPaging(state: SearchUiState): Boolean =
    state.discoverInitialized && state.discoverResults.isEmpty() && !state.discoverLoading &&
        (state.discoverLoadingMore || state.discoverHasMore)

/**
 * Claim 3: Discover's next press when no shown card waits (Search's own [state], before the filter): the cards still
 * waiting (only hidden replays, or shown ones [sportsLiveSearchState] already moved up) join the loaded slice, so the
 * press fetches the next page instead of revealing nothing. The cards on screen stay the same.
 */
fun sportsLivePassHiddenPending(state: MutableStateFlow<SearchUiState>) = state.update(::sportsLivePassedPending)

/** [sportsLivePassHiddenPending] on one [state]. */
fun sportsLivePassedPending(state: SearchUiState): SearchUiState =
    if (state.pendingDiscoverResults.isEmpty()) state
    else state.copy(discoverResults = state.discoverResults + state.pendingDiscoverResults, pendingDiscoverResults = emptyList())

/**
 * The Stream screen's [state] as its route opened it, whoever built the route (an old launcher row, a restored back
 * stack): a hidden replay's (or its episode's) title and episode name masked as the section opens it, no art, year or
 * runtime (a sports add-on's release text and length can carry the result).
 */
fun sportsLiveStreamRoute(state: StreamScreenUiState): StreamScreenUiState {
    if (!SportsLiveExtraSources.isSpoilerSafe(state.contentId) && !SportsLiveExtraSources.isSpoilerSafe(state.videoId)) return state
    return state.copy(
        title = hiddenReplayText(state.title) ?: state.title,
        poster = null,
        backdrop = null,
        logo = null,
        episodeName = hiddenReplayText(state.episodeName),
        runtime = null,
        year = null
    )
}

/**
 * The player's [args] as its route gave them (a restored back stack, any caller): a hidden replay's titles masked, its link
 * name and description kept to the allowed parts ([sportsLiveReplayLinkName], #683 item 4), no art or year.
 */
internal fun sportsLivePlayerArgs(args: PlayerNavigationArgs, inPlayer: Boolean = false): PlayerNavigationArgs {
    if (!SportsLiveExtraSources.masked(args.contentId, inPlayer) && !SportsLiveExtraSources.masked(args.videoId, inPlayer)) return args
    return args.copy(
        title = hiddenReplayText(args.title) ?: args.title,
        contentName = hiddenReplayText(args.contentName),
        // Follow-up f: nothing left is no name (null), as the lists show it, never an empty one.
        streamName = sportsLiveReplayLinkName(args.streamName)?.ifEmpty { null },
        streamDescription = sportsLiveReplayLinkName(args.streamDescription)?.ifEmpty { null },
        initialEpisodeTitle = hiddenReplayText(args.initialEpisodeTitle),
        year = null,
        poster = null,
        backdrop = null,
        logo = null
    )
}

/** R7 (rc3 F7): the media session's id for [filename] (system media controls, the debug log): a hidden replay's masked. */
fun sportsLiveMediaId(contentId: String?, videoId: String?, filename: String?, inPlayer: Boolean = false): String? =
    SportsLiveExtraSources.spoilerSafeText(sportsLiveSpoilerMaskId(contentId, videoId, inPlayer), filename, inPlayer)

// The list without the elements [keep] rejects; the same list (no copy) when it keeps them all.
private inline fun <T> List<T>.shownOnly(keep: (T) -> Boolean): List<T> {
    var out: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        if (keep(item)) {
            out?.add(item)
        } else if (out == null) {
            out = ArrayList<T>(size).also { it.addAll(subList(0, index)) }
        }
    }
    return out ?: this
}

// The list with [shown] applied to each element; the same list (no copy) when every element comes back as itself.
private inline fun <T> List<T>.shownEach(shown: (T) -> T): List<T> {
    var out: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        val result = shown(item)
        if (result !== item) (out ?: toMutableList().also { out = it })[index] = result
    }
    return out ?: this
}

// As [shownEach], an element [shown] answers null for is dropped.
private inline fun <T : Any> List<T>.shownEachOrDrop(shown: (T) -> T?): List<T> {
    var out: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        val result = shown(item)
        if (result === item) {
            out?.add(item)
        } else {
            val list = out ?: ArrayList<T>(size).also { it.addAll(subList(0, index)); out = it }
            if (result != null) list.add(result)
        }
    }
    return out ?: this
}
