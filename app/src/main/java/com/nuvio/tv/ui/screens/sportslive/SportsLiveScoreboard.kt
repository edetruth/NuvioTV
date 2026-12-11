package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Immutable
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.LabelTone
import com.nuvio.tv.core.sportslive.awaitingAs
import com.nuvio.tv.core.sportslive.confirmedLive
import com.nuvio.tv.core.sportslive.gameLabelOf
import com.nuvio.tv.core.sportslive.savedAs
import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowseKind
import com.nuvio.tv.core.sportslive.SportsLiveChannelCountries
import com.nuvio.tv.core.sportslive.SportsLiveChannelFavorites
import com.nuvio.tv.core.sportslive.SportsLiveChannelList
import com.nuvio.tv.core.sportslive.SportsLiveChannelLists
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.core.sportslive.SportsLiveChannelRegions
import com.nuvio.tv.core.sportslive.SportsLiveProgress
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.BigGameRating
import com.nuvio.tv.core.sportslive.scores.ChipScore
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.CrunchTime
import com.nuvio.tv.core.sportslive.scores.RoundLabel
import com.nuvio.tv.core.sportslive.scores.TennisColumns
import com.nuvio.tv.core.sportslive.scores.TennisMatch
import com.nuvio.tv.core.sportslive.scores.TennisSets
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.WhyTag
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab

/**
 * The Scoreboard's groups (V2 Live Now, #132), in the order they are listed: games in play, games
 * starting soon (with a countdown), [LATER] games (Upcoming only), [CHANNELS] (channels only, never mixed
 * with games), then the dimmed [JUST_ENDED] games (#60).
 */
enum class ScoreboardGroup {
    LIVE,

    /**
     * live.29 step 6 (#528, #487 decision C): the ESPN-first list's games no live score feed confirms (Probably live, and
     * those still waiting for ESPN's first answer), right under LIVE. Never built under the classic list.
     */
    PROBABLY_LIVE,

    STARTING_SOON, LATER, CHANNELS, JUST_ENDED,

    /** #515 (user decision): postponed and cancelled games, a short group of their own under Just ended. */
    NOT_PLAYING;

    /** Just ended or Not playing: a game over or not happening, dimmed, never zapped to. */
    val over: Boolean get() = this == JUST_ENDED || this == NOT_PLAYING
}

/**
 * A Scoreboard row: its [group], the score [chip] (spoiler setting applied; null when unmatched,
 * upcoming, Scores Off or an estimated end), the drawn [art] (null for a channel) and which sides a
 * followed team plays, in the card's team order. [probablyEnded]: an estimated end (#60), shown as
 * "Probably ended" with no score. [startsIn]: (hours, minutes) to a timed kickoff of a Starting soon
 * row, at the clock the rows were built with; null otherwise (a date with no time never counts down).
 */
@Immutable
data class ScoreboardRow(
    val item: SportsLiveItem,
    val group: ScoreboardGroup,
    val chip: ScoreChip?,
    val art: GameArt?,
    val firstFollowed: Boolean,
    val secondFollowed: Boolean,
    val probablyEnded: Boolean,
    val startsIn: Pair<Int, Int>? = null,
    /** Where the game stands ([GameStatus.of]): [group] and the status column are read from it. */
    val status: GameStatus = GameStatus.Channel,
    /** The share of regulation played (0..1) of a live game ([SportsLiveProgress]); null draws no bar. */
    val progress: Float? = null,
    /** The excitement badge under the period (#43, F2): "Close · 2 min left", "OT"; null for none. */
    val excitement: WhyTag? = null,
    /**
     * A real two-sided match (V2 P3): an ESPN match, or two parsed sides that both read as teams. Anything
     * else ("ATP 250 - Stockholm Open", a bare "Tennis") is drawn as a single-line row.
     */
    val twoSided: Boolean = art != null,
    /** The sport its title, genres or catalog name tell, for the tag when no league is known ("TENNIS"). */
    val sportTag: SportsLiveSportKind? = null,
    /** The list section it sits under (P4): a channel's region ([SportsLiveChannelRegions]); null for none. */
    val section: String? = null,
    /** Its last stream lookup found nothing (#145): kept, and dimmed until focused, as Just ended is. */
    val noStreams: Boolean = false,
    /** A big game (#137) on Upcoming: the "Big game" badge, and a candidate for its day's Games to watch. */
    val bigGame: BigGameRating? = null,
    /** A tennis match's set columns (#160), in the card's order, with its score shown; null otherwise. */
    val tennis: TennisColumns? = null,
    /** A tennis match's round ("Semifinal", "Group Stage"), for the stage (#160). */
    val tennisRound: String? = null,
    /** Crunch time (#137): a close game late, the "Close game" badge (Scores not Off). */
    val closeGame: Boolean = false,
    /** The tag in place of the league's name (#160): a tennis match's tour, "ATP", never a tournament's initials. */
    val leagueTag: String? = null,
    /** A channel in the profile's favorites now (Channels phase 1): the gold ★, and Remove from favorites in its menu. */
    val favorite: Boolean = false,
    /** Listed live only (#215, [listedLiveOnly]): its addon says live, ESPN could not place it: "Listed live", no red dot. */
    val listedOnly: Boolean = false,
    /** Waiting for its ESPN feed's first answer (live.28, [withAwaitingScore]): its start time, no LIVE and no red dot. */
    val awaitingScore: Boolean = false,
    /** live.29 step 6: why the truth pass reads it so (the ESPN-first list): the stage's why line; null under classic. */
    val why: WhyCode? = null,
    /** A rest on this row reveals its score ([ZapPanelRow.revealable]). */
    val revealable: Boolean = false,
    /** MD3 (#1219): built under Scores Off, so an unconfirmed game reads plain in the LIVE lane ([gameLabelOf]). */
    val scoresOff: Boolean = false
) {
    /** MD3 (#1219): how this row reads (word, tone, counted, lane), from its current status on every read. */
    val label: com.nuvio.tv.core.sportslive.GameLabel get() = gameLabelOf(status, if (scoresOff) ScoresMode.OFF else null)

    /** MD3: red dot, red fill, red league tag and red timeline block only when ESPN confirms it in play. */
    val redLive: Boolean get() = label.tone == LabelTone.RED

    /** Its chip shows the score (Live or Final): the only place a tag derived from the score may show (#1032). */
    val scoreShown: Boolean get() = chip is ScoreChip.Live || chip is ScoreChip.Final

    /** A followed team plays in it: the gold left bar. */
    val followed: Boolean get() = firstFollowed || secondFollowed || item.followed
}

