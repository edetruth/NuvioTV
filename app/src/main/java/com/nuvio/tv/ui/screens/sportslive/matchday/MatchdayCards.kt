package com.nuvio.tv.ui.screens.sportslive.matchday

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.ScoreboardScores
import com.nuvio.tv.ui.screens.sportslive.SportsLiveEventMarkIcon
import com.nuvio.tv.ui.screens.sportslive.TeamLogoSlot
import com.nuvio.tv.ui.screens.sportslive.rememberScoreChipStrings
import com.nuvio.tv.ui.screens.sportslive.rememberTeamLogoPair
import com.nuvio.tv.ui.screens.sportslive.boardTagText
import com.nuvio.tv.ui.screens.sportslive.singleLineTitle
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveFocus
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors

/**
 * A lane (the column, a shelf row) that draws [SportsLiveTokens.Focus.MatchdayRoom] past its own bounds on every side
 * (#1207): pair it with the same content padding, so the cards sit where they did while a lifted card and its ring
 * have room inside the lane's clip.
 */
internal fun Modifier.matchdayFocusRoom(endRoom: Dp = SportsLiveTokens.Focus.MatchdayRoom): Modifier = layout { measurable, constraints ->
    val room = SportsLiveTokens.Focus.MatchdayRoom.roundToPx()
    val end = endRoom.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = room + end, vertical = room * 2))
    layout((placeable.width - room - end).coerceAtLeast(0), (placeable.height - room * 2).coerceAtLeast(0)) {
        placeable.place(-room, -room)
    }
}

internal val MatchdayCardWidth = SportsLiveTokens.Matchday.CardWidth
internal val MatchdayCardHeight = SportsLiveTokens.Matchday.CardHeight
internal val MatchdayStageHeight = SportsLiveTokens.Matchday.StageHeight

/** A card or the stage grows with the font scale (#1014, #337): fixed dp heights clipped the stacked status and two team lines at 1.3x. */
internal fun matchdayScaledHeight(base: Dp, fontScale: Float): Dp = base * fontScale.coerceAtLeast(1f)

/** Five sets (a long match) would squeeze the player's name beside 20 sp digits: from four sets on the digits use the name's size. */
internal fun matchdaySetsCompact(setCount: Int): Boolean = setCount > 3

/** A card's two teams in its own order: names, logos (null until both load) and the score. */
private class Sides(val names: Pair<String, String>?, val title: String)

private fun sidesOf(game: MatchdayGame): Sides {
    val art = game.row.art
    return Sides(art?.let { it.first.shortName to it.second.shortName }, singleLineTitle(game.row.item))
}

/**
 * One game card (M3-B, #262): the status first (drawn from the game's own tier, [status]), then its two teams with their
 * logos and, only when [status] carries one, the score. No score is read from anywhere else.
 */
