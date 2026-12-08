package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaBehaviorHints
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.MetaCompany
import com.nuvio.tv.domain.model.MetaLink
import com.nuvio.tv.domain.model.MetaReleaseDateCountry
import com.nuvio.tv.domain.model.MetaTrailer
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.screens.stream.streamPlaybackInfoFor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #240, #243: a replay whose result is hidden opens the upstream Detail page (a team folder's episodes, or More… >
 * Details) masked, and its episodes' Stream screen and player name their links with the score masked.
 */
class SportsLiveDetailSpoilersTest {

    @Before
    fun setUp() = SportsLiveExtraSources.reset()

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    private val scored = stream("Team A 2-1 Team B", "https://cdn.example.invalid/replay/index.m3u8")

    private val episode = Video(
        id = "folder:ep1", title = "Team A 2-1 Team B highlights", released = "2026-11-22",
        thumbnail = "https://img.example.invalid/final-score.jpg", streams = listOf(scored), season = 1, episode = 1,
        overview = "Team A won 2-1 after a late goal", seasonPoster = "https://img.example.invalid/season.jpg"
    )

    private val folder = Meta(
        id = "folder", type = ContentType.SERIES, rawType = "series", name = "Team A replays",
        poster = "https://img.example.invalid/poster.jpg", posterShape = PosterShape.LANDSCAPE,
        background = "https://img.example.invalid/celebration.jpg", logo = "https://img.example.invalid/logo.png",
        description = "Latest: Team A 2-1 Team B", releaseInfo = "Final 2-1", imdbRating = null, genres = listOf("Soccer"),
        runtime = null, director = emptyList(), cast = emptyList(), videos = listOf(episode), country = null, awards = null,
        language = null, links = emptyList(), landscapePoster = "https://img.example.invalid/landscape.jpg",
        trailerYtIds = listOf("goals"), seasonPosters = mapOf(1 to "https://img.example.invalid/s1.jpg")
    )

    @Test
    fun `a replay team folder opened with its result hidden shows no result on the Detail page`() {
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val shown = sportsLiveDetailMeta("folder", folder)
        val video = shown.videos.single()
        assertEquals("Team A – Team B highlights", video.title)
        assertNull(video.overview)
        assertNull(video.thumbnail)
        assertNull(video.seasonPoster)
        assertEquals(listOf(null), video.streams.map { it.name })
        assertEquals(video.id, episode.id)
        assertNull(shown.description)
        assertNull(shown.releaseInfo)
        assertNull(shown.poster)
        assertNull(shown.backdropUrl)
        assertNull(shown.logo)
        assertTrue(shown.trailerYtIds.isEmpty())
        assertTrue(shown.seasonPosters.isEmpty())
        assertEquals("Team A replays", shown.name)
        assertEquals(listOf("Soccer"), shown.genres)
    }

    @Test
    fun `a hidden replay's Detail page shows no status, awards, release date or running time`() {
        // F7: the hero draws an unknown status as a badge ("FT 2-1") and the date when there is no release info; a
        // running time tells extra time.
        val replay = folder.copy(
            status = "FT 2-1", awards = "Man of the match", released = "2026-11-22T20:00:00Z", runtime = "128 min",
            videos = listOf(episode.copy(runtime = 128))
        )
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val shown = sportsLiveDetailMeta("folder", replay)
        assertNull(shown.status)
        assertNull(shown.awards)
        assertNull(shown.released)
        assertNull(shown.runtime)
        assertNull(shown.videos.single().runtime)
        // An episode's own date only orders the list; it stays.
        assertEquals(episode.released, shown.videos.single().released)
    }