/**
 * The Scoreboard's rows for [items] (one tab, as filtered): [groupPanelRows]' order (live furthest in
 * first, starting soon soonest first, followed teams first in each group), regrouped by [scoreboardGroupOf]
 * and listed group by group. On Upcoming a game is LIVE only when ESPN says it is in play. [followsSide]
 * tells whether a followed team is a card's side (by the side's card name). [excitement] holds each live
 * game's badge by card key (Live now, Scores shown); it never re-orders anything.
 */
internal fun scoreboardRows(
    items: List<SportsLiveItem>,
    tab: SportsLiveTab,
    scores: Map<String, ScoreSnapshot>,
    mode: ScoresMode?,
    revealed: Set<String>,
    nowMs: Long,
    ended: Map<String, EndedGame> = emptyMap(),
    followsSide: (SportsLiveItem, String) -> Boolean = { _, _ -> false },
    excitement: Map<String, WhyTag> = emptyMap(),
    /** Live now (J2): [items] are in importance order already; each group keeps it. */
    keepOrder: Boolean = false,
    /** live.29 step 6: Live now's statuses from the truth pass (the ESPN-first list), by card key; empty under classic. */
    truth: Map<String, GameStatus> = emptyMap()
): List<ScoreboardRow> {
    val scoresOn = mode != null && mode != ScoresMode.OFF
    return groupPanelRows(items, scores, mode, revealed, nowMs, ended, listedLive = tab != SportsLiveTab.UPCOMING, keepOrder = keepOrder, truth = truth).map { row ->
        val endedGame = ended[row.item.streamKey]
        val snapshot = (scores[row.item.streamKey] ?: endedGame?.event).takeIf { scoresOn }
        scoreboardRowOf(row, snapshot, endedGame, nowMs, followsSide, GameArt.of(row.item, snapshot), tab, scoresMode = mode)
            // A score-derived tag shows only where the score does (#1032): never on a "Score hidden" row.
            .let { built -> excitement[row.item.streamKey]?.takeIf { built.group == ScoreboardGroup.LIVE && built.scoreShown }?.let { built.copy(excitement = it) } ?: built }
    }.sortedBy { it.group.ordinal }
}

/**
 * [row] (a [groupPanelRows] row) as a Scoreboard row: the Scoreboard and the in-player panel (#83) draw
 * every game from this one model. [snapshot] is the game's score (Scores on), [endedGame] its Just ended
 * verdict, [art] its drawn teams (the panel passes the ones it already holds).
 */
internal fun scoreboardRowOf(
    row: ZapPanelRow,
    snapshot: ScoreSnapshot?,
    endedGame: EndedGame?,
    nowMs: Long,
    followsSide: (SportsLiveItem, String) -> Boolean,
    art: GameArt?,
    tab: SportsLiveTab = SportsLiveTab.LIVE_NOW,
    /** #1063: false while the player hides scores (behind live): a live row's progress bar reads its start, not ESPN's clock. */
    clockShown: Boolean = true,
    /** MD3 (#1219): the real Scores setting; under Off an unconfirmed game keeps the LIVE lane ([gameLabelOf]). */
    scoresMode: ScoresMode? = null
): ScoreboardRow {
    val item = row.item
    // One status source (#102): the row's group is its game's status, as in the panel and the cards.
    val status = row.status
    val group = scoreboardGroupOf(status, item, tab, scoresMode)
    val estimate = endedGame?.signal == EndedSignal.ESTIMATE
    val sides = ScoreChips.orderedSides(item)
    val event = ScoreChips.matchedEvent(item, snapshot)
    val matched = event != null
    val tennisMatch = (event?.individual as? TennisMatch)?.takeIf { it.live }
    // The set columns show only when the chip shows the score (never under Hide before the reveal).
    val tennisShown = tennisMatch != null && sides != null && !estimate && (row.chip is ScoreChip.Live || row.chip is ScoreChip.Final)
    return ScoreboardRow(
        item = item,
        group = group,
        chip = if (estimate) null else row.chip,
        revealable = !estimate && row.revealable,
        art = art,
        firstFollowed = sides != null && followsSide(item, sides.first),
        secondFollowed = sides != null && followsSide(item, sides.second),
        probablyEnded = estimate,
        startsIn = (status as? GameStatus.StartingSoon)?.let { GameStatus.startsIn(it.startMs, nowMs) },
        status = status,
        progress = if (group == ScoreboardGroup.LIVE && status is GameStatus.Live) {
            SportsLiveProgress.share(item, status.event?.takeIf { clockShown }, nowMs)
        } else {
            null
        },
        twoSided = scoreboardTwoSided(art, matched),
        sportTag = SportsLiveSportKind.tagOf(item),
        tennis = if (tennisShown) {
            ScoreChips.firstIsHome(item, event!!)?.let { first -> TennisSets.columns(tennisMatch!!, first) }
        } else {
            null
        },
        tennisRound = tennisMatch?.title?.let(RoundLabel::of),
        scoresOff = scoresMode == ScoresMode.OFF,
        leagueTag = tennisMatch?.let { event!!.league.league.uppercase() },
        // "Close game" tells how it is going: never for a spoiler-protected game (#151), nor while the chip hides the
        // score (Hide before the reveal, #1032): it shows only where the score does.
        closeGame = group == ScoreboardGroup.LIVE && !estimate && event != null && !event.spoilerProtected &&
            (row.chip is ScoreChip.Live || row.chip is ScoreChip.Final) && CrunchTime.isCrunch(event)
    )
}

