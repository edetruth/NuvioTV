package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.TennisColumns
import com.nuvio.tv.core.sportslive.scores.RankDisplay
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import com.nuvio.tv.core.sportslive.GameStatus
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveLeagueTags
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import java.util.Locale
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.GameSituationStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveBadge
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveFocus
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Size

/** The situation line's words from string resources. */
@Composable
internal fun rememberGameSituationStrings(): GameSituationStrings {
    val separator = stringResource(R.string.sports_live_situation_separator)
    val possession = stringResource(R.string.sports_live_situation_possession)
    val redZone = stringResource(R.string.sports_live_situation_red_zone)
    val inning = stringResource(R.string.sports_live_situation_inning)
    val outs = stringResource(R.string.sports_live_situation_outs)
    val runnerOn = stringResource(R.string.sports_live_situation_runner_on)
    val twoRunners = stringResource(R.string.sports_live_situation_two_runners)
    val loaded = stringResource(R.string.sports_live_situation_bases_loaded)
    val first = stringResource(R.string.sports_live_situation_first)
    val second = stringResource(R.string.sports_live_situation_second)
    val third = stringResource(R.string.sports_live_situation_third)
    return remember(separator, possession, redZone, inning, outs, runnerOn, twoRunners, loaded, first, second, third) {
        GameSituationStrings(separator, possession, redZone, inning, outs, runnerOn, twoRunners, loaded, first, second, third)
    }
}

