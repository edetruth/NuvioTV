---
type: feature-spec
title: Player live games panel (guide)
description: "The live games list opened over the full player so the user can switch games without leaving playback, as the Guide table (default) or the side panel."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:53:50Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: issue:#1219
  - resource: issue:#808
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/SportsLiveZapOverlay.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapPanel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveGuideTable.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapSession.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlayerOk.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveShortPressKeys.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLivePlayKeys.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveHoldOk.kt
  - resource: issue:#252
  - resource: issue:#583
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePanelTruth.kt
  - resource: issue:#524
  - resource: issue:#581
  - resource: issue:#433
---

# Purpose
Switch to another live game, or see what else is on, with the game still playing behind. Works with the basic D-pad.

# Where it appears
The full player, when the game was started from Sports & Live (a zap session exists; not during a watch party, not on a
replay for the OK shortcut). Starting a live game from the section, Home's row, dual screen or a Watch elsewhere gives it
a new session over its list, with the game first when the list lacks it and no second copy of the same game from another
source (`SportsLiveZapSession.forPlay`, #583). CH±, a panel pick and the mini player keep or move the session they have.
Before #583 a list without the game started no session, and that player stayed plain for good. Style is a setting: **Guide table** (default, `TABLE_SMOOTH`: video scales to a corner;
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
| Hold OK | a row | row menu (`panelMenuEntries`; the shared menu rules, 7-entry cap and `Teams...` collapse are in [Live Now](/sports-live/live-now.md)): Watch both (dual screen with the playing game) first, Choose stream, Game stats (strict match), Follow / `Teams...`; Watch postgame first on a Just ended row; Add/Remove favorite on a channel |
| Menu key | guide table | the More menu (a shortcut; Hold OK is the basic route) |
| Back | panel or guide open | closes it, never leaves the player; Back again leaves per the session's return target |
| Hold OK | player with a zap session, nothing else open | player menu: Choose stream (opens the in-player Sources panel, as the cloud icon does), Scores ahead (games only), Report a problem last |
| Hold OK | replay player (no zap session) | the Hold OK sheet: Report a problem, Cancel |
| (no key) | guide table | closes itself after 20 s with no key; stays open while its Hold OK menu is up |

# Rules
- The list is Live Now's list (same bucketing and My sports scope), whatever filter the game was started under (#68),
  with ended games out and followed teams first; the game playing is always scored even when the chip hides it.
- Spoilers: the banner and rows never reveal a score by themselves; under Hide a focused row reveals after 1 s and stays
  revealed while the panel's view model lives ([matrix](/sports-live/scores-modes.md)); a row reveals only if it reads "Score hidden" in the panel (truth-confirmed live or over, not protected), and a score revealed on Live now is not shared: the panel still reads "Score hidden" until rested on there after a key press (#921, kept on purpose: hide when unsure); under Off no score chips and the rows
  read start / status only; no row opens Game stats or a box score under Off (`strictGame` is null).
- A zap looking for streams over a few seconds shows "Looking for streams..." with Skip on OK (basic key).
- Hold OK exists in every player state, so Report a problem is reachable on any remote: with a zap session (a live game, the
  end card) a hold opens the player menu; a **replay** has no zap session, so a hold there opens the app-wide Hold OK sheet
  (Report a problem and Cancel only, `SportsLiveHoldOkHost`), as in [Replays](/sports-live/replays.md).
- **Choose stream on the game playing** (player menu, or a panel row's Hold OK menu on that game; #818) opens the player's own Sources panel over the video: the game keeps playing, Back closes the panel, picking a link switches in place. On **another** game's row it opens that game's Stream screen **over** the player (#830, owner (c) 2026-12-07; make before break, principle 13): the game keeps its player (paused under the picker as under the Game page, resumed on return) and its session is parked. Picker cancelled or Back with no pick: the game that was playing is on screen again, playing, with its panel and CH±; a pick: the picked game's player replaces both screens and Back from it leaves once, as a zap's. Known edge: a game first opened through its own Stream screen keeps that screen below, so Back after a switch may land there once. Game stats opens the Game page over the player and Back resumes the game (#145); Scores ahead, Follow and Report act in place.
- **Now playing in the Sources panel sits on the exact stream** (#809, #827): the mark (and the pinned first row, its group header and the focus on open) needs the source label the stream was launched with AND its link, or, when the add-on issued a new link, the same text inside that one source. Sibling catalogs of one add-on hold the same links under their own labels, so they are never claimed; with no remembered source nothing is marked. The link-only and label-less fallbacks stay for other sections. Only this display decision changed: link memory, learned order and ready marks keep their keys, so nothing learned is lost. Known gap: a sibling row with the same link shows no "same stream" note.
- Zap keys are inactive during a watch party.
- **Marks per game, not per raw id** (#433): a row's ready / no-working-stream mark, the stream lists' "Didn't work" /
  "Played before" marks and the link memory (good / quarantined links, the stream playing for dual screen) are kept by
  the full game key (addon + id, `SportsLiveItem.streamKey`). The full player carries that key from the card it was
  opened for (`SportsLiveExtraSources.gameKeyFor`, read once when it opens), so two addons listing different games
  under the same raw id never share a mark. Classic and ESPN-first lists alike; nothing is stored, so nothing migrates.
- Key priority when an alert card also shows: the card's OK and Back first, then the screens ([Alerts](/sports-live/alerts.md)); the guide closes itself after 20 s without a key, and an alert card waits while the guide is open.

# ESPN-first panel (live.29 step 7b, #524; classic stays the default)
Under the ESPN-first list the panel (and the guide table and CH±, which walk its rows) reads the truth pass through Live
now's one producer (`SportsLiveTruthLiveNow.rows` over every game it lists, `panelTruthSplit`), in place of its classic
ended split, extra end rules and score wait. Classic is unchanged.
- **Demand**: the panel's games are the truth hub's `PANEL` demand while the player has a session; polled only while the
  panel is open (judged while closed, for CH± and the banner); cleared when the player goes.
- **Rows**: each row's status is the truth pass's: red only for Confirmed.Live; Probably live and Checking rows sit in
  Starting soon's panel group under their V2 lane (PROBABLY LIVE), grey, with no score (a stale snapshot is never drawn,
  also on Now playing); ESPN finals and Probably ended go to Just ended (Live now's linger); postponed or cancelled stay
  listed as Not playing; a listing the pass calls no game leaves the panel.
- **CH±**: stops on Probably live, Checking and not-started games (they may play); passes over Just ended, Not playing and
  rows gone since the panel opened, as classic.
- **Chip counts** (§1.7): count only Live now's counted games (ESPN in play, and a delay after play started); a chip with
  none shows no number, never "0".
- **Frozen order (#499)**: while the panel is open its order is frozen; a game ESPN confirms keeps its slot and turns red
  there, a confirmed game that loses ESPN greys in place; the fresh order (a new chip, two idle minutes, reopening) moves it.

| Row now | Event | Reads | Placed |
|---|---|---|---|
| Probably live | ESPN serves it in play | red clock / score | stays while frozen, LIVE at the fresh order |
| Live | hold expired or ESPN down | Probably live, no score | stays while frozen |
| any | ESPN final / Probably ended | its final / "Probably ended" | to the start of Just ended at once, as classic (Live now keeps a Probably ended row in place) |
| any | profile switch | Checking until the new profile's pass | — |
| any | classic list turned on or off | the other list's statuses | fresh at the next build |

- **Now playing outside the lists** (live.29 #581, review #524a L4): a game playing that no card of the panel's lists
  plays (started from Upcoming, the Game page or Your teams) is judged beside them (its PANEL demand and Live now's one
  producer, `panelTruthItems`), so Now playing reads the truth pass and shows no stale score; a merged card's other
  source reads its card's status.
- **Next live game and the dual pick** (live.29 #581): pass over only what the truth pass calls over (see
  [Player cards](/sports-live/player-cards.md), "Up next under the ESPN-first list"). The player's game end (G4a) and the
  ready keeper read the truth pass since #524.

# Decisions
- Choose stream on another game's panel row keeps the playing game: the picker opens over its player, Back returns to it still playing (2026-12-07, #830, owner (c); replaces (a))
- An untimed add-on card no score source confirms leaves the panel's lineup and CH± once past its sport's cap (it is Live now's Other stream), rebuilt at that moment (2026-12-04, #808)
- A guide pick or CH± zap while the full player plays starts the game in the background and opens it only at its first
  frame; no frame in time: the game playing stays, "No working stream for <game> yet", no skip on (Q3). The in-player
  Sources pick is unchanged (#829). Rules in alerts.md, "True make before break" (2026-12-04, #804)
- The stream picker shows a source's name only to tell otherwise-identical links apart (Principle 9) (2026-11-23, #252)
- Ready marks, link marks and the link memory key by the full game key (addon + id), never the raw id; the full player
  carries it (2026-11-26, #433, Gemini C1)
- MD3 (owner 2026-12-10, #1219 Q2): Probably live and Checking games sit under Live now, below the confirmed games, never under Starting soon

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Home Live now row](/sports-live/home-live-row.md)

# Known gaps
* The `SportsLiveGuideStyle` doc comment still says "PANEL (default)"; the code default is `TABLE_SMOOTH`.
* Unverified: whether Up/Down zap on remotes with no CH keys while the controls are hidden on every device; the exact
  position of channel rows in the order; the dual-screen picker keys ("Watch both") are not specified.
* Not yet read from code: the exact wording of the player menu's entries and when "Scores ahead" is offered (it is offered on games only).

## Behind live: scores hidden in the player (#739, #85; owner 2026-12-02)
- One rule (`ScoreWatch.isBehind`): a player is behind live when the viewer paused it, or it is more than 10 s behind its live edge (`GO_LIVE_FROM_MS`). A stream whose lag cannot be measured (MPEG-TS, MPV: no live window) counts only while paused. Any player behind (full player, either dual pane, the mini player) makes `ScoreWatch.anyBehind` true.
- While behind, every score the player draws is hidden: the zap banner's score chip, every panel and guide row, Now playing, the game's end card ("Full time" toast) and score / full-time / close-finish alert toasts. The panel and guide read the Scores setting as Never show (`ScoreWatch.playerMode`); the end card and toasts wait (a toast that came meanwhile is not shown afterwards). The panel footer and guide footer say "Score hidden while you're behind live" in place of the hold line. Back at live (Go live, zap, catching up past 10 s) everything returns; the end card is raised then.
- Status never follows the drawn mode (#739 B3, #1063): every row's status (LIVE, Starting soon, Postponed, Final, its group and the "Listed live" word) reads the real Scores setting, so pausing or falling behind never turns a not started or postponed game LIVE; only the score, clock, situation line and the progress bar's ESPN clock are dropped (a live row shows LIVE with no clock).
- The guide table's held reading (a row keeps ESPN's names, score and status for 2 min while its match is missing) is never used while scores are hidden behind live, and is forgotten then, so back at live a missed poll never brings back a score from before the pause (#1077): paused, the rows showed the score from before the pause.
- The end card while behind live (#1079): a card raised at live but not on screen yet (controls or panel up) waits while behind and shows once back at live; a card raised because the stream stopped while behind is drawn in the player's mode: "Game over" with no score and no Box score, Watch next / Stay still offered.
- Not changed: screens outside the player (Live Now, Home, Matchday, Game page, Results), the delay other games' scores wait while video plays, Real-time scores semantics, kickoff prompts.
