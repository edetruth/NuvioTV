package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.scores.CatchUpItem
import com.nuvio.tv.core.sportslive.scores.FollowTarget
import com.nuvio.tv.core.sportslive.scores.FollowTargets
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.TeamPages
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveSecondGame

/**
 * The section's More… menu for [item] (Hold OK on a row, the stage's More…), moved out of [SportsLiveContent] as it was
 * (#115 S2a, so that method fits the compiler's limit). The state it writes is the section's own, passed in.
 * Non-skippable: it runs whenever the section does, as when it was inline.
 */
@NonSkippableComposable
@Composable
internal fun SportsLiveCardMenuHost(
    item: SportsLiveItem,
    uiState: SportsLiveUiState,
    items: List<SportsLiveItem>,
    boardRowOf: Map<String, ScoreboardRow>,
    stripRowOf: (String) -> ScoreboardRow?,
    yourTeams: List<YourTeamsEntry>,
    replayMatches: Map<String, ScoreSnapshot>,
    followedTeams: List<FollowedTeam>,
    reminders: RemindersState,
    protection: SpoilerProtection,
    menuCardKeyState: MutableState<String?>,
    followedCardKeyState: MutableState<String?>,
    followedCardIndexState: MutableIntState,
    gameOf: (SportsLiveItem) -> ScoreSnapshot?,
    scoreWithheldOf: (ScoreboardRow) -> Boolean,
    remindable: (SportsLiveItem) -> Boolean,
    canWatchWith: (SportsLiveItem) -> Boolean,
    teamPairPool: (SportsLiveItem) -> List<SportsLiveItem>,
    teamPairSaved: (SportsLiveItem) -> Boolean,
    onWatchWith: (SportsLiveItem) -> Unit,
    onWatchWithTeam: (SportsLiveItem, SportsLiveItem) -> Unit,
    onChooseStream: (SportsLiveItem) -> Unit,
    onOpenGame: (SportsLiveItem, ScoreSnapshot) -> Unit,
    /** #846: Game preview on a card with no ESPN game yet: the page opens loading, then shows the preview or "No preview". */
    onOpenPendingGame: (SportsLiveItem) -> Unit,
    onOpenReplayGame: (SportsLiveItem, ScoreSnapshot) -> Unit,
    onToggleFollow: (SportsLiveItem, FollowTarget) -> Unit,
    onOpenDetail: (SportsLiveItem) -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    onToggleTeamReminder: (FollowTarget) -> Unit,
    onSaveForLater: (ScoreSnapshot) -> Unit,
    onRevealResult: (ScoreSnapshot) -> Unit,
    onOpenTeam: (SportsLiveTeamRequest) -> Unit,
    onHide: (SportsLiveItem) -> Unit,
    onToggleChannelFavorite: (SportsLiveItem, Boolean) -> Unit,
    onReport: () -> Unit,
    /** #686 stage B: Reveal result and Start over on a Replays card. */
    replayWayBack: SportsLiveReplayWayBack = SportsLiveReplayWayBack.None
) {
    val context = LocalContext.current
    var menuCardKey by menuCardKeyState
    var followedCardKey by followedCardKeyState
    var followedCardIndex by followedCardIndexState
    // Replays (P4): Game stats and the Team pages from the replay's strict ESPN game; no Follow there or on
    // Channels, whose More… is Watch with another game, Choose stream and Details.
    val replayGame = if (uiState.selectedTab == SportsLiveTab.REPLAYS) replayMatches[item.streamKey] else null
    val game = gameOf(item) ?: replayGame
    val followSides = uiState.selectedTab != SportsLiveTab.REPLAYS && !item.isChannel
    // Follow ‹team› only for sides matched to a real team (#134): the strict ESPN game's, else the team
    // directory's, named as ESPN names them; never a side read from the raw title.
    val targets = remember(item, game, uiState.selectedTab) {
        if (!followSides) emptyList() else FollowTargets.of(item, gameOf(item), homeFirst = gameOf(item)?.let { sportsLiveGameHomeFirst(item, it) } ?: false)
    }
    // "Not sure what sport? Hide this" (live.20): a row no source gives a sport lists Hide first.
    val untagged = remember(item) { SportsLiveUnidentified.isUntagged(item) }
    val hideFirst = sportsLiveHidesFirst(uiState.selectedTab, item, untagged)
    val alwaysPreview = sportsLiveAlwaysOffersGamePreview(uiState.selectedTab, item)
    val entries = sportsLiveMoreEntries(
        watchWith = canWatchWith(item),
        chooseStream = sportsLiveAutoPlayEligible(item),
        strictMatch = game != null,
        sides = targets.size,
        remindable = remindable(item),
        hide = sportsLiveOffersHide(uiState.selectedTab, item, strictMatch = game != null, followable = targets.isNotEmpty(), untagged = untagged),
        hideFirst = hideFirst,
        gamePreview = alwaysPreview
    )
    val watchWith = SportsLiveMoreEntry.WATCH_WITH in entries
    // live.26 item 4: a followed team's live game from Your teams, one press into dual screen beside this one.
    val teamPair = if (watchWith) SportsLiveSecondGame.teamPair(yourTeams, teamPairPool(item), teamPairSaved) else null
    val teamPairName = teamPair?.let { pair ->
        SportsLiveSecondGame.teamPairName(pair) { a, b -> context.getString(R.string.sports_live_matchup, a, b) }
    }
    val canRemind = SportsLiveMoreEntry.REMIND in entries
    val replayNow = System.currentTimeMillis()
    val replayWhen = if (uiState.selectedTab == SportsLiveTab.REPLAYS && !item.isChannel) {
        replayWhenText(item, replayNow, replayListDay(item, replayGame, replayNow))
    } else null
    val heading = rememberMoreHeading(item, boardRowOf[item.listKey] ?: stripRowOf(item.listKey), replayWhen)
    // #686 W1 / W3: a Replays game card hidden for this profile reveals here; one left part-way starts over here.
    val revealReplay = sportsLiveOffersReplayReveal(
        tab = uiState.selectedTab,
        item = item,
        mode = replayWayBack.mode,
        hidden = replayWayBack.hidden(item),
        savedMatched = game != null && protection.isSaved(game.eventId)
    )
    val replayStartOver = uiState.selectedTab == SportsLiveTab.REPLAYS && item.apiType != "series" && replayWayBack.resumeAt(item) != null
    // #154: per matched side, hidden for a followed team while "Remind me for my teams" is On.
    val teamReminderTargets = targets.filter { GameReminders.offersTeamReminder(reminders, followedTeams, it.event, it.side) }
    // Gone from the list (hidden), or followed under ★ My teams: focus goes to the card in its place.
    fun refocusAfter() {
        followedCardKey = item.listKey
        followedCardIndex = items.indexOf(item).coerceAtLeast(0)
    }
    // live.29 step 6b (#578): "Why “probably”?" on a Probably live / Probably ended row of the ESPN-first list.
    val whyProbably = uiState.truthStatuses?.takeIf { uiState.selectedTab == SportsLiveTab.LIVE_NOW }?.let { statuses ->
        sportsLiveWhyProbablyText(boardRowOf[item.listKey]?.status ?: statuses[item.streamKey], uiState.truthWhy[item.streamKey])
    }?.let { stringResource(R.string.sports_live_why_probably, stringResource(it)) }
    // #621 F4: the watched game's sheet says why its score is missing, as its stage does; never over the why line.
    val scoreOnVideo = boardRowOf[item.listKey]?.takeIf(scoreWithheldOf)?.let { stringResource(R.string.sports_live_score_on_video) }
    SportsLiveCardMenu(
        title = heading.title,
        status = heading.status,
        statusLive = heading.live,
        note = whyProbably ?: scoreOnVideo,
        sides = targets.map { it.label to it.isFollowed(followedTeams) },
        onWatchWith = if (watchWith) {
            {
                menuCardKey = null
                onWatchWith(item)
            }
        } else {
            null
        },
        onWatchWithTeam = teamPair?.let { pair ->
            {
                menuCardKey = null
                onWatchWithTeam(item, pair.item)
            }
        },
        watchWithTeamName = teamPairName,
        onChooseStream = if (SportsLiveMoreEntry.CHOOSE_STREAM in entries) {
            {
                menuCardKey = null
                onChooseStream(item)
            }
        } else {
            null
        },
        gamePreview = alwaysPreview || game?.state == ScoreState.PRE,
        onGameStats = when {
            SportsLiveMoreEntry.GAME_STATS !in entries -> null
            game != null -> {
                {
                    menuCardKey = null
                    if (replayGame != null) onOpenReplayGame(item, game) else onOpenGame(item, game)
                }
            }
            // #812, #846: no ESPN game for this card (yet): the page itself says loading, then the preview or no preview.
            else -> {
                {
                    menuCardKey = null
                    onOpenPendingGame(item)
                }
            }
        },
        onToggleFollow = { index ->
            menuCardKey = null
            refocusAfter()
            targets.getOrNull(index)?.let { onToggleFollow(item, it) }
        },
        onDetails = {
            menuCardKey = null
            onOpenDetail(item)
        },
        onDismiss = { menuCardKey = null },
        onToggleReminder = if (canRemind) {
            {
                menuCardKey = null
                onToggleReminder(item)
            }
        } else {
            null
        },
        reminded = canRemind && reminders.isReminded(item),
        teamReminders = teamReminderTargets.map { it.label to GameReminders.isTeamReminded(reminders, it.event, it.side) },
        onToggleTeamReminder = { index ->
            menuCardKey = null
            teamReminderTargets.getOrNull(index)?.let(onToggleTeamReminder)
        },
        // Watch later (no spoilers) (#151): a game with its strict ESPN match, on any tab but Channels.
        onWatchLater = game?.takeIf { !item.isChannel }?.let { event ->
            {
                menuCardKey = null
                if (protection.isSaved(event.eventId)) {
                    onRevealResult(event)
                } else {
                    onSaveForLater(event)
                    SportsLiveToasts.show(
                        SportsLiveToastKind.INFO,
                        context.getString(R.string.sports_live_watch_later_toast, heading.title),
                        context.getString(R.string.sports_live_watch_later_toast_line)
                    )
                }
            }
        },
        savedForLater = game != null && protection.isSaved(game.eventId),
        onRevealReplay = if (revealReplay) {
            {
                menuCardKey = null
                replayWayBack.onReveal(item)
                // The row shows no score either way: say it happened (and what it means outside the section).
                SportsLiveToasts.show(
                    SportsLiveToastKind.INFO,
                    context.getString(R.string.sports_live_replay_revealed_toast, heading.title),
                    context.getString(R.string.sports_live_replay_revealed_toast_line)
                )
            }
        } else {
            null
        },
        onStartOver = if (replayStartOver) {
            {
                menuCardKey = null
                replayWayBack.onStartOver(item)
            }
        } else {
            null
        },
        // Team page ‹team› (Decision 6): from the strict ESPN game, else (no game listed yet) from the team
        // directory, for pro leagues with ESPN's team id.
        teamPages = (
            replayGame?.let { event -> TeamPages.refsOf(event, homeFirst = false) }
                ?: gameOf(item)?.let { event -> TeamPages.refsOf(event, sportsLiveGameHomeFirst(item, event)) }
                ?: TeamPages.refsForCard(item)
            ).map { ref ->
                (ref.team.shortDisplayName ?: ref.name) to {
                    menuCardKey = null
                    onOpenTeam(sportsLiveCardTeamRequest(ref, uiState.selectedTab))
                }
            },
        onHide = if (SportsLiveMoreEntry.HIDE in entries) {
            {
                menuCardKey = null
                refocusAfter()
                onHide(item)
                // Where to undo it: the one place hidden titles are listed.
                SportsLiveToasts.show(
                    SportsLiveToastKind.INFO,
                    context.getString(R.string.sports_live_hidden_toast, heading.title),
                    context.getString(R.string.sports_live_hidden_toast_line)
                )
            }
        } else {
            null
        },
        hideFirst = hideFirst,
        // Channels phase 1: first in a channel's menu; the row keeps its place until the tab is opened again.
        favorite = boardRowOf[item.listKey]?.favorite == true,
        onToggleFavorite = if (item.isChannel && uiState.selectedTab == SportsLiveTab.CHANNELS) {
            {
                menuCardKey = null
                val wasFavorite = boardRowOf[item.listKey]?.favorite == true
                onToggleChannelFavorite(item, wasFavorite)
                if (wasFavorite) {
                    SportsLiveToasts.show(
                        SportsLiveToastKind.INFO,
                        context.getString(R.string.sports_live_channel_favorite_removed_toast, heading.title),
                        context.getString(R.string.sports_live_channel_favorite_removed_toast_line)
                    )
                } else {
                    SportsLiveToasts.show(
                        SportsLiveToastKind.FOLLOWED,
                        context.getString(R.string.sports_live_channel_favorite_added_toast, heading.title),
                        context.getString(R.string.sports_live_channel_favorite_added_toast_line)
                    )
                }
            }
        } else {
            null
        },
        onReport = if (SportsLiveMoreEntry.REPORT in entries) {
            {
                menuCardKey = null
                onReport()
            }
        } else {
            null
        }
    )
}

