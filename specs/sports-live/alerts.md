---
type: feature-spec
title: Alerts (kickoff cards, score alerts, toasts)
description: What Sports & Live raises over any screen while the app is open: reminders and the kickoff card (also over a movie), score, full-time and close-finish cards, toasts, and the two homes on screen.
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T17:40:00Z" }
verified_against: 00cb0dc22e862fb540ff4ed08d018b69d557b5b6
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlerts.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertEngine.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertCards.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveKickoffHolds.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/ScoreAlertCadence.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/GameReminders.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAlertsHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveToastHost.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveOverMovie.kt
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
  are probed every minute; the first empty probe gives one heads-up toast, and after 20 minutes a quiet note "started,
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
  In dual screen a card about the left game sits bottom left of the right pane, so it never covers its game.

# Actions
| Key | State | Does |
|---|---|---|
| OK | card with "OK" shown (after 0.8 s) | opens the countdown card "Switching to <game> in 3..." with **Watch now** (focused) and **Watch both** (only over a sports stream); OK on Watch now skips the countdown |
| OK | no-stream note | Remind me in 10 min |
| OK | Full time card | none (every key works as normal), except the hidden-result card, where OK plays the replay |
| Back | card | closes it; on the countdown card, "Stay here" |
| Right / Down to Watch both | countdown | stops the countdown (the user is choosing) |
| Hold OK | anywhere | never an alert's: goes back to its owner (player menu, Hold OK sheet) |

A card is on screen for 10 s (a lead change 12 s, Full time 6 s, passive kickoff 8 s), scaled by Android's "Time to take action".

# Rules
- One alert per card; never cycling; kickoff prompts first; waiting cards go stale after 30 s (score cards 2 min).
- A card never covers a screen's own overlay (guide, controls, menu, dialog, Hold OK sheet): it waits there and its time
  counts only while it shows. A first look at a game never alerts; nothing in a stream's first 10 s.
- **Over a movie or show** (the full player on non-sports content): toasts and the report shortcut stay out; only kickoff
  cards show. **A movie that plays**: the card is passive ("Pause to watch it"), takes no key (OK is the pause key), and the
  game's one deferred offer is kept. **A paused movie**: the compact card takes OK; Watch switches to the game after the
  countdown and saves the movie's place. Pausing or leaving the movie while the game is live raises the one deferred offer.
- **Over a sports stream** the card is compact; Watch zaps, Watch both opens dual screen.
- "At tip-off" setting: Remind me (default) or Switch automatically (10 s countdown, never over a live game on screen,
  never for the no-stream note).
- Settings that change this: see [Settings](/sports-live/settings.md) (Remind my teams, Score alerts level, Full time,
  Close finish, At tip-off).
- Scores under Hide / Off follow [Scores modes](/sports-live/scores-modes.md); an alert that waited in the queue is
  re-checked against the current setting before it shows.

# Related specs
* [Scores modes](/sports-live/scores-modes.md)
* [Dual screen](/sports-live/dual-screen.md)
* [Upcoming](/sports-live/upcoming.md)
* [Settings](/sports-live/settings.md)

# Known gaps
* Unverified: the player-side cards (starting, waiting, error) beyond their corner, and the exact keys that reach Watch both.
* Code comments that contradict the code (follow-ups): `alertCardPlace` and `AlertCardPlace` say score and full-time cards
  take the toasts' bottom-left corner ("one corner for everything", live.20), but outside dual screen
  `SportsLiveAlertsHost` places every card top right (`alertCardHome`, design audit A3); only dual screen uses the pane /
  corner place. `AlertSpot`'s doc says "top right of the screen, or of one dual screen pane", while the right pane's place is bottom left.
