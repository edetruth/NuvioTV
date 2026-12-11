---
type: feature-spec
title: Alerts (kickoff cards, score alerts, toasts)
description: "What Sports & Live raises over any screen while the app is open: reminders and the kickoff card (also over a movie), score, full-time and close-finish cards, toasts, and the two homes on screen."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:51:58Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: issue:#1219
  - resource: issue:#808
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlerts.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertEngine.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertCards.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveKickoffHolds.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/ScoreAlertCadence.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/GameReminders.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertTruth.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAlertsHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveToastHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveOverMovie.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveActivitySeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAlertSurfaces.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertSwitchGate.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAlertSwitch.kt
  - resource: issue:#481
  - resource: issue:#804
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveSwitchFirst.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveBackgroundStart.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveBackgroundStartRule.kt
  - resource: issue:#564
  - resource: issue:#533
  - resource: issue:#498
  - resource: issue:#91
  - resource: issue:#268
  - resource: issue:#256
  - resource: notes:docs/design/notifications-research-2026-11-25.md
  - resource: notes:docs/design/research-alert-cadence-20261123-2126-gemini.md
---

# Purpose
Tell the user when a game they asked about starts or changes, without taking over what they are watching and without
spoiling scores they chose to hide.

# Where it appears
Over every screen while the app is in the foreground (never in the background, never outside the app). Alerts come only
from the delayed ESPN scores; no extra polling beyond followed teams' live games in their leagues.

# What it shows
- **Reminders**: the bell or "Remind me" on a not-yet-live game with a timed start ahead (`GameReminders.canRemind`; not a
  channel or replay). A press shows a toast "Reminder set" / "Reminder removed" with the kickoff time. Followed teams' games
  are reminded automatically (setting below) unless the user turned that game's bell off. Reminders are per profile, kept
  up to 6 h after the start, at most 200.
- **Kickoff card** ("LIVE - Just started", the matchup, "Stream ready" or "Waiting for a working stream...", keys "OK Watch -
  Back Close"): raised when a reminded or followed game turns live (within 20 min of its start; with no ESPN game, when its
  timed start passes). Asked once; Later (timeout) asks once more after 5 min. It waits for a live stream: the game's links
  are probed every minute (no heads-up toast on the first empty probe since live.24), and after 20 minutes a quiet note "started,
  but no stream is live yet" with "OK Remind me in 10 min" (which always answers with the card or the note again).
