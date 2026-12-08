package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.identify.GameIdentity
import com.nuvio.tv.core.sportslive.identify.SportsLiveTeamIdentity
import com.nuvio.tv.core.sportslive.identify.TeamIdentityBook
import com.nuvio.tv.core.sportslive.scores.DirectoryTeam
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.core.sportslive.scores.TeamDirectoryStore
import com.nuvio.tv.core.sportslive.scores.TeamDirectorySync
import com.nuvio.tv.core.sportslive.scores.TeamLogoBook
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.playerTrackedCard
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** #769: two names that also answer to two teams of another sport tell no sport: no league, no crest, until a board does. */
class MultiSportClubsTest {

    // ESPN's EuroLeague list on 2026-12-07 (names only, no logo).
    private val euroLeague = listOf(
        "AX Armani Exchange Milan", "Anadolu Efes Istanbul", "Baskonia Vitoria-Gasteiz", "Besiktas Istanbul",
        "Crvena Zvezda Mts Belgrade", "Dubai", "FC Barcelona", "FC Bayern Munich", "Fenerbahce Ulker Istanbul",
        "Hapoel Tel-Aviv", "LDLC Asvel Villeurbanne", "Maccabi Tel Aviv", "Olympiacos Piraeus", "Panathinaikos Athens",
        "Paris Basketball", "Partizan Belgrade", "Real Madrid", "VIRTUS BOL", "Valencia BC", "Zalgiris Kaunas"
    )

    private val esp1 = EspnLeague("soccer", "esp.1")
    private val mls = EspnLeague("soccer", "usa.1")
    private val ucl = EspnLeague("soccer", "uefa.champions")
    private val uel = EspnLeague("soccer", "uefa.europa")

    private fun logo(id: String) = "https://a.espncdn.com/i/teamlogos/x/500/$id.png"
    private fun club(name: String, short: String = name) = DirectoryTeam(name, name, short, null, name, name, logo("1"))
    private fun city(location: String, nickname: String) =
        DirectoryTeam(nickname, "$location $nickname", nickname, nickname.take(4).uppercase(), location, nickname, logo("2"))

    private val laLiga = listOf("Real Madrid", "Barcelona", "Valencia", "Alavés").map { club(it) }
    private val europe = listOf(
        "Real Madrid", "Barcelona", "Bayern Munich", "Olympiacos", "Panathinaikos", "Fenerbahce", "Partizan", "Crvena zvezda",
        "Valencia", "AS Monaco"
    ).map { club(it) }
    private val mlsClubs = listOf(club("Chicago Fire FC", "Chicago"), club("Minnesota United FC", "Minnesota"), club("Toronto FC", "Toronto"),
        club("Charlotte FC", "Charlotte"))
    private val nhl = listOf(city("Chicago", "Blackhawks"), city("Minnesota", "Wild"), city("Toronto", "Maple Leafs"))
    private val nba = listOf(city("Toronto", "Raptors"), city("Charlotte", "Hornets"))

    private fun directory(clubs: List<String>? = euroLeague) = TeamDirectory().apply {
        for (league in SportsLiveSportInference.leagues) {
            val teams = when (league) {
                esp1 -> laLiga
                mls -> mlsClubs
                EspnLeagueMap.NHL -> nhl
                EspnLeagueMap.NBA -> nba
                else -> listOf(club("Placeholder ${league.league}"))
            }
            put(league, teams, 0L)
        }
        if (clubs != null) putOtherSportClubs(clubs, 0L)
    }

    private fun card(name: String, sport: String? = null, genres: List<String> = emptyList()) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun inferred(name: String, dir: TeamDirectory) = SportsLiveSportInference.infer(card(name), dir).sport

    @After
    fun tearDown() = TeamDirectory.shared.putOtherSportClubs(emptyList(), 0L)

    // --- Inference ---------------------------------------------------------------------------------------------------------

