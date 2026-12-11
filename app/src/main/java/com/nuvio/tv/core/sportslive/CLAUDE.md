# Sports & Live core: single sources of truth (read first)

How to use this note (live.36, #1105):
1. Before writing logic here or in `ui/screens/sportslive`, find the rule below; call or extend it. A second copy = screens that disagree.
2. Search by name (`grep -rn "Symbol" app/src/main`), then read only that signature; do not read whole files.
3. In your plan/issue comment name the row you reuse (REUSE FIRST, tasks/live20-agent-rules.md).
4. New or moved rule: add or fix its row in THIS change (the verifier checks, like specs/). Feature behaviour lives in specs/sports-live/*.md.
5. Guard test "none yet" = nothing stops a copy; review by hand. `SportsLiveSingleSourceGuardTest NN` = the numbered guard test (allow-lists name the issue that removes each known copy; test 16 checks this note against the code). UI pieces: see `ui/screens/sportslive/CLAUDE.md`. Paths below are under `core/sportslive/`.

## Status, LIVE and "over"
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Game status | `GameStatus.kt:GameStatus` (+ `GameStatusText`) | the one answer for LIVE / Starting / Final on every view | decide status from `.isLive`, `ScoreState.` or `SportsLiveEndedGames.` in a view | SportsLiveStatusRatchetTest (counts per file) |
| Truth pass | `truth/SportsLiveTruth.kt:SportsLiveTruth.compute/at`, `truth/SportsLiveTruthHub.kt:SportsLiveTruthHub` | ESPN-first status of each game (TruthStatus, WhyCode, EndSignal) | recompute status in a screen or alert | SportsLiveStatusRatchetTest |
| Game key | `truth/GameKey.kt:GameKey` | identity of a game across surfaces | build keys from titles by hand | none yet |
| Over / next-game pick | `truth/SportsLiveTruthOver.kt:isOver` | games the pickers (Up next, dual, Second game) pass over | own "ended" test in a picker | SportsLiveSingleSourceGuardTest 01 |
| Ended (classic list) | `SportsLiveEndedGames.kt:SportsLiveEndedGames` (verdict, split, overKeys) | how a Live now game is found over; classic split | a view-local "probably ended" rule | SportsLiveStatusRatchetTest; SportsLiveSingleSourceGuardTest 01 |
| Game end / next move | `SportsLiveGameEnd.kt:SportsLiveGameEnd`, `SportsLiveEndCountdown`, `SportsLiveGameWatch` | "When a game ends" Move/Ask/Stay, expected end | own end timers in a player | none yet |
| Stated-date listing | `SportsLiveStatedDate.kt:SportsLiveStatedDate.notNow/isPast` | a title with its own date is never live on another day | read the date from titles elsewhere | none yet |
| Longest live run | `SportsLiveLiveDuration.kt:maxLiveMs/limit` | hide games an addon keeps live after they are over | hard-code a per-sport duration | none yet |
| Saved / unanswered rows (I2) | `GameLabel.kt:savedAs` (gated once in `ui/screens/sportslive/SportsLiveZapPanel.kt:groupPanelRows`, params `unanswered`/`unansweredAll`), `SportsLiveCalmOpen.kt:answered/newVisit`, `SportsLiveListSnapshot.kt:SportsLiveListSnapshots.restore` (age rules, text kept), `LiveScoresRepository.keptServedLocked` (disk copy never served) | what an unanswered row may draw: title, teams, art, start; a listing-only status reads Checking; this session's ESPN answer reads as it is | draw LIVE, score, clock, Ready, ended words or counts from the saved list or a disk score; patch rows after the build (group, sort, headers follow the gated status) | SportsLiveSavedMarksGuardTest |
| Held spine row | `scores/SpineHold.kt:SpineHold.apply`, `scores/SportsLiveSpine.kt:DemandScope/SpineDemand` | no LIVE flicker on one failed poll; which feeds a surface demands | poll feeds from a surface directly | none yet |

## Link verdict, link checks, pacing
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Link verdict | `SportsLiveLinkVerdict.kt:SportsLiveLinkVerdict.answer/media` | the one "is this link live" rule (start probe, kickoff, ended check) | a second probe-result interpretation | SportsLiveSingleSourceGuardTest 06 |
| Link check | `SportsLiveLinkCheck.kt:SportsLiveLinkChecker`, `SportsLiveManifestVerdict`, `SportsLiveSourceTrust` | manifest and link checks | fetch manifests ad hoc | SportsLiveSingleSourceGuardTest 06 |
| Live check | `SportsLiveLiveCheck.kt:SportsLiveLiveCheck`, `SportsLiveHlsPlaylist` | live-or-not for a link at kickoff | own playlist parsing | SportsLiveSingleSourceGuardTest 06 |
| Link marks / cause | `SportsLiveLinkMarks.kt:SportsLiveLinkMarks`, `SportsLiveLinkCause.kt:SportsLiveManifestDrm` | what a link did, why it failed | new failure vocabulary | none yet |
| Working links | `SportsLiveWorkingLinks.kt:SportsLiveWorkingLinks` | which links work per game (full, dual, zap) | per-screen working-link maps | none yet |
| Failover | `SportsLiveFailover.kt:SportsLiveFailover`, `SportsLiveRecoveryLadder.kt`, `SportsLiveStreamThresholds.kt` | auto-try policy, every stream limit in one place | literal timeouts in a player | none yet |
| Stream health | `SportsLiveStreamHealth.kt:SportsLiveStreamHealth` | one health model for full, dual, mini | a pane-local stall detector | none yet |
| Add-on pacing | `core/network/AddonHostPacer.kt:AddonHostPacer` (+ `AddonRequestPriority`) | every add-on request, by priority | raw HTTP to an add-on host from sports code | SportsLiveSingleSourceGuardTest 07 |
| Stream-host limiter | `SportsLiveHostLimiter.kt:SportsLiveHostLimiter` | polite link checks to stream hosts | a separate limiter | SportsLiveSingleSourceGuardTest 07 |
| Source budget/cooldown | `SportsLiveSourceBudget.kt`, `SportsLiveAddonBudget.kt`, `SportsLiveSourceCooldown.kt:keyOf` | catalog wait, per-add-on concurrency, rate-limit cooldown | log or persist an add-on URL (keys stay in memory) | LogRedactGuardTest (logs only) |
| Stream dedupe | `SportsLiveStreamDedupe.kt:dedupe` | a doubled link counts once | count links before dedupe | none yet |

## Scores, spoilers, held finals, replay gate
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Scores modes | `scores/ScoreSettings.kt:ScoresMode/ScoresChoice/ScoreSettings` | Show / Hide until reveal / Off | read the raw stored mode in a surface | SportsLiveBehindLiveGuardTest (player), SportsLiveHeldFinalGuardTest; SportsLiveSingleSourceGuardTest 02 |
| Spoiler surfaces | `scores/SpoilerPolicy.kt:SpoilerSurface/SpoilerPolicy.showsRow/visibility` | whether a result shows on a surface; a new surface = one line | `if (mode == ...)` per screen | SportsLiveSingleSourceGuardTest 03 |
| Protected games | `scores/SpoilerProtection.kt:SpoilerProtection.protects/revealed` | my-teams window, saved replays, reveals | own "protected" sets | none yet |
| Behind live | `scores/ScoreWatch.kt:ScoreWatch.isBehind/anyBehind/playerMode/masked` | hide scores while behind the live edge | read the Scores setting in the player directly | SportsLiveBehindLiveGuardTest |
| Score delay | `scores/ScoreDelay.kt:ScoreDelay.apply` (`withResultWithheld`) | the delayed, served score | serve a score ahead of the picture | SportsLiveHeldFinalGuardTest |
| Held final | `scores/HeldFinal.kt:HeldFinal.hides` | a final still held hides on every page | fetch ESPN finals and show them unheld | SportsLiveHeldFinalGuardTest |
| Replay lifetime | `scores/ReplayLifetime.kt:ReplayLifetime.keeps` | how long a replay stays (Your teams, Catch up) | own retention days | none yet |
| Catch up | `scores/CatchUp.kt:CatchUp.select`, `CatchUpRepository` | followed-team finals with a strict replay | show a score on a Catch up card | none yet |
| Delayed values | `scores/DelayedValues.kt` | delayed derived values (tags, alerts) | read live values for derived tags | none yet |
| Score cadence | `scores/ScoreCadence.kt:ScoreCadence` | how often a feed is polled, backoff | fixed poll intervals | none yet |
| Feed repositories | `scores/LiveScoresRepository.kt`, `scores/ResultsRepository.kt`, `scores/GameSummaryRepository.kt` | the only readers of ESPN feeds | call `EspnScoreProvider` from a screen | none yet |
| Score alerts | `alerts/ScoreAlertCadence.kt:ScoreAlertCadence.observe` | when a score or close-finish alert fires | alert from a raw score | none yet |

## Matching, names, time, days
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Card to ESPN game | `scores/ScoreMatcher.kt:ScoreMatcher` (`isStrongSide`; stated-sport veto `ScoreCard.statedSports` + `allows`, #1174) | match a listing to an ESPN event; never another sport than the card states | match by title text in a view; a second "names another sport" test | none yet |
| Matched events | `SportsLiveMatchedEvents.kt:SportsLiveMatchedEvents` | copies matched to one event merge | merge by addon title | none yet |
| Team names | `SportsLiveTeams.kt:SportsLiveTeams` (parse, normalise, matches, canonicalise, follows*) | sides of a game, "is this my team" | `split(" vs ")` or own lowercasing | SportsLiveSingleSourceGuardTest 10 |
| Title cleanup switch | `SportsLiveTitleCleanup.kt:TITLE_CLEANUP_V2` (+ `on`), `SportsLiveTitleNoise.kt:clean`, `scores/ScoreMatcher.kt:leagueHeadingTeam`, `scores/ScoreMatcher.kt:withoutTrailingLeague` (competition after a team, L1) | live.36 title cleanup (glued date, heading before a game, league heading for lists and merge) | read a league heading or a title date in another reader | none yet |
| Team aliases | `SportsLiveTeamAliases.kt:SportsLiveTeamAliases` | abbreviations to one team | a one-off alias for one game | none yet |
| Team identity | `identify/TeamIdentityRules.kt:nameKey/agree/hintSport`, `identify/TeamIdentifier.kt` | name keys, when two sides agree | new name-key function | SportsLiveSingleSourceGuardTest 10 |
| Sport kind / tags | `SportsLiveSportKind.kt`, `SportsLiveInferredSport.kt:infer`, `SportsLiveTags.kt:short/sportWord`, `SportsLiveLeagueTags.kt` | sport of a row and its short tag | tag text built in a screen | none yet |
| ESPN day | `scores/EspnDay.kt:EspnDay.of/window` | which ESPN scoreboard day to ask | device-zone day for a feed | SportsLiveSingleSourceGuardTest 09 |
| Game day | `scores/GameDay.kt:GameDay.of` | the day a game is listed under (Replays = Game page = Results) | `toLocalDate()` on a start | SportsLiveSingleSourceGuardTest 08 |
| Day/time parse | `SportsLiveTimeParser.kt`, `SportsLiveLocalTime.kt:localizeUtcStamps` | start stamps from addon text | parse times in a view | none yet |
| Upcoming window | `SportsLiveUpcomingWindow.kt` | which days a load sorts | sort all listed games | none yet |
| Tabs bucketing | `SportsLiveItemBucketer.kt`, `SportsLiveSharedBuckets.kt` | one bucketing of a load for tabs, Home, panel | bucket a load per surface | none yet |
| My games / follows | `SportsLiveMyGames.kt:isMine`, `scores/TeamFollows.kt:TeamFollows` | whose streams are checked ahead; follow rules | own "followed" test | SportsLiveSingleSourceGuardTest 12 |
| Channel vs game | `SportsLiveBroadcasters.kt`, `SportsLiveChannelBrands.kt`, `SportsLiveNonSport.kt` | is a title a channel, a placeholder or no sport | brand lists in a screen | SportsLiveSingleSourceGuardTest 11 |

## Alerts and shared test fakes
| Piece | file:symbol | Use it for | Never | Guard test |
|---|---|---|---|---|
| Alert engine | `alerts/SportsLiveAlertEngine.kt:SportsLiveAlertEngine/SportsLiveAlert` | every kickoff/score/full-time card | show an alert from a screen | SportsLiveSingleSourceGuardTest 14 |
| Alert truth window | `alerts/SportsLiveAlertTruth.kt:SportsLiveAlertTruth` (`SportsLiveAlertTruthRules`) | status for alerts from the truth pass | read status from raw scores in alerts | SportsLiveStatusRatchetTest (alerts/) |
| Kickoff holds / switch gate | `alerts/SportsLiveKickoffHolds.kt`, `alerts/SportsLiveAlertSwitchGate.kt` | wait for a live stream; stay or switch | switch without the gate | none yet |
| Reminders | `alerts/GameReminders.kt` | Remind me and opt-outs | a second reminder store | none yet |
| Debug flag | `BuildConfig.IS_DEBUG_BUILD` | fork debug behaviour | `BuildConfig.DEBUG` in fork files | SportsLiveDebugFlagGuardTest |
| Strings | `values/strings_sports_live.xml` | all Nuvio Live strings | edit upstream `strings.xml` | ForkStringsGuardTest |
| Test fakes (core) | `SportsLiveLinkFixtures`, `AlertFixtures`, `TeamLookupFixtures` (under `src/test`) | link, alert, team-lookup test data | copy a fake into a new test | SportsLiveSingleSourceGuardTest 15 |
