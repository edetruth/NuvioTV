---
type: feature-spec
title: Team page
description: "One team's page: header and Follow, Next games, Last 5 results, Leaders; which teams have one, how Scores settings and protected games hide results, and where it opens from."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:54:57Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTeamScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTeamViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/TeamPage.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/TeamPageRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveMoreSheet.kt
---

# Purpose
Give a followed (or curious-about) team a home: its record and standing, what it plays next, how it did lately and its
season leaders, with a one-press Follow.

# Where it appears
Opened from the card menu (Teams..., Team pages), a Results row's More... / menu, the Game page's More... and Standings rows,
and the Follow flow. It is offered only for pro or major teams ESPN serves a team feed for (below). A team page opened
from a Replays card, or from a spoiler-safe Game page (Catch up), is itself spoiler-safe.

# What it shows
- **Header** (no card): logo (70 dp), league in caps ("NFL"), name (the bold page-title style), one 14 sp line "record - standing - streak - home".
  **Follow** is the primary; once followed it reads "Following" with a gold star and becomes secondary. Under Scores Off,
  **Reveal** is primary and Follow sits beside it. First focus is on content, not on Follow (#561: a reflex OK must not
  change My teams, alerts and spoiler protection; as the Player card, whose first game row takes focus): the first Next
  game row, else the first Last 5 row (`teamFirstFocus`). While the games load the header holds focus and the first row takes
  it on arrival, unless the user has moved; a team with no game rows at all keeps focus on the header. Try again recovery lands on the
  first game too. Under Off, Reveal keeps first focus; the failure card keeps it while shown.
- **Next games** (left, up to 4; a live game first): date and time, "vs Pacers" / "@ Celtics" with the opponent's logo ("@" only when the team travelled: a neutral-site game, ESPN's
  `neutralSite`, reads "vs" for both sides, as ESPN's own game log and the Player card do, #560). OK
  (`upcomingAction`) plays a live game that has a card; toggles the reminder (Remind me / Cancel reminder) of an upcoming one
  that can be reminded: the card's reminder when there is a card, else the ESPN game's own (matched by its sides at
  kickoff); else opens its Game page. A card is attached only when both teams match strongly and the time window fits; a tie
  gives none (a wrong game is worse than none).
- **Last 5** (left, up to 5): date, opponent, "W 31-13" (a win in bold white), with " OT" / " 2OT" / " SO" / " F/13" after
  a game that went past regulation (the Player card's rule, #560), and the Replay pill on a strict replay match. The
  pill's room is kept only while some row has a replay, so opponent names get the free width (#561). OK opens the Game page.
- **Leaders** (right, up to 3): the name as headline over "Passing - 2,330 yds". OK opens the [Player card](/sports-live/player-card.md).
- **Failure**: the shared state card with Try again focused.

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | rows | every row takes focus, so Down always scrolls |
| OK | Follow / Following | follows / unfollows (writes the profile's My teams list) |
| OK | next game | Watch (live) / toggle reminder / Game page |
| OK | last result | the Game page |
| OK | leader | the Player card |
| Back | any | returns; focus comes back to the row that opened a page |

# Rules
- **ESPN-first list** (live.29 step 7c, #524; classic unchanged): a Next game with a card the truth pass judges on that
  ESPN game is red ("● Live") only while the pass serves it in play too (`GameStatus.redWithTruth`, the Game page's rule);
  a card the lists read Probably live or Checking shows its date and time, no red. Other next games read the team feed.
- Loaded when the page is on screen through `TeamPageRepository` (cached 10 minutes, finals also on disk); never polls.
- **Scores** (`TeamPageSpoilers`, see [Scores modes](/sports-live/scores-modes.md)): Show: everything. Hide until I reveal:
  record and standing show; a last result shows once its row has stayed focused for 1 s, and only after a key press in
  the list (#538: Results' own `ResultSpoilerReveal` dwell and `ResultsRevealGuard`), so pressing Down through Last 5
  shows nothing and a page that opens, or focus that comes back, on an older game gives nothing away. A revealed row
  stays revealed while the page is open; focus leaving the list, a next game taking focus, OK opening the Game page or
  the page going off screen stops a pending reveal. Only a D-pad press arms the guard, and each one starts the focused
  row's dwell, so a lone or edge Last 5 row can still reveal; any other key (OK, Back, volume, media) stops a pending
  dwell, so OK held late in it never reveals the row before the Game page opens. A held Down arms the guard too (its key
  handler sits ahead of the D-pad repeat throttle). Dwells count only while the row reveals on focus: under Show, Off,
  spoiler-safe or for a protected game nothing is kept for a later switch to Hide, an unfollow or the protection
  ending; a setting or Reveal change stops a pending dwell.
  OK opens the Game page revealed exactly when the row shows its result. See the matrix in
  [Scores modes](/sports-live/scores-modes.md). Off: nothing is requested and nothing shows until Reveal.
- A last result of a protected game (Watch later, or your team's with "Hide my teams' results") never shows, whatever the
  page's Reveal. If any of the last results is protected, a Player card opened from here is spoiler-safe too.
- Which teams have a page (`TeamPages`): NBA, NFL, NHL, MLB, WNBA, college basketball (men's and women's) and college
  football, and the clubs of the English, Spanish, Italian, German, French and US top soccer leagues. Cups, internationals and
  individual sports have none.
- A last result whose game the lists still serve as in play (the score delay holds its final back) shows no result and no record line until they serve the final, though ESPN's schedule already lists it final (`SportsLiveTeamUiState.inPlay`, #361). It also waits on the score delay's own held-final gate, the one Results and Catch up use (`ResultsRepository.heldFinals`: a just-ended final is held until first seen + the delay), so it stays hidden when no list tracks the game any more, and shows when due or on the page's Reveal (#361 C3, #646). The gate starts when the live scores first served the final (#646): a final Live now already shows is due here at once, one Live now still holds is due at the same moment, and only a final no feed has served is held from now. Reveal shows a held final at once. The Game page's summaries already waited out the delay (G9 tests), so its box score needed no change.
- A game that stayed "scheduled" 6 h past its start is left out of Next games (ESPN never updated it).
- Follow follows by ESPN's name, id and league, the same as on the Game page and Results.
- **After process death** the page's team is gone: it goes straight back (`onBack`).

# Decisions
- The Last 5 Replay pill's column is a minimum width (64 dp), not a fixed one, so the full word shows at any font scale and names keep their room; while the mini player's "Playing" chip is on, the header starts 40 dp lower, below the chip even when focused (2026-11-26, #600; for the user's TV check)

# Related specs
* [Game page](/sports-live/game-page.md)
* [Player card](/sports-live/player-card.md)
* [Results](/sports-live/results.md)
* [Settings](/sports-live/settings.md)

# Known gaps
* The Team search entry ("+ Add a team") is specified in [Settings](/sports-live/settings.md) and [Setup](/sports-live/setup.md); the
  page itself opens from the entry points listed above.
* Code comments that contradict the code (follow-ups): the doc of `TeamPages.teamFeedOf` says college, women's leagues
  have no Team page, but the `PRO` map lists them (since live.20 BUG12); `TeamPageSpoilers`' header says under Hide
  until I reveal the last results "wait for Reveal", but `showsResult` shows each once its row's 1 s focus reveal
  lands (#538).