/** A group's heading (V2): 24 px caps, 0.08 em apart; LIVE in red with its count, the others 60 % white. */
@Composable
internal fun SportsLiveScoreboardHeader(group: ScoreboardGroup, count: Int, modifier: Modifier = Modifier) {
    val text = when (group) {
        // live.29 §1.7: never "LIVE · 0" (a LIVE lane whose rows all lost their confirmation, ESPN-first only).
        ScoreboardGroup.LIVE -> if (count > 0) stringResource(R.string.sports_live_group_live, count) else stringResource(R.string.sports_live_group_live_none)
        // Review #528 M4: never "PROBABLY LIVE · 0" (every row in the lane confirmed or turned in place).
        ScoreboardGroup.PROBABLY_LIVE -> if (count > 0) stringResource(R.string.sports_live_group_probably_live, count) else stringResource(R.string.sports_live_group_probably_live_none)
        ScoreboardGroup.STARTING_SOON -> stringResource(R.string.sports_live_group_starting_soon)
        ScoreboardGroup.LATER -> stringResource(R.string.sports_live_group_later)
        ScoreboardGroup.CHANNELS -> stringResource(R.string.sports_live_group_channels, count)
        ScoreboardGroup.JUST_ENDED -> stringResource(R.string.sports_live_group_just_ended)
        ScoreboardGroup.NOT_PLAYING -> stringResource(R.string.sports_live_group_not_playing)
    }
    // live.29 step 6 (plan G3): PROBABLY LIVE carries its muted note on the same line, "Shown by start time".
    val note = if (group == ScoreboardGroup.PROBABLY_LIVE) stringResource(R.string.sports_live_group_probably_live_note) else null
    Row(modifier = modifier.padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            text = text,
            style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader),
            // Red only for live itself (the dot, the clock line, the progress bar; live.24 audit B2): headers are all one grey.
            color = Colors.TextPrimary.copy(alpha = 0.6f),
            maxLines = 1
        )
        if (note != null) {
            Text(
                text = "  $note",
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                color = Colors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** A list section's heading (P4: a Channels region): "US · 3", in the group heading's style. */
@Composable
internal fun SportsLiveSectionHeader(label: String, count: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.sports_live_section_count, label.uppercase(Locale.getDefault()), count),
        style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader),
        color = Colors.TextPrimary.copy(alpha = 0.6f),
        maxLines = 1,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

/**
 * A row's height by its group (board px ÷ 2): live 56, starting soon / later 48, channel 36, just ended 40;
 * a single-line row (not a two-sided match, V2 P3) 40.
 */
internal fun scoreboardRowHeight(group: ScoreboardGroup, twoSided: Boolean = true): Dp = when {
    group == ScoreboardGroup.CHANNELS -> Size.RowChannel
    !twoSided -> SINGLE_LINE_ROW_HEIGHT
    // live.29 step 6: a probably-live row is as tall as a live one, so one ESPN confirms in place has room for its score.
    group == ScoreboardGroup.LIVE || group == ScoreboardGroup.PROBABLY_LIVE -> Size.RowLive
    group.over -> Size.RowJustEnded
    else -> Size.RowSoon
}

/**
 * The right side of an Agenda row (V2 Upcoming, and Replays in P4): an optional [trailing] word (a replay's
 * time), then the reminder bell. No "Stream listed" dot (P4): every listed game comes from an addon.
 */
@Immutable
internal data class AgendaRowSide(
    val bell: AgendaBell,
    val trailing: String? = null,
    /** The subtle "Big game" badge (#137): a big game in its time slot (not in Games to watch, which says it already). */
    val bigGame: Boolean = false
)

/**
 * A Scoreboard row (V2 Live Now, #132), the same in the list and in the player's panel (F12): fixed
 * columns (league tag 80 dp on every row type, #134, the two teams, stacked scores 48 dp, status 75 dp), so nothing shifts row to
 * row; a channel puts its logo in the league column and its clean name, quality and "Now: …" in the names
 * column. A live row draws the elapsed share of regulation as a 2 dp red bar along its bottom and, with
 * scores shown, its excitement badge under the period. A followed team's game gets a gold left bar;
 * [selected] (focus in the stage) a white one. Just ended rows are dimmed until focused. Hold OK opens
 * the More… menu ([onLongClick]).
 */
@Composable
internal fun SportsLiveScoreboardRow(
    row: ScoreboardRow,
    selected: Boolean,
    onClick: () -> Unit,
    /** Hold OK / Menu; null leaves long presses alone (OK held clicks on release). */
    onLongClick: (() -> Unit)?,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
    menuOpen: Boolean = false,
    /** An upcoming game with a reminder (#44): a blue bell in the scores column. */
    reminded: Boolean = false,
    /** A Just ended game with a strict replay match: the Replay pill. */
    hasReplay: Boolean = false,
    /** The game playing (the in-player panel): a white left bar, as selected. */
    nowPlaying: Boolean = false,
    /** Team names start from the short name (the panel's narrower rows). */
    shortNames: Boolean = false,
    /** An Agenda row (Upcoming): its right side shows the listing and the bell, never scores or a status. */
    agenda: AgendaRowSide? = null,
    /** The mini player's game (#157): "▶ Watching" in the row's badge place (BUG-D: never over its status). */
    watching: Boolean = false,
    /** "▶ Ready" (live.20 1b): my game holds a verified link; the pill beside its status, never "No stream yet". */
    ready: Boolean = false
) {
    val shape = SportsLiveTokens.Radius.RowShape
    var focused by remember { mutableStateOf(false) }
    val (longPress, click) = if (onLongClick != null) rememberSportsLiveLongPress(menuOpen, onLongClick, onClick) else Modifier to onClick
    // MD3 (#1219): red fill only for a game ESPN confirms in play, whatever lane it sits in.
    val base = if (row.redLive) Colors.LiveRow else Colors.Row
    Surface(
        onClick = click,
        modifier = modifier
            .fillMaxWidth()
            .height(if (agenda != null && row.twoSided) Size.RowSoon else scoreboardRowHeight(row.group, row.twoSided))
            .then(if (row.dimmed(focused)) Modifier.alpha(JUST_ENDED_ALPHA) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .then(longPress),
        shape = ClickableSurfaceDefaults.shape(shape),
        // While its More… sheet is open (#134) the row reads as selected (the white bar), not focused (ring and lift).
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (menuOpen) 1f else SportsLiveTokens.Focus.LIFT),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = base,
            contentColor = Colors.TextPrimary,
            focusedContainerColor = if (menuOpen) base else SportsLiveFocus.focusedFill(base),
            focusedContentColor = Colors.TextPrimary,
            pressedContainerColor = SportsLiveFocus.focusedFill(base),
            pressedContentColor = Colors.TextPrimary
        ),
        border = if (menuOpen) {
            ClickableSurfaceDefaults.border()
        } else {
            ClickableSurfaceDefaults.border(focusedBorder = SportsLiveFocus.ring(shape), pressedBorder = SportsLiveFocus.ring(shape))
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                row.group == ScoreboardGroup.CHANNELS -> ChannelCells(row, watching)
                agenda != null -> AgendaCells(row, agenda, shortNames, ready, watching)
                !row.twoSided -> SingleLineCells(row, hasReplay, ready, watching)
                else -> GameCells(row, reminded, hasReplay, shortNames, ready, watching)
            }
            // The left bar: white while selected (focus in the stage) or playing, else gold for a followed team.
            val bar = when {
                (selected || nowPlaying) && !focused -> Colors.FocusWhite
                menuOpen -> Colors.FocusWhite
                row.followed -> Colors.FollowedGold
                else -> null
            }
            if (bar != null) {
                Box(modifier = Modifier.align(Alignment.CenterStart).width(BAR_WIDTH).fillMaxHeight().background(bar))
            }
            row.progress?.let { share ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(share)
                        .height(BAR_WIDTH)
                        .background(Colors.LiveRed)
                )
            }
        }
    }
}

/** A game's cells: league tag, the two teams, stacked scores and the status column. */
@Composable
private fun GameCells(row: ScoreboardRow, reminded: Boolean, hasReplay: Boolean, shortNames: Boolean, ready: Boolean, watching: Boolean) {
    val item = row.item
    val live = row.redLive
    val scores = scoreboardScoresOf(row.chip)
    // Just ended rows are 40 dp: their names sit a little closer.
    val compact = row.group.over
    val identity = rememberGameIdentity(row)
    Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeagueTag(identity.tag, live)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            val art = row.art
            // The one game identity (live.24): the same names, codes and ranks as every other surface.
            val first = identity.first
            val second = identity.second
            if (art != null && first != null && second != null) {
                // Both lines step down together (full name, short name, code), so the two teams read alike.
                val firstChoices = first.names
                val secondChoices = second.names
                var level by remember(firstChoices, secondChoices, shortNames) { mutableIntStateOf(if (shortNames) 1 else 0) }
                val maxLevel = maxOf(firstChoices.lastIndex, secondChoices.lastIndex)
                val tooLong: (Int) -> Unit = { from -> level = nextNameLevel(level, from, maxLevel) }
                val logos = rememberTeamLogoPair(art)?.takeIf { !it.failed }
                val leader = row.tennis?.leader ?: (scores as? ScoreboardScores.Shown)?.leader
                TeamLine(firstChoices, level, logos?.first, logos?.shown == true, first.followed, leader == 0, compact, tooLong, first.rank)
                TeamLine(secondChoices, level, logos?.second, logos?.shown == true, second.followed, leader == 1, compact, tooLong, second.rank)
            } else {
                // An unmatched title with no two sides: its clean name, in the same column.
                NameText(item.displayName, bold = false, compact = compact, maxLines = 2)
            }
        }
        // #598: a probably-live or checking row has no score: its words take the empty scores column too ("Probably live").
        val wide = scoreboardStatusTakesScores(row.status, scores, reminded, tennis = row.tennis != null)
        // A tennis match (#160): its set columns in place of the stacked scores.
        if (!wide) row.tennis?.let { TennisSetsCell(it, live, compact) } ?: ScoresCell(scores, reminded, compact)
        StatusCell(row, hasReplay, ready = ready, watching = watching, width = if (wide) WIDE_STATUS else Size.ColumnStatus)
    }
}