    @Test
    fun `two clubs the EuroLeague also has take no league`() {
        val dir = directory()
        for (name in listOf("Real Madrid vs Barcelona", "Barcelona vs Valencia", "FC Barcelona vs Real Madrid CF", "Valencia CF vs Real Madrid")) {
            assertNull(name, SportsLiveSportInference.leagueOf(card(name), dir))
            assertNull(name, inferred(name, dir))
            // Still placed under soccer by My sports, so no game disappears.
            assertEquals(name, listOf(esp1), SportsLiveMySportsScope.directoryLeaguesOf(card(name), dir))
        }
    }

    @Test
    fun `nor the one league whose list holds both, nor the sport of several`() {
        val one = TeamDirectory().apply { put(esp1, laLiga, 0L) }
        assertEquals("La Liga", inferred("Real Madrid vs Barcelona", one))
        one.putOtherSportClubs(euroLeague, 0L)
        assertNull(inferred("Real Madrid vs Barcelona", one))

        val several = TeamDirectory().apply { put(ucl, europe, 0L); put(uel, europe, 0L) }
        val pairs = listOf(
            "Bayern vs Real Madrid", "Bayern München vs Barcelona", "Olympiacos vs Panathinaikos", "Fenerbahçe vs Partizan",
            "Crvena zvezda vs Partizan", "Valencia vs Olympiacos"
        )
        for (name in pairs) assertEquals(name, "Soccer", inferred(name, several))
        several.putOtherSportClubs(euroLeague, 0L)
        for (name in pairs) assertNull(name, inferred(name, several))
        // Monaco is not in ESPN's list today: unchanged.
        assertEquals("Soccer", inferred("Monaco vs Real Madrid", several))
    }

    @Test
    fun `one club of the two, or no club list, changes nothing`() {
        assertEquals("La Liga", inferred("Real Madrid vs Alavés", directory()))
        assertEquals("La Liga", inferred("Real Madrid vs Barcelona", directory(clubs = null)))
        assertEquals("La Liga", inferred("Real Madrid vs Barcelona", directory(clubs = emptyList())))
    }

    @Test
    fun `a stated sport wins`() {
        val dir = directory()
        assertEquals("La Liga", SportsLiveSportInference.infer(card("Real Madrid vs Barcelona", sport = "Soccer"), dir).sport)
        assertEquals("Basketball", SportsLiveSportInference.infer(card("Real Madrid vs Barcelona", sport = "Basketball"), dir).sport)
        assertEquals("NHL", SportsLiveSportInference.infer(card("Blackhawks vs Wild"), dir).sport)
    }

    @Test
    fun `two bare cities of one NBA, NFL, NHL or MLB league are not MLS`() {
        val dir = directory(clubs = null)
        assertNull(inferred("Chicago vs Minnesota", dir))
        // A club's own name is no bare city, and one city of the two is not enough.
        assertEquals("MLS", inferred("Chicago Fire vs Minnesota United", directory(clubs = null).apply {
            put(mls, listOf(club("Chicago Fire"), club("Minnesota United")), 1L)
        }))
        assertEquals("MLS", inferred("Toronto FC vs Charlotte FC", dir))
        assertEquals("MLS", inferred("Minnesota vs Charlotte", dir))
    }

    // --- The team lookup ---------------------------------------------------------------------------------------------------

    private fun book(sport: String, league: String) =
        TeamIdentityBook().apply { put("Real Madrid", "Barcelona", GameIdentity(sport, league, "a.png" to "b.png")) }