/** The Channels tab's rows and what it says besides them (phase 2). */
internal data class ChannelBoard(val rows: List<ScoreboardRow>, val summary: SportsLiveChannelSummary)

/**
 * The Channels tab (phases 1 and 2): every channel listed once across addons ([SportsLiveChannelList.merge]).
 * - The tab's own view ([lists] with no browse; [sections]: no region picked): ★ Favorites in the order added, then
 *   the last [SportsLiveChannelFavorites.RECENT_SHOWN] plays that are not favorites, then Popular now
 *   ([SportsLiveChannelList.popular], at most [SportsLiveChannelList.POPULAR_SHOWN]), in the order taken when the tab
 *   opened ([SportsLiveChannelLists.order]); no region headings. With none of them it lists every channel A to Z.
 * - The browse view: the countries' channels (or their sports channels) A to Z under letter headings, or all of
 *   Popular now; Find a channel's query narrows either.
 * The current favorites carry the ★ everywhere. [dead]: a channel whose links all failed (left out of Popular).
 */
internal fun channelBoard(
    items: List<SportsLiveItem>,
    lists: SportsLiveChannelLists = SportsLiveChannelLists.NONE,
    sections: Boolean = true,
    nowMs: Long = 0L,
    followed: List<FollowedTeam> = emptyList(),
    dead: (SportsLiveItem) -> Boolean = { false }
): ChannelBoard {
    val merged = SportsLiveChannelList.merge(items)
    val marked = SportsLiveChannelFavorites.resolve(lists.favorites, merged).mapTo(HashSet()) { it.streamKey }
    fun row(item: SportsLiveItem, section: String) = ScoreboardRow(
        item = item, group = ScoreboardGroup.CHANNELS, chip = null, art = null,
        firstFollowed = false, secondFollowed = false, probablyEnded = false,
        status = GameStatus.Channel, twoSided = false, section = section,
        favorite = item.streamKey in marked
    )
    fun lettered(channels: List<SportsLiveItem>) =
        SportsLiveChannelList.sortedAZ(channels).map { row(it, SportsLiveChannelList.LETTER + SportsLiveChannelList.letterOf(it)) }

    val yours = SportsLiveChannelCountries.yours(lists.tvRegion, followed)
    val selected = SportsLiveChannelCountries.selected(lists.countries, yours, merged)
    val listed = merged.filter { SportsLiveChannelCountries.listed(it, selected) }
    val sports = listed.filter(SportsLiveChannelList::isSports)
    val popular = SportsLiveChannelList.popular(merged, selected, lists.order.plays, nowMs, dead)
    val counts = SportsLiveChannelCountries.counts(merged)
    val countOf = counts.toMap()
    val summary = SportsLiveChannelSummary(
        view = SportsLiveChannelSummary.viewKey(lists.browse),
        popularTotal = popular.size,
        sports = sports.size,
        all = listed.size,
        selected = selected,
        yours = yours.map { it to (countOf[it.country] ?: 0) },
        countryCounts = counts,
        report = SportsLiveChannelCountries.reportLine(items, merged, selected)
    )
    val browse = lists.browse
    if (browse != null) {
        val query = browse.query
        val rows = when (browse.kind) {
            SportsLiveChannelBrowseKind.ALL -> lettered(listed.filter { SportsLiveChannelList.matches(it, query) })
            SportsLiveChannelBrowseKind.SPORTS -> lettered(sports.filter { SportsLiveChannelList.matches(it, query) })
            SportsLiveChannelBrowseKind.POPULAR ->
                SportsLiveChannelList.popular(merged, selected, lists.order.plays, nowMs, dead, perFamily = null)
                    .filter { SportsLiveChannelList.matches(it, query) }
                    .map { row(it, SportsLiveChannelList.POPULAR) }
        }
        return ChannelBoard(rows, summary)
    }
    // A region picked in the header's filter (kept for a session): that region alone, A to Z.
    if (!sections) return ChannelBoard(lettered(merged), summary)
    val top = SportsLiveChannelFavorites.sections(merged, lists.order)
    val topKeys = (top.favorites + top.recent).flatMapTo(HashSet()) { item -> (listOf(item) + item.alternates).map { it.streamKey } }
    val popularRows = popular.filter { item -> (listOf(item) + item.alternates).none { it.streamKey in topKeys } }
        .take(SportsLiveChannelList.POPULAR_SHOWN)
    val rows = top.favorites.map { row(it, SportsLiveChannelFavorites.FAVORITES) } +
        top.recent.map { row(it, SportsLiveChannelFavorites.RECENT) } +
        popularRows.map { row(it, SportsLiveChannelList.POPULAR) }
    if (rows.isEmpty()) return ChannelBoard(lettered(listed), summary.copy(fallback = true))
    return ChannelBoard(rows, summary.copy(popularShown = popularRows.size))
}