/** The Your teams strip's replay menu (#155, #58), moved out of [SportsLiveContent] as it was (#115 S2b). */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionCatchUpMenuHost(
    catchUpItems: List<CatchUpItem>,
    keptReplays: Set<String>,
    replayResume: Map<String, Long>,
    catchUpMenuKeyState: MutableState<String?>,
    onOpenCatchUpGame: (CatchUpItem) -> Unit,
    onMarkCatchUpWatched: (CatchUpItem) -> Unit,
    onToggleKeep: (CatchUpItem, Boolean) -> Unit,
    onStartOverCatchUp: (CatchUpItem) -> Unit
) {
    var catchUpMenuKey by catchUpMenuKeyState
    catchUpItems.firstOrNull { it.key == catchUpMenuKey }?.let { item ->
        SportsLiveCatchUpMenu(
            item = item,
            onOpenGame = {
                catchUpMenuKey = null
                onOpenCatchUpGame(item)
            },
            onMarkWatched = {
                catchUpMenuKey = null
                onMarkCatchUpWatched(item)
            },
            onDismiss = { catchUpMenuKey = null },
            fromYourTeams = true,
            kept = item.key in keptReplays,
            onToggleKeep = {
                catchUpMenuKey = null
                onToggleKeep(item, item.key in keptReplays)
            },
            onStartOver = if (item.key in replayResume) {
                {
                    catchUpMenuKey = null
                    onStartOverCatchUp(item)
                }
            } else null
        )
    }
}
