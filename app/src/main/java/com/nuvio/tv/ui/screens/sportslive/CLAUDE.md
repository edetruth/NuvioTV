# Sports & Live UI: single sources of truth (read first)

How to use this note (live.36, #1105):
1. Before writing a screen rule, gate, status text, focus helper or card here, find it below; call or extend it. A second copy = screens that disagree.
2. Search by name (`grep -rn "Symbol" app/src/main`), then read only that signature; do not read whole files.
3. In your plan/issue comment name the row you reuse (REUSE FIRST, tasks/live20-agent-rules.md).
4. New or moved piece: add or fix its row in THIS change (the verifier checks, like specs/). Behaviour lives in specs/sports-live/*.md.
5. Guard test "none yet" = nothing stops a copy; review by hand. `SportsLiveSingleSourceGuardTest NN` = the numbered guard test (allow-lists name the issue that removes each known copy; test 16 checks this note against the code). Core rules: `core/sportslive/CLAUDE.md`. Paths below are under `ui/screens/sportslive/`.

## Status, links and truth in views
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Status words | `SportsLiveStatusText.kt:rememberGameStatusStrings/rememberScoreChipStrings` | strings for `GameStatusText` | write "LIVE"/"Final" text in a view | none yet |
| Card pill / meta | `SportsLiveCards.kt:rememberSportsLiveStateLabeler`, `SportsLiveStatePill` | LIVE / start-time pill on cards | own pill text or red badge | none yet |
| Live now truth rows | `SportsLiveTruthLiveNow.kt:rows/settleHolds`, `sportsLiveWhyText` | each row's GameStatus from the truth pass | read `ScoreState` or `.isLive` in a screen | SportsLiveStatusRatchetTest |
| Panel truth cut | `SportsLivePanelTruth.kt:panelTruthSplit/panelTruthItems` | live / just ended / finished in the player panel | re-split the panel list | SportsLiveStatusRatchetTest |
| Truth link checks | `SportsLiveTruthLinks.kt` | link verdicts and checks for the hub | a second check loop in a view model | none yet |
| Link marks UI | `SportsLiveLinkMarksUi.kt` (`SPORTS_LIVE_FAILED_LINK_ALPHA`), `SportsLiveLinkNames.kt` | stream lists' marks and link names | new failure wording or alpha | none yet |
| Ready badge | `SportsLiveReadyKeeper.kt`, `SportsLiveReadyBadge.kt` | "Ready" for my games | a per-screen readiness probe | none yet |
| Switch rule | `SportsLiveSwitchRule.kt:sportsLiveStepBeforeSwitch/sportsLiveZapStartFirst` | stay or go for Watch, pick, zap | a switch that skips the check | none yet |
| Playback request gate | `SportsLiveRequestGate.kt:SportsLiveRequestGate/sportsLiveMayPlay` | drop stale playback starts | an own generation counter | none yet |
| Resolve cache | `SportsLiveResolveCache.kt:SportsLiveResolveCache` | resolved best stream per game, shared by section/zap/dual | a screen-local resolve cache | none yet |
| Settled rows | `SportsLiveSettledRows.kt`, `SportsLiveListFocus.kt:sportsLiveFreeze` | nothing reorders unless the user acts | resort a shown list | none yet |
| Upcoming shown | `SportsLiveUpcomingShown.kt` | Upcoming as shown, focused started row kept | own upcoming filter | none yet |
| Winner bold | `SportsLiveWinner.kt:sportsLiveWinnerBold` | bold winner only while the result shows | bold from a hidden score | none yet |

## Spoilers, reveal and replay gate in views
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Replay gate | `SportsLiveReplayGate.kt:SportsLiveReplayGate.hides/hidesForAnyProfile` (`sportsLiveExcluded` in `SportsLiveReplayExclude.kt`; art and hero scenes a screen keeps: `SportsLiveHeldArt`, `SportsLiveSettledScene` there) | hide a replay whose result the profile hides, outside the section | own title test in Search/Library/Home | SportsLiveSingleSourceGuardTest 04 |
| Player mask | `SportsLiveExtraSources.kt:isMaskedInPlayer/masked` | the mask the player opened with; others read the gate | read the gate in the player or the mask elsewhere | SportsLivePlayerMaskGuardTest |
| Reveal-gated load | `SportsLiveRevealGate.kt:revealGatedLoad` | Game, Team, Player card pages load only when allowed | load a page before the gate | SportsLiveSingleSourceGuardTest 05 |
| Behind live (player) | `core ScoreWatch.isBehind/playerMode` via the player view model | scores while behind live | raw Scores setting in `SportsLive*ViewModel` | SportsLiveBehindLiveGuardTest |
| End card as drawn | `SportsLiveEndCard.kt:drawnIn/drawnBehind` (the OR rule, #1085) | full player and dual pane end card score + Box score at read | draw or act on the stored card's `mode`/`boxScore` | SportsLiveBehindLiveGuardTest |
| Held final | `core HeldFinal.hides` via results and page models | finals held by the delay | show ESPN finals unheld | SportsLiveHeldFinalGuardTest |
| Score block | `SportsLiveScoreDetails.kt`, `SportsLiveScoreboard.kt`, `SportsLiveScores.kt` | scoreline and "Score hidden" | draw a score without the gate | none yet |
| Hidden tags | `SportsLiveTags` (core) via rows | score-derived tags only where the score shows | a tag from a raw score | none yet (tests Live35HiddenTagsTest) |
| Catch Up today | `SportsLiveCatchUpToday.kt:catchUpTodayOf`, `SportsLiveCatchUp.kt:sportsLiveReplayTitle/sportsLiveMatchupTitle`, `SportsLiveResultsViewModel.kt:catchUpFinals`, `SportsLiveCatchUp.kt:rememberSportsLiveCatchUpToday` (the glue Matchday calls), `matchday/MatchdayCatchUp.kt` (pane, OK, word), `matchday/MatchdayCatchUpPane.kt` | Matchday Catch Up's score-free entries; a replay's title (ESPN matchup, else its own) | a score, note, clock or duration field on a Catch Up entry; an inline replay title; a score type in matchday/ | MatchdaySeamTest (Catch Up route), SportsLiveCatchUpTodayTest |
| Hover preview gate | `preview/SportsLivePreviewState.kt:sportsLivePreviewSpoilerSafe` (#1299) | whether a card's video may preview (Classic hover and Matchday's main card, #714): Show only, nothing protected, fail closed while unread | start a preview or decode a frame without it | none yet (SportsLiveViewModelTest 1299 and 714 cases) |
| Main card preview | `preview/SportsLiveMainCardPreview.kt:mainCardPreviewPlay`, `matchday/MatchdayStagePreview.kt:rememberMatchdayStagePreview` (#714) | Matchday main card's mode (poster / muted / sound) and its one player | a second player or mode rule in matchday/ | MatchdaySeamTest, MainCardPreviewTest |
| Matchday seam | `matchday/*`, `matchday/MatchdayStatus.kt` | Matchday look in own files, one score feed | raw score reads in Matchday | MatchdaySeamTest |

## Time and day bucketing, agenda
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Agenda days/times | `SportsLiveAgendaView.kt:gameDayText/agendaTimeText/replayTimeText`, `SportsLiveAgenda.kt:AgendaDay` | day names and start times shown to users | inline `DateTimeFormatter` + `systemDefault()` in a screen | SportsLiveSingleSourceGuardTest 08 |
| Panel start label | `SportsLivePanelLine.kt:panelStartLabel` | the player panel's start text | a second time formatter | SportsLiveSingleSourceGuardTest 08 |
| Day (core) | `core GameDay.of` | the day a game is listed under | local day maths per screen | none yet |
| Compute threads | `SportsLiveCompute.kt` | heavy rebuilds off the UI thread | `Dispatchers.Default` for list builds | none yet |

## Shared UI building blocks
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Tokens | `theme/SportsLiveTokens.kt:SportsLiveTokens` (Colors, Type, Size) | colours, type scale, sizes | literal sp/dp/colours; `labelSmall` (10 sp) | SportsLiveTypeFloorGuardTest; SportsLiveSingleSourceGuardTest 13 |
| Focus language | `theme/SportsLiveFocus.kt:SportsLiveFocus.ring/focusedFill/listRing/ringColor`, `SportsLiveFocus.WHITE_RING`, `SportsLiveButton` | the one focus ring, lift, button; the hidden white-ring code switch (#94, no Settings row) reaches list cards and the mini player through `listRing`/`ringColor` | a custom focus border, a theme ring read in a sports screen without `WHITE_RING` | SportsLiveSingleSourceGuardTest 13 |
| Cards | `SportsLiveCards.kt:SportsLiveListCard/SportsLiveDetailsPane` | list card and details pane | a second list card | SportsLiveMethodSizeGuardTest (size only) |
| Page parts | `SportsLivePageParts.kt:SportsLivePageSurface/Row/Heading/Message` | Game, Team, Player pages' rows | own focusable page row | none yet |
| State / skeleton | `SportsLiveStateCard.kt:SportsLiveStateCard/SportsLiveSkeletonRows`, `SportsLiveEmptyStates.kt` (`sportsLiveReminderAction`: Remind me on the empty card, Classic and Matchday) | loading, empty and error states | ad hoc empty text | none yet |
| Toast | `SportsLiveToastHost.kt:SportsLiveToastCard/SportsLiveToastHost` | the one toast card | a second toast surface | SportsLiveSingleSourceGuardTest 14 |
| Alert surfaces | `SportsLiveAlertSurfaces.kt`, `SportsLiveAlertsHost.kt` | where alert cards act; key dispatch | alert UI inside a screen | none yet |
| Chips / filter | `SportsLiveChips.kt:SportsLiveChipOk`, `SportsLiveFilterControl.kt` | filter chip OK behaviour | own chip OK rule | none yet |
| Column / list focus | `SportsLiveColumnFocus.kt`, `SportsLiveListFocus.kt:sportsLiveListEntryKey/sportsLiveKeepFocused`, `SportsLiveWholeInView.kt` | focus landing, scroll-into-view | `requestFocus` ad hoc | none yet |
| Keys | `SportsLiveOkKey.kt`, `SportsLiveHoldOk.kt`, `SportsLiveHeldKeyGuard.kt`, `SportsLiveShortPressKeys.kt`, `SportsLiveGameInfoKeys.kt` | OK, Hold OK, held-key swallow | raw KeyEvent handling for these | none yet |
| Dual key model | `dual/DualKeyModel.kt:dualKeyRoute` | what a key does in dual screen | per-pane key branches | none yet |
| Game identity | `SportsLiveGameIdentity.kt:GameSideIdentity` | a side's name, logo, followed state | name a side in a view | none yet |
| Sport labels | `SportsLiveSportLabels.kt` | My sports names in picker and chips | own sport display names | none yet |
| Safe area / debug | `SportsLiveSafeAreaFrame.kt`, `SportsLiveDebugProbe.kt` | debug-only overlays | ship them in release | SportsLiveDebugFlagGuardTest |
| Routes | `SportsLiveRoutes.kt`, `SportsLiveRouteGrace.kt` | route names, "unavailable" redirect | route strings typed inline | none yet |
| Test fakes (ui) | `src/test/.../ui/screens/sportslive/PanelTestSupport.kt` | player panel test setup | copy it into a new test | SportsLiveSingleSourceGuardTest 15 |