/**
 * The Replays tab's rows (V2 P4, #90): each replay under its spoiler-free title ([SportsLiveDisplayText.spoilerFree])
 * with no description, so neither the row nor the stage can tell a result; a two-team row with drawn logos when
 * the title names a match ([GameArt.ofReplay]), else a single-line row. Never a score.
 */
internal fun replayRows(items: List<SportsLiveItem>, art: (SportsLiveItem, String) -> GameArt? = { item, title -> GameArt.ofReplay(item, title) }): List<ScoreboardRow> =
    items.map { raw ->
        val title = SportsLiveDisplayText.spoilerFree(raw.meta.name)
        val item = raw.copy(meta = raw.meta.copy(name = title, description = null))
        val drawn = art(item, title)
        ScoreboardRow(
            item = item, group = ScoreboardGroup.LATER, chip = null, art = drawn,
            firstFollowed = false, secondFollowed = false, probablyEnded = false,
            status = GameStatus.Channel,
            twoSided = scoreboardTwoSided(drawn, matched = false),
            sportTag = SportsLiveSportKind.tagOf(item)
        )
    }

/**
 * A single-line row's title (V2 P3): the clean title, its two written parts joined by " · " when the addon
 * wrote a non-team pair as a game ("ATP 250 vs Stockholm Open" → "ATP 250 · Stockholm Open").
 */
internal fun singleLineTitle(item: SportsLiveItem): String {
    if (item.isChannel) return item.displayName
    // The clean title too (P4): its spaces are plain ones, so a pair written with odd spacing reads the same in
    // the list and in the player's panel.
    val clean = item.displayName
    val written = SportsLiveTeams.writtenOrder(item.meta.name) ?: SportsLiveTeams.writtenOrder(clean) ?: splitVersus(clean)
    return written?.let { (first, second) -> "${SportsLiveDisplayText.name(first)} · ${SportsLiveDisplayText.name(second)}" }
        ?: clean
}

/** "A vs B" / "A v B" in any case: its two parts; null when it is not written that way. */
private fun splitVersus(title: String): Pair<String, String>? {
    val parts = VERSUS.split(title, limit = 2).map { it.trim() }
    return if (parts.size == 2 && parts.all { it.isNotEmpty() }) parts[0] to parts[1] else null
}

private val VERSUS = Regex("""\s+v(?:s\.?|\.)?\s+""", RegexOption.IGNORE_CASE)

/**
 * Whether a row draws two teams (V2 P3): only for a real two-sided match, an ESPN match ([matched]) or two
 * sides of [art] that both read as teams ([SportsLiveTeams.isTeamLike]).
 */
internal fun scoreboardTwoSided(art: GameArt?, matched: Boolean): Boolean =
    art != null && (matched || (SportsLiveTeams.isTeamLike(art.first.name) && SportsLiveTeams.isTeamLike(art.second.name)))

/**
 * The Scoreboard group of [item] with [status] on [tab]: a channel always sits under CHANNELS; on Live
 * now (whose games are all listed live) a game ESPN still has as later counts as starting soon and a
 * suspended or delayed one stays with the live games (#357: a postponed or cancelled one goes to Just ended), as there is
 * no LATER group there.
 */
internal fun scoreboardGroupOf(
    status: GameStatus,
    item: SportsLiveItem,
    tab: SportsLiveTab = SportsLiveTab.LIVE_NOW,
    scoresMode: ScoresMode? = null
): ScoreboardGroup {
    if (item.isChannel) return ScoreboardGroup.CHANNELS
    val liveNow = tab != SportsLiveTab.UPCOMING
    // MD3 (#1219): LIVE only for a confirmed game, or (Scores Off, nothing checked) an unconfirmed one in plain text.
    fun unconfirmed(): ScoreboardGroup = when {
        !liveNow -> ScoreboardGroup.LATER
        gameLabelOf(status, scoresMode).liveLane -> ScoreboardGroup.LIVE
        else -> ScoreboardGroup.PROBABLY_LIVE
    }
    return when (status) {
        is GameStatus.Live -> if (status.confirmedLive) ScoreboardGroup.LIVE else unconfirmed()
        is GameStatus.StartingSoon -> ScoreboardGroup.STARTING_SOON
        is GameStatus.Final, is GameStatus.JustEnded -> ScoreboardGroup.JUST_ENDED
        is GameStatus.Upcoming -> if (liveNow) ScoreboardGroup.STARTING_SOON else ScoreboardGroup.LATER
        // #357: on Live now a suspended or delayed game stays with the live ones (it may resume); a postponed or cancelled
        // one leaves LIVE at once, reading "Postponed" or "Cancelled": #515, under Not playing, below Just ended (it never
        // started, so it did not "just end").
        is GameStatus.Postponed -> when {
            !liveNow -> ScoreboardGroup.LATER
            // live.29 G7: a delay before play started waits under Starting soon (classic: wasIn = mayResume, unchanged).
            status.mayResume && !status.wasIn -> ScoreboardGroup.STARTING_SOON
            status.mayResume -> ScoreboardGroup.LIVE
            else -> ScoreboardGroup.NOT_PLAYING
        }
        GameStatus.Channel -> ScoreboardGroup.CHANNELS
        // live.29 step 6, MD3: the truth pass's and the classic list's unconfirmed games; Upcoming never shows one live.
        is GameStatus.ProbablyLive, is GameStatus.Checking -> unconfirmed()
    }
}