    @Test
    fun `the team lookup's sport and crests are refused for such a pair`() {
        val dir = directory()
        val item = card("Real Madrid vs Barcelona")
        for (answer in listOf(book("soccer", "Spanish La Liga"), book("basketball", "EuroLeague Basketball"))) {
            assertSame(item, SportsLiveTeamIdentity.identified(item, answer, dir))
            assertNull(SportsLiveTeamIdentity.logosOf(item, "Real Madrid", "Barcelona", answer, dir))
        }
        // Without the club list, or with a stated sport, as before.
        val soccer = book("soccer", "Spanish La Liga")
        assertEquals("Soccer", SportsLiveTeamIdentity.identified(item, soccer, directory(clubs = null)).sport)
        assertNotNull(SportsLiveTeamIdentity.logosOf(item, "Real Madrid", "Barcelona", soccer, directory(clubs = null)))
        assertNotNull(SportsLiveTeamIdentity.logosOf(item.copy(sport = "Soccer"), "Real Madrid", "Barcelona", soccer, dir))
        // A basketball answer no soccer list speaks against stands.
        val dubai = TeamIdentityBook().apply { put("Maccabi Tel Aviv", "Dubai", GameIdentity("basketball", "EuroLeague Basketball", null to null)) }
        assertEquals("Basketball", SportsLiveTeamIdentity.identified(card("Maccabi Tel Aviv vs Dubai"), dubai, dir).sport)
    }

    // --- The club list -----------------------------------------------------------------------------------------------------

    @Test
    fun `the club list never resolves a team, holds a pair or gives a code`() {
        val dir = TeamDirectory().apply { putOtherSportClubs(euroLeague, 0L) }
        val item = card("Real Madrid vs Barcelona", sport = "EuroLeague")
        assertTrue(dir.loadedLeagues().isEmpty())
        assertNull(dir.fetchedAt(EspnLeagueMap.EUROLEAGUE))
        assertNull(dir.resolve(EspnLeagueMap.EUROLEAGUE, "Real Madrid"))
        assertNull(dir.teamId(EspnLeagueMap.EUROLEAGUE, "Real Madrid"))
        assertTrue(dir.leaguesHolding("Real Madrid", "Barcelona").isEmpty())
        assertNull(dir.abbreviationOf(item, "Real Madrid"))
        assertNull(dir.abbreviationAnywhere("Real Madrid"))
        assertFalse(dir.isLocation("Dubai"))
        assertNull(dir.forCard(item, "Real Madrid", "Barcelona"))
        assertNull(dir.standInEvent(item))
        assertFalse(dir.foreignTo(listOf(EspnLeagueMap.EUROLEAGUE), SportsLiveTeams.parse("Example A vs Example B")!!))
    }

    @Test
    fun `its arrival infers a kept card again, and moves the revision`() {
        val dir = directory(clubs = null)
        val clasico = SportsLiveInferredSport.infer(card("Real Madrid vs Barcelona"), dir, TeamIdentityBook())
        val lookedUp = SportsLiveInferredSport.infer(card("Partizan vs Olympiacos"), dir, TeamIdentityBook().apply {
            put("Partizan", "Olympiacos", GameIdentity("soccer", "Example Cup", null to null))
        })
        assertEquals("La Liga", clasico.item.sport)
        assertEquals("Soccer", lookedUp.item.sport)
        val before = dir.revision.value
        dir.putOtherSportClubs(euroLeague, 1L)
        assertTrue(dir.revision.value > before)
        assertFalse(clasico.holds())
        assertFalse(lookedUp.holds())
        assertNull(SportsLiveInferredSport.infer(card("Real Madrid vs Barcelona"), dir, TeamIdentityBook()).item.sport)
    }

    @Test
    fun `it is asked for once a week, kept on disk, and is no league's file`() = runTest {
        val files = Files.createTempDirectory("clubs").toFile()
        try {
            var now = 0L
            val asked = mutableListOf<EspnLeague>()
            fun sync(dir: TeamDirectory) =
                TeamDirectorySync(dir, { null }, TeamDirectoryStore(files), { now }, { asked += it; euroLeague })
            val first = sync(TeamDirectory())
            first.refresh(emptyList())
            first.refresh(emptyList())
            assertEquals(listOf(EspnLeagueMap.EUROLEAGUE), asked)
            // A restart reads it from disk.
            val dir = TeamDirectory()
            sync(dir).load()
            assertEquals(0L, dir.otherSportClubsAt())
            assertTrue(dir.loadedLeagues().isEmpty())
            now = TeamDirectory.REFRESH_MS
            first.refresh(emptyList())
            assertEquals(2, asked.size)
        } finally {
            files.deleteRecursively()
        }
    }