    @Test
    fun `a hidden replay's Detail page keeps only what identifies and plays it, every other field dropped`() {
        // F7-1: an allow-list, not a deny-list: any field the addon fills (now or in a later upstream) may carry the result.
        val full = folder.copy(
            ageRating = "FT 2-1", director = listOf("Winner: Team A"), writer = listOf("Team A won"), cast = listOf("MVP Player"),
            imdbRating = 9.9f, country = "Won 2-1", language = "en", imdbId = "tt0000001", slug = "team-a-replays",
            behaviorHints = MetaBehaviorHints(defaultVideoId = "folder:ep1"),
            videos = listOf(episode.copy(rating = 9.5, runtime = 128, available = true)),
            // S9: every list and link the hero or its rows could draw, so the test fails if the mask goes back to copy().
            castMembers = listOf(MetaCastMember(name = "MVP Player")), productionCompanies = listOf(MetaCompany(name = "Final 2-1")),
            networks = listOf(MetaCompany(name = "Highlights")), links = listOf(MetaLink("Recap 2-1", "recap", "https://example.invalid/r")),
            trailers = listOf(MetaTrailer(name = "Goals 2-1")), releaseDates = listOf(MetaReleaseDateCountry("GB")),
            rawPosterUrl = "https://img.example.invalid/raw.jpg", landscapePoster = "https://img.example.invalid/l.jpg"
        )
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val expected = Meta(
            id = "folder", type = ContentType.SERIES, rawType = "series", name = "Team A replays", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = listOf("Soccer"), runtime = null, director = emptyList(), cast = emptyList(),
            videos = listOf(
                Video(
                    id = "folder:ep1", title = "Team A – Team B highlights", released = "2026-11-22", thumbnail = null,
                    streams = listOf(spoilerSafeReplayStream(scored)), season = 1, episode = 1, overview = null, available = true
                )
            ),
            country = null, awards = null, language = null, links = emptyList(), imdbId = "tt0000001", slug = "team-a-replays",
            behaviorHints = MetaBehaviorHints(defaultVideoId = "folder:ep1")
        )
        assertEquals(expected, sportsLiveDetailMeta("folder", full))
    }

    @Test
    fun `a single replay opened from More Details with its result hidden has its title masked`() {
        val replay = folder.copy(id = "replay", type = ContentType.MOVIE, rawType = "movie", name = "Team A 2-1 Team B", videos = emptyList())
        SportsLiveExtraSources.markSpoilerSafe("replay", true)
        assertEquals("Team A – Team B", sportsLiveDetailMeta("replay", replay).name)
    }

    @Test
    fun `a replay opened on its Detail page plays as Sports and Live, never into Continue Watching`() {
        // F3: as every other sports play path, so the player keeps no upstream watch progress (the addon's raw card on
        // Home) and a replay's player gets the Hold OK sheet (#254), whether its result is hidden or shown.
        listOf(true, false).forEach { hidden ->
            SportsLiveExtraSources.reset()
            sportsLiveOpenDetail(folderCard, hidden) {}
            assertTrue(SportsLiveExtraSources.isSportsPlayback("folder"))
            assertFalse(sportsLiveKeepsWatchProgress("folder"))
        }
        // An addon's own meta id is the one the Detail page plays under.
        sportsLiveDetailMeta("folder", folder.copy(id = "canonical:folder"))
        assertTrue(SportsLiveExtraSources.isSportsPlayback("canonical:folder"))
    }