/**
 * #598 (TV, 1.0x text: "Probably li…"): a row the truth pass shows by its start time ([GameStatus.ProbablyLive],
 * [GameStatus.Checking]) never has a score, a bell or set columns, so its status words take the scores column as well
 * ([WIDE_STATUS]): "Probably live" over "Started 11:30 PM" in full, the names column unchanged. Every other row as before.
 */
internal fun scoreboardStatusTakesScores(status: GameStatus, scores: ScoreboardScores, reminded: Boolean, tennis: Boolean): Boolean =
    (status is GameStatus.ProbablyLive || status is GameStatus.Checking) && scores == ScoreboardScores.None && !reminded && !tennis

/**
 * The sport [row]'s text alone tells ([SportsLiveSportKind.plainTagOf]), kept per item and directory revision: a row
 * recomposes often, and a bare "Football" asks the team directory each time (release review, TV performance).
 */
@Composable
internal fun rememberTextPlainTag(row: ScoreboardRow): SportsLiveSportKind? {
    val revision by TeamDirectory.shared.revision.collectAsState()
    return remember(row.item, revision) { SportsLiveSportKind.plainTagOf(row.item) }
}

/** The board's tag in the one shared vocabulary (live.20: same short tags as the panel, Home and dual): the game identity's. */
@Composable
internal fun boardTagText(row: ScoreboardRow): String = rememberGameIdentity(row).tag

/** The row's tag: ESPN's league, the card's sport, else the sport its text tells ("TENNIS", "CRICKET"). */
@Composable
internal fun rowTagText(row: ScoreboardRow): String {
    val plain = rememberTextPlainTag(row)
    return rowTagOf(row, row.sportTag?.let { sportKindLabel(it) }, plain?.let { sportKindLabel(it) })
}

/**
 * [rowTagText] with the sport its text tells already worded ([sportLabel]): ESPN's league, the card's sport, else
 * [sportLabel] in capitals; empty when none is known. The same for a two-team row as for a single-line one (#167).
 */
internal fun rowTagOf(row: ScoreboardRow, sportLabel: String?, plainLabel: String? = null): String =
    itemTagOf(row.item, row.art, row.sportTag, row.leagueTag, sportLabel, plainLabel)

/** [rowTagOf] from what a row is built of, so a surface with no [ScoreboardRow] (Home's Live now row) tags as Live Now does. */
internal fun itemTagOf(
    item: SportsLiveItem,
    art: GameArt?,
    sportTag: SportsLiveSportKind?,
    leagueTag: String?,
    sportLabel: String?,
    plainLabel: String? = null
): String {
    // A tennis match's tour (#160): "ATP", never its tournament's initials.
    leagueTag?.let { return it }
    // One word per sport (F4): an addon's plain sport word ("Football", "Soccer") as the sport's one name, unless ESPN named the league.
    plainLabel?.takeIf { art?.league.let { league -> league == null || league == item.sport } }?.let { return it.uppercase(Locale.getDefault()) }
    // A non-sport tag ("OTHER", #145) says nothing about the game: the sport its title names, else none.
    val sport = item.sport?.takeUnless(SportsLiveTeams::isNonSportTag)
    val tag = scoreboardRowTag(
        art?.league,
        sport,
        item.catalogName.takeUnless(SportsLiveTeams::isNonSportTag).orEmpty(),
        sportTag ?: SportsLiveSportKind.of(sport)
    )
    if (tag.isNotEmpty()) return tag
    return sportLabel?.uppercase(Locale.getDefault()).orEmpty()
}

/**
 * Live Now's short tag for [item] outside a board (Home's Live now cards and hero, RC TV finding): the same rule as a
 * Live Now row ([itemTagOf], then [com.nuvio.tv.core.sportslive.SportsLiveTags.short]) with [snapshot]'s ESPN league when
 * known; [label] words a sport ("SOCCER"). Never an addon's or catalog's name.
 */
internal fun liveNowItemTag(item: SportsLiveItem, snapshot: ScoreSnapshot?, label: (SportsLiveSportKind) -> String): String =
    GameIdentities.tag(
        item = item,
        art = GameArt.of(item, snapshot),
        sportTag = SportsLiveSportKind.tagOf(item),
        leagueTag = GameIdentities.leagueTagOf(item, snapshot),
        plain = SportsLiveSportKind.plainTagOf(item),
        label = label
    )

/**
 * A single-line row (V2 P3): not a two-sided match ("ATP 250 - Stockholm Open", "Tennis"): the sport tag, the
 * clean title on one line, and the status (the red dot and LIVE, or the kickoff).
 */
