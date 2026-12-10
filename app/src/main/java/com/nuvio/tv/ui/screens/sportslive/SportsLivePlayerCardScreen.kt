package com.nuvio.tv.ui.screens.sportslive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.scores.PlayerCard
import com.nuvio.tv.core.sportslive.scores.PlayerCards
import com.nuvio.tv.core.sportslive.scores.PlayerGame
import com.nuvio.tv.core.sportslive.scores.PlayerStat
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButton
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButtonRole
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import com.nuvio.tv.ui.util.dpadRepeatThrottle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Player card (#63; V2 #134, `TeamPage-PlayerCard.dc.html`): a header with no card (the headshot only when
 * ESPN has one and it loads, name, position and number, team and bio line), then two columns as on the Team page
 * (live.19 F17: the right third was empty): the last 5 games as focusable 64 px rows ("@ Lions", the Team page's
 * wording) that scroll with ↓, and beside them up to 6 season tiles, 2 a row, that never overflow and take no
 * focus. The first game takes focus, so the page always shows where focus is.
 * No Back button and no key hints: the Back key returns, and the page that opened the card puts focus back on
 * the leader or performer. Spoilers: Hide until focused shows each game's result and line while its row has
 * focus once a key has been pressed here (the first row's focus on opening gives nothing away; OK or a move
 * shows it); Off (or a spoiler-safe opener, #58) keeps them behind Reveal.
 */
@Composable
fun SportsLivePlayerCardScreen(
    viewModel: SportsLivePlayerCardViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    val target = state.target
    if (target == null) {
        // Nothing to show (the app was restored without the request): back to where it was opened.
        LaunchedEffect(Unit) { currentOnBack() }
        return
    }
    BackHandler { currentOnBack() }

    val revealFocus = remember { FocusRequester() }
    val firstGameFocus = remember { FocusRequester() }
    val card = state.card
    // The first game takes focus as the card opens. Under Hide until focused a row shows its result after 1 s of focus
    // following a D-pad press in the list, so arriving on it, or passing through it, gives nothing away (#549).
    val hasGames = card != null && card.lastGames.isNotEmpty() && !state.showsReveal
    val gamesRevealed by viewModel.gamesRevealed.collectAsStateWithLifecycle()
    val revealGuard = remember { ResultsRevealGuard() }
    // The game row holding focus, if any: a D-pad press that arms the guard starts its dwell (as Results, #553 F3).
    var focusedGame by remember { mutableStateOf<String?>(null) }
    // OK on a protected last game: a menu with Reveal result (#550), the Results row's More… entry.
    var menuGame by remember { mutableStateOf<PlayerGame?>(null) }
    // Each game row's focus, so closing the menu puts focus back on its row, never on another row that would show its
    // result (#550 review F5, as the Game page's BUG9).
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    var focusBackTo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(focusBackTo) {
        val id = focusBackTo ?: return@LaunchedEffect
        withFrameNanos { }
        runCatching { rowFocus[id]?.requestFocus() }
        focusBackTo = null
    }
    menuGame?.let { game ->
        val opponent = game.opponentName ?: game.opponent
        val dayFormat = remember { DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()) }
        SportsLiveCardMenu(
            title = game.atVs?.let { stringResource(R.string.sports_live_player_opponent, it, opponent) } ?: opponent,
            status = game.startMs?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dayFormat) },
            sides = emptyList(),
            onToggleFollow = {},
            onDetails = null,
            onDismiss = {
                menuGame = null
                focusBackTo = game.eventId
            },
            onWatchLater = {
                menuGame = null
                focusBackTo = game.eventId
                viewModel.revealResult(game)
            },
            savedForLater = true
        )
    }
    // Reveal while it shows, else the first game. Asked again once the card has loaded or a retry ended (review R7):
    // Reveal is only placed with the loaded card, so a request while the skeleton or the failure card showed was lost.
    LaunchedEffect(state.showsReveal, hasGames, card != null, state.retrying) {
        withFrameNanos { }
        runCatching {
            when {
                state.showsReveal -> revealFocus.requestFocus()
                hasGames -> firstGameFocus.requestFocus()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Colors.Background)
            .padding(start = PAGE_SIDE, end = PAGE_SIDE, top = PAGE_TOP)
    ) {
        PlayerHeader(card = card, fallbackName = target.name, fallbackTeam = target.team)
        Spacer(Modifier.height(20.dp))
        when {
            state.status == PlayerCardStatus.WAITING_REVEAL -> HiddenBlock(
                message = stringResource(R.string.sports_live_player_hidden),
                button = stringResource(R.string.sports_live_player_reveal_all),
                focusRequester = revealFocus,
                onReveal = viewModel::reveal
            )
            state.status == PlayerCardStatus.FAILED || state.retrying ->
                SportsLivePageFailure(stringResource(R.string.sports_live_player_failed_title), state.retrying, viewModel::retry)
            card == null -> SportsLivePlayerSkeleton()
            else -> Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
                // Left: the last 5 games, where focus lives.
                LazyColumn(
                    // The guard's key handler sits before dpadRepeatThrottle, which takes every held repeat (as Results).
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .onFocusChanged { focus ->
                            if (!focus.hasFocus) {
                                revealGuard.onLeave()
                                focusedGame = null
                                viewModel.onGameFocus(null)
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if (native.action == android.view.KeyEvent.ACTION_DOWN) {
                                teamListKeyDown(revealGuard, focusedGame, native.keyCode) { viewModel.onGameFocus(it) }
                            }
                            false
                        }
                        .dpadRepeatThrottle(),
                    verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap),
                    // Room for the focused row's lift and ring at both ends of the scroll.
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp)
                ) {
                    item(key = "last_title", contentType = SportsLiveLazyType.HEADER) { SportsLivePageHeading(stringResource(R.string.sports_live_player_last_games)) }
                    when {
                        state.showsReveal -> item(key = "last_hidden", contentType = SportsLiveLazyType.NOTE) {
                            HiddenBlock(
                                message = stringResource(R.string.sports_live_player_last_games_hidden),
                                button = stringResource(R.string.sports_live_player_reveal_last_games),
                                focusRequester = revealFocus,
                                onReveal = viewModel::reveal
                            )
                        }
                        card.lastGames.isEmpty() -> item(key = "no_games", contentType = SportsLiveLazyType.NOTE) { SportsLivePageMessage(stringResource(R.string.sports_live_player_no_games)) }
                        else -> itemsIndexed(card.lastGames.distinctBy { it.eventId }, key = { _, game -> game.eventId }, contentType = { _, _ -> SportsLiveLazyType.ROW }) { index, game ->
                            // A protected game (Watch later, your team's) never shows by focus or Reveal: its row says
                            // why, and OK offers Reveal result, as Results' More… does (#550).
                            val protectedGame = state.offersRevealResult(game)
                            GameRow(
                                game = game,
                                showsGame = { state.showsGame(game, game.eventId in gamesRevealed) },
                                modifier = Modifier.focusRequester(
                                    if (index == 0) firstGameFocus.also { rowFocus[game.eventId] = it }
                                    else rowFocus.getOrPut(game.eventId) { FocusRequester() }
                                ).onFocusChanged {
                                    if (it.isFocused) {
                                        focusedGame = game.eventId
                                        viewModel.onGameFocus(revealGuard.focusTarget(game.eventId))
                                    }
                                },
                                hiddenNote = if (!protectedGame) null else stringResource(
                                    if (state.savedForLater(game)) R.string.sports_live_player_hidden_saved
                                    else R.string.sports_live_player_hidden_your_team
                                ),
                                onClick = if (protectedGame) ({ menuGame = game }) else null
                            )
                        }
                    }
                }
                // Right: the season tiles, 2 a row; not focusable, so ↓ and ↑ stay in the games.
                if (card.season.isNotEmpty()) {
                    Column(
                        modifier = Modifier.width(SEASON_COLUMN).padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap)
                    ) {
                        // ESPN's "2026-27 regular season stats" is wider than two tiles: it may take a second line.
                        SportsLivePageHeading(card.seasonTitle ?: stringResource(R.string.sports_live_player_season), maxLines = 2)
                        SeasonTiles(card.season)
                    }
                }
            }
        }
    }
}

