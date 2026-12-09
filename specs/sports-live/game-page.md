---
type: feature-spec
title: Game page
description: "The page for one game: header and hero score, action row, the Game / Box score / Standings / Highlights tabs, how scores stay hidden, loading and refresh, and where it opens from."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:54:46Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameBody.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameActions.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGameViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePageStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/GameSummaryRepository.kt
  - resource: issue:#252
  - resource: issue:#651
---

# Purpose
Show everything about one game (score, box score, standings, highlights) and let the user watch it, be reminded of it or
reveal its score, never giving the result away before the user chooses.

# Where it appears
Opened from: OK on a Results row; OK on a Just ended row with an ESPN-ended match (Live now); the card menu's **Game stats**
(strict ESPN match only); the player panel's **Game stats** (Back returns to the player, which resumes); a replay's
**Game stats**; the Catch up row (always spoiler-safe). Also from a team page's Next games and Last 5, and from Standings rows.

# What it shows
- **Header** (centred, no card): each team a column with a 55 dp logo, short name (20 sp, shrinks to 16 sp, never wraps) and
  record; between them the score (a 56 dp slot), the status ("Final - Sat 15 Nov", the live clock in red, or the local kickoff) and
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
  the score only if the opening row had it revealed and the game had started (an upcoming card rested on opens hidden:
  Preview without form or head-to-head, Reveal asked once it kicks off while open, #888; a delayed or unknown game opens hidden too); a spoiler-safe or protected
  upcoming page also hides both teams' records and places, as the Team page does (#888 B4); a game opened from a Team page
  whose last results include a protected one is spoiler-safe too when it has no score to reveal (not yet started), so its
  records and places stay hidden as on the page it came from (`teamGameRequest`, #914; a finished or live game keeps the page's own flag); spoiler-safe opens (Catch up, a replay's page) keep it behind **Reveal
  result** whatever the setting; a protected game (Watch later, your team with "Hide my teams' results") is hidden too.
- One ESPN summary per page, through `GameSummaryRepository`: finals cached for good, a live game at most 30 s old, refreshed
  every 30 s only while the page is visible and the game is live. A game ESPN reports as not started shows its Game preview at once, with no hold (#811; a preview has no result): the page asks again at the scheduled start and every 30 s for 30 min after, and a game still called upcoming 5 min past its start counts as started (#826). A failed fetch never freezes the page (#890): unless the page already shows a final, it asks again at the next 30 s refresh (an upcoming page at kick-off included), so the failure card also clears on its own once the service answers. Any other summary not final shows only once the score delay has passed, the delay the lists apply at that moment (longer while video plays behind live, #643). A final the score delay still holds (the held-final gate of Results, the Team page and the Player card, `ResultsRepository.heldFinals`) shows nothing of its result, header included, until it is due, until Reveal; a page opened on a game not final holds a final summary that arrives first until the cards release it (#632 B1). On a page opened on a game not final, the hold is decided on the summary shown, never on the fetch that brought it (#764): a final shown stays hidden until the gate says it is not held (asked as it shows, then again at each answer's due time while the page shows, 15 s while the game is watched; a failed read holds 15 s), so leaving the page and coming back before the final is due cannot show it early; until the final is the summary shown, the delayed live score shows, as on Live now. The gate starts when the live scores first served the final (#646): a final Live now already shows is due here at once, one Live now still holds is due at the same moment, and only a final no feed has served is held from now. Reveal shows a held final at once. A held final waits for a Reveal pressed on this page, never for the Reveal or Scores Show state the page was opened with (every Game stats entry under Show opens revealed), and the gate holds a final while Live now does, a game being watched included, except under Real-time scores, which hold nothing (#650, #651). **Behind live (#1049, owner 2026-12-08; model Q1 (a)):** while the game on this page is the one being watched and the viewer is behind live (a player paused, or more than 10 s behind its live edge: `ScoreWatch.isBehind`, the rule of the player's #739 hold, read through `ScoreWatch.behindOnWatched` / `LiveScoresRepository.behindWatched`), the header and the sections hold the score, clock and stats (`SportsLiveGameUiState.showsScore`, derived on read), under any Scores mode, Real-time included. The game being watched is the playing cards' last match (the source of every surface's watched-game hold), so the hold stays with the mini player under the page and no screen collecting scores; the page is not settled (no score drawn) before this is read once. The action row offers Reveal labelled "You're behind live: reveal anyway" (no dead end), except on a protected or spoiler-safe page, which keeps "Reveal result" (it ends the protection for good); a Reveal pressed while behind shows until the viewer is back at live, and a Reveal pressed at live does not outlast a later pause. A game not on a player is never held; back at live the normal rule applies at once.
- Follow writes the profile's My teams list.
- **Watch with another game** on a live game's page pairs at once (`SportsLiveSecondGame` through `watchWithSession`), unlike the
  card menu's picker ([Dual screen](/sports-live/dual-screen.md)).
- **Under Scores = Never show** the Game page is offered no "Game stats" entry on Live now, Home or the panel (no ESPN match is
  kept); it opens from Team page and Standings rows and requests nothing until Reveal ([Scores modes](/sports-live/scores-modes.md)).
- **After process death** the request is gone: the page goes straight back (`onBack`).
- **ESPN-first list** (live.29 step 7c, #524; classic unchanged): opened from a card the truth pass judges on this very ESPN
  game (`gamePageTruthStatus`), the header's red dot follows the list: red only while the summary has it in play and the
  pass serves it in play; a card the list reads Probably live or Checking shows its clock in grey. Opened from Results, the
  Agenda, Upcoming or a replay (no judged card), or a card attached to another game, the page's own summary decides, as
  before. The summary keeps the details: it is held by the same score delay as the lists (G9 check), but it does not feed
  the truth pass yet.
- Works with the D-pad alone; no tab or action needs another key.

# Decisions
- Pre-game Preview hides last-5 results and head-to-head scores under Hide until I reveal until revealed (2026-11-23, #252)
- A held final (a watched game) stays held under Scores Show too, until the viewer finishes watching or presses Reveal on the page (owner 2026-12-02, #651); never under Real-time scores (owner 2026-12-03, #650 #651)

# Related specs
* [Results](/sports-live/results.md)
* [Team page](/sports-live/team-page.md)
* [Player card](/sports-live/player-card.md)
* [Scores modes](/sports-live/scores-modes.md)

# Known gaps
* Not yet read from code: the Details sheet's content, and how soccer's lineups and timeline (see
  `SportsLiveTimeline.kt`, `SportsLiveLineup.kt`) appear on the Game tab.