@Composable
internal fun MatchdayCard(
    game: MatchdayGame,
    status: MatchdayStatus,
    onClick: () -> Unit,
    onFocus: (focused: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shelfName: String? = null
) {
    val sides = sidesOf(game)
    val logos = rememberTeamLogoPair(matchdayLogoArt(game.row))?.takeUnless { it.failed }
    val shape = SportsLiveTokens.Radius.RowShape
    val fontScale = LocalDensity.current.fontScale
    val head = matchdayCardHead(status, shelfName, matchdayCardTagText(game.row))
    MatchdaySurface(onClick, onFocus, shape, if (status.live) Colors.LiveRow else Colors.Row, modifier.width(MatchdayCardWidth).height(matchdayScaledHeight(MatchdayCardHeight, fontScale))) {
        Column(Modifier.fillMaxSize().padding(horizontal = SportsLiveTokens.Matchday.CardPaddingHorizontal, vertical = SportsLiveTokens.Matchday.CardPaddingVertical / 2), verticalArrangement = Arrangement.SpaceBetween) {
            // A card is narrow: the word and its detail stack, so neither is cut off (#1002, as #745).
            MatchdayStatusLine(head.status, stacked = true, tag = head.tag)
            val tennis = matchdayTennisOf(game)
            val names = sides.names
            if (matchdayNoScoreEvent(game.row)) {
                // No score feed by nature (#331): the sport's icon and the title, no crest boxes and no score slot.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SportsLiveEventMarkIcon(game.row.sportTag, Modifier.size(20.dp))
                    Text(
                        text = sides.title,
                        style = SportsLiveTokens.style(SportsLiveTokens.Type.MatchdayTeam),
                        color = Colors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (names == null) {
                Text(
                    text = sides.title,
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.MatchdayTeam),
                    color = Colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // A tennis match shows its sets in place of the score (#989).
                    val score = status.score.takeIf { tennis == null }
                    TeamLine(names.first, logos?.first, logos?.shown == true, score?.first, score?.leader == 0, 20.dp, SportsLiveTokens.Type.MatchdayTeam, tennis?.first, tennis?.servingFirst == true, SportsLiveTokens.Type.MatchdayScore)
                    TeamLine(names.second, logos?.second, logos?.shown == true, score?.second, score?.leader == 1, 20.dp, SportsLiveTokens.Type.MatchdayTeam, tennis?.second, tennis?.servingFirst == false, SportsLiveTokens.Type.MatchdayScore)
                }
            }
        }
    }
}

/**
 * The stage (M3-B): the one confirmed game as a poster, a focusable card like the others. Nothing plays by itself: OK plays,
 * as on a card. A protected or hidden game shows no score or clock, as [status] says.
 */
@Composable
internal fun MatchdayStage(
    game: MatchdayGame,
    status: MatchdayStatus,
    onClick: () -> Unit,
    onFocus: (focused: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val sides = sidesOf(game)
    val noScore = matchdayNoScoreEvent(game.row)
    val logos = rememberTeamLogoPair(matchdayLogoArt(game.row))?.takeUnless { it.failed }
    val shape = SportsLiveTokens.Radius.RowShape
    val fontScale = LocalDensity.current.fontScale
    MatchdaySurface(onClick, onFocus, shape, Colors.Surface, modifier.fillMaxWidth().height(matchdayScaledHeight(MatchdayStageHeight, fontScale))) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (noScore) SportsLiveEventMarkIcon(game.row.sportTag, Modifier.size(STAGE_LOGO))
            else if (logos != null) Box(Modifier.size(STAGE_LOGO), contentAlignment = Alignment.Center) { TeamLogoSlot(logos.first, logos.shown, STAGE_LOGO) }
            val tennis = matchdayTennisOf(game)
            val names = sides.names
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // A tennis match puts each player's name on the line of his own sets, so no row is guessed (#1014).
                if (tennis != null && names != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StageSetsLine(names.first, tennis.first, tennis.servingFirst == true)
                        StageSetsLine(names.second, tennis.second, tennis.servingFirst == false)
                    }
                } else Text(
                    text = names?.let { "${it.first}  vs  ${it.second}" } ?: sides.title,
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle),
                    color = Colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    matchdayCardTagText(game.row)?.let {
                        Text(it, style = SportsLiveTokens.style(SportsLiveTokens.Type.LeagueTag), color = Colors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MatchdayStatusLine(status)
                }
            }
            if (!noScore && (tennis == null || names == null)) status.score?.let { score ->
                Text(
                    text = if (score.score.sets) score.text(rememberScoreChipStrings()) else "${score.first} - ${score.second}",
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.HeroScore),
                    color = Colors.TextPrimary,
                    maxLines = 1
                )
            }
            if (logos != null) Box(Modifier.size(STAGE_LOGO), contentAlignment = Alignment.Center) { TeamLogoSlot(logos.second, logos.shown, STAGE_LOGO) }
        }
    }
}

private val STAGE_LOGO = 72.dp

/** One stage line of a tennis match: the player's name, then his games per set on the same line (#1014). */
@Composable
private fun StageSetsLine(name: String, games: List<Int>, serving: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = name,
            style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle),
            color = Colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        MatchdaySetsRow(games, serving, SportsLiveTokens.Type.PageTitle)
    }
}

/**
 * The status: the red dot and word for LIVE, the muted word for the rest, and its muted detail (clock and period, start). On a
 * wide surface they share a line; [stacked] (a narrow card) puts the detail under the word, so both fit.
 */
