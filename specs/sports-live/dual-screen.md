---
type: feature-spec
title: Dual screen (two games side by side)
description: "Watching two live games at once: how it opens, the Split and Big + small layouts, which pane has sound, the D-pad key model, pane cards and how it ends."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:52:21Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveDualScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/DualKeyModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveDualState.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/DualGeometry.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/DualPlayers.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveSecondGame.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveNextGame.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveDualPickerDialog.kt
  - resource: issue:#583
  - resource: issue:#524
  - resource: issue:#581
  - resource: issue:#286
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveSourceNames.kt
---

# Purpose
Follow two games at the same time (a rival's game, or the next game on while yours is on), with the sound on one and a
score strip under each, using only the D-pad, OK and Back.

# Where it appears
A full-screen route (`sports_live_dual`) opened from:
- the card menu's **Watch with another game** on Home, Live now and Channels (a live game or a channel): always opens the
  picker (`SportsLiveDualPickerDialog`; the pick becomes the second game), never an automatic pairing;
- the card menu's one-press **Watch with the <team> game** (`SportsLiveSecondGame.teamPair`, a followed team's live game,
  named by the team or the match, never a score);
- the Game page's **Watch with another game** of a live game: paired at once (`SportsLiveSecondGame`, see Rules);
- the player's **Watch both** (panel row menu) and an alert card's **Watch both** (over a sports stream only).
Back and Hold OK have their own rules here (the generic Hold OK sheet is never offered on this screen).

# What it shows
- **Two layouts** (`DualLayout`, remembered per profile): **Split** (two equal 16:9 tiles, centred, each with a score strip)
  and **Big + small** (left pane 3/4 of the row, right pane 1/4 in the top right corner, tops aligned; the column under the
  small tile holds its caption and the game info).
- **Sound**: one pane only, the audible side; the other pane's audio track is disabled (volume 0 alone does not mute
  passthrough audio). The pane label shows a speaker, with moving bars only while it plays.
- **Score strip** per pane: "BOS 91-88 NYK" with logos, codes never cut, the clock or status (red dot only while live) and
  the league tag on the big pane. The score appears only when the chip would show one under the Scores setting; "BYU - KU"
  otherwise ([Scores modes](/sports-live/scores-modes.md)).
