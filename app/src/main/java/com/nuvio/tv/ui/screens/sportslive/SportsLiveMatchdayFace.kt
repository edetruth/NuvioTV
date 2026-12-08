package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.navigation.SportsLiveClassicFace

/**
 * The Matchday look of the section (#321). M1: draws the Classic screen, so a preview forced on in a test or a debug build
 * never shows an empty screen; M3 replaces the body.
 *
 * Contract for the M3 screen. It must:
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
internal fun SportsLiveMatchdayFace(navController: NavHostController) {
    SportsLiveClassicFace(navController)
}