@Composable
internal fun MatchdayStatusLine(status: MatchdayStatus, modifier: Modifier = Modifier, stacked: Boolean = false, tag: String? = null) {
    // A card (stacked) reads the design's 20 px type (#1316); the stage's wide line keeps the app's.
    val wordStyle = if (stacked) SportsLiveTokens.Type.MatchdayMeta else SportsLiveTokens.Type.Pill
    val detailStyle = if (stacked) SportsLiveTokens.Type.MatchdayMeta.copy(fontWeight = FontWeight.Medium) else SportsLiveTokens.Type.Meta
    @Composable
    fun word() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (status.live) Box(Modifier.size(8.dp).background(Colors.LiveRed, CircleShape))
        Text(
            text = status.word,
            style = SportsLiveTokens.style(wordStyle),
            color = if (status.live) Colors.LiveText else Colors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    @Composable
    fun detail() {
        status.detail?.let {
            Text(
                text = it,
                style = SportsLiveTokens.style(detailStyle),
                color = Colors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (stacked) {
        Column(modifier) {
            // The tag shares the word's line, right aligned: the tag is short and never wraps (#1002); the word takes the rest of the
            // line, so a long tag cannot squeeze it (#1056).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) { word() }
                if (tag != null) {
                    Text(
                        text = tag,
                        style = SportsLiveTokens.style(SportsLiveTokens.Type.MatchdayMeta),
                        color = Colors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 72.dp)
                    )
                }
            }
            detail()
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            word()
            detail()
        }
    }
}

/** One side's games per set (#989): the set being played bold, the ones before muted, a gold dot before the server. */
@Composable
private fun MatchdaySetsRow(games: List<Int>, serving: Boolean, style: TextStyle, spacing: Dp = 8.dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).background(if (serving) Colors.FollowedGold else Color.Transparent, CircleShape))
        games.forEachIndexed { index, value ->
            val current = index == games.lastIndex
            Text(
                text = value.toString(),
                style = SportsLiveTokens.style(style),
                color = if (current) Colors.TextPrimary else Colors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun TeamLine(
    name: String, logo: Painter?, logoShown: Boolean, score: Int?, leads: Boolean, logoSize: Dp, style: TextStyle,
    sets: List<Int>? = null, serving: Boolean = false, scoreStyle: TextStyle = SportsLiveTokens.Type.RowScore
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (logo != null) TeamLogoSlot(logo, logoShown, logoSize)
        Text(
            text = name,
            style = SportsLiveTokens.style(style),
            color = if (leads) Colors.TextPrimary else Colors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (sets != null) MatchdaySetsRow(sets, serving, if (matchdaySetsCompact(sets.size)) style else scoreStyle, spacing = 4.dp)
        else if (score != null) {
            Text(
                text = score.toString(),
                style = SportsLiveTokens.style(scoreStyle),
                color = if (leads) Colors.TextPrimary else Colors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

/** The one focusable surface of a card or the stage: the Sports & Live ring and lift, the fill 8 % lighter. */
@Composable
internal fun MatchdaySurface(
    onClick: () -> Unit,
    onFocus: (Boolean) -> Unit,
    shape: androidx.compose.ui.graphics.Shape,
    fill: Color,
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { onFocus(it.isFocused) },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = SportsLiveTokens.Focus.MATCHDAY_LIFT),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = fill,
            contentColor = Colors.TextPrimary,
            focusedContainerColor = SportsLiveFocus.focusedFill(fill),
            focusedContentColor = Colors.TextPrimary,
            pressedContainerColor = SportsLiveFocus.focusedFill(fill),
            pressedContentColor = Colors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = SportsLiveFocus.ring(shape), pressedBorder = SportsLiveFocus.ring(shape)),
        content = content
    )
}

/** [row]'s small tag, Classic's own ([boardTagText], as [matchdayCardTag] words it); null when none is known. */
@Composable
private fun matchdayCardTagText(row: ScoreboardRow): String? = boardTagText(row).takeIf { it.isNotBlank() }
