package com.nuvio.tv.ui.screens.sportslive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import kotlinx.coroutines.delay
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors

/**
 * How long the pending page waits for ESPN before it says "No preview" and stops asking (#852): one retry cycle of the
 * score feeds ([com.nuvio.tv.core.sportslive.scores.LiveScoresRepository] RETRY_MIN_INTERVAL_MS, 30 s). A feed that answers
 * does so within seconds; a failed one is only asked again after this interval, so a longer wait would add nothing.
 */
internal const val SPORTS_LIVE_PREVIEW_WAIT_MS = 30_000L

private const val TRACK_ID = "game-preview"

/** Where an upcoming card's ESPN game stands, for its Game preview page (#846, #850). */
internal sealed interface SportsLivePreviewMatch {
    /** ESPN has not answered for this card yet: never "No preview" (#850). */
    data object Loading : SportsLivePreviewMatch

    /** ESPN answered and there is no game page for this card: a game it does not have, an individual sport, or Scores Off. */
    data object NoPreview : SportsLivePreviewMatch

    data class Matched(val event: ScoreSnapshot) : SportsLivePreviewMatch
}

/**
 * [item]'s preview state from its tracked [snapshot] and whether the score feeds confirmed they do not have it
 * ([unmatched], [com.nuvio.tv.core.sportslive.scores.LiveScoresRepository.unmatched]). Scores Off never matches; the
 * setting not read yet ([mode] null) is still loading. A snapshot that is not strictly this card's game is no preview:
 * a wrong game is worse than none.
 */
internal fun sportsLivePreviewMatch(
    item: SportsLiveItem,
    snapshot: ScoreSnapshot?,
    unmatched: Boolean,
    mode: ScoresMode?,
    gaveUp: Boolean = false
): SportsLivePreviewMatch = when {
    mode == null -> SportsLivePreviewMatch.Loading
    mode == ScoresMode.OFF -> SportsLivePreviewMatch.NoPreview
    snapshot != null -> ScoreChips.matchedEvent(item, snapshot)?.takeIf { it.individual == null }
        ?.let { SportsLivePreviewMatch.Matched(it) } ?: SportsLivePreviewMatch.NoPreview
    unmatched || gaveUp -> SportsLivePreviewMatch.NoPreview
    else -> SportsLivePreviewMatch.Loading
}

/**
 * A Game page opened before its card has an ESPN game: the page tracks [card]'s scores itself, shows loading, then the
 * game's preview once matched ([requestFor] builds the full request), or "No preview for this game" once ESPN answered
 * without it.
 */
internal class SportsLivePendingPreview(
    val card: SportsLiveItem,
    val requestFor: (ScoreSnapshot) -> SportsLiveGameRequest
)

/**
 * The page of a [SportsLivePendingPreview]: the card's name and a loading line, or the no-preview line. Once matched it
 * hands the full request on and [onMatched] reopens the Game page on it.
 */
@Composable
internal fun SportsLivePendingPreviewPage(
    pending: SportsLivePendingPreview,
    onBack: () -> Unit,
    onMatched: () -> Unit,
    scoresViewModel: SportsLiveScoresViewModel = hiltViewModel()
) {
    val scores by scoresViewModel.scores.collectAsStateWithLifecycle()
    val unmatched by scoresViewModel.unmatched.collectAsStateWithLifecycle()
    val mode by scoresViewModel.mode.collectAsStateWithLifecycle()
    // #852: ESPN unreachable, or no answer within the bounded wait: say so and stop asking. Back always works.
    var timedOut by remember(pending) { mutableStateOf(false) }
    LaunchedEffect(pending) {
        delay(SPORTS_LIVE_PREVIEW_WAIT_MS)
        timedOut = true
    }
    val gaveUp = timedOut || scoresViewModel.espnUnreachable(pending.card)
    // The section stopped tracking this card when it left the screen: the page asks for it itself while it shows.
    DisposableEffect(pending, mode, gaveUp) {
        if (mode != null && mode != ScoresMode.OFF && !gaveUp) scoresViewModel.tracking.track(TRACK_ID, listOf(pending.card))
        onDispose { scoresViewModel.tracking.untrack(TRACK_ID) }
    }
    val key = pending.card.streamKey
    val match = remember(scores, unmatched, mode, gaveUp) { sportsLivePreviewMatch(pending.card, scores[key], key in unmatched, mode, gaveUp) }
    val currentOnMatched by rememberUpdatedState(onMatched)
    BackHandler { onBack() }
    (match as? SportsLivePreviewMatch.Matched)?.let { matched ->
        LaunchedEffect(matched.event.eventId) {
            SportsLiveGameRequests.open(pending.requestFor(matched.event))
            currentOnMatched()
        }
    }
    Box(modifier = Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                pending.card.meta.name,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.PanelTitle),
                color = Colors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(if (match == SportsLivePreviewMatch.NoPreview) R.string.sports_live_no_preview else R.string.sports_live_game_preview_loading),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                color = Colors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