/** Board ⑤: the headshot only when ESPN has one (else the name moves left), the 52 px name, role, team line. */
@Composable
private fun PlayerHeader(card: PlayerCard?, fallbackName: String, fallbackTeam: String?) {
    val bio = card?.bio
    val name = bio?.name ?: fallbackName
    val separator = stringResource(R.string.sports_live_game_info_separator)
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // The headshot when ESPN has one; else nothing, never initials (#130). Its circle draws only once the image
        // has loaded, and a headshot that fails gives its room back (live.19 F17: an empty grey circle).
        playerHeadshot(card)?.let { url ->
            var loaded by remember(url) { mutableStateOf(false) }
            var failed by remember(url) { mutableStateOf(false) }
            if (!failed) {
                AsyncImage(
                    model = rememberSizedImage(url, HEADSHOT_SIZE, HEADSHOT_SIZE),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { loaded = true },
                    onError = { failed = true },
                    modifier = Modifier
                        .size(HEADSHOT_SIZE)
                        .clip(CircleShape)
                        .then(if (loaded) Modifier.background(Colors.SurfaceRaised) else Modifier)
                )
                Spacer(Modifier.width(18.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle).sportsLiveBold(),
                color = Colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val role = listOfNotNull(bio?.position, bio?.jersey?.let { stringResource(R.string.sports_live_player_jersey, it) })
            if (role.isNotEmpty()) {
                Text(role.joinToString(separator), style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta), color = Colors.TextSecondary, maxLines = 1)
            }
            val team = bio?.team ?: fallbackTeam
            val details = bio?.details.orEmpty()
            if (team != null || details.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    bio?.teamLogo?.let { logo ->
                        AsyncImage(model = rememberSizedImage(logo, 14.dp, 14.dp), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(14.dp))
                    }
                    team?.let {
                        Text(it, style = SportsLiveTokens.style(SportsLiveTokens.Type.Control).sportsLiveBold(), color = Colors.TextPrimary, maxLines = 1)
                    }
                    if (details.isNotEmpty()) {
                        Text(
                            // The Row's gap already spaces it from the team name.
                            (if (team != null) separator.trimStart() else "") + details.joinToString(separator),
                            style = SportsLiveTokens.style(SportsLiveTokens.Type.Tag),
                            color = Colors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** Board ⑥: up to 6 season tiles, 200 × 120 px, 2 a row, not focusable; a 22 px caps label over a 48 px tabular value. */
@Composable
private fun SeasonTiles(stats: List<PlayerStat>) {
    Column(verticalArrangement = Arrangement.spacedBy(TILE_GAP)) {
        stats.take(PlayerCards.MAX_SEASON_STATS).chunked(TILES_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                row.forEach { stat ->
                    Column(
                        modifier = Modifier
                            .width(TILE_WIDTH)
                            .height(TILE_HEIGHT)
                            .clip(SportsLiveTokens.Radius.RowShape)
                            .background(Colors.Surface)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        SportsLivePageHeading(stat.label)
                        Text(
                            stat.value,
                            style = SportsLiveTokens.style(TILE_VALUE).sportsLiveBold(),
                            color = Colors.TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}

/**
 * Board ⑦: a last game, a focusable 64 px row: the date, "@ Lions" with its logo, the result, the stat line. A protected
 * game's hidden row shows [hiddenNote] (hidden, why, OK to reveal) across the result and line, and [onClick] (null: OK
 * does nothing).
 */
@Composable
private fun GameRow(
    game: PlayerGame,
    showsGame: (Boolean) -> Boolean,
    modifier: Modifier,
    hiddenNote: String? = null,
    onClick: (() -> Unit)? = null
) {
    val locale = Locale.getDefault()
    val dayFormat = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
    val separator = stringResource(R.string.sports_live_game_info_separator)
    val statFormat = stringResource(R.string.sports_live_game_performer_stat)
    var focused by remember { mutableStateOf(false) }
    val shown = showsGame(focused)
    SportsLivePageRow(height = GAME_ROW, modifier = modifier.onFocusChanged { focused = it.isFocused }, onClick = onClick ?: {}) {
        Text(
            game.startMs?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dayFormat) }.orEmpty(),
            style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
            color = Colors.TextSecondary,
            maxLines = 1,
            modifier = Modifier.width(DATE_WIDTH)
        )
        Row(modifier = Modifier.width(OPPONENT_WIDTH), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(LOGO), contentAlignment = Alignment.Center) {
                // At the card size, so it is the image the Results and Team pages already loaded (live.19 F17: logos
                // missing on 3 of 5 rows while a size of its own was fetched).
                rememberTeamLogo(game.opponentLogo)?.let { TeamLogoSlot(it.painter, it.shown, LOGO) }
            }
            val opponent = game.opponentName ?: game.opponent
            Text(
                game.atVs?.let { stringResource(R.string.sports_live_player_opponent, it, opponent) } ?: opponent,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName).sportsLiveBold(),
                color = Colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!shown && hiddenNote != null) {
            // A protected game: the note takes the result and line columns (about 314 dp), so "OK to reveal" fits.
            Text(
                hiddenNote,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                color = Colors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            val win = game.result.equals("W", ignoreCase = true)
            Text(
                if (!shown) stringResource(R.string.sports_live_results_score_hidden)
                else if (game.result != null && game.score != null) String.format(statFormat, game.result, game.score)
                else game.result ?: game.score.orEmpty(),
                style = SportsLiveTokens.style(if (shown) SportsLiveTokens.Type.RowName else SportsLiveTokens.Type.Meta)
                    .copy(fontFeatureSettings = "tnum").let { if (shown && win) it.sportsLiveBold() else it },
                color = when {
                    !shown -> Colors.TextMuted
                    win -> Colors.TextPrimary
                    else -> Colors.TextSecondary
                },
                maxLines = 1,
                modifier = Modifier.width(RESULT_WIDTH)
            )
            if (shown) {
                Text(
                    game.line.joinToString(separator) { String.format(statFormat, it.value, it.label) },
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta).copy(fontFeatureSettings = "tnum"),
                    color = Colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun HiddenBlock(message: String, button: String, focusRequester: FocusRequester, onReveal: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .clip(SportsLiveTokens.Radius.RowShape)
            .background(Colors.Surface)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(message, style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName), color = Colors.TextSecondary)
        SportsLiveButton(onClick = onReveal, role = SportsLiveButtonRole.PRIMARY, modifier = Modifier.focusRequester(focusRequester)) {
            Text(button, style = SportsLiveTokens.style(SportsLiveTokens.Type.Button), maxLines = 1, softWrap = false)
        }
    }
}

/** The Player card's headshot URL, or null when ESPN has none: the header then draws no circle (#130). */
internal fun playerHeadshot(card: PlayerCard?): String? = card?.bio?.headshot?.trim()?.takeIf { it.isNotEmpty() }

/** Headshot: 140 px. */
private val HEADSHOT_SIZE = 70.dp
/** Season tiles: 200 × 120 px; the value 48 px tabular. */
private val TILE_WIDTH = 100.dp
private val TILE_HEIGHT = 60.dp
private val TILE_VALUE = TextStyle(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
private const val TILES_PER_ROW = 2
private val TILE_GAP = 10.dp
/** The season column: 2 tiles and their gap, so the games keep the board's 640 dp. */
private val SEASON_COLUMN = TILE_WIDTH * TILES_PER_ROW + TILE_GAP * (TILES_PER_ROW - 1)
private val COLUMN_GAP = 24.dp
/** Last 5 rows: 64 px. */
private val GAME_ROW = 32.dp
private val DATE_WIDTH = 84.dp
private val OPPONENT_WIDTH = 180.dp
private val RESULT_WIDTH = 96.dp
/** The opponent's logo: 40 px, readable from the sofa (28 px was a smudge). */
private val LOGO = 20.dp
