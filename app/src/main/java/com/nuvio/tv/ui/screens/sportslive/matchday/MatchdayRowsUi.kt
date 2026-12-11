package com.nuvio.tv.ui.screens.sportslive.matchday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors

/** The focus requester of [key]: its own card, or its row's All N tile for a game only the grid draws. */
internal fun MatchdayLayout.requesterOf(
    key: String,
    cards: MutableMap<String, FocusRequester>,
    tiles: MutableMap<MatchdayRowKey, FocusRequester>
): FocusRequester = when (val slot = slotOf(key)) {
    is MatchdaySlot.AllTile -> tiles.getOrPut(slot.row) { FocusRequester() }
    else -> cards.getOrPut(key) { FocusRequester() }
}

/**
 * A row's title line (M4-B, #1292): its name, a subtitle derived from the row's full list, and "n of N" while a card of a row of more
 * than four holds focus ([position]).
 */
@Composable
internal fun MatchdayRowHeader(name: String, subtitle: MatchdayRowSubtitle, position: Pair<Int, Int>?) {
    val sub = when (subtitle) {
        is MatchdayRowSubtitle.Live -> stringResource(R.string.sports_live_matchday_row_live, subtitle.n)
        MatchdayRowSubtitle.ProbablyLive -> stringResource(R.string.sports_live_probably_live)
        MatchdayRowSubtitle.Soon -> stringResource(R.string.sports_live_matchday_shelf_soon)
        is MatchdayRowSubtitle.Games -> stringResource(R.string.sports_live_matchday_row_games, subtitle.n)
        MatchdayRowSubtitle.None -> null
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (sub != null) stringResource(R.string.sports_live_matchday_row_title, name, sub) else name,
            style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader).copy(fontWeight = FontWeight.Black),
            color = Colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (position != null) {
            Text(
                text = stringResource(R.string.sports_live_matchday_row_position, position.first, position.second),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader),
                color = Colors.TextMuted,
                maxLines = 1,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}

/** The tile after a row's tenth card: OK opens the grid of the whole row. */
@Composable
internal fun MatchdayAllTile(count: Int, name: String, onClick: () -> Unit, modifier: Modifier) {
    val fontScale = LocalDensity.current.fontScale
    val spoken = stringResource(R.string.sports_live_matchday_all_tile_spoken, count, name)
    MatchdaySurface(
        onClick = onClick,
        onFocus = {},
        shape = SportsLiveTokens.Radius.RowShape,
        fill = Colors.Row,
        modifier = modifier.width(MatchdayCardWidth).height(matchdayScaledHeight(MatchdayCardHeight, fontScale)).semantics { contentDescription = spoken }
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center) {
            Text(
                text = stringResource(R.string.sports_live_matchday_all_tile, count),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.MatchdayTeam),
                color = Colors.TextPrimary,
                maxLines = 1
            )
            Text(text = name, style = SportsLiveTokens.style(SportsLiveTokens.Type.MatchdayMeta), color = Colors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Every game of one row, 4 to a line, the same cards in the same order; Back closes it (the screen's handler). */
@Composable
internal fun MatchdayGrid(
    name: String,
    shelf: MatchdayShelf,
    card: @Composable (MatchdayGame) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MatchdayRowHeader(name, MatchdayRowSubtitle.None, null)
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.matchdayFocusRoom(),
            contentPadding = PaddingValues(SportsLiveTokens.Focus.MatchdayRoom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Matchday.CardGap)
        ) {
            items(shelf.games.distinctBy { it.row.item.streamKey }, key = { it.row.item.streamKey }) { game -> Box { card(game) } }
        }
    }
}