/** A Just ended (#60) or "no streams yet" (#145) row is dimmed (60 %) until it has focus. */
internal fun ScoreboardRow.dimmed(focused: Boolean): Boolean =
    (group.over || noStreams) && !focused

/**
 * The names level after a team line at level [from] did not fit: one step down, once per level, never past [max].
 * Both lines of a row can overflow in one layout pass ("Pittsburgh Panthers" over "Central Michigan Chippewas"); a
 * plain `level++` from each skipped the short names and read "PITT" over "CMU" (TV QA live.20).
 */
internal fun nextNameLevel(current: Int, from: Int, max: Int): Int =
    if (current == from && current < max) current + 1 else current

/** What a row's scores column shows. */
internal sealed interface ScoreboardScores {
    /** Both scores, stacked; [leader] is 0 (first), 1 (second) or null (level), set semibold / white. */
    data class Shown(val first: Int, val second: Int, val leader: Int?, val score: ChipScore = ChipScore(first, second)) : ScoreboardScores {
        /** The one wording of the score on every surface ([ChipScore.text]: a tennis match reads "Sets 0–0 · Games 0–3", #1215). */
        fun text(strings: ScoreChipStrings): String = score.text(strings)
    }

    /** Hide until focused (spoilers unchanged): the hidden-score mark, never a number. */
    data object Hidden : ScoreboardScores

    /** Nothing: not started, unmatched, a channel, Scores Off or an estimated end. */
    data object None : ScoreboardScores
}

/** A row's scores column from its [chip] (spoiler setting already applied). */
internal fun scoreboardScoresOf(chip: ScoreChip?): ScoreboardScores {
    val score: ChipScore = when (chip) {
        is ScoreChip.Live -> chip.score
        is ScoreChip.Final -> chip.score
        ScoreChip.Hidden -> return ScoreboardScores.Hidden
        else -> null
    } ?: return ScoreboardScores.None
    val leader = when {
        score.first > score.second -> 0
        score.second > score.first -> 1
        else -> null
    }
    return ScoreboardScores.Shown(score.first, score.second, leader, score)
}

/**
 * A row's status column (75 dp): [primary] on line 1 (the clock with a red dot when [live], the kickoff,
 * the final word), [secondary] on line 2 (the period, the countdown). [urgent]: a countdown inside the last
 * hour, drawn in a red outline.
 */
internal data class ScoreboardStatusLines(
    val primary: String?,
    val secondary: String? = null,
    val live: Boolean = false,
    val urgent: Boolean = false,
    /** A live game with no score of ours (#215, live.24): [secondary] is the muted "No score yet", never a period. */
    val listed: Boolean = false,
    /** live.29 step 6: [primary] is "Probably live", drawn grey (never the live text's white with a dot). */
    val muted: Boolean = false
)

/**
 * #215 (conservative version): a game reads "Listed live" instead of LIVE when its addon lists it live ([status] is
 * [GameStatus.Live] with no ESPN game) while Scores is on ([scoresOn]) and the score feeds have confirmed they do not
 * have it ([confirmedUnmatched], [com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.unmatched]). A game still
 * being looked up, one no feed covers, and every game under Scores Off keep LIVE: nothing was checked, so nothing is
 * doubted, and a row never flips from LIVE to Listed live and back while the first scores load.
 */
internal fun listedLiveOnly(status: GameStatus, scoresOn: Boolean, confirmedUnmatched: Boolean): Boolean =
    scoresOn && confirmedUnmatched && status is GameStatus.Live && status.event == null

/** [rows] with [ScoreboardRow.listedOnly] set from the feeds' confirmed-unmatched card keys ([listedLiveOnly]). */
internal fun withListedLive(rows: List<ScoreboardRow>, scoresOn: Boolean, unmatched: Set<String>): List<ScoreboardRow> =
    if (!scoresOn || unmatched.isEmpty()) rows else rows.map { row ->
        val listed = listedLiveOnly(row.status, scoresOn = true, confirmedUnmatched = row.item.streamKey in unmatched)
        if (listed == row.listedOnly) row else row.copy(listedOnly = listed)
    }

/**
 * [rows] with [ScoreboardRow.awaitingScore] set on the live rows of [awaiting] (live.28, user decision): an ESPN-covered
 * game whose feed has not answered reads its start time in place of LIVE; nothing moves (settled screens). Only a row
 * live on its list's word ([GameStatus.Live] with no ESPN game): a game ESPN has is never waiting.
 */
internal fun withAwaitingScore(rows: List<ScoreboardRow>, awaiting: Set<String>): List<ScoreboardRow> =
    if (awaiting.isEmpty()) rows else rows.map { row ->
        // MD3 (design B3): a Probably live game waiting for its feed reads Checking, whatever its lane; no group test.
        val status = awaitingAs(row.status, row.item.streamKey in awaiting)
        val waiting = status is GameStatus.Checking && row.status !is GameStatus.Checking
        // F6: no live progress bar either while it is not LIVE.
        if (!waiting && !row.awaitingScore) row else row.copy(status = status, awaitingScore = waiting, progress = if (waiting) null else row.progress)
    }