@Composable
private fun SingleLineCells(row: ScoreboardRow, hasReplay: Boolean, ready: Boolean, watching: Boolean) {
    Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeagueTag(boardTagText(row), row.redLive)
        // The logo slot holds the event's mark (live.20 item 4: a tournament feed's trophy, else its sport), so the
        // title starts where team names do and the slot is never empty.
        SportsLiveEventMarkIcon(row.sportTag, Modifier.size(ROW_LOGO_SIZE))
        Text(
            text = singleLineTitle(row.item),
            style = nameStyle(bold = false, compact = false),
            color = Colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // One line (#134): a live event with no clock says "● LIVE" at the tag's size, not the clock's.
        // #598: a probably-live or checking event's words in full ("Probably live"), from the title's room.
        val wide = scoreboardStatusTakesScores(row.status, ScoreboardScores.None, reminded = false, tennis = false)
        StatusCell(row, hasReplay, singleLine = true, ready = ready, watching = watching, width = if (wide) WIDE_STATUS else Size.ColumnStatus)
    }
}

/**
 * An Agenda row's cells (V2 Upcoming, Replays): the league tag, the two teams (or the one-line title), then the
 * trailing word and the bell: outline when off, filled blue when set. Never a score or a live mark.
 */
@Composable
private fun AgendaCells(row: ScoreboardRow, side: AgendaRowSide, shortNames: Boolean, ready: Boolean, watching: Boolean) {
    val item = row.item
    Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // No score column here: the tag gets the room to read at its full size, as on every other row.
        val identity = rememberGameIdentity(row)
        LeagueTag(identity.tag, live = false)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            val art = row.art
            val first = identity.first
            val second = identity.second
            if (art != null && first != null && second != null) {
                val firstChoices = first.names
                val secondChoices = second.names
                var level by remember(firstChoices, secondChoices, shortNames) { mutableIntStateOf(if (shortNames) 1 else 0) }
                val maxLevel = maxOf(firstChoices.lastIndex, secondChoices.lastIndex)
                val tooLong: (Int) -> Unit = { from -> level = nextNameLevel(level, from, maxLevel) }
                val logos = rememberTeamLogoPair(art)?.takeIf { !it.failed }
                TeamLine(firstChoices, level, logos?.first, logos?.shown == true, first.followed, false, false, tooLong, first.rank)
                TeamLine(secondChoices, level, logos?.second, logos?.shown == true, second.followed, false, false, tooLong, second.rank)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // The event's mark in the logo slot (live.20 item 4), never an empty space.
                    SportsLiveEventMarkIcon(row.sportTag, Modifier.size(ROW_LOGO_SIZE))
                    NameText(singleLineTitle(item), bold = false, compact = false, maxLines = 1)
                }
            }
        }
        // A link check running (live.20): the faint mark where "▶ Ready" would be; "▶ Watching" in its place (BUG-D).
        when {
            watching -> SportsLiveWatchingPill()
            ready -> SportsLiveReadyPill()
            rememberSportsLiveChecking(item) -> SportsLiveCheckingMark()
        }
        if (side.bigGame) BigGameBadge()
        side.trailing?.let { trailing ->
            Text(
                text = trailing,
                style = SportsLiveTokens.style(STATUS_STYLE),
                color = Colors.TextSecondary,
                maxLines = 1
            )
        }
        if (side.bell != AgendaBell.NONE) AgendaBellIcon(side.bell, Modifier.size(16.dp))
    }
}

/** The reminder bell (#44): outline when off, filled blue when set; nothing when no reminder can be set. */
@Composable
internal fun AgendaBellIcon(bell: AgendaBell, modifier: Modifier = Modifier, offTint: Color = Colors.TextMuted) {
    when (bell) {
        AgendaBell.NONE -> Spacer(modifier = modifier)
        AgendaBell.OFF -> Icon(
            imageVector = Icons.Outlined.Notifications,
            contentDescription = stringResource(R.string.sports_live_remind_me),
            tint = offTint,
            modifier = modifier
        )
        AgendaBell.ON -> Icon(
            imageVector = Icons.Rounded.Notifications,
            contentDescription = stringResource(R.string.sports_live_reminder_on),
            tint = Colors.WhyTagBlue,
            modifier = modifier
        )
    }
}

/** A sport's short name ("Football", "Soccer", "Tennis"). */
@Composable
internal fun sportKindLabel(kind: SportsLiveSportKind): String = stringResource(sportKindLabelRes(kind))

/** [sportKindLabel]'s string, for code outside composition (Home's view model). */
internal fun sportKindLabelRes(kind: SportsLiveSportKind): Int =
    when (kind) {
        SportsLiveSportKind.FOOTBALL -> R.string.sports_live_sport_football
        SportsLiveSportKind.SOCCER -> R.string.sports_live_sport_soccer
        SportsLiveSportKind.BASKETBALL -> R.string.sports_live_sport_basketball
        SportsLiveSportKind.HOCKEY -> R.string.sports_live_sport_hockey
        SportsLiveSportKind.BASEBALL -> R.string.sports_live_sport_baseball
        SportsLiveSportKind.TENNIS -> R.string.sports_live_sport_tennis
        SportsLiveSportKind.CRICKET -> R.string.sports_live_sport_cricket
        SportsLiveSportKind.RUGBY -> R.string.sports_live_sport_rugby
        SportsLiveSportKind.GOLF -> R.string.sports_live_sport_golf
        SportsLiveSportKind.MMA -> R.string.sports_live_sport_mma
        SportsLiveSportKind.BOXING -> R.string.sports_live_sport_boxing
        SportsLiveSportKind.MOTORSPORT -> R.string.sports_live_sport_motorsport
        SportsLiveSportKind.DARTS -> R.string.sports_live_sport_darts
        SportsLiveSportKind.SNOOKER -> R.string.sports_live_sport_snooker
        SportsLiveSportKind.WRESTLING -> R.string.sports_live_sport_wrestling
        SportsLiveSportKind.CYCLING -> R.string.sports_live_sport_cycling
    }

