package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M3 (#322 #330): which game takes the Matchday stage, which shelf each other game sits on, and that neither moves. */
class MatchdayLayoutTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val live = GameStatus.Live(event)
    private val probably = GameStatus.ProbablyLive(NOW)
    private val soon = GameStatus.StartingSoon(NOW + HOUR, 1 to 0)
    private val over = GameStatus.Final(event)

    private fun item(name: String, isChannel: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = if (isChannel) SportsLiveKind.CHANNELS else SportsLiveKind.EVENTS, isLive = true, isChannel = isChannel,
        startMs = NOW - HOUR, sport = "Basketball", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun game(item: SportsLiveItem, status: GameStatus): MatchdayGame {
        val row = ScoreboardRow(
            item = item, group = ScoreboardGroup.LIVE, chip = null, art = null,
            firstFollowed = false, secondFollowed = false, probablyEnded = false, status = status
        )
        return MatchdayGame(row, matchdayTierOf(row))
    }

    private fun games(vararg games: Pair<String, GameStatus>) =
        games.map { (name, status) -> game(item(name), status) }.filter { it.tier != MatchdayTier.OUT }

    private fun stamp(mode: ScoresMode) = SpoilerStamp(mode, myTeams = false, myTeamsResults = false)

    private fun layout(vararg games: Pair<String, GameStatus>, on: MatchdayLayout? = null, epoch: Int = 0, mode: ScoresMode = ScoresMode.SHOW) =
        matchdayLayoutOf(on, games(*games), epoch, stamp(mode))

    private val MatchdayLayout.stageName get() = stage?.row?.item?.id
    private val MatchdayLayout.names get() = shelves.map { shelf -> shelf.tier to shelf.games.map { it.row.item.id } }

    @Test
    fun `the stage takes only a confirmed game`() {
        val shown = layout("P" to probably, "L0" to GameStatus.Live(null), "S" to soon, "A" to live, "B" to live)
        assertEquals("A", shown.stageName)
    }

    @Test
    fun `no confirmed game, no stage`() {
        val shown = layout("P" to probably, "S" to soon)
        assertNull(shown.stage)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE to listOf("P"), MatchdayTier.SOON to listOf("S")), shown.names)
    }

    @Test
    fun `Scores off has no stage`() {
        assertNull(layout("A" to GameStatus.Live(null), mode = ScoresMode.OFF).stage)
        // Turned off during a visit: the confirmed game held from Show leaves the stage.
        val shown = layout("A" to live, "B" to live)
        val off = layout("A" to GameStatus.Live(null), "B" to GameStatus.Live(null), on = shown, mode = ScoresMode.OFF)
        assertNull(off.stage)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE to listOf("A", "B")), off.names)
    }

    @Test
    fun `the stage game is not in a shelf`() {
        val shown = layout("A" to live, "B" to live, "P" to probably)
        assertEquals("A", shown.stageName)
        assertEquals(listOf(MatchdayTier.LIVE to listOf("B"), MatchdayTier.PROBABLY_LIVE to listOf("P")), shown.names)
        assertTrue(layout("A" to live).shelves.isEmpty())
    }

    @Test
    fun `the stage keeps its game until the epoch changes`() {
        val shown = layout("A" to live, "B" to live)
        // A lower-ranked game leads the list now, and A's answer dropped out.
        val held = layout("B" to live, "A" to probably, on = shown)
        assertEquals("A", held.stageName)
        assertEquals(MatchdayTier.PROBABLY_LIVE, held.stage!!.tier)
        assertEquals("B", layout("B" to live, "A" to probably, on = held, epoch = 1).stageName)
    }

    @Test
    fun `a stage game that left the list is not replaced from under a shelf`() {
        val shown = layout("A" to live, "B" to live)
        val held = layout("B" to live, on = shown)
        assertNull(held.stage)
        assertEquals(listOf(MatchdayTier.LIVE to listOf("B")), held.names)
    }

    @Test
    fun `a game confirmed later keeps its shelf`() {
        val shown = layout("A" to live, "P" to probably, "Q" to probably)
        val held = layout("A" to live, "P" to live, "Q" to probably, on = shown)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE to listOf("P", "Q")), held.names)
        // Its badge is its own tier, not its shelf's.
        assertEquals(MatchdayTier.LIVE, held.shelves.single().games.first().tier)
    }

    @Test
    fun `a game that lost ESPN keeps its place`() {
        val shown = layout("A" to live, "B" to live, "C" to live)
        val held = layout("A" to live, "C" to live, "B" to GameStatus.Live(null), on = shown)
        assertEquals(listOf(MatchdayTier.LIVE to listOf("B", "C")), held.names)
        assertEquals(MatchdayTier.PROBABLY_LIVE, held.shelves.single().games.first().tier)
    }

    @Test
    fun `a game that ended on screen stays as Ended`() {
        val shown = layout("A" to live, "B" to live, "C" to live)
        val held = layout("C" to live, "A" to over, "B" to over, on = shown)
        assertEquals("A", held.stageName)
        assertEquals(MatchdayTier.ENDED, held.stage!!.tier)
        assertEquals(listOf(MatchdayTier.LIVE to listOf("B", "C")), held.names)
        assertEquals(MatchdayTier.ENDED, held.shelves.single().games.first().tier)
        // It goes when the list is laid out afresh.
        val fresh = layout("C" to live, "A" to over, "B" to over, on = held, epoch = 1)
        assertEquals("C", fresh.stageName)
        assertTrue(fresh.shelves.isEmpty())
    }

    @Test
    fun `a game called off on screen keeps its card and one called off before is not shown`() {
        val calledOff = GameStatus.Postponed("Postponed", mayResume = false)
        val shown = layout("A" to live, "B" to live, "C" to live)
        val held = layout("A" to live, "B" to calledOff, "C" to live, "D" to calledOff, on = shown)
        assertEquals(listOf(MatchdayTier.LIVE to listOf("B", "C")), held.names)
        assertEquals(MatchdayTier.CALLED_OFF, held.shelves.single().games.first().tier)
        // It goes when the list is laid out afresh, and a game called off before never gets a card.
        assertEquals(listOf(MatchdayTier.LIVE to listOf("C")), layout("A" to live, "B" to calledOff, "C" to live, on = held, epoch = 1).names)
        assertTrue(layout("D" to calledOff).shelves.isEmpty())
    }

    @Test
    fun `one that ended before is not shown`() {
        val shown = layout("A" to live, "E" to over)
        assertEquals("A", shown.stageName)
        assertTrue(shown.shelves.isEmpty())
        assertTrue(layout("A" to live, "E" to over, "F" to over, on = shown).shelves.isEmpty())
    }

    @Test
    fun `held, new games wait for N new and are counted, never added silently (1028)`() {
        val shown = layout("A" to live, "S" to soon, "P1" to probably)
        val held = layout("N" to live, "A" to live, "P" to probably, "P1" to probably, "S2" to soon, "S" to soon, on = shown)
        assertEquals("A", held.stageName)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE to listOf("P1"), MatchdayTier.SOON to listOf("S")), held.names)
        assertEquals(3, held.pending)
        // A game that was not a card (no tier yet) and turns into one is a new game too.
        assertEquals(1, layout("A" to live, "S" to soon, "P1" to probably, "Z" to probably, on = shown).pending)
        assertEquals(0, layout("A" to live, "S" to soon, "P1" to probably, on = shown).pending)
    }

    @Test
    fun `applying N new lays out afresh with every game, a new shelf below`() {
        val shown = layout("A" to live, "S" to soon)
        val applied = matchdayLayoutOf(shown, games("A" to live, "N" to live, "P" to probably, "S" to soon), 0, stamp(ScoresMode.SHOW), applied = 1)
        assertEquals("A", applied.stageName)
        assertEquals(0, applied.pending)
        assertEquals(
            listOf(MatchdayTier.LIVE to listOf("N"), MatchdayTier.PROBABLY_LIVE to listOf("P"), MatchdayTier.SOON to listOf("S")),
            applied.names
        )
        // Held again on the applied layout.
        assertEquals(1, matchdayLayoutOf(applied, games("A" to live, "N" to live, "P" to probably, "S" to soon, "Q" to soon), 0, stamp(ScoresMode.SHOW), applied = 1).pending)
    }

    @Test
    fun `a list shown empty, or with nothing of it left, is laid out afresh`() {
        assertEquals("A", layout("A" to live, on = layout()).stageName)
        assertEquals("B", layout("B" to live, on = layout("A" to live)).stageName)
    }

    @Test
    fun `with no followed team there is no empty shelf`() {
        assertTrue(layout().shelves.isEmpty())
        val shown = layout("A" to live, "P" to probably)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE), shown.shelves.map { it.tier })
        assertTrue(layout("A" to live, on = shown).shelves.isEmpty())
    }

    @Test
    fun `a game listed twice is drawn once`() {
        val shown = layout("A" to live, "A" to live, "P" to probably, "P" to probably)
        assertEquals("A", shown.stageName)
        assertEquals(listOf(MatchdayTier.PROBABLY_LIVE to listOf("P")), shown.names)
    }

    @Test
    fun `Other streams and channels are never on stage or in a shelf`() {
        // As the view model does before the board (live.27): a season pass and a show leave for Other streams.
        val listed = listOf("Utah Jazz vs LA Lakers 2026-27", "Basketball vs NBA", "Pacers @ 76ers").map { item(it) }
        val (kept, others) = SportsLiveOtherStreams.split(listed, NOW)
        assertEquals(2, others.size)
        val channel = game(item("Suns @ Heat", isChannel = true), live)
        // Live coverage the truth pass files with the channels is not a channel card.
        val coverage = game(item("RedZone"), GameStatus.Channel)
        val shown = matchdayLayoutOf(
            null, (listOf(channel, coverage) + kept.map { game(it, live) }).filter { it.tier != MatchdayTier.OUT }, 0, stamp(ScoresMode.SHOW)
        )
        assertEquals("Pacers @ 76ers", shown.stageName)
        assertTrue(shown.shelves.isEmpty())
    }

    @Test
    fun `zapping from Matchday follows the shelves as shown`() {
        // Board order is not shelf order: the stage first, then each shelf top to bottom, as drawn.
        val shown = layout("S1" to soon, "P1" to probably, "L1" to live, "S2" to soon, "L2" to live, "P2" to probably)
        assertEquals(listOf("L1", "L2", "P1", "P2", "S1", "S2"), shown.zapLineup().map { it.id })
        // A game that ended while on screen keeps its place in the lineup, as on screen.
        val later = layout("L1" to over, "L2" to live, "P1" to probably, on = shown)
        assertEquals(listOf("L1", "L2", "P1"), later.zapLineup().map { it.id })
    }

    @Test
    fun `an empty Matchday has an empty zap lineup`() {
        assertTrue(layout().zapLineup().isEmpty())
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 3_600_000L
    }
}
