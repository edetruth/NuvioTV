package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.mergeCatalogPage
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.screens.collection.FolderDetailUiState
import com.nuvio.tv.ui.screens.collection.FolderTab
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.GridItem
import com.nuvio.tv.ui.screens.home.HeroBackdropState
import com.nuvio.tv.ui.screens.home.HeroCarouselRow
import com.nuvio.tv.ui.screens.home.HeroPreview
import com.nuvio.tv.ui.screens.home.HomeRow
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.ModernCarouselItem
import com.nuvio.tv.ui.screens.home.ModernHomePresentationState
import com.nuvio.tv.ui.screens.home.ModernPayload
import com.nuvio.tv.ui.screens.home.NextUpInfo
import com.nuvio.tv.ui.screens.home.SportsLiveHomeRow
import com.nuvio.tv.ui.screens.home.buildCarouselRowLookups
import com.nuvio.tv.ui.screens.library.LibraryUiState
import com.nuvio.tv.ui.screens.player.PlayerNavigationArgs
import com.nuvio.tv.ui.screens.search.SearchUiState
import com.nuvio.tv.ui.screens.stream.StreamPlaybackInfo
import com.nuvio.tv.ui.screens.stream.StreamScreenUiState
import com.nuvio.tv.ui.util.StableList
import com.nuvio.tv.ui.util.asStable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #686 stage C (owner 2026-12-01: exclude, don't mask): while the gate hides a replay for the active profile, every list
 * owner outside Sports & Live publishes its lists without it, again on every gate change and in the same read as a
 * profile switch (no bump needed: rc3 B9); a list emptied by the filter is dropped, consumers that assumed a list never
 * shrinks get a valid index; it comes back when shown; any other title passes as the same instance. Plan
 * tasks/plan-live32-item1.md section 3, stage C acceptance tests (C.n in the test names).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveReplayExcludeTest {

    private val now = AlertFixtures.START + 60 * 60_000L
    private var profile: Int? = 1

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
    }

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    // --- Fixtures ---

    private val replay = AlertFixtures.item(name = "Team A vs Team B", id = "replay", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY)

    private fun learnReplay() = SportsLiveReplayGate.remember(listOf(replay))

    private fun ruleOf(mode: ScoresMode, profileId: Int = 1, followed: List<FollowedTeam> = emptyList(), games: List<ProtectedGame> = emptyList()) =
        SportsLiveReplayGate.Rule(profileId, mode, SpoilerProtection(games = games, followed = followed, myTeamsResults = followed.isNotEmpty(), nowMs = now))

    private fun rule(mode: ScoresMode, profileId: Int = 1) = SportsLiveReplayGate.onRule(ruleOf(mode, profileId))

    private fun preview(id: String, name: String) = MetaPreview(
        id = id, type = ContentType.MOVIE, name = name, poster = "https://img.example.invalid/p.jpg",
        posterShape = PosterShape.POSTER, background = "https://img.example.invalid/b.jpg", logo = null,
        description = "Team A won 2-1", releaseInfo = "Final 2-1", imdbRating = null, genres = emptyList()
    )

    private val hidden = preview("replay", "Team A 2-1 Team B")
    private val film = preview("tt0111161", "A film")
    private val film2 = preview("tt0068646", "Another film")

    private fun row(vararg items: MetaPreview, id: String = "c", baseUrl: String = "https://addon.example.invalid") = CatalogRow(
        addonId = "a", addonName = "A", addonBaseUrl = baseUrl, catalogId = id, catalogName = id.uppercase(),
        type = ContentType.MOVIE, items = items.toList()
    )

    private fun progress(contentId: String, videoId: String = contentId) = WatchProgress(
        contentId = contentId, contentType = "movie", name = "Team A 2-1 Team B", poster = "https://img.example.invalid/p.jpg",
        backdrop = null, logo = null, videoId = videoId, season = null, episode = null, episodeTitle = null,
        position = 1L, duration = 10L, lastWatched = now
    )

    private fun entry(id: String, genre: String = "Sport") = LibraryEntry(
        id = id, type = "movie", name = "Team A 2-1 Team B", poster = null, posterShape = PosterShape.POSTER, background = null,
        logo = null, description = null, releaseInfo = null, imdbRating = null, genres = listOf(genre), addonBaseUrl = null
    )

    private fun heroPreview(title: String) = HeroPreview(
        title = title, logo = null, description = null, contentTypeText = null, yearText = null, imdbText = null,
        genres = StableList(), poster = null, backdrop = "https://img.example.invalid/$title.jpg", imageUrl = null
    )

    private fun card(item: MetaPreview) = ModernCarouselItem(
        key = "c_${item.id}", title = item.name, subtitle = null, imageUrl = null, heroPreview = heroPreview(item.name),
        payload = ModernPayload.Catalog("c_${item.id}", item.id, "movie", "https://addon.example.invalid", item.name, null, "movie"),
        metaPreview = item
    )

    private fun carouselRow(key: String, vararg items: ModernCarouselItem, loading: Boolean = false) =
        HeroCarouselRow(key = key, title = key, globalRowIndex = 0, items = items.toList().asStable(), isLoading = loading)

    private fun presentation(vararg rows: HeroCarouselRow) =
        ModernHomePresentationState(rows = rows.toList().asStable(), lookups = buildCarouselRowLookups(rows.toList()))

    // --- C.1 / C.11: identity fast path ---

    @Test
    fun `C11 a title the section never listed passes every list as the same instance (no copy)`() {
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        val r = row(film)
        assertSame(r, sportsLiveShownRow(r))
        val p = presentation(carouselRow("r", card(film)))
        val home = HomeUiState(catalogRows = listOf(r), homeRows = listOf(HomeRow.Catalog(r)), heroItems = listOf(film), modernHomePresentation = p)
        assertSame(home, SportsLiveHomeFilter().apply(home))
        assertSame(p, sportsLiveShownPresentation(p))
        val search = SearchUiState(catalogRows = listOf(r), discoverResults = listOf(film), suggestions = emptyList())
        assertSame(search, sportsLiveSearchState(search, SportsLiveSuggestionSources(8)))
        val lib = LibraryUiState(allItems = listOf(entry("tt1")), visibleItems = listOf(entry("tt1")))
        assertSame(lib, sportsLiveLibraryState(lib))
    }

    // --- C.1 + C.2 (rc3 B2 / C3 / C4 / F5): Home ---

    @Test
    fun `C1 C2 Home leaves a hidden replay out of every list, drops a row it emptied, keeps Live now, brings it back on Show`() = runTest {
        val cw = ContinueWatchingItem.InProgress(progress("replay"))
        val next = ContinueWatchingItem.NextUp(
            NextUpInfo(
                contentId = "replay", contentType = "series", name = "Team A 2-1 Team B", poster = null, backdrop = null,
                logo = null, videoId = "replay:2", season = 1, episode = 2, episodeTitle = "Team A beat Team B", thumbnail = null,
                lastWatched = now, sortTimestamp = now
            )
        )
        val filmCw = ContinueWatchingItem.InProgress(progress("tt0111161"))
        val catalog = row(hidden, film)
        val onlyHidden = row(hidden, id = "d")
        val loading = row(hidden, id = "l").copy(isLoading = true)
        val liveNow = row(hidden, id = "live", baseUrl = SportsLiveHomeRow.BASE_URL)
        val state = HomeUiState(
            catalogRows = listOf(catalog, onlyHidden, loading, liveNow),
            homeRows = listOf(HomeRow.Catalog(catalog), HomeRow.Catalog(onlyHidden), HomeRow.Catalog(liveNow)),
            heroItems = listOf(hidden, film),
            gridItems = listOf(
                GridItem.Hero(listOf(hidden, film)),
                GridItem.SectionDivider("C", "c", "https://addon.example.invalid", "a", "movie"),
                GridItem.Content(hidden, "https://addon.example.invalid", "c", "C"),
                GridItem.Content(film, "https://addon.example.invalid", "c", "C"),
                GridItem.SectionDivider("D", "d", "https://addon.example.invalid", "a", "movie"),
                GridItem.Content(hidden, "https://addon.example.invalid", "d", "D"),
                GridItem.SeeAll("d", "a", "https://addon.example.invalid", "movie")
            ),
            continueWatchingItems = listOf(cw, filmCw),
            upcomingItems = listOf(next)
        )
        val seen = mutableListOf<HomeUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            sportsLiveShownHomeState(MutableStateFlow(state)).collect { seen += it }
        }
        runCurrent()
        assertSame("nothing known yet: the very same state", state, seen.last())

        learnReplay() // no rule read yet: closed
        runCurrent()
        val shown = seen.last()
        assertEquals(
            "the row the filter emptied is dropped; a loading row stays (filtered); Live now is the section's",
            listOf(listOf(film), emptyList(), listOf(hidden)),
            shown.catalogRows.map { it.items }
        )
        assertEquals(listOf("c", "live"), shown.homeRows.map { (it as HomeRow.Catalog).row.catalogId })
        assertEquals(listOf(film), shown.heroItems)
        assertEquals(listOf(filmCw), shown.continueWatchingItems)
        assertTrue("an Up next of the replay's episode goes too", shown.upcomingItems.isEmpty())
        assertEquals(
            "a grid section left with no card loses its title and See all",
            listOf(
                GridItem.Hero(listOf(film)),
                GridItem.SectionDivider("C", "c", "https://addon.example.invalid", "a", "movie"),
                GridItem.Content(film, "https://addon.example.invalid", "c", "C")
            ),
            shown.gridItems
        )
        assertEquals("the owner keeps what it loaded", listOf(hidden, film), state.catalogRows[0].items)

        rule(ScoresMode.SHOW)
        runCurrent()
        assertSame("revealed (Show): back as the add-on gave it, without a reload", state, seen.last())
    }

    @Test
    fun `C18 a Continue Watching list of only hidden replays becomes empty (the no-CW path)`() {
        learnReplay()
        val state = HomeUiState(continueWatchingItems = listOf(ContinueWatchingItem.InProgress(progress("replay"))))
        assertTrue(SportsLiveHomeFilter().apply(state).continueWatchingItems.isEmpty())
    }

    @Test
    fun `C1 B9 a profile switch fails closed in the same read, with no bump, and the other profile's rule applies`() {
        learnReplay()
        SportsLiveReplayGate.onRules(mapOf(1 to ruleOf(ScoresMode.SHOW, 1), 2 to ruleOf(ScoresMode.HIDE_UNTIL_FOCUSED, 2), 3 to null))
        val raw = MutableStateFlow(listOf(hidden, film))
        val shown = sportsLiveShownStateFlow(raw, ::sportsLiveShownItems)
        assertSame(raw.value, shown.value)
        val changes = SportsLiveReplayGate.changes.value

        profile = 2
        assertEquals("no bump: the stamp changed with the profile", changes, SportsLiveReplayGate.changes.value)
        assertEquals(listOf(film), shown.value)
        profile = 3
        assertEquals("a profile whose rule is not read: closed", listOf(film), shown.value)
        profile = null
        assertEquals("cold start, the active profile not known yet: closed", listOf(film), shown.value)
        profile = 1
        assertSame(raw.value, shown.value)
    }

    @Test
    fun `C1 a published list emits again when the gate changes, without the owner touching it`() = runTest {
        val slides = MutableStateFlow(
            listOf(
                AmbientSlide("movie:replay", "Team A 2-1 Team B", "https://img.example.invalid/b.jpg", null, emptyList()),
                AmbientSlide("movie:tt1", "A film", "https://img.example.invalid/f.jpg", null, emptyList())
            )
        )
        val previews = MutableStateFlow(mapOf("replay" to hidden, "tt0111161" to film))
        val shownSlides = sportsLiveShownStateFlow(slides, ::sportsLiveShownSlides)
        val shownPreviews = sportsLiveShownStateFlow(previews) { sportsLiveShownById(it) }
        val seen = mutableListOf<List<AmbientSlide>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { shownSlides.collect { seen += it } }
        runCurrent()
        assertEquals(2, seen.last().size)

        learnReplay()
        runCurrent()
        assertEquals(listOf("movie:tt1"), seen.last().map { it.id })
        assertEquals(setOf("tt0111161"), shownPreviews.value.keys)
        assertTrue("C14/9c: the slide on screen is cleared", sportsLiveExcludedSlide(slides.value[0]))
        assertNull("S4: Home's last enriched preview of a hidden replay", sportsLiveShownPreview(hidden))

        rule(ScoresMode.SHOW)
        runCurrent()
        assertSame(slides.value, seen.last())
        assertSame(previews.value, shownPreviews.value)
    }

    @Test
    fun `C1 a hidden replay comes back when its result is revealed (an ended entry) with no reload`() {
        learnReplay()
        val raw = MutableStateFlow(listOf(hidden, film))
        val shown = sportsLiveShownStateFlow(raw, ::sportsLiveShownItems)
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertEquals(listOf(film), shown.value)
        val key = SportsLiveReplayGate.recordOf("replay")!!.replayKey
        val revealed = ProtectedGame(eventId = "replay:$key", home = "Team A", away = "Team B", startMs = replay.startMs, savedAtMs = now, endedAtMs = now)
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.HIDE_UNTIL_FOCUSED, games = listOf(revealed)))
        assertSame(raw.value, shown.value)
    }

    // --- C.3 (rc3 B1, C1/C2) ---

    @Test
    fun `C3 the hero index stays on the same slide when still listed, else clamps, never past the end`() {
        assertEquals("2 slides, the 2nd shown, the 1st hidden: the same slide, now 0", 0, sportsLiveHeroIndex(listOf("replay", "film"), listOf("film"), 1))
        assertEquals("the shown slide hidden: clamped 1 -> 0", 0, sportsLiveHeroIndex(listOf("film", "replay"), listOf("film"), 1))
        assertEquals("the one in its place", 1, sportsLiveHeroIndex(listOf("a", "replay", "b"), listOf("a", "b"), 1))
        assertEquals(0, sportsLiveHeroIndex(listOf("replay"), emptyList(), 0))
        assertEquals("grown back: the same slide", 2, sportsLiveHeroIndex(listOf("a", "b"), listOf("a", "replay", "b"), 1))
        assertEquals(film, sportsLiveListedSlide(film, listOf(film)))
        assertNull("C2: the backdrop of a slide no longer listed is not drawn", sportsLiveListedSlide(hidden, listOf(film)))
    }

    // --- C.4 (S2/S11, rc3 B3) + 9b (S18) ---

    @Test
    fun `C4 9b the published Modern presentation has no hidden card in the same read, drops an emptied row and rebuilds lookups`() {
        val raw = presentation(
            carouselRow("mixed", card(hidden), card(film)),
            carouselRow("only", card(hidden)),
            carouselRow("loading", card(hidden), loading = true),
            carouselRow(
                "cw",
                ModernCarouselItem("cw_replay", "x", null, null, heroPreview("x"), ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress("replay")))),
                ModernCarouselItem("cw_ep", "x", null, null, heroPreview("x"), ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress("other", videoId = "replay")))),
                ModernCarouselItem("cw_film", "y", null, null, heroPreview("y"), ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress("tt1"))))
            )
        )
        val source = MutableStateFlow(raw)
        val published = sportsLiveShownStateFlow(source, ::sportsLiveShownPresentation)
        assertSame(raw, published.value)
        assertFalse(sportsLiveRowDropped("only"))

        learnReplay()
        val p = published.value
        assertEquals(listOf("mixed", "loading", "cw"), p.rows.list.map { it.key })
        assertTrue("a loading row is kept, filtered", p.rows.list[1].items.list.isEmpty())
        assertEquals(listOf("c_tt0111161"), p.rows.list[0].items.list.map { it.key })
        assertEquals("a hidden CW payload goes by content and by video id", listOf("cw_film"), p.rows.list[2].items.list.map { it.key })
        assertEquals("lookups rebuilt", setOf("mixed", "loading", "cw"), p.lookups.rowByKey.map.keys)
        assertFalse("replay" in p.lookups.activeCatalogItemIds.set)
        assertTrue("S18: the screen moves focus and hero off the dropped row", sportsLiveRowDropped("only"))
        assertFalse(sportsLiveRowDropped("mixed"))

        rule(ScoresMode.SHOW)
        assertSame(raw, published.value)
        assertFalse("shown again: no longer dropped", sportsLiveRowDropped("only"))
    }

    @Test
    fun `C4 a folder's tabs, follow layout and its Modern presentation leave a hidden replay out in the same read`() {
        val r = row(hidden, film)
        val folder = MutableStateFlow(
            FolderDetailUiState(
                tabs = listOf(FolderTab(label = "All", catalogRow = row(hidden), isAllTab = true), FolderTab(label = "C", catalogRow = r)),
                followLayoutHomeState = HomeUiState(
                    catalogRows = listOf(r),
                    homeRows = listOf(HomeRow.Catalog(r)),
                    modernHomePresentation = presentation(carouselRow("r", card(hidden), card(film)))
                )
            )
        )
        val shown = sportsLiveShownStateFlow(folder) { sportsLiveFolderState(it, SportsLiveHomeFilter()) }
        assertSame(folder.value, shown.value)

        learnReplay()
        val s = shown.value
        assertEquals("every tab kept, so tab positions do not move", 2, s.tabs.size)
        assertEquals(listOf(film), s.tabs[1].catalogRow?.items)
        assertEquals(listOf(film), s.followLayoutHomeState?.catalogRows?.get(0)?.items)
        assertEquals(listOf("c_tt0111161"), s.followLayoutHomeState!!.modernHomePresentation.rows.list[0].items.list.map { it.key })

        rule(ScoresMode.SHOW)
        assertSame(folder.value, shown.value)
    }

    // --- C.5 (S6-S10, rc3 F1-F3, F8) ---

    @Test
    fun `C5 suggestions are cut to the strip size after the filter, and a title with forgotten sources fails closed`() {
        val suggestions = SportsLiveSuggestionSources(max = 2)
        assertEquals(8, suggestions.pool(2))
        SportsLiveReplayGate.remember(listOf(replay, replay.copy(meta = replay.meta.copy(id = "replay2"))))
        assertEquals(
            "a known hidden replay's title is recorded masked (#117)",
            listOf("Team A – Team B", "Team A – Team B again", "A film", "Another film"),
            suggestions.names(listOf(hidden, preview("replay2", "Team A 2-1 Team B again"), film, film2))
        )
        val state = SearchUiState(suggestions = listOf("Team A – Team B", "Team A – Team B again", "A film", "Another film", "Never seen"))
        assertEquals(
            "the two replays' titles leave first, then two shown titles fill the strip",
            listOf("A film", "Another film"),
            sportsLiveSearchState(state, suggestions).suggestions
        )
        assertEquals("unknown sources: left out", emptyList<String>(), suggestions.shown(listOf("Never seen")))
    }

    @Test
    fun `C5 Search results leave a hidden replay out and Discover promotes shown cards when the first slice is hidden`() {
        learnReplay()
        val state = SearchUiState(
            catalogRows = listOf(row(hidden, film)),
            discoverResults = listOf(hidden, film),
            pendingDiscoverResults = listOf(film2, hidden, preview("tt3", "Third"))
        )
        val s = sportsLiveSearchState(state, SportsLiveSuggestionSources(8))
        assertEquals(listOf(film), s.catalogRows[0].items)
        assertEquals("as many cards as before: one promoted", listOf(film, film2), s.discoverResults)
        assertEquals(listOf("tt3"), s.pendingDiscoverResults.map { it.id })

        val allHidden = sportsLiveSearchState(SearchUiState(discoverResults = listOf(hidden), pendingDiscoverResults = listOf(film)), SportsLiveSuggestionSources(8))
        assertEquals("an all-hidden first slice is never an empty state while more exist", listOf(film), allHidden.discoverResults)
        assertTrue(allHidden.pendingDiscoverResults.isEmpty())
    }

    @Test
    fun `C5 F8 a query whose results are all hidden replays is not saved to Recent searches`() {
        learnReplay()
        assertFalse(sportsLiveSearchShowsResults(listOf(row(hidden))))
        assertFalse(sportsLiveSearchShowsResults(listOf(row(preview("__placeholder_c_1", " ")))))
        assertTrue(sportsLiveSearchShowsResults(listOf(row(hidden, film))))
    }

    @Test
    fun `C5 F1 the Library's grid, counts and chips come from the same filtered entries`() {
        learnReplay()
        val entries = listOf(entry("replay", genre = "Sport"), entry("tt1", genre = "Drama"))
        val shownEntries = sportsLiveShownLibraryEntries(entries)
        assertEquals(listOf("tt1"), shownEntries.map { it.id })
        assertEquals("a chip only the replay had disappears", setOf("Drama"), shownEntries.flatMap { it.genres }.toSet())
        val lib = sportsLiveLibraryState(LibraryUiState(allItems = entries, visibleItems = entries))
        assertEquals(listOf("tt1"), lib.visibleItems.map { it.id })
        assertEquals(listOf("tt1"), lib.allItems.map { it.id })
    }

    // --- C.7 (S14/S15, D6) + 9d ---

    @Test
    fun `C7 D6 the launcher leaves out a replay any profile hides, every known one before the rules are read`() {
        val folder = replay.copy(meta = replay.meta.copy(id = "folder", type = ContentType.SERIES, rawType = "series"), teams = null)
        SportsLiveReplayGate.remember(listOf(replay, folder))
        SportsLiveReplayGate.rememberVideos("folder", listOf("folder:1:2"))
        val filmRow = progress("tt1")
        val rows = listOf(progress("replay"), progress("other", videoId = "folder:1:2"), filmRow)
        assertEquals("no rule read (boot job): closed", listOf(filmRow), sportsLiveShownProgress(rows))

        SportsLiveReplayGate.onRules(mapOf(1 to ruleOf(ScoresMode.SHOW, 1), 2 to ruleOf(ScoresMode.HIDE_UNTIL_FOCUSED, 2)))
        assertFalse("the Show profile's own lists show it", sportsLiveExcluded("replay"))
        assertTrue("but the launcher (shared) does not: the Hide profile would", sportsLiveExcludedProgress(progress("replay")))
        assertEquals(listOf(filmRow), sportsLiveShownProgress(rows))

        SportsLiveReplayGate.onRules(mapOf(1 to ruleOf(ScoresMode.SHOW, 1), 2 to ruleOf(ScoresMode.SHOW, 2)))
        assertSame(rows, sportsLiveShownProgress(rows))
    }

    // --- C.8 (R3/R4/R5/R7, rc3 B4/F7) ---

    @Test
    fun `C8 an old route opens a hidden replay masked on the Stream screen, both players and the media session`() {
        learnReplay()
        val route = sportsLiveStreamRoute(
            StreamScreenUiState(
                videoId = "replay", contentId = "replay", title = "Team A 2-1 Team B", poster = "https://img.example.invalid/p.jpg",
                backdrop = "https://img.example.invalid/b.jpg", logo = "https://img.example.invalid/l.png",
                episodeName = "Team A beat Team B", runtime = 118, year = "Final 2-1"
            )
        )
        assertEquals("Team A – Team B", route.title)
        assertNull(route.poster)
        assertNull(route.backdrop)
        assertNull(route.runtime)
        assertNull(route.year)
        val other = StreamScreenUiState(videoId = "tt1", contentId = "tt1", title = "A film", runtime = 90, year = "1994")
        assertSame(other, sportsLiveStreamRoute(other))

        // rc3 B4: what the Stream screen hands an EXTERNAL player (title, content name, episode, year, art).
        val info = StreamPlaybackInfo(
            url = "https://cdn.example.invalid/r.m3u8", title = "Team A 2-1 Team B", streamName = "Team A 2-1 Team B", year = "Final 2-1",
            isExternal = true, isTorrent = false, infoHash = null, ytId = null, headers = null, contentId = "replay",
            contentType = "movie", contentName = "Team A 2-1 Team B", poster = "https://img.example.invalid/p.jpg",
            backdrop = "https://img.example.invalid/b.jpg", logo = "https://img.example.invalid/l.png", videoId = "replay",
            season = null, episode = null, episodeTitle = "Team A beat Team B", bingeGroup = null, profileId = 1,
            filename = "Team.A.2-1.Team.B.mkv", streamDescription = "Team A won"
        )
        val played = sportsLiveSpoilerSafePlayback(info)
        assertEquals("Team A – Team B", played.title)
        assertEquals("Team A – Team B", played.contentName)
        assertEquals("", played.streamName)
        assertEquals("", played.streamDescription)
        assertEquals("Team A beat Team B".let(::hiddenReplayText), played.episodeTitle)
        assertNull(played.year)
        assertNull(played.poster)
        assertNull(played.backdrop)
        assertNull(played.logo)
        assertEquals("ids, url and file unchanged: it still plays", listOf("replay", "replay", info.url, info.filename),
            listOf(played.contentId, played.videoId, played.url, played.filename))
        val filmInfo = info.copy(contentId = "tt1", videoId = "tt1", title = "A film")
        assertSame(filmInfo, sportsLiveSpoilerSafePlayback(filmInfo))

        val args = PlayerNavigationArgs(
            streamUrl = "https://cdn.example.invalid/r.m3u8", title = "Team A 2-1 Team B", streamName = "Team A 2-1 Team B",
            year = "Final 2-1", headersJson = null, contentId = "replay", contentType = "movie", contentName = "Team A 2-1 Team B",
            poster = "https://img.example.invalid/p.jpg", backdrop = null, logo = null, videoId = "replay", initialSeason = null,
            initialEpisode = null, initialEpisodeTitle = null, bingeGroup = null, filename = null, videoHash = null,
            videoSize = null, startFromBeginning = false, addonName = null, addonLogo = null, streamDescription = "Team A won",
            infoHash = null, fileIdx = null, sourcesJson = null, contentLanguage = null, cloudSessionToken = null,
            rememberedAudioLanguage = null, rememberedAudioName = null, launchStartedAtMs = null, profileId = 1
        )
        val player = sportsLivePlayerArgs(args)
        assertEquals("Team A – Team B", player.title)
        assertNull(player.year)
        assertNull(player.poster)
        assertEquals("replay", player.contentId)

        // rc3 F7: the media session id (system media controls, the debug log) of a hidden replay's file.
        assertEquals("1080p.mkv", sportsLiveMediaId("replay", "replay", "Team.A.2-1.Team.B.1080p.mkv"))
        assertEquals("Film.1994.mkv", sportsLiveMediaId("tt1", "tt1", "Film.1994.mkv"))
    }

    // --- C.9 (C8: focus index after a shrink) ---

    @Test
    fun `C9 a remembered focus index is brought into range after cards left`() {
        assertEquals(2, sportsLiveFocusIndex(5, 3))
        assertEquals(1, sportsLiveFocusIndex(1, 3))
        assertEquals(-1, sportsLiveFocusIndex(-1, 3))
        assertEquals(-1, sportsLiveFocusIndex(0, 0))
    }

    // --- C.9e / C.10 (S8, D4) ---

    @Test
    fun `C10 the D4 line shows only when the active profile's rule can hide and its Sports & Live has add-ons, never by what was hidden`() {
        val teamA = listOf(FollowedTeam(name = "Team A", sport = "Soccer"))
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertFalse("no sports add-ons: never", SportsLiveReplayGate.activeRuleCanHide())
        SportsLiveReplayGate.sectionAvailable = true
        assertTrue("Hide until I reveal, nothing known or hidden: shown (count-free)", SportsLiveReplayGate.activeRuleCanHide())
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.SHOW))
        assertFalse("Show, no followed team, nothing saved", SportsLiveReplayGate.activeRuleCanHide())
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.SHOW, followed = teamA))
        assertTrue("Show + a followed team with my-teams results on", SportsLiveReplayGate.activeRuleCanHide())
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.SHOW, games = listOf(ProtectedGame("e1", "Team A", "Team B", AlertFixtures.START, now))))
        assertTrue("Show + a game saved for later", SportsLiveReplayGate.activeRuleCanHide())
        SportsLiveReplayGate.onRule(ruleOf(ScoresMode.OFF).copy(sectionOn = false))
        assertFalse("Sports & Live off for the profile: it hides nothing", SportsLiveReplayGate.activeRuleCanHide())
        profile = 2
        assertTrue("the active profile's rule not read: every known replay is hidden, so it shows", SportsLiveReplayGate.activeRuleCanHide())
    }

    // --- Stage C review (verifier, claims 1 and 3) ---

    @Test
    fun `R1 the hero art kept across screens is dropped after a gate change and after a profile switch`() {
        try {
            rule(ScoresMode.SHOW)
            learnReplay()
            HeroBackdropState.update("https://img.example.invalid/replay.jpg")
            assertEquals("https://img.example.invalid/replay.jpg", HeroBackdropState.lastDisplayedUrl)
            HeroBackdropState.update(null)
            assertEquals("a blank update keeps the art under the same answers", "https://img.example.invalid/replay.jpg", HeroBackdropState.lastDisplayedUrl)
            rule(ScoresMode.HIDE_UNTIL_FOCUSED)
            assertNull("a rule read (the replay now hidden): the art is not reused", HeroBackdropState.lastDisplayedUrl)
            HeroBackdropState.update("https://img.example.invalid/film.jpg")
            assertEquals("https://img.example.invalid/film.jpg", HeroBackdropState.lastDisplayedUrl)
            profile = 2
            assertNull("another profile never starts on the art profile 1 last saw", HeroBackdropState.lastDisplayedUrl)
        } finally {
            HeroBackdropState.lastDisplayedUrl = null
        }
    }

    @Test
    fun `R1 the hero keeps its own hold under the same answers and gives held art up after a gate change`() {
        rule(ScoresMode.SHOW)
        val art = SportsLiveHeldArt()
        assertEquals("replay.jpg", art.shown("replay.jpg", "replay.jpg"))
        assertEquals("no gate change: the hero's hold (enrichment, no art yet) is untouched", "replay.jpg", art.shown("replay.jpg", null))
        learnReplay()
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertEquals("still what the hero asks for (its rows not filtered yet): kept", "replay.jpg", art.shown("replay.jpg", "replay.jpg"))
        assertNull("the replay's card left and nothing replaced it: no art", art.shown("replay.jpg", null))
        assertNull("the caller now holds nothing", art.shown(null, null))
        val other = SportsLiveHeldArt()
        rule(ScoresMode.SHOW)
        assertEquals("replay.jpg", other.shown("replay.jpg", "replay.jpg"))
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertEquals("another card's art while it enriches: shown at once", "film.jpg", other.shown("replay.jpg", "film.jpg"))
        assertEquals("art set under the new answers is held again", "film.jpg", other.shown("film.jpg", null))
    }

    @Test
    fun `R1 the art handed to the next screen is dropped after a gate change, a profile switch and when the hero art went`() {
        val replayArt = "https://img.example.invalid/replay.jpg"
        try {
            rule(ScoresMode.SHOW)
            learnReplay()
            HeroBackdropState.update(replayArt)
            assertEquals(replayArt, HeroBackdropState.currentHeroBackdropUrl)
            rule(ScoresMode.HIDE_UNTIL_FOCUSED)
            assertNull("a rule read (the replay now hidden): the next details screen gets no replay art", HeroBackdropState.consumeAndClear())
            rule(ScoresMode.SHOW)
            HeroBackdropState.update(replayArt)
            profile = 2
            assertNull("another profile never opens details on the art profile 1 last saw", HeroBackdropState.consumeAndClear())
            profile = 1
            HeroBackdropState.update(replayArt)
            HeroBackdropState.update(null)
            assertNull("the hero art went (gave way after a gate change): nothing handed on", HeroBackdropState.consumeAndClear())
            assertEquals("the hold for the back transition is kept under the same answers", replayArt, HeroBackdropState.lastDisplayedUrl)
            HeroBackdropState.update("https://img.example.invalid/film.jpg")
            assertEquals("https://img.example.invalid/film.jpg", HeroBackdropState.consumeAndClear())
            assertNull("consumed once", HeroBackdropState.consumeAndClear())
        } finally {
            HeroBackdropState.update(null)
            HeroBackdropState.lastDisplayedUrl = null
        }
    }

    @Test
    fun `R1 art chosen before a gate change and recorded after it is not laundered with the new stamp`() {
        val replayArt = "https://img.example.invalid/replay.jpg"
        try {
            rule(ScoresMode.SHOW)
            learnReplay()
            val chosenAt = sportsLiveArtStamp()
            rule(ScoresMode.HIDE_UNTIL_FOCUSED)
            HeroBackdropState.update(replayArt, chosenAt) // the hero's pending effect runs after the change
            assertNull("kept under the stamp it was chosen at, so it reads as stale", HeroBackdropState.lastDisplayedUrl)
            assertNull(HeroBackdropState.consumeAndClear())
        } finally {
            HeroBackdropState.update(null)
            HeroBackdropState.lastDisplayedUrl = null
        }
    }

    @Test
    fun `R3 See all asks again after a hidden-only page lands but not after a failed load`() {
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        learnReplay()
        val page1 = sportsLiveShownRow(row(hidden).copy(hasMore = true))
        assertTrue("page 1 all hidden: no card, next page asked", sportsLiveWantsNextPage(0, 0, page1.items.size))
        val before = row(hidden).copy(hasMore = true)
        val loading = before.copy(isLoading = true)
        assertEquals("the loading flag alone never restarts the asking", sportsLiveSeeAllPagingKey(before), sportsLiveSeeAllPagingKey(loading))
        val failed = loading.copy(isLoading = false) // Search and Home on an error: loading off, hasMore left true
        assertTrue(failed.hasMore)
        assertEquals("a failed load: no restart, so no retry loop while offline", sportsLiveSeeAllPagingKey(before), sportsLiveSeeAllPagingKey(failed))
        val hidden2 = preview("replay2", "Team A 2-1 Team B")
        SportsLiveReplayGate.remember(listOf(AlertFixtures.item(name = "Team A vs Team B", id = "replay2", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY)))
        val page2 = before.mergeCatalogPage(row(hidden2).copy(hasMore = true, nextSkip = 200))
        assertTrue("page 2 also all hidden", sportsLiveShownRow(page2).items.isEmpty())
        assertTrue(
            "a hidden-only page landed (Home never shows its loading flag): asked again for page 3",
            sportsLiveSeeAllPagingKey(sportsLiveShownRow(before)) != sportsLiveSeeAllPagingKey(sportsLiveShownRow(page2))
        )
        assertNull(sportsLiveSeeAllPagingKey(null))
    }

    @Test
    fun `R3 See all asks for the next page near the end and also when the gate left no card`() {
        assertTrue(sportsLiveWantsNextPage(lastVisible = 0, total = 0, shown = 0))
        assertTrue(sportsLiveWantsNextPage(lastVisible = 25, total = 30, shown = 30))
        assertFalse(sportsLiveWantsNextPage(lastVisible = 5, total = 40, shown = 40))
        assertFalse("the grid not laid out yet with cards", sportsLiveWantsNextPage(lastVisible = 0, total = 0, shown = 3))
    }

    @Test
    fun `R3 Discover whose loaded cards are all hidden replays keeps paging instead of No content, and a press passes hidden ones`() {
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        learnReplay()
        val hidden2 = preview("replay", "Team A 2-1 Team B").copy(rawType = "series")
        val raw = SearchUiState(discoverInitialized = true, discoverResults = listOf(hidden), pendingDiscoverResults = listOf(hidden2), discoverHasMore = true)
        val shown = sportsLiveSearchState(raw, SportsLiveSuggestionSources())
        assertTrue(shown.discoverResults.isEmpty())
        assertTrue(shown.pendingDiscoverResults.isEmpty())
        assertTrue("more pages: loading, next page asked", sportsLiveDiscoverKeepsPaging(shown))
        assertFalse("no more pages: No content", sportsLiveDiscoverKeepsPaging(shown.copy(discoverHasMore = false)))
        assertFalse("a reset load runs", sportsLiveDiscoverKeepsPaging(shown.copy(discoverLoading = true)))
        assertFalse("a card shows", sportsLiveDiscoverKeepsPaging(shown.copy(discoverResults = listOf(film))))
        val passed = sportsLivePassedPending(raw)
        assertTrue("the press fetches (nothing waits) instead of revealing hidden replays", passed.pendingDiscoverResults.isEmpty())
        assertEquals(listOf(hidden, hidden2), passed.discoverResults)
        assertSame(passed, sportsLivePassedPending(passed))
    }

    @Test
    fun `R3 passing waiting cards keeps the cards on screen the same`() {
        rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        learnReplay()
        val raw = SearchUiState(discoverResults = listOf(hidden, film), pendingDiscoverResults = listOf(film2), discoverHasMore = true)
        val before = sportsLiveSearchState(raw, SportsLiveSuggestionSources())
        assertEquals(listOf(film, film2), before.discoverResults)
        assertTrue("the only shown waiting card already moved up", before.pendingDiscoverResults.isEmpty())
        assertEquals(before.discoverResults, sportsLiveSearchState(sportsLivePassedPending(raw), SportsLiveSuggestionSources()).discoverResults)
    }
}