/**
 * I2 (#1265): [rows] with no mark from data this visit has not answered: each row of [unanswered] (card keys; every row
 * when [all]) reads [savedAs] (Checking for anything on, over or off) with no score chip, clock, progress, excitement,
 * close-game or tennis columns, no "Probably ended", "Listed live" or "No streams" and nothing to reveal. Title, teams, art,
 * start and the row's place (its group) stay: nothing moves (settled screens); the answered build replaces the marks in
 * place. r2 (Opus B3): an over row (Just ended, Not playing) takes its new status's group on [tab] under [mode], so no
 * Checking row sits under Just ended, in its count, the Timeline's FINAL block or the dimmed rows.
 */
internal fun withUnanswered(rows: List<ScoreboardRow>, unanswered: Set<String>, all: Boolean, tab: SportsLiveTab, mode: ScoresMode?): List<ScoreboardRow> =
    if (!all && unanswered.isEmpty()) rows else rows.map { row ->
        if (!all && row.item.streamKey !in unanswered) return@map row
        val status = savedAs(row.status, row.item.startMs?.takeIf { row.item.startHasTimeOfDay })
        row.copy(
            status = status, group = if (row.group.over) scoreboardGroupOf(status, row.item, tab, mode) else row.group, chip = null, progress = null, excitement = null, tennis = null, tennisRound = null, closeGame = false,
            probablyEnded = false, listedOnly = false, noStreams = false, revealable = false,
            awaitingScore = status is GameStatus.Checking
        )
    }

/**
 * #513: what a game waiting for its feed's first answer reads in place of LIVE, on every surface: "Started 2:00 PM" once
 * its start [startMs] has passed at [nowMs] (a bare "2:00 PM" under LIVE read as not started), "Starts 8:00 PM" while it
 * is still ahead, [checking] ("Checking score…") with no [kickoff] to show, or a start with no time of day (G3: a
 * bare date, never "Started 11/25/26" or a made-up "12:00 AM").
 */
internal fun awaitingStartText(
    kickoff: String?,
    startMs: Long?,
    hasTimeOfDay: Boolean,
    nowMs: Long,
    startedFormat: String,
    startsFormat: String,
    checking: String
): String =
    when {
        kickoff == null || !hasTimeOfDay -> checking
        startMs != null && startMs > nowMs -> String.format(startsFormat, kickoff)
        else -> String.format(startedFormat, kickoff)
    }

/**
 * [row]'s status column in the one status format (#102). [kickoff] words its start ("8:30 PM",
 * "Tomorrow 6:30 PM"); null when it has none. [nowMs]: whether a waiting game's start has passed ([awaitingStartText]).
 */
internal fun scoreboardStatusLines(
    row: ScoreboardRow,
    strings: GameStatusStrings,
    kickoff: String?,
    nowMs: Long = System.currentTimeMillis()
): ScoreboardStatusLines {
    val chip = row.chip
    val sport = GameStatusText.sportOf(row.status)
    // MD3 N1: a truth live game with no attached event reads Probably live, as Matchday reads it.
    val status = row.status.let { if (it is GameStatus.Live && !it.confirmedLive) GameStatus.ProbablyLive(row.item.startMs?.takeIf { row.item.startHasTimeOfDay }) else it }
    return when {
        row.probablyEnded -> ScoreboardStatusLines(strings.probablyEnded)
        // Settled screens (live.26): a game that ended in its shown place says so there; under Hide its score stays hidden.
        row.endedInPlace && chip !is ScoreChip.Final ->
            ScoreboardStatusLines(GameStatusText.finalWord(sport, strings), strings.chip.hidden.takeIf { chip is ScoreChip.Hidden })
        // #468 (L9): a postponed, cancelled or suspended game reads ESPN's word in every mode: it carries no score, and
        // "Score hidden" (Hide until focused) would read as a game in play; never Final either.
        row.status is GameStatus.Postponed -> ScoreboardStatusLines(strings.chip.offWord((row.status as GameStatus.Postponed).text, strings.postponed))
        // live.29 step 6 (#487 decision C): an unconfirmed game reads "Probably live" (grey, no dot, no score) over its start,
        // wherever it sits (a LIVE row whose confirmation lapsed too); one still waiting for ESPN reads its start. Both word the
        // start the truth pass trusts, never the art's.
        // MD3 (owner Q1): under Scores Off the same words in plain text (nothing was checked, nothing is doubted).
        status is GameStatus.ProbablyLive -> ScoreboardStatusLines(
            strings.probablyLive,
            status.startMs?.let { start -> String.format(strings.startedAt, agendaTimeText(start)) }
                ?: strings.noStartTime,
            listed = true,
            muted = !row.scoresOff
        )
        row.status is GameStatus.Checking -> ScoreboardStatusLines(
            awaitingStartText(
                (row.status as GameStatus.Checking).startMs?.let { agendaTimeText(it) },
                (row.status as GameStatus.Checking).startMs,
                hasTimeOfDay = true,
                nowMs = nowMs,
                startedFormat = strings.startedAt,
                startsFormat = strings.startsAt,
                checking = strings.checkingScore
            )
        )
        // MD3 (owner Q3): a confirmed game under Hide reads red LIVE over "Score hidden", as Matchday and Home; the score
        // stays hidden (no clock). Any other game: "Score hidden" alone, no dot. [listed]: "Score hidden" is the muted
        // scoreless word, never a period, so Classic, the panel and the guide never fold it into a clock line.
        chip is ScoreChip.Hidden && status.confirmedLive -> ScoreboardStatusLines(strings.live, strings.chip.hidden, live = true, listed = true)
        chip is ScoreChip.Hidden -> ScoreboardStatusLines(strings.chip.hidden)
        chip is ScoreChip.Live -> {
            val clock = chip.clock?.let { splitClock(it) }
            ScoreboardStatusLines(clock?.first ?: strings.live, clock?.second, live = true)
        }
        // The game grammar's final words (live.24): "Final · OT", "FT · Pens"; the sport's word alone otherwise.
        chip is ScoreChip.Final -> ScoreboardStatusLines(
            ScoreChips.finalWords(chip.note, GameStatusText.finalWord(sport, strings), strings.fullTime, GameStatusText.endsAtFullTime(sport))
        )
        chip is ScoreChip.Status -> ScoreboardStatusLines(strings.chip.offWord(chip.text, strings.postponed))
        row.group == ScoreboardGroup.JUST_ENDED -> ScoreboardStatusLines(GameStatusText.finalWord(sport, strings))
        // live.28: an ESPN-covered game whose feed has not answered yet: its start time, never LIVE before ESPN says so.
        // F6: with no start to show, a quiet "Checking score…", never a blank status.
        // #513: "Started 2:00 PM", never a bare time that reads as not started.
        row.awaitingScore && row.group == ScoreboardGroup.LIVE -> ScoreboardStatusLines(
            awaitingStartText(
                // G11: a one-line row (no drawn art) words its own start when it has a time of day.
                kickoff ?: row.item.startMs?.takeIf { row.art == null && row.item.startHasTimeOfDay }?.let { agendaTimeText(it) },
                row.art?.startMs ?: row.item.startMs,
                row.art?.hasTimeOfDay ?: row.item.startHasTimeOfDay,
                nowMs, strings.startedAt, strings.startsAt, strings.checkingScore
            )
        )
        // live.29 step 6: a probably-live row ESPN confirmed in its place (graduation) reads LIVE there too.
        (row.group == ScoreboardGroup.LIVE || row.group == ScoreboardGroup.PROBABLY_LIVE) && status.confirmedLive ->
            // The game grammar's one scoreless form (live.24, audit A6): LIVE with its dot, then the muted "No score yet".
            if (row.listedOnly) ScoreboardStatusLines(strings.live, strings.listedLive, live = true, listed = true) else ScoreboardStatusLines(strings.live, live = true)
        row.group == ScoreboardGroup.CHANNELS -> ScoreboardStatusLines(null)
        else -> {
            val countdown = row.startsIn?.let { GameStatusText.countdown(it, strings) }
            ScoreboardStatusLines(kickoff, countdown, urgent = row.startsIn?.first == 0)
        }
    }
}