- **Score card** (a followed team's game, **only while Scores = Show**, never the game on screen): by level. Big moments
  (default): soccer and hockey every goal; basketball and football halftime, end of the 3rd, a late lead change, overtime,
  and in crunch time a tie or any score; a big lead cut to a close game. Every score: all of that plus any score, at
  most one card per game per 2 min. Off: none.
- **Full time card**: a followed team's game seen live, then final. Shows the score under Show; names only under Hide
  until I reveal; nothing under Off. With "Hide my teams' results" on (default) it says only "<team> game is over - result
  hidden" and OK plays the replay from the start. No keys otherwise.
- **Close finish** card (My sports, whoever plays; setting): "Close finish: ND vs AUB, final minute"; names only under Hide;
  none under Off.
- **Toasts** (320 dp, never focusable, one at a time, newest replaces, 6 s): kinds reminder (blue bell), followed (gold star),
  problem (amber), final (FT), info.
- **Two homes**: cards (kickoff, score, full time, close finish) sit **top right** inside the 5 % TV safe area, on every
  screen except dual screen. Toasts sit **bottom left** (over video: the player's corner, lifted above its controls; beside
  the games panel when it is open), above any card holding that corner (the player's starting / waiting / error card).
  In dual screen (`SportsLiveAlertPlacement`, `alertCardPlace`) the Kickoff card always sits bottom left (`promptPlace`),
  whatever the layout. Another card, Split: about the left game it sits bottom left of the right pane (inside it, so it
  never covers its game); about the right game or neither it takes dual screen's own bottom-left corner. Big + small: every
  non-kickoff card takes that corner (the big tile; the small tile is narrower than a card).

# Actions
| Key | State | Does |
|---|---|---|
| OK | card with "OK" shown (after 0.8 s) | opens the countdown card "Switching to <game> in 3..." with **Watch now** (focused) and **Watch both** (only over a sports stream); OK on Watch now skips the countdown |
| OK | no-stream note | Remind me in 10 min |
| OK | Full time card | none (every key works as normal), except the hidden-result card, where OK plays the replay |
| Back | card | closes it; on the countdown card, "Stay here" |
| Left / Right | countdown card, Watch both offered | moves between Watch now and Watch both; moving off Watch now stops the countdown for good (`AlertCountdown.move`); every other key but the volume is swallowed |
| Hold OK | anywhere | never an alert's: goes back to its owner (player menu, Hold OK sheet) |
| Up | card over a paused movie, not focused | focuses the card's Watch button (any other key stays the movie's) |
| OK / Back | card over a paused movie, focused | Watch / close the card |
| Down / Left | card over a paused movie, focused | gives focus back to the movie |

A card is on screen for 10 s (a lead change 12 s, Full time 6 s, passive kickoff 8 s), scaled by Android's "Time to take action".

# Rules
- One alert per card; never cycling; kickoff prompts first; waiting cards go stale after 30 s (score cards 2 min).
- A card never covers a screen's own overlay (guide, controls, menu, dialog, Hold OK sheet): it waits there and its time
  counts only while it shows. A first look at a game never alerts; nothing in a stream's first 10 s.
- **Over a movie or show** (the full player on non-sports content): toasts and the report shortcut stay out; only kickoff
  cards show. OK and Back stay the movie's (`SportsLiveAlertKeys.needsFocus`, true for any movie or show, playing or
  paused) until the viewer moves onto the card. **A movie that plays**: the card is passive ("Pause to watch it"), takes
  no key at all (OK is the pause key), and the game's one deferred offer is kept. **A paused movie**: the compact card
  waits for focus: **Up** (toward the card in the top right; Right still seeks) focuses its Watch button, then **OK** is
  Watch (it switches to the game after the countdown and saves the movie's place) and **Back** closes the card; **Down**
  or **Left** gives focus back to the movie. Until Up is pressed, OK resumes the movie. Pausing or leaving the movie while
  the game is live raises the one deferred offer.
- **Over a sports stream** the card is compact; Watch zaps, Watch both opens dual screen.
- **Make before break** (#481, one rule while something plays: `SportsLiveAlertSwitchGate`, run by
  `SportsLiveAlertSwitch`): with the full player, a movie, dual screen or the mini player on, OK starts the decision while
  the countdown runs, on the game's fresh card (`SportsLiveAlerts.cardToWatch`; not loaded within 2 s: nothing switches,
  busy message). A game with "No stream yet" never replaces what plays: the card closes and the toast says "No stream
  for <game> right now". A game Ready with a link verified in the last 60 s switches at once. Otherwise the game is
  checked first (`checkForSwitch`: the held
  link probed again, else a fresh search and probe, PLAY priority, at most 10 s): Ready or links that can't be tested
  (debrid, server, YouTube) switch as before; no working stream stays with the toast above; no sure answer (busy add-on,
  a probe that timed out or was refused, 403 or 429) stays with "A source is busy right now / Try again shortly". While Watch waits past the countdown the card
  says "Switching to <game>..." and Back still stays. With nothing playing (browsing, Home) the gate does not run: Watch, Watch both and the tip-off auto switch go exactly
  as before #481 (Q4). A hidden result's replay
  keeps its own lookup. Since #804 a game cleared to switch goes at its first frame (below), and links that can't be
  tested stay where no background start may run.
