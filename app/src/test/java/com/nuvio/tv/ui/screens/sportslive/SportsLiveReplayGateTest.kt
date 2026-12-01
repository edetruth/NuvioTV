package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.NextUpInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #117 (#459, #362, #638): a replay the app has seen in Sports & Live, opened from anywhere else (Search, Library,
 * Continue Watching, a restored back stack), is masked whenever the active profile hides its result, as the section
 * would; a title the section never listed is never touched.
 */
class SportsLiveReplayGateTest {

    private class MemoryStore : SportsLiveMaskStore {
        var text: String? = null
        override fun read(): String? = text
        override fun write(text: String) {
            this.text = text
        }
    }

    private val start = 1_800_000_000_000L
    private var now = start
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

    private val replay = AlertFixtures.item(name = "Team A vs Team B", id = "replay").copy(kind = SportsLiveKind.REPLAY)

    private val folderItem = AlertFixtures.item(name = "Team A replays", id = "folder").let {
        it.copy(kind = SportsLiveKind.REPLAY, meta = it.meta.copy(type = ContentType.SERIES, rawType = "series"))
    }

    private fun rule(mode: ScoresMode, protection: SpoilerProtection = SpoilerProtection(nowMs = now), profileId: Int = 1) =
        SportsLiveReplayGate.Rule(profileId, mode, protection)

    private val scored = Stream(
        name = "Team A 2-1 Team B", title = "Team A 2-1 Team B", description = null, url = "https://cdn.example.invalid/r.m3u8",
        ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "a", addonLogo = null
    )

    private fun meta(id: String, name: String, type: ContentType = ContentType.MOVIE, videos: List<Video> = emptyList()) = Meta(
        id = id, type = type, rawType = type.toApiString(), name = name, poster = "https://img.example.invalid/p.jpg",
        posterShape = PosterShape.LANDSCAPE, background = "https://img.example.invalid/b.jpg", logo = null,
        description = "Team A won 2-1", releaseInfo = "Final 2-1", imdbRating = null, genres = listOf("Soccer"),
        runtime = null, director = emptyList(), cast = emptyList(), videos = videos, country = null, awards = null,
        language = null, links = emptyList()
    )

    private fun preview(id: String, name: String) = MetaPreview(
        id = id, type = ContentType.MOVIE, name = name, poster = "https://img.example.invalid/p.jpg",
        posterShape = PosterShape.POSTER, background = "https://img.example.invalid/b.jpg", logo = "https://img.example.invalid/l.png",
        description = "Team A won 2-1", releaseInfo = "Final 2-1", imdbRating = null, genres = emptyList()
    )

    // --- The gate's table: known or not x mode x protection ---

    @Test
    fun `a replay the section never listed is never masked, whatever the mode`() {
        for (mode in ScoresMode.entries) {
            SportsLiveReplayGate.onRule(rule(mode))
            assertFalse(mode.name, SportsLiveExtraSources.isSpoilerSafe("replay"))
            assertFalse(mode.name, SportsLiveExtraSources.isSpoilerSafe("tt0111161"))
        }
    }

