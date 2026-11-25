---
type: feature-spec
title: Scores modes (Show, Hide until I reveal, Off)
description: What the Settings > Sports & Live > Scores choice does on every surface, including the Off rule (a game is live once ESPN says it started, ends only by the clock).
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T15:58:04Z" }
verified_against: ae07a6ddfaf44e7849833804797fb33f54f0da66
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ScoreSettings.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SpoilerPolicy.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SportsLiveOffStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/LiveScoresRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/GameStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
  - resource: repo:app/src/main/res/values/strings_sports_live.xml
---

# Purpose
One setting decides whether a result can ever be seen: a wrong score is worse than none, and a spoiled game cannot be
unspoiled. The same rule ([SpoilerPolicy]) is read by every surface.

# Where it appears
Set in Settings > Sports & Live > Scores (picker: **Show**, **Hide until I reveal**, **Never show**). Read by Home, Live Now,
Results, Upcoming cards, Game page, Team page, the player panel and banner, alerts. Stored names: `SHOW`,
`HIDE_UNTIL_FOCUSED`, `OFF`. Under Off the user may call it "Off"; the picker word is "Never show" (the Status line says "Off").

# What it shows
| Mode | Score / result | Data loaded | Statuses shown |
|---|---|---|---|
| Show (default) | everywhere, except spoiler-safe games (opened from Catch up / a replay, "my teams" protection) until Reveal | polled as normal | LIVE with clock, Final/FT, Postponed |
| Hide until I reveal | a card reads "Score hidden"; a focused row reveals after 1 s on it (Results rows, strip cards, panel rows) or via Reveal; Home never reveals | polled as for Show | same words, scores masked |
| Off (Never show) | never on a card, row, chip or Home; only a page's Reveal loads a result (Game, Team, Player card) | no score feed; only start times, see Rules | "started" (red LIVE), "Postponed", "Cancelled" |

Option "Hide scores for my teams only" is stored as Show plus the "my teams" switch (nothing else changes in storage).
Per surface switches live in `SpoilerSurface`; Home has no reveal (`HOME_HERO`: Show only). Under Off, season record,
standing and stats follow the same load rule: Game page hides them with the score, Team page and Player card show them
whenever data may load (unverified: whether a page's Reveal is offered with nothing loaded under Off).

# Actions
| Key | State | Does |
|---|---|---|
| OK on the Scores row | Settings | opens the picker; OK picks, Back closes without change |
| Up / Down | picker | moves between the three choices |
| focus dwell 1 s (no key) | Hide, on a row that reveals on focus | shows that game's result (unverified: it hides again on leaving) |
| OK on Reveal / "Reveal result" | Hide or Off, on a page or menu that offers it | reveals one game's result (Off: loads it; unverified: which menus offer it) |

# Rules
- Spoiler policy: `SpoilerPolicy.visibility(mode, revealed, context)`. Mode unknown (null) shows nothing. A postponed or
  unknown game has no result, so its status shows in every mode. A protected game never shows a score.
- **Off rule (live.29 step 2c, "C-start")**, from `SportsLiveOffStatus`: ESPN may tell an Off profile only that a game
  has started. A game turns red LIVE once ESPN says it is in play. It ends only by the clock (expected game length for the
  sport + late start + buffer, from its start; from first seen if ESPN gave no time), never early from a final, a grey or
  a feed that stops answering. No score, clock or result is ever kept. The only other words are "Postponed" and
  "Cancelled" (delays and suspensions are dropped).
- **No score delay under Off**: the Score delay row is hidden under Off (`SCORE_DELAY` needs mode != Off), and the status is
  served at once (`served(..., delayMs = 0)`; review finding F9). Once ESPN said "started" the game is not asked for a status
  again until its clock end.
- Polling under Off: schedule reads every 15 min (`SCHEDULE_CHECK_MS`); a game started per its addon but not yet
  confirmed is asked again every 2 min (`SportsLiveOffStatus.CHECK_MS`), about 10-60 requests an hour.
- Show / Hide delay: Score delay choices 0, 15, 30, 60, 90 s; a profile that never set it gets 60 s (addon streams run
  about a minute behind ESPN); "Real-time scores" (opt-in) has no delay even while video plays.
- Under Off: Score delay, full-time and close-game alerts, my-teams switches and the Catch up row are disabled with the
  reason "Off because Scores is set to Never show"; score alerts need Show.
- "Listed live" (addon lists it, ESPN cannot place it) is never shown under Off. Live now without an ESPN answer: a game in a
  feed-covered league reads its start time, not LIVE, for up to 10 s ([SportsLiveScoreWait]); under Off no wait applies.

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Home Live now row](/sports-live/home-live-row.md)
* [Player panel](/sports-live/player-panel.md)

# Known gaps
* The `ScoresMode.OFF` doc comment in `ScoreSettings.kt` still says "no polling at all"; since step 2c Off does read
  statuses (above). The Settings help text says "only start times are checked", which is the same idea.
* Unverified: exact words/behaviour of the Reveal entry under Off on every page; whether Results shows anything under Off.
* The step 2c TV check (silent, real device) is not recorded in this spec.
