---
type: feature-spec
title: Results (Sports & Live tab)
description: "The Results tab, finished games by day with league sections and a Jump to filter: day choice, spoiler hiding and reveals, the stage, and what OK does on a row."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:54:34Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveResults.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveResultsViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveResultsJump.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ResultsRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SportsResults.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SpoilerProtection.kt
---

# Purpose
Let the user check how games ended, one day at a time, without being spoiled against their wishes: scores the user
wants hidden stay hidden until they ask, and a hidden game can go straight to its replay.

# Where it appears
Sports & Live section, last tab. Data comes from ESPN (not from addons); the tab has no timer refresh. **Under Scores = Never
show the tab is not in the tab bar at all** (shown only once the setting is read, so it never flashes in), and a selected
Results tab redirects to Live now (`SportsLiveScreen`).

# What it shows
- **Header title** "Results - Yesterday < >": the day sits in the title; OK on an arrow steps a day older (<) or newer (>)
  (`resultsDayStep`; at either end the key moves focus on). Today and Yesterday are named only when ESPN's day (US Eastern)
  is also the device's day, else the date ("Sun 15 Nov"). An Earlier control opens the older days.
- **Opening day** (`defaultResultsDay`): Today once the user's sports have a final today, else Yesterday. Back after
  10 minutes away, or once ESPN's day has moved on, opens afresh (`resultsDayExpired`); a quick hop keeps the chosen day.
- **Today line**: on Today, "N games live now >" leads; OK opens Live now.
  It counts games in play and finals Live now still serves in play (the score delay's hold); a watched game's final held
  only while it is watched (Live now shows it Final) is not listed and not counted (#650 B1, `ResultsRepository.held`).
- **Jump to**: narrows the list to every league, Your teams, one of My sports' leagues, or Other sports (fetched only when
  asked for, when the jump needs them, or when a past day has nothing from My sports). Counts show under every Scores
  setting (a count is no score). Back returns to all leagues.
- **List** (400 dp): YOUR TEAMS first (gold), then My sports' league sections. A section of more than 8 games
  (`RESULTS_COLLAPSE_ABOVE`) collapses to its first 5 (`RESULTS_SHOWN_COLLAPSED`) and a dashed "+ N more <league> games" row;
  OK lists the rest. Followed teams that did not play (at most 9, `RESULTS_NOT_PLAYED_MAX`) sit on compact lines of 3 teams
  (logo, code, next game, or "No game" / "Didn't play"); more than 3 collapse to "N of your teams didn't play >". Only teams followed from ESPN (by id) can read "didn't play".
- **Row**: two sides with logos (winner in bold), stacked scores, note ("Final", "FT", "Final - OT", "FT - Pens"), a green
  Replay pill when a strict replay match exists, a gold bar for a followed team.
- **Stage** (360 dp): drawn matchup, the final score or "Score hidden" with why and how to reveal, "Final - NBA - Yesterday",
  then **Watch replay** (a strict replay match) and **More...** (Game page, Reveal, Team pages, Follow, Watch later, Report a
  problem last). Individual sports have no stage buttons (golf lists its top five on OK).
- **Empty Today**: before 06:00 local it says last night's games are under Yesterday; later "No finals yet"; both offer
  "See yesterday's results".

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | row by row; Up from the top goes to the date, then the tab |
| Left / Right | row | to the previous / next league section's first game (Right from the last league enters the stage) |
| OK | row | opens the Game page, carrying the strict replay match and whether the score already shows |
| OK | row that reads "Watch replay" | plays the replay (see Rules) |
| OK | golf row | folds or unfolds its top five (never while hidden) |
| OK | "+ N more" / "N teams didn't play" | expands the section |
| Hold OK | row | the card menu; here Follow / Team page, Watch later, Reveal all for this day, Report last |
| Back | list or stage | with a Jump to narrowing active, returns to every league first; else focus goes to the tab |

# Rules
- Why a score is hidden (`resultHiddenReason`, the one rule for a row and for replay link names): **SAVED** (Watch later),
  **YOUR_TEAM** (a followed team played and "Hide my teams' results" is on, until revealed or watched), **SETTING**
  (Scores Off, or Hide until I reveal and not yet revealed). See [Scores modes](/sports-live/scores-modes.md).
- Under Hide until I reveal a row reveals after it stays focused, only after a key press inside the list: entering the
  list, coming back from a replay or the Game page, or a jump never starts a reveal (`ResultsRevealGuard`). A D-pad press
  inside the list starts the focused row's dwell even when focus cannot move (a lone row); OK or opening a row stops a
  pending dwell (#553, `teamListKeyDown`). Protected
  (saved / your team) rows are never revealed by focus.
- A hidden result counts as today's for 36 h from its start (not the calendar), so late West Coast games stay protected.
- A row that is protected, has a strict replay and is a team game reads only "Watch replay" and OK plays it: for Watch
  later with no time limit, for your team's game for the last 36 h. Otherwise OK opens the Game page.
- A followed team's "next game" is left out while its last result is hidden (a next game would imply a win).
- A wrong score is worse than none: a game that fails strict ESPN matching gets no Replay pill and no replay button.

# Related specs
* [Game page](/sports-live/game-page.md)
* [Replays](/sports-live/replays.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Team page](/sports-live/team-page.md)

# Known gaps
* The Earlier control opens days 2 to 6 back (`SportsResults.EARLIER`); Results never goes further than 6 days.
* The Game page's own reveal behavior is in its spec.
