package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartySource
import com.nuvio.tv.core.party.PartyStream
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.SportsLiveKind
import java.io.File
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
 * #725 (from the #686 stage C review; simplified after review 1): the watch party's item comes from the server (the
 * host's, any device or profile), so no list owner judged it. When it is a replay the gate hides, every Party surface
 * shows only "The party is watching something else": no title, S/E, blurb or art, no join, no "Watch with the party", no
 * hand-off, no shared link. Nothing builds a route from a blanked item (review 1 B1/B2: that path is gone). The guards
 * pin every Party surface and every list owner's published seam, so a new one cannot skip the gate.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveReplayPartyTest {

    private val now = AlertFixtures.START + 60 * 60_000L

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { 1 }
    }

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    private val replay = AlertFixtures.item(name = "Team A vs Team B", id = "replay", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY)

    private fun learnReplay() = SportsLiveReplayGate.remember(listOf(replay))

    private fun rule(mode: ScoresMode) =
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, mode, SpoilerProtection(games = emptyList(), followed = emptyList(), myTeamsResults = false, nowMs = now)))

    private fun media(metaId: String, videoId: String? = metaId, title: String = "Team A 2-1 Team B") = PartyMedia(
        type = "movie", metaId = metaId, metaType = "movie", videoId = videoId, season = 1, episode = 2, title = title,
        episodeTitle = "Team A beat Team B", description = "Team A won 2-1", poster = "https://img.example.invalid/p.jpg",
        background = "https://img.example.invalid/b.jpg", logo = "https://img.example.invalid/l.png",
        source = PartySource(filename = "Team.A.2-1.Team.B.mkv", infoHash = "abc")
    )

    private val hidden = media("replay")
    private val film = media("tt0111161", title = "A film")

    private fun link(media: PartyMedia) = PartyStream(
        mediaKey = media.key, url = "https://cdn.example.invalid/r.m3u8", name = "Team A 2-1 Team B",
        description = "Team A won 2-1", filename = "Team.A.2-1.Team.B.mkv"
    )

    @Test
    fun `P1 a party's item is absent while the gate hides it, by its title or its episode, and back on Show`() {
        assertFalse("nothing known yet", sportsLivePartyAbsent(hidden))
        learnReplay() // no rule read yet: closed
        assertTrue(sportsLivePartyAbsent(hidden))
        assertTrue("by its episode", sportsLivePartyAbsent(media("folder", videoId = "replay")))
        assertFalse(sportsLivePartyAbsent(film))
        assertFalse("no party", sportsLivePartyAbsent(null))
        assertEquals("the item is never rewritten (no blank title to route with)", "Team A 2-1 Team B", hidden.title)
        rule(ScoresMode.SHOW)
        assertFalse("revealed (Show): joins as usual", sportsLivePartyAbsent(hidden))
    }

    @Test
    fun `P9 the published shared link is withheld again on every gate change and comes back when shown`() = runTest {
        val sent = link(hidden)
        val raw = MutableStateFlow<PartyStream?>(sent)
        val published = sportsLiveShownStateFlow(raw) { sportsLivePartyStream(it) }
        val seen = mutableListOf<PartyStream?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { published.collect { seen += it } }
        runCurrent()
        assertSame("nothing known yet: the host's link as sent", sent, seen.last())

        learnReplay()
        runCurrent()
        assertNull("review 1 B3: the card does not stay after the gate learns the replay", seen.last())
        assertNull(published.value)
        assertSame("the owner keeps what the host sent", sent, raw.value)

        rule(ScoresMode.SHOW)
        runCurrent()
        assertSame("revealed: back without a reload", sent, seen.last())

        learnReplay()
        val other = link(film)
        assertSame("another item's link passes", other, sportsLivePartyStream(other))
        assertNull(sportsLivePartyStream(null))
        val pipe = link(media("a|b"))
        assertSame("a title id with a bar in it is read whole", pipe, sportsLivePartyStream(pipe))
    }

    @Test
    fun `P9 a link that still reaches a spoiler-safe Stream screen is masked like every other link there, by video or content`() {
        val stream = link(hidden).toStream()
        assertSame("nothing known yet", stream, sportsLivePartySharedStream("replay", "replay", stream))
        learnReplay()
        val shown = sportsLivePartySharedStream("replay", "replay", stream)
        assertNull("no allowed part in it (#683 item 4)", shown.name)
        assertTrue("no score in the description", shown.description.orEmpty().none { it.isDigit() })
        assertEquals("still plays the host's link", stream.url, shown.url)
        assertEquals(
            "by its content (review 1 B3: contentId falls back to the video's)",
            shown.name, sportsLivePartySharedStream("replay:1:2", "replay", stream).name
        )
        assertSame(stream, sportsLivePartySharedStream("tt1", "tt1", stream))
    }

    @Test
    fun `P9 a hidden episode with no season or episode shares its key with siblings and its Stream screen gets no link`() {
        val bare = media("folder", videoId = "replay").copy(season = null, episode = null)
        val sibling = media("folder", videoId = "other").copy(season = null, episode = null)
        assertEquals("siblings share the key", bare.key, sibling.key)
        assertFalse("nothing known yet", sportsLivePartyScreenAbsent("replay", "folder"))
        learnReplay()
        assertTrue("by the episode", sportsLivePartyScreenAbsent("replay", "folder"))
        assertTrue("by the title", sportsLivePartyScreenAbsent("replay:1:2", "replay"))
        assertTrue("a sibling's screen: the party's own item is the hidden one", sportsLivePartyAbsent(bare))
        assertFalse("a shown sibling is unaffected", sportsLivePartyAbsent(sibling.copy(metaId = "tt9", videoId = "tt9:1:1")))
        assertFalse("another film", sportsLivePartyScreenAbsent("tt1", "tt1"))
    }

    @Test
    fun `B4 a route built before the gate learned the replay gives Detail no backdrop on Back`() {
        learnReplay()
        assertTrue("Detail drops heroBackdropUrl for it (NuvioNavHost, #117)", sportsLiveHidesExtras("replay"))
        assertFalse(sportsLiveHidesExtras("tt1"))
    }

    // --- Guards ---

    @Test
    fun `G every Party surface that shows the party's item asks the gate first`() {
        val g = "com.nuvio.tv.ui.screens.sportslive."
        val screen = source("ui/screens/party/PartyScreen.kt")
        for (
            seam in listOf(
                "private fun MediaHeader(media: PartyMedia, statusModifier: Modifier? = null) {\n    if (${g}sportsLivePartyAbsentNow(media)) return if (statusModifier != null) PartyStatusRow(statusModifier) else ${g}SportsLivePartyAbsentLine()",
                "if (${g}sportsLivePartyAbsentNow(party.media)) ${g}SportsLivePartyAbsentLine(centered = true) else MediaTitle(",
                "?.takeUnless { ${g}sportsLivePartyAbsentNow(it) }",
                "if (!${g}sportsLivePartyAbsent(current.media)) onWatch(current.media)",
                "onClick = { if (!absent) onWatch(party.media) }",
                "if (!isValidPartyCode(code) || state.busy || blockedError != null || previewAbsent) return",
                "canSubmit = isValidPartyCode(code) && !previewAbsent &&",
                "if (showWatch) SettingsActionRow(",
            )
        ) assertTrue("PartyScreen: $seam", screen.contains(seam))
        assertEquals("MediaTitle drawn only from MediaHeader and the guarded You're in", 2, Regex("""\bMediaTitle\(""").findAll(screen).count() - 1)
        assertEquals("onWatch called only from the guarded hand-off and the guarded row", 2, Regex("""\bonWatch\(""").findAll(screen).count())

        val panel = source("ui/screens/party/PartyPanel.kt")
        assertTrue(panel.contains("val absent = ${g}sportsLivePartyAbsentNow(party.media)"))
        assertTrue(panel.contains("text = if (absent) stringResource(R.string.sports_live_party_watching_other) else stringResource(R.string.party_now_watching, party.media.displayTitle())"))
        assertTrue(panel.contains("if (!absent) DialogButton("))
        assertTrue(
            source("ui/screens/party/PartySettingsContent.kt")
                .contains("title = if (${g}sportsLivePartyAbsentNow(party.media)) stringResource(R.string.sports_live_party_watching_other) else party.media.displayTitle()")
        )
        assertTrue(source("ui/screens/party/PartyEffects.kt").contains("is PartyEvent.MediaChanged -> if (${g}sportsLivePartyAbsent(event.media))"))
        assertTrue(source("ui/screens/player/PlayerRuntimeControllerParty.kt").contains("&& !${g}sportsLivePartyAbsent(media)) {"))
        val stream = source("ui/screens/stream/StreamScreenViewModel.kt")
        assertTrue(stream.contains("combine(party.state, party.sharedStream, ${g}SportsLiveReplayGate.changes)"))
        assertTrue(stream.contains("sportsLivePartyScreenAbsent(videoId, contentId ?: videoId.substringBefore(\":\"))"))
        assertTrue(stream.contains("|| ${g}sportsLivePartyAbsent(current.media)"))
        val focus = source("ui/screens/party/PartyScreen.kt")
        assertTrue("first focus only when the screen opens", focus.contains("LaunchedEffect(Unit) { (if (absent) firstWithoutWatch else watchFocusRequester).requestFocusAfterFrames() }"))
        assertTrue("a focused Watch hands focus to the host's first setting, else the status line, only when it had focus", focus.contains("if (absent && showWatch && watchFocused) {") && focus.contains("val firstWithoutWatch = if (party.isHost) hostFocusRequester else statusFocusRequester") && focus.contains("runCatching { firstWithoutWatch.requestFocus() }"))
        assertFalse("never Leave or End party, as first focus or as a fallback", listOf("leaveFocusRequester", "endFocusRequester", "leaveModifier", "endModifier").any { focus.contains(it) || source("ui/screens/party/PartyDetails.kt").contains(it) })
        assertTrue("the status line takes the focus (OK does nothing)", focus.contains("MediaHeader(party.media, Modifier.focusRequester(statusFocusRequester))") && focus.contains("settingsRowColors()") && focus.contains("onClick = {},"))
        assertTrue(stream.contains("sportsLivePartySharedStream(videoId, contentId ?: videoId.substringBefore(\":\"), stream.toStream())"))

        // Any file that reads the party item's text or art, or opens it, must ask the gate (a new surface cannot skip it).
        val reads = Regex("""\.media\.(title|displayTitle\(\)|episodeLabel\(\)|description|poster|background|logo|episodeTitle)\b|MediaHeader\(|onOpenPartyMedia\(""")
        val unguarded = File(MAIN).walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { file -> file.readText().let { reads.containsMatchIn(it) && !it.contains("sportsLivePartyAbsent") } }
            .map { it.name }.filterNot { it in NOT_PARTY }.toList()
        assertEquals("files showing or opening a party's item without the gate: $unguarded", emptyList<String>(), unguarded)
    }

    @Test
    fun `G every list owner, the Party included, publishes through the shared exclusion`() {
        val g = "com.nuvio.tv.ui.screens.sportslive."
        val seams = listOf(
            "ui/screens/home/HomeEpisodeShuffle.kt" to "sportsLiveShownHomeState(",
            "ui/screens/home/HomeViewModel.kt" to "val modernHomePresentation: StateFlow<ModernHomePresentationState> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/home/HomeViewModel.kt" to "val fullCatalogRows: StateFlow<List<CatalogRow>> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/home/HomeViewModel.kt" to "val enrichedPreviews: StateFlow<Map<String, MetaPreview>> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/search/SearchViewModel.kt" to "val uiState: StateFlow<SearchUiState> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/library/LibraryViewModel.kt" to "val uiState: StateFlow<LibraryUiState> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/collection/FolderDetailViewModel.kt" to "val uiState: StateFlow<FolderDetailUiState> = ${g}sportsLiveShownStateFlow(",
            "ui/screens/ambient/AmbientModeViewModel.kt" to "val slides: StateFlow<List<AmbientSlide>> = ${g}sportsLiveShownStateFlow(",
            "core/recommendations/TvRecommendationManager.kt" to "sportsLiveShownProgress(",
            "core/sync/androidtv/AndroidTvChannelSyncService.kt" to "sportsLiveShownProgress(",
            "core/party/PartyRepository.kt" to
                "val sharedStream: StateFlow<PartyStream?> = ${g}sportsLiveShownStateFlow(_sharedStream.asStateFlow()) { ${g}sportsLivePartyStream(it) }",
        )
        val missing = seams.filterNot { (path, seam) -> source(path).contains(seam) }.map { (path, seam) -> "$path: $seam" }
        assertEquals("owners whose published list skips the exclusion:\n" + missing.joinToString("\n"), 0, missing.size)

        // Every public Party output carrying a shared link goes through the Party filter; only the repository reads the server.
        val links = source("core/party/PartyRepository.kt").lines().filter { Regex("""^    val \w+: \w+<PartyStream""").containsMatchIn(it) }
        assertTrue("found the shared link output", links.isNotEmpty())
        assertEquals("shared-link outputs without the filter: $links", 0, links.count { !it.contains("sportsLivePartyStream(") })
        val readers = File(MAIN).walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { !it.invariantSeparatorsPath.contains("/core/party/") && it.readText().contains("PartyApi") }.map { it.name }.toList()
        assertEquals("files outside the repository reading the Party server: $readers", emptyList<String>(), readers)
    }

    private fun source(path: String): String = File(MAIN, path).readText().replace("\r\n", "\n")

    private companion object {
        const val MAIN = "src/main/java/com/nuvio/tv"
        // Files that match the read pattern for something other than a party's item; each checked by hand (#725).
        val NOT_PARTY = setOf(
            "MdbListProgressProjection.kt", // MDBList progress records, not a party
            "TraktSnapshotProjection.kt", // Trakt sync snapshot records (upstream #5132), not a party
        )
    }
}
