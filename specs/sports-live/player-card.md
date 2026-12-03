---
type: feature-spec
title: Player card
description: "One player's card: header, season tiles, last 5 games; which players have one, where it opens from, and how Scores settings and spoiler-safe openers hide the last games."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:55:05Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlayerCardScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlayerCardViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/PlayerCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/PlayerCardRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SpoilerPolicy.kt
---

# Purpose
Answer "how has this player been playing" from a game or team page, without revealing results the user has hidden.

# Where it appears
Opened by OK on a Top performer or a Box score player in the [Game page](/sports-live/game-page.md), or on a Leader in the
[Team page](/sports-live/team-page.md). Offered only for a player with an ESPN athlete id in a supported league: NBA,
WNBA, NFL, NHL, MLB, soccer (not college soccer), college basketball and college football. Others do nothing on OK.

# What it shows
- **Header** (no card): the headshot (70 dp) only when ESPN has one and it loads (else the name moves left, no empty
  circle), name (bold page-title style), position and number, team, and a bio line (height, weight, experience) when ESPN gives it.
- **Last games** (left column, up to 5, newest first): focusable 32 dp rows: date, "@ Lions" or "vs Lions" (ESPN's own home/away
  word: "vs" at home and at a neutral site, the same as the [Team page](/sports-live/team-page.md)) with the
  opponent's logo, the result ("W 135-123", winner first as ESPN) and the player's key stat line (three stats).
- **Season tiles** (right column, up to 6, two a row, not focusable): a caps label ("PTS") over a tabular value ("19.5").
- A failed bio is not kept, so the next open tries again; a failed game log leaves the card without last games.
- **Failure**: the shared state card with Try again focused ([Game page](/sports-live/game-page.md)).

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | last games | row by row; the first game takes focus when the card opens |
| OK | a game row | nothing: the rows are focus stops so the page always shows where focus is (and Hide reveals by focus) |
| OK | a protected game row (Watch later, your team's) | a menu with **Reveal result** (#550): the row shows at once and the game's protection ends for good on every surface; the row's line meanwhile says why it is hidden |
| OK | **Reveal all** / **Reveal last games** | reveals (Reveal all when the whole card is hidden under Off; Reveal last games when only the games are); it takes focus while shown |
| Back | any | returns; the page that opened the card puts focus back on the leader or performer |

No Back button and no key hints on the card: the Back key returns.

# Rules
- Requested only once the card is open (never in the background); kept in memory for 10 minutes (up to 20 cards); the
  athlete and game log load in parallel.
- **Scores** (`SpoilerSurface.PLAYER_CARD`, [Scores modes](/sports-live/scores-modes.md)): Show: everything. Hide until I
  reveal: season tiles show; each game's result and line shows once its row has held focus for 1 s after a D-pad press in the list
  (#549: Results' dwell and key guard, so arriving on the first row or passing rows with Down shows nothing); it stays
  shown while the card lives
  (matrix in [Scores modes](/sports-live/scores-modes.md)). Off: no request and no games until Reveal.
- A **spoiler-safe opener** (a Game page opened from Catch up, a replay's page, a Team page with a protected last result) keeps
  the last games behind Reveal even under Show.
- A **protected game** (Watch later, or a followed team's game under the my-teams switches, [Scores modes](/sports-live/scores-modes.md)) never shows by focus or Reveal; its row reads "Hidden · Watch later · OK to reveal" or "Hidden · your team · OK to reveal" across the result and line columns, and only Reveal result lifts it (marking the final seen, so its replay leaves Catch up). Closing the menu puts focus back on that row. Both sides are matched as ESPN names them: the player's team by its ESPN id, the opponent by id or full name ("Brooklyn Nets", not "Nets"). Protection lasts 48 h after the start for your teams, 7 days after saving for Watch later (Scores modes).
- A last game whose final the **score delay** still holds (the held-final gate of Results and the Team page, `ResultsRepository.heldFinals`) stays hidden, with no focus reveal and no Reveal result, until it is due or the card's Reveal (#632, #646); so does a game the lists still serve as in play, as on the Team page (#632 B2). Only a Reveal pressed on the card shows it, never the Reveal or Scores Show the card was opened with, so under Show a held row waits until it is due (when the viewer stops watching), as on the Team page (#651). Under Real-time scores nothing is held (owner 2026-12-03).
- An opener that already shows the score (Show, or revealed, and none protected) makes the card start revealed: no second
  Reveal (`revealed` in the request).
- **After process death** the request is gone: the card goes straight back (`onBack`).
- Works with the D-pad alone.

# Related specs
* [Game page](/sports-live/game-page.md)
* [Team page](/sports-live/team-page.md)
* [Scores modes](/sports-live/scores-modes.md)

# Known gaps
* OK on an unprotected last-game row does nothing, although the row looks like Team page's Last 5 (which opens the Game page); filed as a UX follow-up.
* Code comment that contradicts the code (follow-up): `SportsLivePlayerCardViewModel` says under Hide until I reveal "the
  last games wait for Reveal"; the screen shows each after the focus dwell (the screen's own header says so).