/** A sport filter option's label: the short name of a [SportsLiveSportKind] value, else the addon's text cleaned. */
@Composable
internal fun sportFilterLabel(value: String): String =
    SportsLiveSportKind.ofFilterKey(value)?.let { sportKindLabel(it) } ?: (SportsLiveDisplayText.label(value) ?: value)

/** A channel's cells: its small logo in the league column, then its clean name, quality and "Now: …". */
@Composable
private fun ChannelCells(row: ScoreboardRow, watching: Boolean) {
    val item = row.item
    val title = SportsLiveDisplayText.of(item.meta.name)
    Row(
        modifier = Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = Size.ColumnLeague, height = CHANNEL_LOGO_HEIGHT)
                .clip(RoundedCornerShape(SportsLiveTokens.Radius.Badge))
                .background(Colors.SurfaceRaised),
            contentAlignment = Alignment.Center
        ) {
            val logo = item.meta.logo ?: item.meta.poster
            if (logo != null) {
                AsyncImage(
                    model = rememberSizedImage(logo, Size.ColumnLeague, CHANNEL_LOGO_HEIGHT),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(2.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title.name,
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName).copy(lineHeight = 18.sp),
                    color = Colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                title.quality?.let { SportsLiveBadge(it) }
                // Channels phase 2: the country as a small tag ("US"), as region headings are gone from the tab.
                channelCountryTag(item)?.let { SportsLiveBadge(it) }
                // Gold ★: a followed team's game on the channel, or a favorite channel (Channels phase 1).
                if (item.followed || row.favorite) StarMark()
                if (watching) SportsLiveWatchingPill()
            }
            channelNowText(item)?.let { now ->
                Text(
                    text = stringResource(R.string.sports_live_channel_now, now),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Tag).copy(fontWeight = FontWeight.Normal),
                    color = Colors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * The league column (#134): the tag, right-aligned, at the Tag size on every row type. The column (80 dp) fits a
 * ten-letter sport word ("BASKETBALL"), so a tag is never shrunk; anything longer is already initials ([scoreboardTag]).
 */
@Composable
private fun LeagueTag(tag: String, @Suppress("UNUSED_PARAMETER") live: Boolean) {
    Box(modifier = Modifier.width(Size.ColumnLeague), contentAlignment = Alignment.CenterEnd) {
        // live.24 (audit B2): one grey on every row, live or not (red is for the dot and the clock), at 26 px; only a
        // ten-letter sport word ("BASKETBALL") steps down to fit the column, never cut.
        BasicText(
            text = tag,
            style = SportsLiveTokens.style(SportsLiveTokens.Type.LeagueTag).copy(
                color = Colors.TextSecondary,
                textAlign = TextAlign.End
            ),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(
                minFontSize = 12.sp,
                maxFontSize = SportsLiveTokens.Type.LeagueTag.fontSize,
                stepSize = 1.sp
            )
        )
    }
}

/** One team: its logo slot (kept empty without logos, #130), the name (semibold when leading), ★ after it when followed. */
@Composable
private fun TeamLine(
    choices: List<String>,
    level: Int,
    logo: Painter?,
    logoShown: Boolean,
    followed: Boolean,
    leading: Boolean,
    compact: Boolean,
    /** Called with the [level] that did not fit. */
    onTooLong: (Int) -> Unit,
    /** A ranked college team (#137): a small muted "#3" before the name. */
    rank: Int? = null
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val logoSize = if (compact) 14.dp else ROW_LOGO_SIZE
        Box(modifier = Modifier.size(logoSize), contentAlignment = Alignment.Center) {
            if (logo != null) TeamLogoSlot(logo, logoShown, logoSize)
        }
        val index = level.coerceAtMost(choices.lastIndex)
        Row(modifier = Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            rank?.let {
                Text(
                    text = RankDisplay.label(it),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill).copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                    color = Colors.TextMuted,
                    maxLines = 1
                )
            }
            Text(
                text = choices[index],
                style = nameStyle(leading, compact),
                color = Colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
                onTextLayout = { layout ->
                    if (index < choices.lastIndex && (layout.hasVisualOverflow || layout.isLineEllipsized(0))) onTooLong(level)
                }
            )
            if (followed) StarMark()
        }
    }
}

@Composable
private fun NameText(text: String, bold: Boolean, compact: Boolean, maxLines: Int) {
    Text(
        text = text,
        style = nameStyle(bold, compact),
        color = Colors.TextPrimary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun nameStyle(bold: Boolean, compact: Boolean): TextStyle =
    SportsLiveTokens.style(SportsLiveTokens.Type.RowName).copy(
        fontWeight = FontWeight.Normal,
        lineHeight = if (compact) 17.sp else 20.sp
    ).let { if (bold) it.sportsLiveBold() else it }

/** A channel's country code for its row's tag (phase 2); null for a long group name or none. */
internal fun channelCountryTag(item: com.nuvio.tv.domain.model.SportsLiveItem): String? =
    com.nuvio.tv.core.sportslive.SportsLiveChannelRegions.regionOf(item).takeIf { it.length in 2..3 && it.all(Char::isLetter) }

@Composable
private fun StarMark() {
    Icon(imageVector = Icons.Rounded.Star, contentDescription = null, tint = Colors.FollowedGold, modifier = Modifier.size(12.dp))
}

/** The scores column (48 dp): stacked, tabular, right-aligned; the hidden mark under Hide until focused; a bell when reminded. */
@Composable
private fun ScoresCell(scores: ScoreboardScores, reminded: Boolean, compact: Boolean = false) {
    Column(modifier = Modifier.width(Size.ColumnScores), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
        when (scores) {
            is ScoreboardScores.Shown -> {
                // Real bold (the app's variable fonts ignore FontWeight alone).
                // A Just ended row is 40 dp: its two scores step down so both fit (P4), never clipped.
                val style = SportsLiveTokens.style(SportsLiveTokens.Type.RowScore).sportsLiveBold()
                    .let { if (compact) it.copy(fontSize = scoreboardScoreSize(compact), lineHeight = JUST_ENDED_SCORE_LINE) else it }
                Text(text = scores.first.toString(), style = style, color = if (scores.leader == 1) Colors.TextMuted else Colors.TextPrimary, maxLines = 1)
                Text(text = scores.second.toString(), style = style, color = if (scores.leader == 0) Colors.TextMuted else Colors.TextPrimary, maxLines = 1)
            }
            ScoreboardScores.Hidden -> Icon(
                imageVector = Icons.Rounded.VisibilityOff,
                contentDescription = stringResource(R.string.sports_live_results_score_hidden),
                tint = Colors.TextMuted,
                modifier = Modifier.size(16.dp)
            )
            ScoreboardScores.None -> if (reminded) {
                Icon(
                    imageVector = Icons.Rounded.Notifications,
                    contentDescription = stringResource(R.string.sports_live_reminder_on),
                    tint = Colors.WhyTagBlue,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** The status column (75 dp): the red dot and clock over the period, or the kickoff over its countdown; then the badge. */
@Composable
private fun StatusCell(
    row: ScoreboardRow,
    hasReplay: Boolean,
    singleLine: Boolean = false,
    ready: Boolean = false,
    watching: Boolean = false,
    width: Dp = Size.ColumnStatus
) {
    val strings = rememberGameStatusStrings()
    val kickoff = row.art?.let { kickoffText(it) }
    val raw = scoreboardStatusLines(row, strings, kickoff)
    // The game grammar (live.24, audit A2): a live clock and its period on ONE line, period first ("4th 3:40", "End 2H"),
    // which leaves the second line to the row's one pill. A scoreless live game keeps its muted "No score yet" there.
    val halves = panelPlaysHalves((row.status as? GameStatus.Live)?.event?.league)
    val lines = if (raw.live && !raw.listed && raw.secondary != null) {
        raw.copy(primary = gameClockLine(raw.primary, raw.secondary, halves), secondary = null)
    } else {
        raw
    }
    // A one-line live event with no clock: the red dot and LIVE (#134).
    val liveMark = singleLine && lines.live && lines.secondary == null && lines.primary == strings.live
    // live.29 step 6: TalkBack reads a probably-live status as one phrase that says why (brief §5.1).
    val spoken = (row.status as? GameStatus.ProbablyLive)?.let { probably ->
        probably.startMs?.let { stringResource(R.string.sports_live_probably_live_spoken, agendaTimeText(it)) }
            ?: stringResource(R.string.sports_live_probably_live_spoken_no_start)
    }
    // The phrase on the first line; the start line under it is then silent (it is in the phrase). The badge reads as before.
    val spokenModifier = if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken } else Modifier
    val silentModifier = if (spoken != null) Modifier.clearAndSetSemantics { } else Modifier
    Column(modifier = Modifier.width(width), verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
        lines.primary?.let { primary ->
            Row(modifier = spokenModifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (lines.live) Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Colors.LiveRed))
                Text(
                    text = primary,
                    style = if (liveMark) SportsLiveTokens.style(SportsLiveTokens.Type.Pill) else SportsLiveTokens.style(STATUS_STYLE),
                    color = if (lines.muted) Colors.TextSecondary else Colors.TextPrimary,
                    maxLines = if (lines.secondary == null && !lines.live) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        lines.secondary?.let { secondary ->
            // 26 px at the least (live.24 floor), never grey-on-grey for the period or countdown.
            val style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill).copy(fontWeight = FontWeight.Medium)
            if (lines.urgent) {
                // Red is for live only (audit B2): the last hour's countdown is outlined in the neutral strong outline.
                Text(
                    text = secondary,
                    style = style,
                    color = Colors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier
                        .border(1.dp, Colors.OutlineStrong, SportsLiveTokens.Radius.PillShape)
                        .padding(horizontal = 5.dp)
                )
            } else {
                Text(
                    text = secondary,
                    style = style,
                    // "No score yet" is quieter than the clock it stands in for.
                    color = if (lines.listed) Colors.TextSecondary else Colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = silentModifier
                )
            }
        }
        // ONE pill per row (live.24 grammar): "▶ Ready" on my game, else the excitement badge (Scores shown), else "Close
        // game" in crunch time (#137, under Hide too: it tells no score), else "No stream yet"; a Just ended row's Replay
        // pill stands in for all of them.
        val excitement = row.excitement
        // A live row whose last lookup found nothing playable (#145, BUG2) says so in words, beside its dimming.
        val noStream = row.noStreams && row.group == ScoreboardGroup.LIVE
        if (hasReplay && row.group == ScoreboardGroup.JUST_ENDED) SportsLiveReplayPill() else when (rowBadgeOf(ready, excitement != null, row.closeGame, noStream, watching)) {
            // BUG-D: the mini player's game says so in the badge's place (after its excitement or close badge), never on "LIVE".
            RowBadge.WATCHING -> SportsLiveWatchingPill()
            RowBadge.READY -> SportsLiveReadyPill()
            RowBadge.NO_STREAM -> SportsLiveNoStreamYet()
            RowBadge.EXCITEMENT -> excitement?.let { ExcitementBadge(whyTagTexts(it)) }
            RowBadge.CLOSE_GAME -> ExcitementBadge(listOf(stringResource(R.string.sports_live_close_game)))
            // A link check running (live.20), with no other badge to show: the faint mark in the badge's place.
            RowBadge.NONE -> if (rememberSportsLiveChecking(row.item)) SportsLiveCheckingMark()
        }
    }
}

/**
 * A tennis match's set columns (#160): "6 3 2" over "4 6 1", tabular, the set being played in white and bold
 * ([live]), the ones before muted; a small dot before the side serving.
 */
@Composable
private fun TennisSetsCell(columns: TennisColumns, live: Boolean, compact: Boolean) {
    val size = if (compact) 14.sp else 16.sp
    val style = SportsLiveTokens.style(SportsLiveTokens.Type.RowScore).copy(fontSize = size, lineHeight = if (compact) 17.sp else 20.sp)
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
        listOf(columns.first to (columns.servingFirst == true), columns.second to (columns.servingFirst == false)).forEach { (games, serving) ->
            Row(horizontalArrangement = Arrangement.spacedBy(TENNIS_SET_GAP), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(if (serving && live) Colors.FollowedGold else Color.Transparent))
                games.forEachIndexed { index, value ->
                    val current = live && index == games.lastIndex
                    Text(
                        text = value.toString(),
                        style = if (current) style.sportsLiveBold() else style.copy(fontWeight = FontWeight.Medium),
                        color = if (current) Colors.TextPrimary else Colors.TextSecondary,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.width(TENNIS_SET_WIDTH)
                    )
                }
            }
        }
    }
}

/** "▶ Watching" (#157): the mini player's game. Small, filled in the primary colour, one line. */
@Composable
internal fun SportsLiveWatchingPill() {
    Text(
        text = stringResource(R.string.sports_live_row_watching),
        style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill),
        color = Colors.OnPrimary,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(SportsLiveTokens.Radius.Badge))
            .background(Colors.PrimaryFill)
            .padding(horizontal = 4.dp)
    )
}

/** The "Big game" badge (#137): small, outlined and muted, so it never competes with the names. */
@Composable
private fun BigGameBadge() {
    Text(
        text = stringResource(R.string.sports_live_big_game),
        style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill).copy(fontWeight = FontWeight.Medium),
        color = Colors.TextSecondary,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, Colors.OutlineStrong, RoundedCornerShape(SportsLiveTokens.Radius.Badge))
            .padding(horizontal = 4.dp)
    )
}

/** The excitement badge (#43, F2): small and blue, so it never reads as live (red) or followed (gold). */
@Composable
private fun ExcitementBadge(texts: List<String>) {
    // 26 px (live.24 floor): the longest wording that fits, else the shortest ("Close").
    val style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill)
    val measurer = rememberTextMeasurer()
    // The first of [texts] (longest first) whose one line fits the column beside the badge's padding (live.20: never
    // "Close · 8 m…"); the last, the shortest, otherwise.
    BoxWithConstraints {
        val room = constraints.maxWidth - 2 * with(LocalDensity.current) { EXCITEMENT_BADGE_PADDING.roundToPx() }
        val text = remember(texts, room, style) {
            texts.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room } ?: texts.last()
        }
        ExcitementBadgeText(text, style)
    }
}

