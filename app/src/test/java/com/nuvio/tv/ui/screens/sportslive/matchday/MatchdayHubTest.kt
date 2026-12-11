package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.confirmedLive
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.truth.LiveNowLogic
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoardInputs
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoardScores
import com.nuvio.tv.ui.screens.sportslive.SportsLiveUiState
import com.nuvio.tv.ui.screens.sportslive.settledOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M2 (#266): Live now's board rows as Matchday tiers. Rows are built through [SportsLiveBoard.build], so they carry
 * Classic's real status code.
 */
class MatchdayHubTest {

    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val pacersEvent = nba.first { it.eventId == "401909985" }
    private val lakersEvent = nba.first { it.eventId == "401909986" }

    private fun item(name: String, startMs: Long? = NOW - HOUR, isLive: Boolean = true, isChannel: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = if (isChannel) SportsLiveKind.CHANNELS else SportsLiveKind.EVENTS, isLive = isLive, isChannel = isChannel,
        startMs = startMs, sport = if (isChannel) null else "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse(name)
    )

    private fun inPlay(event: ScoreSnapshot) = event.copy(
        state = ScoreState.IN, isFinal = false, clockText = "Q3 4:12",
        home = event.home.copy(score = 80), away = event.away.copy(score = 88)
    )

    private val pacers = item("Pacers @ 76ers")
    private val unlisted = item("Virginia vs North Carolina")

    private fun inputs(
        items: List<SportsLiveItem>,
        scores: Map<String, ScoreSnapshot>,
        mode: ScoresMode? = ScoresMode.SHOW,
        protection: SpoilerProtection = SpoilerProtection(),
        tab: SportsLiveTab = SportsLiveTab.LIVE_NOW,
        filter: String? = null
    ) = SportsLiveBoardInputs(
        tab = tab, filter = filter, items = items,
        scores = SportsLiveBoardScores(scores = scores.mapValues { protection.stamp(it.value) }, mode = mode, protection = protection),
        ended = emptyMap(), excitement = emptyMap(), followed = emptyList(), clockMs = NOW, logoRevision = 0
    )

    private fun board(
        items: List<SportsLiveItem>,
        scores: Map<String, ScoreSnapshot>,
        mode: ScoresMode? = ScoresMode.SHOW,
        protection: SpoilerProtection = SpoilerProtection(),
        builtAtMs: Long = NOW
    ) = SportsLiveBoard.build(inputs(items, scores, mode, protection)).copy(builtAtMs = builtAtMs)

    private fun state(items: List<SportsLiveItem>, nowMs: Long = NOW) = SportsLiveUiState(
        isLoading = false, hasClaimedCatalogs = true, lastRefreshedMs = nowMs, nowMs = nowMs,
        selectedTab = SportsLiveTab.LIVE_NOW, visibleItems = items
    )

    /** The hub under Scores [mode] with both my-teams switches off. */
    private fun matchdayHubOf(state: SportsLiveUiState, board: SportsLiveBoard?, mode: ScoresMode?, nowMs: Long) =
        matchdayHubOf(state, board, SpoilerStamp(mode, myTeams = false, myTeamsResults = false), nowMs)

    @Test
    fun `954 - a board built before a my-teams switch went on is loading, one built under it is ready`() {
        val items = listOf(pacers)
        val scores = mapOf(pacers.streamKey to inPlay(pacersEvent))
        val now = SpoilerStamp(ScoresMode.SHOW, myTeams = true, myTeamsResults = false)
        val before = board(items, scores, protection = SpoilerProtection(nowMs = NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), before, now, NOW))
        val after = board(items, scores, protection = SpoilerProtection(nowMs = NOW, myTeams = true))
        assertTrue(matchdayHubOf(state(items), after, now, NOW) is MatchdayHub.Ready)
    }

    private fun tiers(hub: MatchdayHub) = (hub as MatchdayHub.Ready).games.associate { it.row.item.streamKey to it.tier }

    private fun hubOf(
        items: List<SportsLiveItem>,
        scores: Map<String, ScoreSnapshot>,
        mode: ScoresMode? = ScoresMode.SHOW,
        protection: SpoilerProtection = SpoilerProtection()
    ) = matchdayHubOf(state(items), board(items, scores, mode, protection), mode, NOW)

    @Test
    fun `ESPN in play is live`() {
        val hub = hubOf(listOf(pacers), mapOf(pacers.streamKey to inPlay(pacersEvent)))
        assertEquals(MatchdayTier.LIVE, tiers(hub)[pacers.streamKey])
    }

    @Test
    fun `listed live with no match is probably live`() {
        val hub = hubOf(listOf(unlisted), emptyMap())
        assertEquals(MatchdayTier.PROBABLY_LIVE, tiers(hub)[unlisted.streamKey])
    }

    @Test
    fun `a release build judges the classic list and only a matched game in play is confirmed`() {
        // MD2 (#1104): the preference is hidden in release, so a stored ESPN-first reads as classic and the truth pass never feeds the board.
        assertEquals(LiveNowLogic.CLASSIC, LiveNowLogic.effective(LiveNowLogic.ESPN_FIRST, preferenceVisible = false))
        val built = board(listOf(pacers, unlisted), mapOf(pacers.streamKey to inPlay(pacersEvent)))
        assertTrue(inputs(listOf(pacers), emptyMap()).truth.isEmpty())
        val hub = matchdayHubOf(state(listOf(pacers, unlisted)), built, ScoresMode.SHOW, NOW) as MatchdayHub.Ready
        // Option A: the one test is GameStatus.confirmedLive, and Matchday's tier follows it for every listed-live row.
        assertEquals(
            mapOf(pacers.streamKey to true, unlisted.streamKey to false),
            hub.games.associate { it.row.item.streamKey to it.row.status.confirmedLive }
        )
        assertEquals(
            mapOf(pacers.streamKey to MatchdayTier.LIVE, unlisted.streamKey to MatchdayTier.PROBABLY_LIVE),
            hub.games.associate { it.row.item.streamKey to it.tier }
        )
        assertEquals(listOf(pacers.streamKey), hub.live.map { it.row.item.streamKey })
    }

    @Test
    fun `ESPN scheduled is soon, final is ended`() {
        val soon = item("Lakers @ Suns", NOW + HOUR, isLive = false)
        val over = item("Pacers @ 76ers", NOW - 3 * HOUR)
        val scheduled = lakersEvent.copy(state = ScoreState.PRE, isFinal = false, startMs = NOW + HOUR)
        val hub = hubOf(listOf(soon, over), mapOf(soon.streamKey to scheduled, over.streamKey to pacersEvent))
        val tiers = tiers(hub)
        assertEquals(MatchdayTier.SOON, tiers[soon.streamKey])
        assertEquals(MatchdayTier.ENDED, tiers[over.streamKey])
    }

    @Test
    fun `a delayed game is never live`() {
        val delayed = inPlay(pacersEvent).copy(state = ScoreState.OFF, mayResume = true, clockText = "Delayed")
        val hub = hubOf(listOf(pacers), mapOf(pacers.streamKey to delayed))
        assertEquals(MatchdayTier.PROBABLY_LIVE, tiers(hub)[pacers.streamKey])
        assertTrue((hub as MatchdayHub.Ready).live.isEmpty())
    }

    @Test
    fun `a delay before the start is soon`() {
        // #974: the truth pass knows it was never in play, so it waits under Starting soon, as in Classic.
        val delayed = GameStatus.Postponed("Delayed", mayResume = true, wasIn = false)
        val truth = SportsLiveBoard.build(inputs(listOf(pacers), emptyMap()).copy(truth = mapOf(pacers.streamKey to delayed))).copy(builtAtMs = NOW)
        assertEquals(MatchdayTier.SOON, tiers(matchdayHubOf(state(listOf(pacers)), truth, ScoresMode.SHOW, NOW))[pacers.streamKey])
    }

    @Test
    fun `a final held back by the truth pass is probably live`() {
        // #974, the stricter choice: Classic still reads it live, but nothing confirms it in play now.
        val held = inputs(listOf(pacers), mapOf(pacers.streamKey to pacersEvent)).copy(truth = mapOf(pacers.streamKey to GameStatus.Live(null)))
        val hub = matchdayHubOf(state(listOf(pacers)), SportsLiveBoard.build(held).copy(builtAtMs = NOW), ScoresMode.SHOW, NOW) as MatchdayHub.Ready
        assertEquals(MatchdayTier.PROBABLY_LIVE, hub.games.single().tier)
        assertEquals(null, hub.games.single().row.chip)
        assertTrue(hub.live.isEmpty())
    }

    @Test
    fun `a channel showing a game in play is out`() {
        val channel = item("Pacers @ 76ers", startMs = null, isChannel = true)
        val hub = hubOf(listOf(channel), mapOf(channel.streamKey to inPlay(pacersEvent)))
        assertTrue((hub as MatchdayHub.Ready).games.isEmpty())
    }

    @Test
    fun `a protected game stays live with no score`() {
        val protection = SpoilerProtection(games = listOf(ProtectedGame(pacersEvent.eventId, null, null, null, savedAtMs = NOW - 1)), nowMs = NOW)
        val hub = hubOf(listOf(pacers), mapOf(pacers.streamKey to inPlay(pacersEvent)), protection = protection)
        val game = (hub as MatchdayHub.Ready).games.single()
        assertEquals(MatchdayTier.LIVE, game.tier)
        assertTrue((game.row.chip as? ScoreChip.Live)?.score == null)
    }

    @Test
    fun `Hide until focused keeps a live game live with the score hidden`() {
        val hub = hubOf(listOf(pacers), mapOf(pacers.streamKey to inPlay(pacersEvent)), mode = ScoresMode.HIDE_UNTIL_FOCUSED)
        val game = (hub as MatchdayHub.Ready).games.single()
        assertEquals(MatchdayTier.LIVE, game.tier)
        assertEquals(ScoreChip.Hidden, game.row.chip)
    }

    @Test
    fun `Scores off confirms nothing`() {
        // Under Off the panel feed carries no snapshot at all, so the listed game reads probably live.
        val hub = hubOf(listOf(pacers), emptyMap(), mode = ScoresMode.OFF)
        assertEquals(MatchdayTier.PROBABLY_LIVE, tiers(hub)[pacers.streamKey])
        assertTrue((hub as MatchdayHub.Ready).live.isEmpty())
    }

    @Test
    fun `a final kept in its place is ended`() {
        val first = board(listOf(pacers), mapOf(pacers.streamKey to inPlay(pacersEvent)))
        val final = SportsLiveBoard.build(inputs(listOf(pacers), mapOf(pacers.streamKey to pacersEvent)))
            .settledOn(first, setOf(pacers.streamKey), null).copy(builtAtMs = NOW)
        val row = final.rows!!.single()
        // It still sits in its old group, yet its status says final: the tier reads the status.
        assertEquals(first.rows!!.single().group, row.group)
        assertTrue(row.status is GameStatus.Final)
        val hub = matchdayHubOf(state(listOf(pacers)), final, ScoresMode.SHOW, NOW) as MatchdayHub.Ready
        assertEquals(MatchdayTier.ENDED, hub.games.single().tier)
        assertTrue(hub.live.isEmpty())
    }

    @Test
    fun `LIVE N counts confirmed games only`() {
        val items = listOf(pacers, unlisted)
        val hub = hubOf(items, mapOf(pacers.streamKey to inPlay(pacersEvent))) as MatchdayHub.Ready
        assertEquals(2, hub.games.size)
        assertEquals(listOf(pacers.streamKey), hub.live.map { it.row.item.streamKey })
    }

    @Test
    fun `loading for a board 91 seconds old`() {
        val items = listOf(pacers)
        val old = board(items, emptyMap(), builtAtMs = NOW - 91_000L)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), old, ScoresMode.SHOW, NOW))
    }

    @Test
    fun `loading for another tab, a filter, More live or no board`() {
        val items = listOf(pacers)
        val live = board(items, emptyMap())
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items).copy(selectedTab = SportsLiveTab.UPCOMING), live, ScoresMode.SHOW, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items).copy(selectedFilter = "Basketball"), live, ScoresMode.SHOW, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items).copy(moreLiveOpen = true), live, ScoresMode.SHOW, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), null, ScoresMode.SHOW, NOW))
        val filtered = SportsLiveBoard.build(inputs(items, emptyMap(), filter = "Basketball")).copy(builtAtMs = NOW)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), filtered, ScoresMode.SHOW, NOW))
        val upcoming = SportsLiveBoard.build(inputs(items, emptyMap(), tab = SportsLiveTab.UPCOMING)).copy(builtAtMs = NOW)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), upcoming, ScoresMode.SHOW, NOW))
    }

    @Test
    fun `loading while the Scores mode is unread or the board was built under another one`() {
        val items = listOf(pacers)
        val shown = board(items, mapOf(pacers.streamKey to inPlay(pacersEvent)), mode = ScoresMode.SHOW)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), shown, null, NOW))
        // The board was built under Show while the mode is now Hide: its scores could still be on it.
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), shown, ScoresMode.HIDE_UNTIL_FOCUSED, NOW))
        val unread = board(items, emptyMap(), mode = null)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), unread, null, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), unread, ScoresMode.SHOW, NOW))
    }

    @Test
    fun `no add-ons`() {
        val none = SportsLiveUiState(isLoading = false, hasClaimedCatalogs = false, lastRefreshedMs = NOW, nowMs = NOW)
        assertEquals(MatchdayHub.NoAddons, matchdayHubOf(none, null, ScoresMode.SHOW, NOW))
        // Still resolving the add-ons: loading, not the empty card.
        assertEquals(MatchdayHub.Loading, matchdayHubOf(none.copy(lastRefreshedMs = null), null, ScoresMode.SHOW, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(none.copy(isLoading = true), null, ScoresMode.SHOW, NOW))
    }

    @Test
    fun `an empty loaded list is ready, not loading`() {
        val hub = matchdayHubOf(state(emptyList()), board(emptyList(), emptyMap()), ScoresMode.SHOW, NOW)
        assertEquals(MatchdayHub.Ready(emptyList()), hub)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(emptyList()).copy(firstLoadPending = true), board(emptyList(), emptyMap()), ScoresMode.SHOW, NOW))
    }

    private fun rowWith(status: GameStatus) = board(listOf(unlisted), emptyMap()).rows!!.single().copy(status = status)

    @Test
    fun `tiers by status - Probably live, Checking and a delay that may resume are probably live, a postponement is called off`() {
        assertEquals(MatchdayTier.PROBABLY_LIVE, matchdayTierOf(rowWith(GameStatus.ProbablyLive(NOW))))
        assertEquals(MatchdayTier.PROBABLY_LIVE, matchdayTierOf(rowWith(GameStatus.Checking(NOW))))
        assertEquals(MatchdayTier.PROBABLY_LIVE, matchdayTierOf(rowWith(GameStatus.Postponed("Delayed", mayResume = true))))
        assertEquals(MatchdayTier.CALLED_OFF, matchdayTierOf(rowWith(GameStatus.Postponed("Postponed", mayResume = false))))
    }

    @Test
    fun `a postponed game that does not resume is called off in the hub`() {
        val postponed = inPlay(pacersEvent).copy(state = ScoreState.OFF, mayResume = false, clockText = "Postponed")
        val hub = hubOf(listOf(pacers), mapOf(pacers.streamKey to postponed)) as MatchdayHub.Ready
        assertEquals(listOf(MatchdayTier.CALLED_OFF), hub.games.map { it.tier })
        assertTrue(hub.live.isEmpty())
    }

    @Test
    fun `loading for a More live board while the state says it is closed`() {
        val items = listOf(pacers)
        val inputs = inputs(items, emptyMap())
        val moreLive = SportsLiveBoard.build(inputs.copy(moreLive = mapOf(pacers.streamKey to "x"))).copy(builtAtMs = NOW)
        assertTrue(moreLive.moreLive)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), moreLive, ScoresMode.SHOW, NOW))
        assertTrue(matchdayHubOf(state(items), board(items, emptyMap()), ScoresMode.SHOW, NOW) is MatchdayHub.Ready)
    }

    @Test
    fun `loading for a stale state and for a board still pending`() {
        val items = listOf(pacers)
        val fresh = board(items, emptyMap())
        val staleState = state(items, nowMs = NOW - 91_000L)
        assertEquals(MatchdayHub.Loading, matchdayHubOf(staleState, fresh, ScoresMode.SHOW, NOW))
        // A board built before the list arrived: empty while the state already lists games.
        val pending = board(emptyList(), emptyMap())
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), pending, ScoresMode.SHOW, NOW))
    }

    @Test
    fun `B6 a stale state draws the board built with every row unanswered, never a kept one (T13)`() {
        val items = listOf(pacers)
        val staleState = state(items, nowMs = NOW - 91_000L)
        // I2 (#1265): the board of the stale state, rebuilt with every row Checking, shows at once: no loading rows.
        val gated = SportsLiveBoard.build(inputs(items, emptyMap()).copy(unansweredAll = true)).copy(builtAtMs = NOW)
        val hub = matchdayHubOf(staleState, gated, ScoresMode.SHOW, NOW) as MatchdayHub.Ready
        assertTrue(hub.games.all { it.row.status is GameStatus.Checking })
        assertTrue("nothing counted live", hub.live.isEmpty())
        // A board with its marks (not gated) stays undrawn against the stale state, and a board built over 90 s ago too.
        assertEquals(MatchdayHub.Loading, matchdayHubOf(staleState, board(items, emptyMap()), ScoresMode.SHOW, NOW))
        assertEquals(MatchdayHub.Loading, matchdayHubOf(state(items), gated.copy(builtAtMs = NOW - 91_000L), ScoresMode.SHOW, NOW))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 3_600_000L
    }
}