    @Test
    fun `a replay whose addon names it by another id plays under that id masked too`() {
        // F8: the Detail page plays under meta.id, which an addon may give differently from the catalog's id.
        SportsLiveExtraSources.markSpoilerSafe("catalog:1", true)
        sportsLiveDetailMeta("catalog:1", folder.copy(id = "canonical:1"))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("canonical:1"))
    }

    @Test
    fun `the player reading the folder again from another addon keeps its episodes masked`() {
        // F8-1: a second read with fewer (or no) videos adds to the folder's spoiler-safe videos, never replaces them.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        sportsLiveDetailMeta("folder", folder)
        sportsLiveDetailMeta("folder", folder.copy(videos = emptyList()))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe(episode.id))
    }

    @Test
    fun `the player reading a folder under the addon's own id adds its new episodes to the folder`() {
        // F8-1: "canonical:1" is a video of the folder "catalog:1", so its later reads add to that folder.
        SportsLiveExtraSources.markSpoilerSafe("catalog:1", true)
        sportsLiveDetailMeta("catalog:1", folder.copy(id = "canonical:1"))
        val second = episode.copy(id = "folder:ep2")
        sportsLiveDetailMeta("canonical:1", folder.copy(id = "canonical:1", videos = listOf(episode, second)))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe(second.id))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe(episode.id))
    }

    @Test
    fun `blank video ids are never registered`() {
        // S9: as the KDoc says.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        SportsLiveExtraSources.markSpoilerSafeVideos("folder", listOf("", "   ", "ep1"))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(""))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("   "))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("ep1"))
    }

    @Test
    fun `a blank meta id is never registered`() {
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        SportsLiveExtraSources.markSportsPlayback("folder")
        sportsLiveDetailMeta("folder", folder.copy(id = ""))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(""))
        assertFalse(SportsLiveExtraSources.isSportsPlayback(""))
    }

    @Test
    fun `any other title, or a replay whose result shows, opens its Detail page as the addon gives it`() {
        assertSame(folder, sportsLiveDetailMeta("folder", folder))
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        SportsLiveExtraSources.markSpoilerSafe("folder", false)
        assertSame(folder, sportsLiveDetailMeta("folder", folder))
    }

    @Test
    fun `an episode of a hidden folder lists, heads and plays its links with the score masked`() {
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        sportsLiveDetailMeta("folder", folder)

        // Its Stream screen: the list (not a Sports & Live playback: opened from the Detail page), the header's meta.
        assertEquals(listOf(null), sportsLiveStreamScreenOrder(episode.id, listOf(scored)).map { it.name })
        assertNull(sportsLiveStreamScreenMeta(episode.id, folder).poster)
        // The link it hands the player.
        val info = streamPlaybackInfoFor(
            stream = scored, title = "Team A replays", year = null, contentId = "folder", contentType = "series",
            contentName = "Team A replays", poster = null, backdrop = null, logo = null, videoId = episode.id, season = 1,
            episode = 1, episodeTitle = null, profileId = 1, contentLanguage = null
        )
        assertEquals("", sportsLiveSpoilerSafePlayback(info).streamName)
    }

    @Test
    fun `the player and the Stream screen read a hidden folder's videos and episode links masked`() {
        // F2: the player fetches the meta again (description, Episodes panel, Next episode card) through
        // sportsLiveDetailMeta under its content id; the Stream screen hands the player its next videos.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val inPlayer = sportsLiveDetailMeta("folder", folder)
        assertNull(inPlayer.description)
        assertNull(inPlayer.videos.single().overview)
        val nextVideos = sportsLiveStreamScreenMeta(episode.id, folder).videos
        assertEquals(listOf("Team A – Team B highlights"), nextVideos.map { it.title })
        assertNull(nextVideos.single().thumbnail)
        // The Episodes panel's links for another episode, read under the player's content id (the folder).
        assertEquals(listOf(null), SportsLiveExtraSources.spoilerSafeStreams("folder", listOf(scored)).map { it.name })
    }

    @Test
    fun `the next episode's link and a redirect's target are named masked in a hidden folder's player`() {
        // F2-1, F2-2: one link the player shows (the countdown's "via …", the Source toast, a redirect's target).
        assertSame(scored, SportsLiveExtraSources.spoilerSafeStream("folder", scored))
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val shown = SportsLiveExtraSources.spoilerSafeStream("folder", scored)
        assertNull(shown.name)
        assertEquals(scored.url, shown.url)
    }

    @Test
    fun `a hidden replay looks up no trailer, TMDB text, More like this or comments, under either id`() {
        // F7, F2-3: the Detail page's and the player's look-ups by title or id are skipped while its result is hidden.
        assertFalse(sportsLiveHidesExtras("catalog:1", "canonical:1"))
        SportsLiveExtraSources.markSpoilerSafe("catalog:1", true)
        assertTrue(sportsLiveHidesExtras("catalog:1", "canonical:1"))
        assertTrue(sportsLiveHidesExtras("catalog:1"))
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.markSpoilerSafe("catalog:1", true)
        sportsLiveDetailMeta("catalog:1", folder.copy(id = "canonical:1"))
        // The player knows the content by the addon's id only.
        assertTrue(sportsLiveHidesExtras("canonical:1"))
    }

    @Test
    fun `a sports replay's player offers no post-play recommendations`() {
        // S3: hidden or not, a sports replay (and a spoiler-safe one opened from its Detail page) gets none.
        assertFalse(sportsLiveSkipsPostPlayRecommendations("movie-id"))
        sportsLiveOpenDetail(folderCard, hidden = false) {}
        assertTrue(sportsLiveSkipsPostPlayRecommendations("folder"))
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.markSpoilerSafe("replay", true)
        assertTrue(sportsLiveSkipsPostPlayRecommendations("replay"))
    }

    @Test
    fun `a hidden folder's episode gets no post-play recommendation whatever its content id (#364)`() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        SportsLiveExtraSources.markSpoilerSafeVideos("folder", listOf("ep1"))
        assertFalse(sportsLiveSkipsPostPlayRecommendations("other"))
        assertTrue(sportsLiveSkipsPostPlayRecommendations("other", "ep1"))
    }

    @Test
    fun `a hidden folder opened straight on its Stream screen masks its next episode too`() {
        // S4: no Detail page ran; the Stream screen's meta read registers the folder's videos, and the link handed to
        // the player is masked by its content (the folder) when its video is not known yet.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        val next = episode.copy(id = "folder:ep2")
        sportsLiveStreamScreenMeta("folder", folder.copy(videos = listOf(episode, next)))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe(next.id))
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        // The Stream screen of an episode not seen yet: its meta is the folder's (meta.id), so it masks and registers.
        assertNull(sportsLiveStreamScreenMeta(next.id, folder).poster)
        val info = streamPlaybackInfoFor(
            stream = scored, title = "Team A replays", year = null, contentId = "folder", contentType = "series",
            contentName = "Team A replays", poster = null, backdrop = null, logo = null, videoId = "folder:ep9", season = 1,
            episode = 9, episodeTitle = null, profileId = 1, contentLanguage = null
        )
        assertEquals("", sportsLiveSpoilerSafePlayback(info).streamName)
    }

    @Test
    fun `Stream info shows a hidden replay's file name with only its allowed parts`() {
        // S7: the file name stays as is for playback (type, episode matching); only the shown text is masked.
        assertEquals("Arsenal.2-1.Chelsea.1080p.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Arsenal.2-1.Chelsea.1080p.mkv"))
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        // Read as words (R4-F2): dots, underscores and URL encoding are word breaks; only the allowed parts stay (#683 item 4).
        assertEquals("1080p.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Arsenal.2-1.Chelsea.1080p.mkv"))
        assertEquals("1080p.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Arsenal_2-1_Chelsea_1080p.mkv"))
        assertEquals("1080p English.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Arsenal%201-1%20Chelsea%20AET%201080p%20English.mkv"))
        assertEquals("HDR10+ 2160p H 265.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Match.Day.HDR10+.2160p.H.265.mkv"))
        // No allowed part left: the extension alone.
        assertEquals("mp4", SportsLiveExtraSources.spoilerSafeText("folder", "Lakers%20102-99%20Celtics.mp4"))
        assertEquals("mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Bad%ZZname.mkv"))
        // Follow-up e: digits alone are no extension, so a score at the end never stays as one.
        assertEquals("", SportsLiveExtraSources.spoilerSafeText("folder", "Lakers.vs.Celtics.110.99"))
        // A score after the last dot is no extension either: only known containers are (review BLOCK, "3x1").
        assertEquals("", SportsLiveExtraSources.spoilerSafeText("folder", "Spain.v.Italy.3x1"))
        assertEquals("", SportsLiveExtraSources.spoilerSafeText("folder", "Arsenal.v.Chelsea.2-0"))
        assertEquals("", SportsLiveExtraSources.spoilerSafeText("folder", "Brazil.v.Chile.1x0"))
        assertEquals("", SportsLiveExtraSources.spoilerSafeText("folder", "Team.A.v.Team.B.W3L2"))
        assertEquals("mkv", SportsLiveExtraSources.spoilerSafeText("folder", "Spain.v.Italy.3x1.mkv"))
        assertEquals("1080p.m3u8", SportsLiveExtraSources.spoilerSafeText("folder", "Spain.v.Italy.1080p.m3u8"))
        // Only allowed parts already: the file name as it is.
        assertEquals("1080p.HEVC.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "1080p.HEVC.mkv"))
        // #471: a literal % elsewhere does not stop the valid escapes from decoding.
        assertEquals("Highlights.mkv", SportsLiveExtraSources.spoilerSafeText("folder", "50%_Highlights%2010-2%20TeamB.mkv"))
    }

    @Test
    fun `the Stream screen of an episode not registered yet lists and heads it masked by its content`() {
        // H-F1: the list before (or without) the meta read, and an addon whose meta id is not the folder's.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        assertEquals(listOf(null), sportsLiveStreamScreenOrder("folder:ep9", listOf(scored), contentId = "folder").map { it.name })
        assertNull(sportsLiveStreamScreenMeta("folder:ep9", folder.copy(id = "canonical:folder"), contentId = "folder").poster)
        // The video the Stream screen opened on is registered with the folder by that read.
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("folder:ep9"))
        // Another title's list stays as it is.
        assertEquals(listOf(scored), sportsLiveStreamScreenOrder("movie:1", listOf(scored), contentId = "movie"))
    }

    @Test
    fun `a hidden folder's default video is masked like its listed ones`() {
        // H-F1: Play on the Detail page opens behaviorHints.defaultVideoId, which may not be in its videos.
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        sportsLiveDetailMeta("folder", folder.copy(behaviorHints = MetaBehaviorHints(defaultVideoId = "folder:latest")))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("folder:latest"))
    }

    @Test
    fun `a hidden replay's Detail page offers no Add to Library, other titles keep it`() {
        // S6 (#426): reopened from the Library it would skip the mask; one already saved keeps its button to remove it.
        assertTrue(sportsLiveOffersLibrary("movie-id", isInLibrary = false))
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        assertFalse(sportsLiveOffersLibrary("folder", isInLibrary = false))
        assertTrue(sportsLiveOffersLibrary("folder", isInLibrary = true))
        assertTrue(sportsLiveOffersLibrary("movie-id", isInLibrary = false))
    }

    @Test
    fun `an episode of a replay folder opened from its Detail page shows a source's notice as a notice`() {
        // #477: the folder is Sports & Live playback; its episodes are known by the Stream screen's content id.
        val tip = stream("Tip: Use an external player", "https://addon.example.invalid/configure")
        sportsLiveOpenDetail(folderCard, hidden = true) {}
        assertTrue(sportsLiveSourceNotice("folder:ep1", tip, parentId = "folder"))
        assertFalse(sportsLiveSourceNotice("folder:ep1", scored, parentId = "folder"))
        assertFalse(sportsLiveSourceNotice("movie:1", tip, parentId = "movie"))
    }

    @Test
    fun `the folder opened again with its result shown lists its episodes as they are`() {
        SportsLiveExtraSources.markSpoilerSafe("folder", true)
        sportsLiveDetailMeta("folder", folder)
        SportsLiveExtraSources.markSpoilerSafe("folder", false)
        assertEquals(listOf(scored), sportsLiveStreamScreenOrder(episode.id, listOf(scored)))
    }

    @Test
    fun `Details from the section marks the item as its card hides the result, then opens it`() {
        val replay = AlertFixtures.item(name = "Team A vs Team B", id = "replay").copy(kind = SportsLiveKind.REPLAY)
        val opened = mutableListOf<String>()
        sportsLiveOpenDetail(replay, hidden = true) { opened += it.id }
        assertEquals(listOf("replay"), opened)
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("replay"))
        // Shown (or a game's card): as the addon gives it.
        sportsLiveOpenDetail(replay, hidden = false) { opened += it.id }
        assertEquals(false, SportsLiveExtraSources.isSpoilerSafe("replay"))
    }

    // F5: the Game page's Watch replay and More… > Details.
    private val replayCard = AlertFixtures.item(name = "Team A vs Team B", id = "replay").copy(kind = SportsLiveKind.REPLAY)
    private val folderCard = replayCard.copy(meta = replayCard.meta.copy(id = "folder", type = ContentType.SERIES, rawType = "series"), teams = null)
    private val gameCard = AlertFixtures.item(name = "Team A vs Team B", id = "game")

    @Test
    fun `a Game page opens a replay folder masked while any game in it could be hidden, even with its own result shown`() {
        val shown = SportsLiveGameUiState(mode = ScoresMode.HIDE_UNTIL_FOCUSED, revealed = true, replay = folderCard, replayFoldersHidden = true)
        assertTrue(shown.showsScore)
        assertTrue(shown.hidesDetailOf(folderCard))
        assertFalse(shown.copy(mode = ScoresMode.SHOW, replayFoldersHidden = false).hidesDetailOf(folderCard))
        // Not read yet: masked.
        assertTrue(SportsLiveGameUiState(replay = folderCard).hidesDetailOf(folderCard))
    }

    @Test
    fun `a Game page opens a single replay masked while it hides the result, a game's card as the addon gives it`() {
        val hidden = SportsLiveGameUiState(mode = ScoresMode.HIDE_UNTIL_FOCUSED, replay = replayCard, card = gameCard, replayFoldersHidden = false)
        assertTrue(hidden.hidesDetailOf(replayCard))
        assertFalse(hidden.hidesDetailOf(gameCard))
        assertFalse(hidden.copy(revealed = true).hidesDetailOf(replayCard))
    }

    @Test
    fun `an episode list masks each listed episode by its own id, not by the video playing (#1024)`() {
        // A team folder opened unmasked whose other episode is a hidden replay of another folder (#638): its title is
        // score-masked in the list, the playing episode and the folder stay as the addon gives them.
        SportsLiveExtraSources.markSpoilerSafe("game", true)
        SportsLiveExtraSources.markSpoilerSafeVideos("game", listOf("folder:ep2"))
        val plain = episode.copy(id = "folder:ep1", title = "Team A v Team C preview", streams = emptyList())
        val hidden = episode.copy(id = "folder:ep2")
        listOf(false, true).forEach { inPlayer ->
            val shown = sportsLiveDetailMeta("folder", folder.copy(videos = listOf(plain, hidden)), inPlayer = inPlayer)
            assertEquals("Team A v Team C preview", shown.videos[0].title)
            assertEquals("Team A – Team B highlights", shown.videos[1].title)
            assertEquals(listOf(null), shown.videos[1].streams.map { it.name })
            assertNull(shown.videos[1].overview)
            assertEquals(folder.description, shown.description)
        }
    }

    private fun stream(name: String, url: String) = Stream(
        name = name, title = null, description = null, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = null, addonName = "Sports", addonLogo = null
    )
}