private val EXCITEMENT_BADGE_PADDING = 4.dp

@Composable
private fun ExcitementBadgeText(text: String, style: TextStyle) {
    Text(
        text = text,
        style = style,
        color = Colors.WhyTagText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(SportsLiveTokens.Radius.Badge))
            .background(Colors.WhyTagBackground)
            .border(1.dp, Colors.WhyTagBorder, RoundedCornerShape(SportsLiveTokens.Radius.Badge))
            .padding(horizontal = EXCITEMENT_BADGE_PADDING)
    )
}

/** What a channel shows now, when known: the game in its title's brackets ("[Celtics vs. 76ers]"). */
@Composable
internal fun channelNowText(item: com.nuvio.tv.domain.model.SportsLiveItem): String? {
    val teams = item.teams ?: return null
    return stringResource(R.string.sports_live_matchup, teams.home, teams.away)
}

/**
 * A row's league tag (QA pass 3): [name] in capitals while it is short ("NBA", "BASKETBALL"); a longer one
 * by its words' initials ("Brazil Serie A" → "BSA"), never an ellipsis that leaves "BRAZIL …".
 */
internal fun scoreboardTag(name: String, sport: SportsLiveSportKind? = null): String {
    // Addon decoration goes first (#100): emoji and symbols, and bracketed parts ("⚡ Live Events (X)").
    val upper = scoreboardTagText(name).uppercase()
    // #217: a long name is never cut to its initials ("Combat Sports" read "CS"): a known league, else plain words.
    SportsLiveLeagueTags.of(upper)?.let { return it }
    // live.23: a long competition no rule knows ("Men's U-21 Friendly") reads as its game's sport, not its first word.
    return com.nuvio.tv.core.sportslive.SportsLiveTags.short(upper, sport)
}

