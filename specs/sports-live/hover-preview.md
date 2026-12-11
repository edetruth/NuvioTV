---
type: feature-spec
title: Hover preview (Live now and Channels)
description: "A muted video preview that starts after about 2 s on a focused live game or channel, hands over to full screen on OK without the Stream screen, and is switched by Settings and Data saver."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:52:40Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/preview/SportsLivePreviewState.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/preview/SportsLivePreviewPlayer.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/preview/SportsLivePreviewPane.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlay.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapResolver.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveLightPlayer.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveDataSaver.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
---

# Purpose
Show what a game or channel looks like before committing to it, and make OK instant when the preview is already playing.
It costs the user nothing to try: no sound, no extra key.

# Where it appears
The details pane of Live now and Channels (`SportsLiveTab.offersPreview`). Upcoming has nothing to play and Replays
would spoil results, so they never preview. A live card in the Your teams strip previews its game too; a later-today or
replay stage has no preview.

# What it shows
- **Art first**: the pane keeps the game's art until the first video frame (`rendering`); then it shows the video with a
  small "Preview" tag (`SportsLivePreviewLabel`).
- **No stream**: when the lookup finds nothing, the pane says so at once (`NoStream`) until focus moves.
- **Silent failures**: a stream only the full player can play (server, YouTube, debrid, torrent, external:
  `sportsLiveLightPlayable`), a player error, a stall of 10 s after the first frame, or no first frame within 10 s leave the
  art in place, with no message, until focus moves.
- **Video**: capped at about 480p (854 x 480) at the lowest bitrate (`capPreviewVideo`).

# Actions
| Key (basic D-pad) | State | Does |
|---|---|---|
| (rest on a card) | focus on a live row or channel, or its pane buttons | after 2 s (`SETTLE_MS`) the stream is looked up, then plays muted |
| Up / Down / Left / Right | preview playing | moving focus drops it at once; a new 2 s wait starts on the next card |
| OK | preview rendering on that card | plays that stream full screen at once (`takeOverPreview`), skipping the Stream screen |
| OK | no preview yet | as Live now: best stream, or the Stream screen per setting |
| Any key | preview playing | restarts the idle wait |
| Back | menu or dialog open | the preview is already stopped while a menu, dialog or pick mode is open |

# Rules
- **No-sound rule**: the preview player is built with its audio track type disabled before the stream is prepared (volume
  0 alone does not mute AC3/EAC3 passthrough) and never asks for audio focus. The hover preview never turns sound on
  (`withSound` stays false; that option exists for the alerts' peek).
- **Handoff**: the preview player is released before the full player starts, so the two never hold decoders together.
  Unless the stored "When I open a game" is Let me choose (for a game eligible to auto play), OK takes the preview's stream
  (`SportsLivePlayViewModel.playCard`); a replay-hiding card still plays spoiler-safe.
- **Allowed only when** (`SportsLiveDataSaver.hoverPreviewAllowed`) the Settings switch "Preview games on hover" is on
  (default on, this TV only) AND Data saver is off AND no mini player is active; and the screen is visible, no ambient
  mode, screensaver or dream shows, and the focused card is not behind a menu or dialog.
- **Spoiler gate** (#1299, the gate of Matchday's main card, #322; `sportsLivePreviewSpoilerSafe`): the video carries the
  broadcast's score, so a preview plays only under Scores Show for a card nothing protects. Fail closed: while the Scores
  setting is not read yet (cold open, profile switch), under any Hide, under Never show, for a protected game (Watch later,
  my teams), for a game with no matched score that is a Watch later game by its two sides, or has no sides while any
  game is saved (#1299 r2), and, while my teams are protected, for a game with no matched score to tell whose it is: the art stays. A
  Scores change mid-visit stops a running preview at once. Channels preview under Show.
- **Any input change** (focus, tab, setting, visibility) drops the preview and starts a fresh settle; scrolling past cards
  looks nothing up.
- **Idle stop**: 180 s with no key (`IDLE_STOP_MS`) returns to the art; the next key settles again.
- **Resolve budget** (`previewLookup`): a cached resolve is free; else one resolve per game per 10 min and 3 games per
  minute at most, excess shows nothing (`NotPreviewable`); a lookup cancelled within 2 s is refunded.
- **One player**: built once and reused for each preview; each load's first frame, error or stall is recorded for its
  source's reliability.
- **Settings row**: in the Home and rows section; greyed with "Off because Data saver is on" while Data saver (under
  More) is on.

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Channels](/sports-live/channels.md)
* [Settings](/sports-live/settings.md)
* [Player panel](/sports-live/player-panel.md)

# Known gaps
* Unverified on a TV: whether the first frame arrives within 10 s on real sources, and the full player's sound level after
  a handoff (the code starts it as any other play; it was not read further).
* The Stream-screen skip is conditional (Let me choose, or a card with no rendering preview, still go the usual way);
  older notes that describe OK as always skipping it are wrong.
