---
type: feature-spec
title: Game page
description: The page for one game: header and hero score, action row, the Game / Box score / Standings / Highlights tabs, how scores stay hidden, loading and refresh, and where it opens from.
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T18:20:00Z" }
verified_against: 00cb0dc22e862fb540ff4ed08d018b69d557b5b6
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameBody.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameActions.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePageStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/GameSummaryRepository.kt
---

# Purpose
Show everything about one game (score, box score, standings, highlights) and let the user watch it, be reminded of it or
reveal its score, never giving the result away before the user chooses.

# Where it appears
Opened from: OK on a Results row; OK on a Just ended row with an ESPN-ended match (Live now); the card menu's **Game stats**
(strict ESPN match only); the player panel's **Game stats** (Back returns to the player, which resumes); a replay's
**Game stats**; the Catch up row (always spoiler-safe). Also from a team page's games (unverified: list of every caller).

# What it shows
- **Header** (centred, no card): each team a column with a 110 px logo, short name (40 px, shrinks to 32 px, never wraps) and
  record; between them the 96 px score, the status ("Final - Sat 15 Nov", the live clock in red, or the local kickoff) and
  the venue. The page names the home team first when the card it was opened from does; Results rows are away first.
- **Action row**: a PRIMARY, then secondary buttons, then **More...** (always last: Follow per team, Watch with another game,
  Team pages, Details) (`gameActions`):
  - live game a card plays: **Watch**; upcoming and remindable: **Remind me**; a game with a replay: **Watch replay**;
  - scores hidden: **Watch replay** leads when there is a replay, else Remind me (upcoming) or **Reveal score**; Reveal stays
    beside it;
  - a revealed final with no replay: only More....
- **Tabs** (text, selected on focus; empty ones are hidden): **Game**, **Box score**, **Standings**, **Highlights**.
  - Game: the linescore (soccer adds scorers), Top performers 2 x 2 (the first side's players left), Team stats bars.
  - Box score: per team and category a table with a focusable row per player and Totals; columns sized to the widest value.
  - Standings: the game's teams' divisions or conferences (two side by side); the entry focus is on the game's team's row; OK on
    a row opens its Team page.
  - Highlights: "Watch all highlights" then one row per clip; OK plays. Reached only once the score shows (titles and
    thumbnails give results away).
- **Hidden scores**: a calm card over greyed placeholders ("reveal" note; a replay note when one exists); no score, record,
  ending or clips. It takes no focus; the action row holds it.
- **Load failure**: the shared state card, left aligned, **Try again** focused ("Trying..." while it runs; a second failure
  leaves the card as it is).

# Actions
| Key | State | Does |
|---|---|---|
| Left / Right | tabs | step between tabs; stop at the ends; the body never switches section |
| Up / Down | body | every row of the body takes focus, so Down always scrolls |
| OK | action button | acts (Watch, Remind, Watch replay, Reveal score, More...) |
| OK | top performer / Box score row with a Player card | opens the [Player card](/sports-live/player-card.md) (pro leagues with an ESPN athlete id only) |
| OK | Standings row | opens that team's page |
| OK | highlight row | plays the clip; Back returns to the same row |
| Back | any | returns to where the page was opened |

# Rules
- Scores shown or hidden follow [Scores modes](/sports-live/scores-modes.md): Off makes no request until Reveal; Hide shows
  the score only if the opening row had it revealed; spoiler-safe opens (Catch up, a replay's page) keep it behind **Reveal
  result** whatever the setting; a protected game (Watch later, your team with "Hide my teams' results") is hidden too.
- One ESPN summary per page, through `GameSummaryRepository`: finals cached for good, a live game at most 30 s old, refreshed
  every 30 s only while the page is visible and the game is live. A summary not final shows only once the score delay has passed.
- Follow writes the profile's My teams list.
- Works with the D-pad alone; no tab or action needs another key.

# Related specs
* [Results](/sports-live/results.md)
* [Team page](/sports-live/team-page.md)
* [Player card](/sports-live/player-card.md)
* [Scores modes](/sports-live/scores-modes.md)

# Known gaps
* Unverified: the complete list of callers, the Details sheet's content, and how soccer's lineups and timeline (see
  `SportsLiveTimeline.kt`, `SportsLiveLineup.kt`) appear on the Game tab.