/**
 * The league or sport a status line or the drawn art names (#132): [league] (ESPN's, else the card's
 * sport) cleaned, or null when it is only the item's catalog name, which says nothing about the game.
 */
internal fun sportsLiveLeagueLabel(league: String?, catalogName: String): String? =
    league?.takeIf { it.trim() != catalogName.trim() && !SportsLiveTeams.isNonSportTag(it) }?.let(SportsLiveDisplayText::label)

/** [name] without bracketed parts, emoji or symbols ([SportsLiveDisplayText.label]). */
private fun scoreboardTagText(name: String): String = SportsLiveDisplayText.label(name).orEmpty()

/**
 * A row's tag from what is known of its game: ESPN's [league], else the card's [sport]. Never the catalog's name
 * ("LIVE NOW", "Live Events") and never a word that names no sport ("Live", "Sports", #134): such a row takes
 * the sport its text tells ([rowTagText]), else no tag.
 */
internal fun scoreboardRowTag(
    league: String?,
    sport: String?,
    catalogName: String,
    sportKind: SportsLiveSportKind? = SportsLiveSportKind.of(sport)
): String {
    // A sport that is only the catalog's name (the addon gave none) says nothing about the game.
    val catalog = catalogName.trim()
    // ESPN's raw abbreviation ("FU17W") gives way to a readable short tag ("U17 WC") when one is known.
    // A catch-all ("Other Sports") is no league either: it would read "OS".
    league?.takeIf { it.isNotBlank() && it.trim() != catalog }
        ?.takeUnless { raw -> namesSource(raw, catalog) }
        ?.takeUnless { raw -> SportsLiveTeams.isGenericSport(SportsLiveDisplayText.label(raw) ?: raw) }
        ?.let { return SportsLiveLeagueTags.of(it) ?: scoreboardTag(it, sportKind) }
    return sport
        ?.takeIf { it.trim() != catalog }
        ?.takeUnless { raw -> namesSource(raw, catalog) }
        ?.takeUnless { raw -> SportsLiveTeams.isGenericSport(SportsLiveDisplayText.label(raw) ?: raw) }
        ?.let(::scoreboardTag)
        .orEmpty()
}