- **Pane cards** over a pane: link starting (Try next link / Sources / Back), "Couldn't play" (choose a stream), device-limit
  card, and an **end card** when a game ends (the score only under Show; "Game over" under Hide, Off or a protected game),
  offering "Up next". Behind live (any pane paused or > 10 s back) the strip, the end card and the pair picker draw the
  player's mode: no score (the picker's status words stay as under the setting); an end card raised behind live stays
  "Game over" (#1085, the OR rule; see [Player cards](/sports-live/player-cards.md)).
- **Keys hint** (three keys: left-right, OK, Hold OK): on the profile's first few dual screen entries only.

# Actions
| Key | State | Does |
|---|---|---|
| Left / Right | Split | moves the white ring and the sound to the other pane; nothing past the edge |
| Left / Right | Big + small | swaps which game is big; the sound follows the big one (never opens the picker); the ring always ends on the big (left) pane |
| Up / Down | pane | changes the ringed pane's game to the previous / next live game; on a pane card with buttons, moves through them first |
| OK | Split, or the big pane | plays the ringed game full screen (its playing stream as is); Back there returns to dual |
| OK | small pane | makes it the big one (`DualOk.MAKE_BIG`); only reachable when the ring sits on the small pane, which the D-pad never does in Big + small, so in practice OK there is Full screen of the big game |
| OK | pane card | presses the selected button ("Couldn't play": choose a stream; an end card with nothing next: closes it) |
| Hold OK | anywhere | the menu: Layout (the other one), Swap panes, Change the other game (only while a third live game exists), Full screen, Report a problem last |
| Back | game info open | closes it |
| Back | end card up | closes that pane's end card (the ringed pane's; in Big + small else the other's) |
| Back | one pane gave up ("Close this side") | the other game plays full screen; Back from there never returns to dual |
| Back | otherwise | the game with the sound plays full screen and the other stops (`keepOnBack`; Back from there returns to the full player or out); a second Back while it starts leaves |
| Menu / CH+ CH- / Info (optional) | any | Menu swaps (held: layout), CH keys change the game, Info shows the game info for the game with sound |

# Rules
- Works with the D-pad, OK and Back alone: no feature needs Menu, channel or colour keys (Google TV remotes have none).
- Both layouts use the same two players, so no third decoder is ever needed. A pane that hits the TV's decoder limit while
  the other plays makes dual screen leave for the pane that plays, full screen, with its stream as is.
- Each stream is health-checked every second; a frozen, over-buffering or ended live stream is recovered for that pane only.
- **Second game** (`SportsLiveSecondGame`): the next live game of a followed team; else, under Scores = Show, the most
  exciting live game; else the next live game by start time. Never a game that ended, is final or postponed, a channel, one
  sharing a source with the first, or one saved with Watch later. Under Hide or Off no pick is made by how close a game is
  (the pairing would tell the score).
- **Up next** after a game ends (`SportsLiveNextGame`): a followed game showing Ready (the only kind it moves to by
  itself), else a followed live game, else a big game in the same league, else the top big game, else the next in the zap
  lineup; never an ended game, one with no working stream, one tried this session, or a Watch later game.
- Alert cards in dual screen: Kickoff cards always bottom left; a Split card about the left game sits at the bottom left of
  the right pane; in Big + small every other card takes the big tile's corner ([Alerts](/sports-live/alerts.md)).
- **Hide until I reveal**: a pane's score strip reveals after 1 s of the ringed pane's focus (`ResultSpoilerReveal`, the same
  as Live now; the picker's focused row counts while it is open); see the matrix in [Scores modes](/sports-live/scores-modes.md).
- **After process death** the dual state is gone: the screen goes straight back (`onBack`).
- A game dual screen plays full screen (OK, Back, Close this side, the decoder fallback) always gets its zap session
  (`SportsLiveZapSession.forPlay`), put first when dual's list lacks it (a panel list that had left the game playing out,
  a picker wider than the list), so its player keeps the guide, CH± and the player menu (#583).
- **No source name** (#286, #676): no "Playing from <source>" toast exists, and the starting cards (full player and dual pane) read
  "Link N of M - 0:07". Cool-down toasts say "A source is busy" / "Some sources are busy" with the wait. Lists the viewer opens
  to pick a stream (Stream screen, Sources, stream info) are as everywhere else.
- Dual screen's players live only while the screen is on (stopped on Home, Back or another screen) and are recreated on resume.
- **ESPN-first list** (live.29 step 7b, #524; classic stays the default): the picker's rows read the truth pass through
  Live now's one producer (`dualPickerBoards` with the snapshot): a game reads the same status as on Live now, Home and the
  panel, red only when ESPN serves it in play, no score of a probably live or waiting game. The picker's games are the
  truth hub's `DUAL` demand while it is open (cleared when it closes). Second game (Watch with another game from Live
  now or the panel), "Pick another to watch", a pane's Up next and the panes' ▲ ▼ pass over only what the truth pass calls
  over (live.29 #581; table in [Player cards](/sports-live/player-cards.md), "Up next under the ESPN-first list"): the
  probe's no-stream verdict and Live now's classic rules are not read there. The picker's rows linger a final from the
  pass's one end time, as Live now does.
  Those games (the ranked live games and every game played in dual screen) are the truth hub's `DUAL_PANES` demand while
  dual screen is on (polled; judged only while it is stopped; cleared when it closes), so a game that ends during dual
  screen is known over even when no other screen demands it (#581 review M1).
- **No background start in dual screen** (#804/#824: it would be a third decoder): an alert's Watch into the quiet pane is
  checked first, and links no probe can test stay ("Couldn't check <game>"); alerts.md, "Where no background start may run".

# Related specs
* [Alerts](/sports-live/alerts.md)
* [Player panel](/sports-live/player-panel.md)
* [Live Now](/sports-live/live-now.md)

# Known gaps
* `DualKeyModel.kt`'s key-model header still says Back goes "back to the full player or out"; the code (`handleBack` in
  `SportsLiveDualScreen.kt`) plays the game with sound full screen. The code is what this spec follows.
* The header comment also says "only the highlighted pane has sound", while the state uses `audibleSide` (they can differ
  when the highlighted pane fails); the code follows `audibleSide`.
* The decoder priority setting of the full player is not applied here (the FFmpeg audio renderer is always the fallback).
