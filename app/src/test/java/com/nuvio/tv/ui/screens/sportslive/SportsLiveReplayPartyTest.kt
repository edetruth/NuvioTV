package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.core.party.PartyEvent
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyMember
import com.nuvio.tv.core.party.PartyPreview
import com.nuvio.tv.core.party.PartySource
import com.nuvio.tv.core.party.PartyStream
import com.nuvio.tv.core.party.PartyUiState
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.SportsLiveKind
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #725 (from the #686 stage C review): the watch party's title comes from the server (the host's, any device or
 * profile), so no list owner judged it. While the gate hides a replay, its title, episode name, blurb and art are absent
 * from every Party surface (state, events, join preview, held copies, the host's shared link), again on every gate
 * change; ids stay so sync and the Stream screen work. The guard at the end pins every list owner's published seam, the
 * Party's included, so a new Party read cannot skip the gate.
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

    private fun state(media: PartyMedia) = PartyUiState(
        party = ActiveParty(
            id = "p", code = "ABC123", memberId = "m1", hostMemberId = "m2",
            members = listOf(PartyMember("m1", "Guest"), PartyMember("m2", "Host")), presence = emptyMap(),
            media = media, maxMembers = 3, connected = true
        )
    )

    private fun assertAbsent(shown: PartyMedia, raw: PartyMedia) {
        assertEquals("no title", "", shown.title)
        assertNull("no episode name", shown.episodeTitle)
        assertNull("no blurb", shown.description)
        assertNull("no poster", shown.poster)
        assertNull("no backdrop", shown.background)
        assertNull("no logo", shown.logo)
        assertEquals("the same item for sync, presence and the Stream screen", raw.key, shown.key)
        assertEquals(raw.metaId, shown.metaId)
        assertEquals(raw.videoId, shown.videoId)
        assertSame("the Party's source match keeps working (nothing of it is shown)", raw.source, shown.source)
    }

    @Test
    fun `P1 a hidden replay's media is absent by its title or its episode, anything else passes as the same instance`() {
        assertSame("nothing known yet", hidden, sportsLivePartyMedia(hidden))
        learnReplay() // no rule read yet: closed
        assertAbsent(sportsLivePartyMedia(hidden), hidden)
        val episode = media("folder", videoId = "replay")
        assertAbsent(sportsLivePartyMedia(episode), episode)
        assertSame(film, sportsLivePartyMedia(film))
        val once = sportsLivePartyMedia(hidden)
        assertSame("judged twice: no new copy", once, sportsLivePartyMedia(once))
        rule(ScoresMode.SHOW)
        assertSame("shown again (Show): as the host sent it", hidden, sportsLivePartyMedia(hidden))
    }

    @Test
    fun `P3 the published Party state leaves the media absent again on every gate change, the owner keeps the raw`() = runTest {
        val raw = MutableStateFlow(state(hidden))
        val published = sportsLiveShownStateFlow(raw) { sportsLivePartyState(it) }
        val seen = mutableListOf<PartyUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { published.collect { seen += it } }
        runCurrent()
        assertSame("nothing known yet: the very same state", raw.value, seen.last())

        learnReplay()
        runCurrent()
        assertAbsent(seen.last().party!!.media, hidden)
        assertAbsent(published.value.party!!.media, hidden)
        assertEquals("members and code stay", raw.value.party!!.copy(media = seen.last().party!!.media), seen.last().party)
        assertSame("the owner keeps what the server sent", hidden, raw.value.party!!.media)

        rule(ScoresMode.SHOW)
        runCurrent()
        assertSame("revealed: back as sent, without a reload", raw.value, seen.last())

        val empty = PartyUiState()
        assertSame(empty, sportsLivePartyState(empty))
        val filmState = state(film)
        assertSame(filmState, sportsLivePartyState(filmState))
    }

    @Test
    fun `P1 P6 the join preview and a media-change event carry no hidden title, other events pass`() = runTest {
        learnReplay()
        val preview = PartyPreview(media = hidden, host = PartyMember("m2", "Host"), members = 1, maxMembers = 3)
        val shownPreview = sportsLivePartyPreview(preview)
        assertAbsent(shownPreview.media!!, hidden)
        assertEquals("host and seats stay", preview.copy(media = shownPreview.media), shownPreview)
        val failed = PartyPreview(error = "party_not_found")
        assertSame(failed, sportsLivePartyPreview(failed))

        val events = MutableSharedFlow<PartyEvent>(extraBufferCapacity = 4)
        val seen = mutableListOf<PartyEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sportsLivePartyEvents(events).collect { seen += it } }
        val joined = PartyEvent.MemberJoined("Guest")
        events.emit(joined)
        events.emit(PartyEvent.MediaChanged(hidden))
        events.emit(PartyEvent.MediaChanged(film))
        runCurrent()
        assertSame(joined, seen[0])
        assertAbsent((seen[1] as PartyEvent.MediaChanged).media, hidden)
        assertSame(film, (seen[2] as PartyEvent.MediaChanged).media)
    }

    @Test
    fun `P9 the host's shared link on a hidden replay's Stream screen is masked like every other link there`() {
        val link = PartyStream(
            mediaKey = hidden.key, url = "https://cdn.example.invalid/r.m3u8", name = "Team A 2-1 Team B",
            description = "Team A won 2-1", filename = "Team.A.2-1.Team.B.mkv"
        ).toStream()
        assertSame("nothing known yet", link, sportsLivePartySharedStream("replay", "replay", link))
        learnReplay()
        val shown = sportsLivePartySharedStream("replay", "replay", link)
        assertEquals("Team A – Team B", shown.name)
        assertTrue("no score in the description", shown.description.orEmpty().none { it.isDigit() })
        assertEquals("still plays the host's link", link.url, shown.url)
        assertEquals("by its content too", shown.name, sportsLivePartySharedStream("folder", "replay", link).name)
        assertSame(link, sportsLivePartySharedStream("tt1", "tt1", link))
    }

    // --- Guard: every list owner publishes through the exclusion (stage C owners + #725 Party) ---

    @Test
    fun `G every list owner, the Party included, publishes through the shared exclusion`() {
        val seams = listOf(
            "ui/screens/home/HomeEpisodeShuffle.kt" to "sportsLiveShownHomeState(",
            "ui/screens/home/HomeViewModel.kt" to "val modernHomePresentation: StateFlow<ModernHomePresentationState> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/home/HomeViewModel.kt" to "val fullCatalogRows: StateFlow<List<CatalogRow>> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/home/HomeViewModel.kt" to "val enrichedPreviews: StateFlow<Map<String, MetaPreview>> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/search/SearchViewModel.kt" to "val uiState: StateFlow<SearchUiState> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/library/LibraryViewModel.kt" to "val uiState: StateFlow<LibraryUiState> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/collection/FolderDetailViewModel.kt" to "val uiState: StateFlow<FolderDetailUiState> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "ui/screens/ambient/AmbientModeViewModel.kt" to "val slides: StateFlow<List<AmbientSlide>> = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownStateFlow(",
            "core/recommendations/TvRecommendationManager.kt" to "sportsLiveShownProgress(",
            "core/sync/androidtv/AndroidTvChannelSyncService.kt" to "sportsLiveShownProgress(",
            "core/party/PartyRepository.kt" to "sportsLiveShownStateFlow(_state.asStateFlow()) { com.nuvio.tv.ui.screens.sportslive.sportsLivePartyState(it) }",
            "core/party/PartyRepository.kt" to "sportsLivePartyEvents(_events.asSharedFlow())",
            "core/party/PartyRepository.kt" to "sportsLivePartyPreview(api.preview(",
            "ui/screens/stream/StreamScreenViewModel.kt" to "sportsLivePartySharedStream(videoId, contentId, stream.toStream())",
        )
        val missing = seams.filterNot { (path, seam) -> source(path).contains(seam) }.map { (path, seam) -> "$path: $seam" }
        assertEquals("owners whose published list skips the exclusion:\n" + missing.joinToString("\n"), 0, missing.size)
    }

    @Test
    fun `G every Party output that carries a title goes through a Party filter, and only the repository reads the server`() {
        val repository = source("core/party/PartyRepository.kt").lines()
        val published = repository.filter { line ->
            PUBLIC_MEMBER.containsMatchIn(line) && CARRIES_MEDIA.containsMatchIn(line)
        }
        assertTrue("found the Party's outputs: $published", published.size >= 3)
        // The preview's body is checked below (its result is wrapped on the line that calls the server).
        val unfiltered = published.filterNot { it.contains("sportsLiveParty") || it.contains("fun preview(") }
        assertEquals("Party outputs without a filter:\n" + unfiltered.joinToString("\n"), 0, unfiltered.size)
        assertTrue("the preview is filtered", repository.any { it.contains("sportsLivePartyPreview(api.preview(") })

        // A new Party surface reads the repository (filtered; its raw state is private), never the server.
        val readers = File(MAIN).walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { it.invariantSeparatorsPath.contains("/core/party/").not() }
            .filter { file -> file.readText().contains("PartyApi") }
            .map { it.name }.toList()
        assertEquals("files outside the repository reading the Party server: $readers", emptyList<String>(), readers)

        // Every Party composable that draws a held media judges it again on a gate change.
        val screen = source("ui/screens/party/PartyScreen.kt")
        assertTrue("MediaHeader", screen.contains("val media = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownPartyMedia(held)"))
        assertTrue("You're in", screen.contains("media = com.nuvio.tv.ui.screens.sportslive.sportsLiveShownPartyMedia(party.media)"))
        assertTrue("backdrop", screen.contains("?.let { com.nuvio.tv.ui.screens.sportslive.sportsLiveShownPartyMedia(it) }"))
    }

    private fun source(path: String): String = File(MAIN, path).readText().replace("\r\n", "\n")

    private companion object {
        const val MAIN = "src/main/java/com/nuvio/tv"
        // `val x: ...` or `suspend fun x(...): ...` declared public (no private/internal) in the repository.
        val PUBLIC_MEMBER = Regex("""^    (?:suspend )?(?:val|fun) \w+""")
        val CARRIES_MEDIA = Regex("""PartyUiState|PartyEvent>|PartyPreview\b""")
    }
}
