---
type: feature-spec
title: Mini player and picture-in-picture
description: "The Sports & Live mini player (docked in a stage, a corner card, or a small chip outside the section), when it starts and stops, Picture-in-picture, and what Play/Pause, OK, Back and the stop keys do."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:53:23Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveMiniPlayerState.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveMiniPlayerHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveMiniPlacement.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveMiniFocusKeys.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveMiniExpander.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLiveNowPlayingCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/mini/SportsLivePip.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveActivitySeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAlertsHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/navigation/SportsLiveNavGraph.kt
  - resource: issue:#551
  - resource: issue:#555
  - resource: issue:#433
  - resource: issue:#616
  - resource: issue:#621
---

# Purpose
Keep a game playing, with sound, while the user browses the app or leaves it. The video follows the user: docked in the stage, in a
corner, or as a small chip, and Picture-in-picture when the device has it.

# Where it appears
- **Starts** on Back from a full player that has a Sports & Live zap session (`SportsLiveMiniPlayerController.onBackFromPlayer`);
  movies and series never start it. Home during a game uses Picture-in-picture instead where eligible (below).
- **Docked** (`SportsLiveMiniDock.Docked`): inside the Sports & Live section it fills the media slot of the stage on every tab, so
  nothing overlaps. It keeps the last slot for 500 ms through a tab switch, and for as long as the new tab still builds its list or loads
  (no time limit, #557; the 500 ms start again when that wait ends), then the corner. A wait that starts after the hold
  ended (already in the corner of a tab with no stage) leaves it in the corner. With no stage slot known yet (the first Back
  from the full player of a session) it shows nothing until the stage is laid out (`SportsLiveMiniDock.Waiting`), sound on,
  for 5 s at most (`WAIT_HIDDEN_MAX_MS`), then the corner with the Now playing card, so a hung load never leaves the game
  audible with no player and no Stop;
  the section's loading skeleton counts as a wait too.
- **Corner** (`SportsLiveMiniDock.Corner`): 24 % of the window width, 48 dp from the right and 27 dp from the bottom edge
  (`SportsLiveMiniGeometry`). A section tab with no stage also shows the **Now playing** card with Expand and Stop.
- **Chip** (`sportsLiveMiniChipOn`): on every screen with content of its own (Game, Team, Player card, Home, Search, Library, Settings)
  it is a "Playing <game>" chip at the top right, at most 130 dp wide, video hidden, sound on. Not on the section root or in the player.
- **Hidden** (`sportsLiveMiniHiddenOn`, #552, #554): while a player or Dual Screen is on top it shows nothing (no video, chip or caption, not focusable). The host places it by `sportsLiveMiniMode`, first match wins: PiP > hidden > chip > docked > corner.
  Opening a player (a Game page highlight, a stream) stops it a moment after the route changes, so no frame of the live game shows
  before the new video. Also on the section's own route until the section has drawn (#556): Back from a full player shows the
  section's route at once, but the section can take seconds to draw while the leaving player stays on screen; the mini player
  first shows docked in the stage, never in the corner over the leaving player. The leaving player never shows its Paused chip.

# What it shows
- Caption: "<game> - Play/Pause full screen"; once focus has rested on it, "OK full screen - Back stop" (a ring marks focus).
  In a stage the caption is a chip at the video's top-left so it never covers the bottom 20 % (scorebug).
- "Reconnecting..." chip at the top-left while the stream is recovered (`SportsLiveReconnectingChip`).
- Picture-in-picture: only the video, 16:9, filling the window; alert cards, toasts and the full player's controls are hidden.

# Actions
| Key | State | Does |
|---|---|---|
| Play/Pause (or Play) | mini player plays, any screen | expands to the full player; handled before every screen |
| OK | mini player focused | expands, same as Play/Pause |
| Back (short) | mini player focused | stops it; focus returns to the stage's Watch, else the content |
| Back (short) | root screen, mini player plays, no screen took it | stops it first (`stopOnBack`); the next Back does the usual |
| MEDIA_STOP, or Back held | any screen | stops it (`sportsLiveMiniStopKey`); the rest of a held Back opens no menu |
| Up / Down / Left / Right | mini player focused | focus goes back to the content where it was; the mini player plays on |
| Up | stage's primary button, docked | moves focus to the mini player |
| OK / Expand | Now playing card | expands; **Stop** stops it |
| Back | while Expand looks up a stream | cancels the lookup; the mini player plays on |

# Rules
- **Game end, ESPN-first list** (live.29 G4a, #524; classic unchanged): as the full player ([Player cards](/sports-live/player-cards.md)):
  only ESPN's final ends the game at once; an estimate never stops recovery; near the expected end the mini player closes
  as ended only once its ladder is used up (CHOICES, or no link left), else the error as before.
- **Starts nothing:** a stream that never drew a frame (a slow link must not start later over another game); a stream that is not plain
  http(s) or is loopback/torrent (`sportsLiveMiniStream`); a player opened from Home (`returnToHomeOnBack`) unless paused; an in-app
  launch such as an external player (`ownLaunchInFlight`).
- **Paused player, Back:** no mini player; Live now offers "Resume <game>" for 30 min (`RESUME_TTL_MS`); OK rejoins at the live edge.
- **Takes focus** only by a D-pad move out of the content (within 400 ms of the content losing focus); focus landing from nowhere goes
  back to the screen (`sportsLiveMiniFocusInvited`).
- **Expand:** a link that draws frames is reused and its player handed to the full player (no restart); otherwise a fresh stream is looked up
  with a progress dialog (`sportsLiveMiniExpandSource`). The zap session returns, so the games panel works again.
- **Stops (`SportsLiveMiniStop`):** user stop, another player opening, dual screen, profile switch, the app going to the
  background (`onStop`, unless Picture-in-picture), the app finishing, PiP window closed, expand, stream error (quietly, after the recovery
  ladder), and no key press anywhere for 2 h (`IDLE_TIMEOUT_MS`). It never stops by changing route (`sportsLiveMiniPlaysOn` is always true).
- **Game ends:** it closes with a "Final" toast ("Game over" unless Scores is Show with a final score).
- **Picture-in-picture** (`sportsLivePipEligible`): Home (`onUserLeaveHint`) while a Sports & Live full player or the mini player plays,
  on API 26+ with the system feature, the Sports & Live setting on, and not an in-app launch. Otherwise Home is upstream behavior.
- **Alerts:** the mini player's game counts as watched, so it raises no alert; alert cards wait and toasts hide during PiP.
  While it plays, the Live now hover preview is off. Report a problem opens the QR prompt only when no video plays.

# Decisions
- Watch on another game while the mini player plays keeps the mini player playing until that game drew its first frame in
  a hidden player; only then does it stop and the full player open (no frame in time: it plays on, "No working stream
  for <game> yet"). Rules in alerts.md, "True make before break" (2026-12-04, #804)
- The mini player's first frame and failures mark the game by its full game key (addon + id), as the full player and dual
  screen do, so its "Played before" / "Didn't work" marks follow the game into the full player (2026-11-26, #433)
- The Your teams strip card of the mini player's game reads "Watching"; other live cards stay "Live" (2026-11-25, #551 #555)
- The mini player's game stays without score and clock; Live now's stage for it says "Score on the video" (2026-11-27, #616), and so does its More... sheet; any copy of the game whose score is masked too (2026-11-29, #621)

# Related specs
* [Player panel](/sports-live/player-panel.md)
* [Alerts](/sports-live/alerts.md)
* [Live now](/sports-live/live-now.md)
* [Dual screen](/sports-live/dual-screen.md)
* [Settings](/sports-live/settings.md)

# Known gaps
* Code vs strings: the Picture-in-picture setting subtitle says "Off: the mini player" and `sports_live_off_pip_unsupported` says Home "uses
  the in-app mini player", but `SportsLiveActivityHooks.onStop` stops the mini player when the app leaves without PiP (APP_BACKGROUND).
  The code wins; the strings are wrong.
* Stale KDoc: `sportsLiveMiniPlaysOn` and `onRoute` still mention "stops where it does not play" while it is true everywhere.
* Unverified on a TV: PiP window behavior (the real window, close button), the focus ring and hint timing, and the video glide when docking.
