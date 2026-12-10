package com.nuvio.tv.ui.screens.sportslive

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.navigation.SportsLiveClassicFace
import com.nuvio.tv.ui.navigation.openSportsLivePlay
import com.nuvio.tv.ui.navigation.openSportsLiveTarget
import com.nuvio.tv.ui.screens.sportslive.matchday.MatchdayScreen
import com.nuvio.tv.ui.screens.sportslive.matchday.matchdayGuideBackLeaves

/**
 * The Matchday look of the section (#321): the Live Now poster stage and shelves ([MatchdayScreen], M3, #262), and today's
 * screen behind its Full guide button, so Upcoming, Results and Channels lose nothing. Back from the guide returns here.
 *
 * Contract the Matchday screen keeps (a test pins the parts the JVM can see):
 * 1. call SportsLiveMiniPlacement.enterSection / leaveSection, otherwise the mini player on this route stays hidden but audible;
 * 2. call viewModel.onScreenVisible on resume, pause and dispose;
 * 3. host SportsLivePlayHost and call startZapSession before playing, otherwise Back starts no mini player;
 * 4. use TrackLiveScores with SCREEN_SECTION, and treat a null Scores mode as hidden;
 * 5. get its view models by plain hiltViewModel(), so both looks share the same engine (a test pins it).
 * M2 (#266) adds, for M3:
 * 6. call rememberSportsLiveScoreFeed and PublishSportsLiveBoardScores (SportsLiveScores.kt): without them no game is ever confirmed live;
 * 7. on entry call selectTab(LIVE_NOW), selectFilter(null) and closeMoreLive(): the shared view model may still be on Classic's tab or chip,
 *    and matchdayHubOf would stay Loading;
 * 8. draw scores only from row.chip / row.tennis, never from the status's raw event;
 * 9. when ESPN's answer drops out a game goes LIVE to Probably live: change its badge in place, do not move the card (brief 7.8);
 *    check Back from the player on the TV.
 */
@Composable
internal fun SportsLiveMatchdayFace(
    navController: NavHostController,
    viewModel: SportsLiveViewModel = hiltViewModel(),
    resultsViewModel: SportsLiveResultsViewModel = hiltViewModel()
) {
    // Kept across the player: Back from a game started in the guide lands in the guide again.
    var fullGuide by rememberSaveable { mutableStateOf(false) }
    var backFromGuide by remember { mutableStateOf(false) }
    // Back leaves the guide only when it has no sub-view of its own open (More live, channel browse, narrowed Results): its own
    // handler closes that first (#1011). Decided by matchdayGuideBackLeaves from the shown tab's state.
    val guideState by viewModel.screenState.collectAsStateWithLifecycle()
    val channelBrowse by viewModel.channelBrowse.collectAsStateWithLifecycle()
    val results by resultsViewModel.uiState.collectAsStateWithLifecycle()
    // Upcoming day bar focus, hoisted from the guide screen (#1152): Back there moves focus to the list, it does not leave.
    val dayBarHasFocusState = remember { mutableStateOf(false) }
    val leaves = matchdayGuideBackLeaves(
        guideState.selectedTab, guideState.moreLiveOpen, channelBrowse != null, results.jump != null, dayBarHasFocusState.value
    )
    if (fullGuide) {
        SportsLiveClassicFace(navController, dayBarHasFocusState)
        // Registered after the guide's own handlers, so it wins: Back from the guide returns here in one press. Without this the
        // guide's list took Back first and only moved focus to its tab row, so Matchday needed a second press (#1002).
        BackHandler(enabled = leaves) {
            backFromGuide = true
            fullGuide = false
            dayBarHasFocusState.value = false
        }
    } else {
        MatchdayScreen(
            onPlay = navController::openSportsLivePlay,
            onPlayTarget = navController::openSportsLiveTarget,
            onOpenAddons = { navController.navigate(Screen.AddonManager.route) },
            onFullGuide = { fullGuide = true },
            startOnFullGuide = backFromGuide
        )
    }
}
