---
type: feature-spec
title: Player live games panel (guide)
description: The live games list opened over the full player so the user can switch games without leaving playback, as the Guide table (default) or the side panel.
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T15:58:04Z" }
verified_against: ae07a6ddfaf44e7849833804797fb33f54f0da66
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/SportsLiveZapOverlay.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapPanel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGuideTable.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapSession.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlayerOk.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveShortPressKeys.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLivePlayKeys.kt
---

# Purpose
Switch to another live game, or see what else is on, with the game still playing behind. Works with the basic D-pad.

# Where it appears
The full player, when the game was started from Sports & Live (a zap session exists; not during a watch party, not on a
replay for the OK shortcut). Style is a setting: **Guide table** (default, `TABLE_SMOOTH`: video scales to a corner;
`TABLE_JUMP` resizes at once) or **side panel** (`PANEL`, slides in from the left).

# What it shows
- Title "Live now"; one filter dropdown ("My sports", "All sports", "★ My teams", or a sport; chips with counts).
- The playing game pinned as **Now playing** (focus opens there), then groups in this order: Live now, Starting soon (within
  3 h), other, Just ended (Postponed or cancelled rows read their status). Channels appear as rows in the guide.
- Per row: logos and names, tag, score chip per [Scores modes](/sports-live/scores-modes.md), a ready / no-working-stream
  mark, "New" for rows listed since the panel opened (appended to their group), dimmed rows kept in place for games gone
  since it opened. The order is frozen while open; it is taken afresh on each open.
- "N more hidden by My sports - Show all" at the list end under My sports.
- A keys hint for the profile's first openings; a "scores held" m:ss line while the score delay holds the playing stream.
- Empty or loading: the list keeps its last load while it refreshes (a refresh starts as it opens).

# Actions
| Key | State | Does |
|---|---|---|
| Left (short) | player, controls hidden | opens the panel/guide on release; a long Left seeks as the player does |
| Right (short) | player, controls hidden | shows the player controls |
| OK (short) | player idle, live game, "OK on live" = Show controls, guide style on | opens the guide on release |
| Up / Down, CH+ / CH- | player, controls hidden | zaps to the previous / next game in the frozen zap order |
| Up / Down | panel or guide open | moves between rows |
| Left / Right | side panel | closes it (on release) |
| Left / Right | guide table | previous / next sport |
| CH+/CH-, Page Up/Down | guide table | move a page of rows |
| OK | a row | zaps to that game and keeps the list's chip; on a Just ended row with an ESPN match opens its box score (Game page) |
| Hold OK | a row | row menu: Watch both (dual screen with the playing game), Choose stream, Game stats (strict match), Follow per real team; Watch postgame first on a Just ended row; Add/Remove favorite on a channel |
| Menu key | guide table | the More menu (a shortcut; Hold OK is the basic route) |
| Back | panel or guide open | closes it, never leaves the player; Back again leaves per the session's return target |
| Hold OK | player, nothing else open | player menu: Choose stream, Scores ahead (games only), Report a problem last |
| (no key) | guide table | closes itself after 20 s with no key; stays open while its Hold OK menu is up |

# Rules
- The list is Live Now's list (same bucketing and My sports scope), whatever filter the game was started under (#68),
  with ended games out and followed teams first; the game playing is always scored even when the chip hides it.
- Spoilers: the banner and rows never reveal a score by themselves; under Hide a focused row reveals after 1 s; under Off
  no score chips and the rows read start / status only; no game opens Game stats under Off.
- A zap looking for streams over a few seconds shows "Looking for streams..." with Skip on OK (basic key).
- Hold OK exists in every player state (a replay, the end card): a hold opens the player menu, so Report a problem is
  reachable on any remote.
- Zap keys are inactive during a watch party.

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Home Live now row](/sports-live/home-live-row.md)

# Known gaps
* The `SportsLiveGuideStyle` doc comment still says "PANEL (default)"; the code default is `TABLE_SMOOTH`.
* Unverified: whether Up/Down zap on remotes with no CH keys while the controls are hidden on every device; the exact
  position of channel rows in the order; the dual-screen picker keys ("Watch both") are not specified.
* Unverified: the exact wording of the player menu's entries and when "Scores ahead" is offered.
