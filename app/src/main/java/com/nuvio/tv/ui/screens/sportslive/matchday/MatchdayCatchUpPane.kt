package com.nuvio.tv.ui.screens.sportslive.matchday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveReplayResume
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.ui.screens.sportslive.CatchUpShelfKind
import com.nuvio.tv.ui.screens.sportslive.CatchUpToday
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayEntry
import com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType
import com.nuvio.tv.ui.screens.sportslive.rememberTeamLogoPair
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors

/**
 * Catch Up's shelves (#263, MD1): Your teams, Today, Yesterday, Other replays, each a row of cards built only from
 * [today]'s score-free entries (#1249): a word ("Replay", "Resume 12:34", "Final · No replay yet"), the teams with ESPN's
 * logos (no records) or the replay's masked title. No addon artwork, preview or player. OK only (#328): a replay plays
 * ([onPlay]), a final with none says its word. [restoreKey]: the card left for the player, focused once on the way back.
 */
@Composable
internal fun MatchdayCatchUpShelves(
    today: CatchUpToday,
    resumeAt: (CatchUpTodayEntry) -> Long?,
    onPlay: (CatchUpTodayEntry) -> Unit,
    restoreKey: String?,
    onRested: (String) -> Unit
) {
    val replayWord = stringResource(R.string.sports_live_results_replay)
    val noReplayWord = stringResource(R.string.sports_live_matchday_no_replay_yet)
    val resumeFormat = stringResource(R.string.sports_live_replay_resume_short)
    val wordOf: (CatchUpTodayEntry) -> String = { entry ->
        matchdayCatchUpWord(entry, resumeAt(entry), replayWord, noReplayWord) { resumeFormat.format(SportsLiveReplayResume.clock(it)) }
    }
    val requesters = remember { HashMap<String, FocusRequester>() }
    val columnState = remember { LazyListState() }
    val rowStates = remember { HashMap<CatchUpShelfKind, LazyListState>() }
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(restoreKey, today) {
        if (restored || restoreKey == null) return@LaunchedEffect
        val shelf = today.shelves.indexOfFirst { s -> s.entries.any { it.key == restoreKey } }
        val key = if (shelf >= 0) restoreKey else today.entries.firstOrNull()?.key ?: return@LaunchedEffect
        val at = if (shelf >= 0) shelf else 0
        columnState.scrollToItem(at)
        withFrameNanos { }
        val index = today.shelves[at].entries.indexOfFirst { it.key == key }
        rowStates.getOrPut(today.shelves[at].kind) { LazyListState() }.scrollToItem(index.coerceAtLeast(0))
        if (focusWhenDrawn(requesters.getOrPut(key) { FocusRequester() })) restored = true
    }
    LazyColumn(
        state = columnState,
        modifier = Modifier.matchdayFocusRoom(),
        contentPadding = PaddingValues(
            start = SportsLiveTokens.Focus.MatchdayRoom,
            top = SportsLiveTokens.Focus.MatchdayRoom,
            end = SportsLiveTokens.Focus.MatchdayRoom,
            bottom = SportsLiveTokens.Size.SafeBottom + SportsLiveTokens.Focus.MatchdayRoom
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        today.shelves.forEach { shelf ->
            item(key = "catch-up:${shelf.kind}", contentType = SportsLiveLazyType.ROW) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val name = when (shelf.kind) {
                        CatchUpShelfKind.YOUR_TEAMS -> stringResource(R.string.sports_live_results_your_teams)
                        CatchUpShelfKind.TODAY -> stringResource(R.string.sports_live_results_today)
                        CatchUpShelfKind.YESTERDAY -> stringResource(R.string.sports_live_results_yesterday)
                        CatchUpShelfKind.OTHER_REPLAYS -> stringResource(R.string.sports_live_replays_undated)
                    }
                    val count = matchdayShelfCount(shelf.entries.size)
                    Text(
                        text = if (count != null) stringResource(R.string.sports_live_matchday_shelf_count, name, count) else name,
                        style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader).copy(fontWeight = FontWeight.Black),
                        color = Colors.TextPrimary
                    )
                    LazyRow(
                        state = rowStates.getOrPut(shelf.kind) { LazyListState() },
                        modifier = Modifier.matchdayFocusRoom(endRoom = 0.dp),
                        contentPadding = PaddingValues(SportsLiveTokens.Focus.MatchdayRoom),
                        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Matchday.CardGap)
                    ) {
                        items(shelf.entries, key = { it.key }, contentType = { SportsLiveLazyType.CARD }) { entry ->
                            val word = wordOf(entry)
                            MatchdayCatchUpCard(
                                entry = entry,
                                word = word,
                                onClick = {
                                    if (matchdayCatchUpOk(entry) == MatchdayCatchUpOk.PLAY) onPlay(entry)
                                    else SportsLiveToasts.show(SportsLiveToastKind.INFO, word)
                                },
                                onFocus = { focused -> if (focused) onRested(entry.key) },
                                modifier = Modifier.focusRequester(requesters.getOrPut(entry.key) { FocusRequester() })
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One Catch Up card: its word, then the two teams with ESPN's logos, else the (masked) title. Never a score. */
@Composable
private fun MatchdayCatchUpCard(
    entry: CatchUpTodayEntry,
    word: String,
    onClick: () -> Unit,
    onFocus: (Boolean) -> Unit,
    modifier: Modifier
) {
    val art = entry.logoArt
    val logos = rememberTeamLogoPair(art)?.takeUnless { it.failed }
    val fontScale = LocalDensity.current.fontScale
    MatchdaySurface(
        onClick, onFocus, SportsLiveTokens.Radius.RowShape, Colors.Row,
        modifier.width(MatchdayCardWidth).height(matchdayScaledHeight(MatchdayCardHeight, fontScale))
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = word,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                color = Colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (art == null) {
                Text(
                    text = entry.title,
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName),
                    color = Colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                // Both lines in the same colour: a brighter line would tell the winner.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TeamLine(art.first.shortName, logos?.first, logos?.shown == true, null, true, 20.dp, SportsLiveTokens.Type.RowName)
                    TeamLine(art.second.shortName, logos?.second, logos?.shown == true, null, true, 20.dp, SportsLiveTokens.Type.RowName)
                }
            }
        }
    }
}