/**
 * ESPN's clock as (clock, period): "9:51 - 2nd Half" → ("9:51", "2nd half"), "Q4 4:12" → ("4:12", "Q4"),
 * "End of 2nd" → ("End of", "2nd") (#209: one line beside the dot cut it to "End of …"); else whole on line 1.
 */
internal fun splitClock(clockText: String): Pair<String, String?> {
    val text = clockText.trim()
    END_OF_PERIOD.matchEntire(text)?.let { return it.groupValues[1] to it.groupValues[2].let { p -> if (p.first().isDigit()) p.lowercase() else p } }
    val parts = text.split(" - ", limit = 2).map { it.trim() }
    if (parts.size == 2 && parts.all { it.isNotEmpty() }) {
        val period = parts[1].let { if (it.first().isDigit()) it.lowercase() else it }
        return parts[0] to period
    }
    QUARTER_CLOCK.matchEntire(text)?.let { return it.groupValues[2] to it.groupValues[1] }
    return text to null
}

private val QUARTER_CLOCK = Regex("""^(Q\d|OT\d?)\s+(\d{1,2}:\d{2})$""", RegexOption.IGNORE_CASE)
private val END_OF_PERIOD = Regex("""^(End of)\s+(\S.*)$""", RegexOption.IGNORE_CASE)

/** An entry of the More… sheet (V2, #132, #134), in the order it lists them. */
internal enum class SportsLiveMoreEntry { WATCH_WITH, CHOOSE_STREAM, GAME_STATS, FOLLOW, REMIND, DETAILS, HIDE, REPORT }

/**
 * What More… (or Hold OK on a row) lists for one item (#134 order): **Watch with another game** where dual screen
 * is offered ([watchWith]: a live game on Live now, or a channel; it always opens the picker, F13), **Choose
 * stream…** for what plays live ([chooseStream]), **Game stats** only for a strict ESPN match ([strictMatch]),
 * **Follow ‹team›** once per side matched to a real team ([sides], [com.nuvio.tv.core.sportslive.scores.FollowTargets]),
 * **Remind me** only for a game not started ([remindable]), **Details** always (the raw addon text lives only
 * there), and **Hide from Live Now** for an unmatched item on Live Now ([hide]). The team pages sit between
 * Remind me and Details. With [hideFirst] (an item no source gives a sport, live.20) Hide comes first, as "Hide this".
 * **Report a problem** is always last (TV QA: the onn remote has no Play/Pause or Info to hold, and Google TV takes ★
 * and TV, so Hold OK → More… is the one way every remote has).
 */
internal fun sportsLiveMoreEntries(
    watchWith: Boolean,
    chooseStream: Boolean,
    strictMatch: Boolean,
    sides: Int,
    remindable: Boolean,
    hide: Boolean = false,
    hideFirst: Boolean = false,
    gamePreview: Boolean = false
): List<SportsLiveMoreEntry> = buildList {
    if (hide && hideFirst) add(SportsLiveMoreEntry.HIDE)
    if (watchWith) add(SportsLiveMoreEntry.WATCH_WITH)
    if (chooseStream) add(SportsLiveMoreEntry.CHOOSE_STREAM)
    if (strictMatch || gamePreview) add(SportsLiveMoreEntry.GAME_STATS)
    repeat(sides) { add(SportsLiveMoreEntry.FOLLOW) }
    if (remindable) add(SportsLiveMoreEntry.REMIND)
    add(SportsLiveMoreEntry.DETAILS)
    if (hide && !hideFirst) add(SportsLiveMoreEntry.HIDE)
    add(SportsLiveMoreEntry.REPORT)
}