/**
 * True when [raw] is only the source's name inside its [catalog]'s name ("⚡PLAYZTV" of "⚡PlayzTV Live Events (tv)", RC TV
 * finding: an addon put its provider in the genre), and no sport or league anyone knows: never a tag.
 */
private fun namesSource(raw: String, catalog: String): Boolean {
    val word = raw.filter(Char::isLetterOrDigit).uppercase()
    if (word.length < 4) return false
    if (!catalog.filter(Char::isLetterOrDigit).uppercase().contains(word)) return false
    val label = SportsLiveDisplayText.label(raw) ?: raw
    return SportsLiveSportKind.of(raw) == null && SportsLiveSportKind.of(label) == null &&
        SportsLiveLeagueTags.of(label.uppercase()) == null
}



private val ROW_LOGO_SIZE = 18.dp

/** A tennis set column (#160): one or two digits, tabular. */
private val TENNIS_SET_WIDTH = 11.dp
private val TENNIS_SET_GAP = 3.dp

private val SINGLE_LINE_ROW_HEIGHT = 40.dp
private val CHANNEL_LOGO_HEIGHT = 27.dp
private val COLUMN_GAP = 6.dp

/** #598: the status column with the scores column's room (and the gap between them) for a row that has no score. */
private val WIDE_STATUS = Size.ColumnScores + COLUMN_GAP + Size.ColumnStatus
private val BAR_WIDTH = 2.dp

/** The status column's first line: the clock or the kickoff, 28 px semibold, tabular. */
private val STATUS_STYLE = TextStyle(fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

/** The stacked scores' size: Just ended rows (40 dp) use a smaller one, so two lines fit (P4). */
internal fun scoreboardScoreSize(compact: Boolean) = if (compact) 16.sp else SportsLiveTokens.Type.RowScore.fontSize

/** Two Just ended score lines, 2 × 17 sp, fit its 40 dp row. */
internal val JUST_ENDED_SCORE_LINE = 17.sp

/** A Just ended row is dimmed until focused (#60). */
private const val JUST_ENDED_ALPHA = 0.6f

/** A Channels region's label (P4, P8): a country code in words ("Albania"), a long group name cleaned, else [other] ("Other"). */
internal fun channelRegionLabel(value: String, other: String, locale: java.util.Locale = java.util.Locale.getDefault()): String = when {
    value == com.nuvio.tv.core.sportslive.SportsLiveChannelRegions.OTHER -> other
    value.length <= 3 -> com.nuvio.tv.core.sportslive.SportsLiveChannelRegions.label(value, locale) ?: value
    else -> SportsLiveDisplayText.name(value)
}