    @Test
    fun `its names are read without logos, and a failed read is retried after an hour`() = runTest {
        val body = """{"sports":[{"leagues":[{"teams":[{"team":{"id":"1","displayName":"Valencia BC"}},{"team":{"id":"2","displayName":"Dubai","isActive":false}}]}]}]}"""
        assertEquals(listOf("Valencia BC"), TeamDirectory.parseNames(body, EspnFixtures.moshi))
        assertNull(TeamDirectory.parseNames("<html>", EspnFixtures.moshi))
        var now = 0L
        var asked = 0
        val sync = TeamDirectorySync(TeamDirectory(), { null }, null, { now }, { asked++; null })
        sync.refresh(emptyList())
        now = TeamDirectorySync.RETRY_MS - 1
        sync.refresh(emptyList())
        assertEquals(1, asked)
        now = TeamDirectorySync.RETRY_MS
        sync.refresh(emptyList())
        assertEquals(2, asked)
    }

    // --- Every surface -----------------------------------------------------------------------------------------------------

    /** Two made-up clubs two soccer lists of the shared directory hold, so no other test's card is touched. */
    @Test
    fun `no surface names such a card's sport or draws its crests`() {
        for (slug in listOf("test.769a", "test.769b")) {
            TeamDirectory.shared.put(EspnLeague("soccer", slug), listOf(club("Examplegrad Sparks"), club("Samplova Comets")), 0L)
        }
        val item = card("Examplegrad Sparks vs Samplova Comets")
        val surfaces: Map<String, (SportsLiveItem) -> SportsLiveItem> = mapOf(
            "Live now" to { SportsLiveInferredSport.infer(it).item },
            "Home" to SportsLiveHomeLiveNow.infer,
            "Player" to { playerTrackedCard(it) },
            "Unidentified" to SportsLiveUnidentified::placed
        )
        for ((surface, infer) in surfaces) assertEquals(surface, "Soccer", infer(item).sport)
        assertFalse(SportsLiveUnidentified.isUntagged(item))

        TeamDirectory.shared.putOtherSportClubs(listOf("Examplegrad Sparks BC", "Samplova Comets"), 0L)
        for ((surface, infer) in surfaces) {
            assertNull(surface, infer(item).sport)
            val art = GameArt.of(infer(item), null, TeamLogoBook(active = true, directory = TeamDirectory.shared))!!
            assertFalse(surface, art.hasLogos)
        }
        assertTrue(SportsLiveUnidentified.isUntagged(item))
    }

    // --- Followed teams ----------------------------------------------------------------------------------------------------

    @Test
    fun `a decorated catch-all sport is unknown to a follow, and alerts read the listing as before`() {
        val item = card("Real Madrid vs Barcelona", sport = "\uD83C\uDFC5 Other Sports", genres = listOf("\uD83C\uDFC5 Other Sports"))
        val followed = listOf(FollowedTeam("Real Madrid", "Soccer"))
        assertTrue(SportsLiveItemBucketer.markFollowed(listOf(item), followed).single().followed)
        assertTrue(SportsLiveTeams.followsSideOfAnySource(followed[0], "Real Madrid", item))
        val espn = FollowedTeam("Real Madrid", "Soccer", espnId = "86", league = "soccer/esp.1")
        assertTrue(SportsLiveTeams.followsAnySource(espn, item))
        // A copy of it under a merged card.
        val merged = card("Real Madrid vs Barcelona", sport = "Handball", genres = listOf("Handball")).copy(alternates = listOf(item))
        assertTrue(SportsLiveTeams.followsAnySource(followed[0], merged))
        // Another real sport still is one, decorated or not.
        val hoops = card("Real Madrid vs Barcelona", sport = "\uD83C\uDFC0 Basketball", genres = listOf("\uD83C\uDFC0 Basketball"))
        assertFalse(SportsLiveItemBucketer.markFollowed(listOf(hoops), followed).single().followed)
        assertFalse(SportsLiveItemBucketer.markFollowed(listOf(item), followed, asListed = true).single().followed)
    }
}