/**
 * #812: an Upcoming game always lists **Game preview** in its slot, ESPN match or not ([sportsLiveMoreEntries] `gamePreview`),
 * so the menu is the same for every upcoming game and the entry never appears late; with no match it says
 * "No preview for this game".
 */
internal fun sportsLiveAlwaysOffersGamePreview(tab: SportsLiveTab, item: SportsLiveItem): Boolean =
    tab == SportsLiveTab.UPCOMING && !item.isChannel

/**
 * "Hide from Live Now" (#134) is offered on [item]: a Live now event (not a channel) that matches no ESPN game
 * ([strictMatch]) and no real team ([followable]): a talk show, a series, a sport ESPN does not carry. Also on a Live
 * now or Upcoming row no source gives a sport ([sportsLiveHidesFirst]).
 */
internal fun sportsLiveOffersHide(
    tab: SportsLiveTab,
    item: SportsLiveItem,
    strictMatch: Boolean,
    followable: Boolean,
    untagged: Boolean = false
): Boolean = sportsLiveHidesFirst(tab, item, untagged) || (tab == SportsLiveTab.LIVE_NOW && !item.isChannel && !strictMatch && !followable)

/**
 * "Not sure what sport? Hide this" (live.20): on a Live now or Upcoming event no source gives a sport ([untagged],
 * [com.nuvio.tv.core.sportslive.SportsLiveUnidentified.isUntagged]), More… lists the same hide first, as "Hide this".
 */
internal fun sportsLiveHidesFirst(tab: SportsLiveTab, item: SportsLiveItem, untagged: Boolean): Boolean =
    (tab == SportsLiveTab.LIVE_NOW || tab == SportsLiveTab.UPCOMING) && !item.isChannel && untagged

/** The stage's buttons: always **Watch** (primary) and **More…** (outlined), one row, never wrapping. */
internal enum class SportsLiveStageButton { WATCH, MORE }

/**
 * The stage's layout (V2, F4): one width and one media box for every row. Since live.20 (the user's TV photos) the
 * info under the media takes only the height it needs, up to [INFO_MAX_DP], and the buttons follow right under it,
 * so they never sit far below a short block and never leave the screen. Board px ÷ 2.
 */
internal object SportsLiveStageLayout {
    const val WIDTH_DP = 360
    const val MEDIA_HEIGHT_DP = 203
    /** The most the info block (headline, status, facts, ranks, linescore) may take. */
    const val INFO_MAX_DP = 160
    const val GAP_DP = 10
    const val BUTTON_ROW_HEIGHT_DP = 40

    /** The stage's tallest: media, the fullest info block, buttons and the gaps between. */
    const val HEIGHT_DP = MEDIA_HEIGHT_DP + GAP_DP + INFO_MAX_DP + GAP_DP + BUTTON_ROW_HEIGHT_DP

    /** The buttons of the stage, whatever is focused: the same two for a game, an upcoming game or a channel. */
    fun buttons(@Suppress("UNUSED_PARAMETER") row: ScoreboardRow?): List<SportsLiveStageButton> =
        listOf(SportsLiveStageButton.WATCH, SportsLiveStageButton.MORE)
}

/**
 * The row Back from another screen puts focus on: one rule (BUG9, BUG-E TV QA), the game you last played, else the
 * row you left, wherever it sits. The game last played ([watchedKey]: playing on in the mini player, else the one
 * Resume offers; the user may have zapped away from the card they started on, or opened the player from the mini
 * player), else [focusedKey], the card that had focus. One that left the list hands focus to the nearest row to
 * where it was in [previousKeys], the list as it was left ([sportsLiveKeyAfterRemoval]). Null: nothing to return to
 * (a fresh open, which starts at the list's top; an empty list).
 */
internal fun sportsLiveReturnTarget(
    keys: List<String>,
    previousKeys: List<String>,
    focusedKey: String?,
    watchedKey: String?
): String? {
    if (keys.isEmpty()) return null
    for (key in listOfNotNull(watchedKey, focusedKey)) {
        if (key in keys) return key
        if (key in previousKeys) return sportsLiveKeyAfterRemoval(previousKeys, keys, key)
    }
    return null
}

/**
 * How far a list scrolls to bring a focused row ([offset], [size] in px) into a viewport [containerSize]
 * tall, keeping it [margin] px from either edge (about two rows, V2): 0 while it already is; a row taller
 * than the room left aligns to the top margin.
 */
internal fun sportsLiveKeepFromEdge(offset: Float, size: Float, containerSize: Float, margin: Float): Float {
    val room = containerSize - 2 * margin
    if (size > room) return offset - margin
    val end = offset + size
    return when {
        offset < margin -> offset - margin
        end > containerSize - margin -> end - (containerSize - margin)
        else -> 0f
    }
}

/**
 * Time to kickoff for a Starting soon row as (hours, minutes), rounded up to the minute; null once
 * [startMs] has passed or when it is unknown.
 */
internal fun scoreboardStartsIn(startMs: Long?, nowMs: Long): Pair<Int, Int>? = startMs?.let { GameStatus.startsIn(it, nowMs) }