- **True make before break** (#804, folds in #732 #738 #824; `SportsLiveSwitchFirst`, `SportsLiveBackgroundStart`,
  `SportsLiveBackgroundStartRule`): every switch while something plays (a row or card Watch while the mini player plays,
  an alert's Watch over the full player, a movie or the mini player, CH± and guide picks in the full player) starts the
  game in a second, hidden player (the light player: volume 0 and its audio track off, so passthrough sound is off too
  (#838), no audio focus, drawing into an all but invisible view above the screens), tries its links one after another
  (8 s each, 12 s in all; links that need the Stream screen's preparation are never tried), and only at its first
  rendered frame copies the picture, holds the player (still silent) and opens the game's full player. That player
  claims the hold (its sound comes on then; opening, it stops the mini player as any player does) and is covered by it
  until its own first frame (the #39 hold). Another full player still on screen (CH±, over a movie) never lets the hold
  go (#839), also after the claim while it fades out (#868). A switch that ends after the first frame but before the player opens (Back, a newer zap) lets it go unheard,
  and an unclaimed hold goes after 5 s (#841). What plays never stops before that. No decoder for the hidden player
  (a TV that cannot run two): no link is marked, background starts stop for the rest of the app session only (nothing saved, the dual offers stay; #848), and this switch and later ones go the fallback B way
  (checked first, like every switch: Watch, a pick and a zap alike, #840 #892 #894); the hidden player also yields its decoder to the full player's decoder recovery. No frame in time: what plays stays, "No working stream for <game> yet". Only
  preparation links (debrid, server, YouTube): stays, "Couldn't check <game> / Press Watch again to switch anyway"; Watch
  (or the same zap) on it again within 10 s switches as before. A failed zap stays on the game playing, no further skip
  (Q3). No dialog over the video while it looks up and starts (#738); a "Trying <game>... (still on <current>)" toast.
  It ends with nothing switched on Back (consumed with its key-up), a screen change (Home, the mini player expanded,
  dual screen), the app leaving, picture-in-picture, a profile switch, or a newer switch (latest wins). A Ready mark is
  never set to "No stream" by it.
- **Where no background start may run** (`SportsLiveBackgroundStartRule`: dual screen on, picture-in-picture, a decoder
  limit seen on this TV by a preview or dual screen (#106), a hidden-player decoder failure earlier in this session (#848), low memory, or the debug property `debug.nuvio.bg_start=0`; the fallback B): the game is
  checked first and links no probe can test **stay** with
  "Couldn't check <game>" (the stop-rule split); Ready switches as before #804; dead and busy stay as above. Watch both
  replaces nothing, so it still opens dual screen for such a game. **One rule for every entry** (live.35 B4, #892 #894 #902 #903;
  `sportsLiveStepBeforeSwitch`): Watch (any screen, Matchday OK), an alert's Watch, a Choose stream pick and CH+/CH- or a
  panel pick in the full player all go through the same check; only a *proven* link skips it: Dual Screen's pane playing
  that link (Back keeps it, Close this side, Full screen, decoder fallback; a pane with no stream yet is proven only while
  no pane plays, #902), or an alert the gate verified (a plain switch, never one cleared "at its first frame": on a TV with no second decoder that one is checked
  after all, #892). A proven link starts no hidden player either (no third decoder). A pick is verified on the link picked
  (dead: "No stream for <game>"; untestable: "Couldn't check", the same pick again within 10 s goes) and never falls
  back on another link of the game, also in the background start (#903). A zap that finds no second decoder, or runs where no background
  start may, checks the game first: not ready stays on what plays with the same toasts (#894). Replays keep their own path (spoiler rule).
- "At tip-off" setting: Remind me (default) or Switch automatically (10 s countdown, never over a live game on screen,
  never for the no-stream note).
- **Key precedence** (`SportsLiveActivitySeams.dispatchKeyEvent`): an alert card's keys (`SportsLiveAlertSurfaces`: a plain
  OK and Back on a card that shows "OK", every key but the volume on its countdown card) come first, before the screens;
  then the mini player's Play/Pause (expands it) and stop keys; then the screens through Hold OK
  (`SportsLiveHoldOk`). A held OK that a card held back is replayed to the screens, so the player menu or Hold OK sheet
  opens as without a card.
- **Profile or Scores change**: a card shown or queued is cut at once, without its fade, so a score never carries over to
  another profile or a stricter Scores setting. A profile switch also drops everything else the profile before left
  behind (#256): kickoffs held for a link or for Remind me in 10 min, which prompts it answered or put off, its
  close-finish limits and the games it saw end; the new profile's alerts follow its own settings only.
- Settings that change this: see [Settings](/sports-live/settings.md) (Remind my teams, Score alerts level, Full time,
  Close finish, At tip-off).
- Scores under Hide / Off follow [Scores modes](/sports-live/scores-modes.md); an alert that waited in the queue is
  re-checked against the current setting before it shows.

# Under "Live Now: ESPN-first" (live.29, #533)
Under the classic list (the default) everything above is unchanged. Under ESPN-first the alerts read the truth pass
(`SportsLiveTruthHub`, through `SportsLiveAlertTruth`): they demand their games as the ALERTS scope (followed teams'
games, close-finish candidates and reminded games near their start; cleared when the app leaves the foreground) and read
each game's status from the active profile's snapshot (another profile's snapshot counts as nothing judged yet).

Kickoff card, per game (one prompt per game: by its two sides and day, and by its truth GameKey, so two cards of one
ESPN game, or a game attached mid-way, are asked once):

| Truth status this pass | Not asked yet | Asked (Later or deferred offer pending) |
|---|---|---|
| not judged yet, Checking | wait | wait |
| Confirmed Pre, pre-game delay | wait; notes the time it was seen Pre | wait |
| Confirmed Live | the card, "LIVE · Just started", only if it started at most 20 min ago: the Pre → Live change seen (Pre seen within the last 5 min), else ESPN's start. Otherwise nothing, also when a Probably game graduates mid-match (#498) | re-ask / deferred offer as above |
| Probably live, timed start passed at most 20 min ago | held until a stream is verified (probe or "▶ Ready"); the card says "Stream ready", no red LIVE; nothing verified within 20 min: the quiet no-stream note. Links that can't be checked (no HLS): after that one search the card shows at once, once: "Probably live", no red, "Its streams can't be checked before you play" | re-ask / deferred offer as above |
| Probably live with no start, Probably not started, delayed in play | wait | wait |
| Final, postponed / cancelled, Probably ended, or playing | done | done |

- A start delayed while the app was away (its Pre last seen over 5 min before it is seen live) is dated from ESPN's
  scheduled start, so it may get no card: missed, never a wrong "Just started" (review #533 L3).
- Two cards of one game that each had a prompt before the truth judged them share one from then on (asked if either was).
- Every ask of a Probably game waits for a stream verified then, the Later re-ask and the deferred offer too, since its
  card says "Stream ready". Under ESPN-first the alerts also keep the scores polled while any game is judged for them, so
  a reminded game nobody follows is served. Before the profile's list is read (cold start) they wait, never act classic.
- "Just started" only while the game started at most 20 min ago, read when the card shows (once; it never flips on screen): a card that waited (another
  card, an overlay, a pause offer, a Later re-ask) past that shows "LIVE" alone. A Probably game's card never says LIVE.
- Score, close finish and full time cards only for a game the truth attaches to that same ESPN game with a Confirmed
  status; otherwise the score is only observed (the cadence keeps the game's course), never announced.
- Reminders ("Remind me") are unchanged: offered only before a timed start.

# Decisions
- An untimed add-on card no score source confirms is not live to the alerts once past its sport's cap: no deferred kickoff offer, no score tracking (2026-12-04, #808)
- Alert Watch makes before it breaks: dead stays + "No stream for X right now"; unknown is checked first while something plays; links that can't be tested switch as before; busy stays + busy message; browsing gets no extra check; guide picks and the dual picker unchanged (2026-12-04, #481)
- One switch rule for every entry (2026-12-08, live.35 B4, #892 #894 #902 #903): zaps and picks check too; only a proven link skips; Principle 13 "check every switch path"
- True make before break: every switch while something plays starts the game in a hidden player and shows it at its first frame (approach A); where no background start may run (dual, PiP, decoder limit, low memory, flag off) links that can't be tested stay (fallback B, stop-rule split); Ready links also go through the background start (Q1); preparation-only links stay with "Press Watch again to switch anyway" (Q2); a failed CH± stays, no skip chain (Q3); in-player Sources pick out of scope (#829, Q4); no "Back to <movie>" button (Q5); code constant + debug property, no user setting (Q6) (coordinator 2026-12-04, #804; reverses the "untestable links switch as before" part of #481)
- ESPN-first: a Probably live game whose links can't be checked gets its kickoff card once, at once, no red, saying its streams can't be checked; no 20-min wait, no repeated searches, no "no stream yet" note (2026-11-25, #533)
- Close finish only for profiles that follow a team or picked My sports; none under Hide (2026-11-25, #564 #566)
- Shared budget of 6 score / close-finish cards an hour, 2 min apart; kickoff and full-time cards are exempt (2026-11-25, #564 #565)
- One kickoff card size, the compact one, everywhere (2026-11-25, #564 #567)
- OK on a card while browsing: keep as is, measure first (2026-11-25, #564 #570)
- Score alerts: per-sport "Big moments" default, ONE global level Off / Big moments / Every score for all teams, not per team (2026-11-23, notes:tasks/BATCH.md)
- Over a PAUSED movie, OK always resumes the movie; the Watch card takes one extra press (2026-11-24, #91)
- "Alerts over other apps": opt-in, default Off, planned for live.29, not built (2026-11-23, #268)
- MD3 (owner 2026-12-10, #1219): a kickoff ESPN does not confirm in play is a Probably live kickoff (the stream-ready / links-unchecked header) on the classic path too; LIVE only when confirmed; no second kickoff when ESPN later confirms it

# Related specs
* [Scores modes](/sports-live/scores-modes.md)
* [Dual screen](/sports-live/dual-screen.md)
* [Upcoming](/sports-live/upcoming.md)
* [Settings](/sports-live/settings.md)
* [Player cards](/sports-live/player-cards.md)

# Known gaps
* The player-side cards (starting, waiting, error) are in [Player cards](/sports-live/player-cards.md). Nothing in this file is left unverified.
* Code comments that contradict the code (follow-ups): `alertCardPlace` and `AlertCardPlace` say score and full-time cards
  take the toasts' bottom-left corner ("one corner for everything", live.20), but outside dual screen
  `SportsLiveAlertsHost` places every card top right (`alertCardHome`, design audit A3); only dual screen uses the pane /
  corner place. `AlertSpot`'s doc says "top right of the screen, or of one dual screen pane", while the right pane's place is bottom left.