    @Test
    fun `a seen replay is masked under Hide until I reveal and Never show, not under Show`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `under Show a seen replay of a followed team is masked when my teams' results are hidden`() {
        SportsLiveReplayGate.remember(listOf(replay))
        val followed = listOf(FollowedTeam(name = "Team A"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, SpoilerProtection(followed = followed, myTeamsResults = false, nowMs = now)))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, SpoilerProtection(followed = followed, myTeamsResults = true, nowMs = now)))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `under Show a seen replay of a game saved for later is masked`() {
        SportsLiveReplayGate.remember(listOf(replay))
        val saved = com.nuvio.tv.core.sportslive.scores.ProtectedGame(
            eventId = "e1", home = "Team B", away = "Team A", startMs = AlertFixtures.START, savedAtMs = now
        )
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, SpoilerProtection(games = listOf(saved), nowMs = now)))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `a seen team folder follows the folder rule and its episodes go with it`() {
        SportsLiveReplayGate.remember(listOf(folderItem))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        val episode = Video(id = "folder:ep1", title = "Team A 2-1 Team B", released = null, thumbnail = "https://img.example.invalid/t.jpg", season = 1, episode = 1, overview = "won")
        // Opened from Search or the Library: the Detail page reads it masked and registers its episodes.
        val shown = sportsLiveDetailMeta("folder", meta("folder", "Team A replays", ContentType.SERIES, listOf(episode)))
        assertNull(shown.description)
        assertEquals("Team A – Team B", shown.videos.single().title)
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("folder:ep1"))
        // Show: the folder and its episode as the addon gives them.
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("folder"))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("folder:ep1"))
    }

    // --- Fail closed ---

    @Test
    fun `a seen replay is masked before the profile's setting is read`() {
        SportsLiveReplayGate.remember(listOf(replay))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `after a profile switch the old profile's Show never unmasks the new one's replay`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, profileId = 1))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        profile = 2 // switched; profile 2's setting not read yet
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, profileId = 2))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        profile = null // no profile ready
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    // --- The section's own decision (a revealed game) ---

    @Test
    fun `a replay the section opens with its result shown stays unmasked while the setting is unchanged`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        // Revealed on Results, then Watch replay: the section marks it shown.
        sportsLiveOpenDetail(replay, hidden = false) {}
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        // Any change of the setting or protection: the gate decides again.
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        // Hidden again by the section: masked.
        sportsLiveOpenDetail(replay, hidden = false) {}
        sportsLiveOpenDetail(replay, hidden = true) {}
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `the section's shown mark of one profile never unmasks for another`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED, profileId = 1))
        sportsLiveOpenDetail(replay, hidden = false) {}
        profile = 2
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED, profileId = 2))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `a live game the section plays is never marked shown as a replay`() {
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        SportsLiveExtraSources.markSpoilerSafe("replay", false) // played as a live game, not yet a known replay
        SportsLiveReplayGate.remember(listOf(replay))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    // --- Entry points ---

    @Test
    fun `Search and Library open a seen hidden replay's Detail page masked, with no Add to Library`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        val shown = sportsLiveDetailMeta("replay", meta("replay", "Team A 2-1 Team B"))
        assertEquals("Team A – Team B", shown.name)
        assertNull(shown.description)
        assertNull(shown.poster)
        assertTrue(sportsLiveHidesExtras("replay"))
        assertFalse(sportsLiveOffersLibrary("replay", isInLibrary = false))
        // One already in the Library keeps its button, so it can be removed.
        assertTrue(sportsLiveOffersLibrary("replay", isInLibrary = true))
        // Its Stream screen and player name links masked, and nothing is recorded.
        assertEquals("Team A – Team B", SportsLiveExtraSources.spoilerSafeStream("replay", scored).name)
        assertFalse(sportsLiveKeepsTracking("replay", "replay"))
        assertTrue(sportsLiveSkipsPostPlayRecommendations("replay"))
    }

    @Test
    fun `any other title opens as the addon gives it`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        val film = meta("tt0111161", "Some Film 2")
        assertSame(film, sportsLiveDetailMeta("tt0111161", film))
        assertTrue(sportsLiveOffersLibrary("tt0111161", isInLibrary = false))
        assertTrue(sportsLiveKeepsTracking("tt0111161", "tt0111161"))
        val card = preview("tt0111161", "Some Film 2")
        assertSame(card, sportsLiveCardPreview(card))
    }

    @Test
    fun `Search, Library and Home cards of a seen hidden replay show no score, art or blurb`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        val card = sportsLiveCardPreview(preview("replay", "Team A 2-1 Team B"))
        assertEquals("Team A – Team B", card.name)
        assertNull(card.poster)
        assertNull(card.background)
        assertNull(card.logo)
        assertNull(card.description)
        assertNull(card.releaseInfo)
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertEquals("Team A 2-1 Team B", sportsLiveCardPreview(preview("replay", "Team A 2-1 Team B")).name)
    }

    @Test
    fun `Search suggestions show a seen hidden replay's title with no score, other titles as they are`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        val results = listOf(preview("replay", "Team A 3-1 Team B"), preview("tt0111161", "Team A 3 Story"))
        assertEquals(listOf("Team A – Team B", "Team A 3 Story"), sportsLiveSuggestionNames(results))
        // A title never listed in Sports & Live keeps its name even with a score in it.
        assertEquals(listOf("Team C 2-0 Team D"), sportsLiveSuggestionNames(listOf(preview("other", "Team C 2-0 Team D"))))
        // Show: as the add-on gives it.
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertEquals(listOf("Team A 3-1 Team B", "Team A 3 Story"), sportsLiveSuggestionNames(results))
    }

    @Test
    fun `the Home hero shows a seen hidden replay's slide with no score, art or blurb, other slides untouched`() {
        SportsLiveReplayGate.remember(listOf(replay))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        val film = preview("tt0111161", "Some Film 2")
        val slides = sportsLiveHeroItems(listOf(preview("replay", "Team A 3-1 Team B"), film))
        assertEquals("Team A – Team B", slides[0].name)
        assertNull(slides[0].logo)
        assertNull(slides[0].background)
        assertNull(slides[0].description)
        assertSame(film, slides[1])
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertEquals("Team A 3-1 Team B", sportsLiveHeroItems(listOf(preview("replay", "Team A 3-1 Team B")))[0].name)
    }

    @Test
    fun `a Continue Watching card of a seen hidden replay shows no score, art or episode text`() {
        SportsLiveReplayGate.remember(listOf(folderItem))
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        val progress = WatchProgress(
            contentId = "folder", contentType = "series", name = "Team A 2-1 Team B", poster = "https://img.example.invalid/p.jpg",
            backdrop = "https://img.example.invalid/b.jpg", logo = "https://img.example.invalid/l.png", videoId = "folder:ep1",
            season = 1, episode = 1, episodeTitle = "Team A beat Team B", position = 1L, duration = 10L, lastWatched = now
        )
        val inProgress = sportsLiveContinueWatchingItem(
            ContinueWatchingItem.InProgress(progress, episodeDescription = "won 2-1", episodeThumbnail = "https://img.example.invalid/t.jpg", originalPoster = "https://img.example.invalid/o.jpg")
        ) as ContinueWatchingItem.InProgress
        assertEquals("Team A – Team B", inProgress.progress.name)
        assertEquals("Team A – Team B", inProgress.progress.episodeTitle)
        assertNull(inProgress.progress.poster)
        assertNull(inProgress.progress.backdrop)
        assertNull(inProgress.progress.logo)
        assertNull(inProgress.episodeDescription)
        assertNull(inProgress.episodeThumbnail)
        assertNull(inProgress.originalPoster)
        val nextUp = sportsLiveContinueWatchingItem(
            ContinueWatchingItem.NextUp(
                NextUpInfo(
                    contentId = "folder", contentType = "series", name = "Team A 2-1 Team B", poster = "https://img.example.invalid/p.jpg",
                    backdrop = null, logo = null, videoId = "folder:ep2", season = 1, episode = 2, episodeTitle = "Team A 3-0",
                    episodeDescription = "won", thumbnail = "https://img.example.invalid/t.jpg", lastWatched = now, sortTimestamp = now
                )
            )
        ) as ContinueWatchingItem.NextUp
        assertEquals("Team A – Team B", nextUp.info.name)
        assertNull(nextUp.info.poster)
        assertNull(nextUp.info.thumbnail)
        assertNull(nextUp.info.episodeDescription)
        // Any other title's card as it is.
        val film = ContinueWatchingItem.InProgress(progress.copy(contentId = "tt0111161", videoId = "tt0111161"))
        assertSame(film, sportsLiveContinueWatchingItem(film))
    }

    @Test
    fun `the player masks by its video when only the video is a hidden folder's (#638)`() {
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        SportsLiveExtraSources.markSpoilerSafeVideos("folder", listOf("folder:ep1"))
        assertEquals("folder:ep1", sportsLiveSpoilerMaskId("other-content", "folder:ep1"))
        assertEquals("folder", sportsLiveSpoilerMaskId("folder", "folder:ep1"))
        assertEquals("tt0111161", sportsLiveSpoilerMaskId("tt0111161", "tt0111161:1:1"))
        assertEquals("Team A – Team B", SportsLiveExtraSources.spoilerSafeStream(sportsLiveSpoilerMaskId("other-content", "folder:ep1"), scored).name)
    }

    // --- Process death and expiry ---

    @Test
    fun `seen replays survive process death and expire after their keep time`() {
        val store = MemoryStore()
        SportsLiveReplayGate.install(store)
        SportsLiveReplayGate.remember(listOf(replay, folderItem))
        now += 60 * 60_000L
        // The process dies: memory gone, the store read back at app start.
        SportsLiveExtraSources.reset()
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
        SportsLiveReplayGate.install(store)
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("folder"))
        // Restored without its card, under Show, it fails closed whenever any game could be hidden.
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, SpoilerProtection(followed = listOf(FollowedTeam("Team C")), myTeamsResults = true, nowMs = now)))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        // Past the keep time it is forgotten.
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        now = start + SportsLiveReplayGate.KEEP_MS
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    @Test
    fun `listing the same replays again writes nothing`() {
        val store = MemoryStore()
        SportsLiveReplayGate.install(store)
        SportsLiveReplayGate.remember(listOf(replay))
        val first = store.text
        store.text = "untouched"
        now += 60_000L
        SportsLiveReplayGate.remember(listOf(replay))
        assertEquals("untouched", store.text)
        store.text = first
    }

    @Test
    fun `the known list keeps the newest replays up to its cap`() {
        // Replays lists the newest first: the list's end goes when it is over the cap.
        val many = (0 until SportsLiveReplayGate.MAX_KNOWN + 5).map { replay.copy(meta = replay.meta.copy(id = "r$it")) }
        SportsLiveReplayGate.remember(many)
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("r0"))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("r${SportsLiveReplayGate.MAX_KNOWN + 4}"))
    }
}
