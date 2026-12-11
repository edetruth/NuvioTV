---
type: feature-spec
title: Catch up (Home row and Your teams replays)
description: "Followed teams' finished games with a strict replay match, shown on Home's Catch up row and as replay cards in Live now's Your teams strip: what qualifies, how long it stays, spoiler-safe playback and its switches."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:52:40Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/CatchUp.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/CatchUpRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ReplayLifetime.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveCatchUp.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveYourTeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlay.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeSeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/HomeViewModelCatalogPipeline.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/local/SportsLivePreferencesDataStore.kt
---

# Purpose
Let a fan pick up where their teams left off: the games they missed, to watch later, with no score shown. A game is
listed only when a replay strictly matches it, because a wrong replay is worse than none.

# Where it appears
- **Home**: the row "Catch up · your teams", heading the sports rows under Continue Watching, above Live now.
- **Live now**: replay cards in the Your teams strip (at most 3, see Rules).
- Both read one list (`CatchUpRepository.items`); the row and the strip are two views of it.

# What it shows
- **Qualifying game** (`CatchUp.select`): a final a followed team played in, not an individual sport, with a valid start
  time already past, started within 4 days (`WINDOW_MS`), ended since the last visit (or already listed or pending, or
  saved for later), not watched, and with a strict replay match. A series folder never counts: OK must play a replay.
  Newest first. A game with no replay yet is remembered as pending and listed once one arrives.
- **Home card**: ESPN's "away at home" name, the league, "Final - Sun 15 Nov" (the game's local date), the Replay pill,
  drawn game art. It never carries the replay's title, poster or description, and never a score. A replay left part-way
  reads "Resume 1:12:30" in place of the date line.
- **Strip card**: slim, logos and short names; the stage shows Watch replay (`YourTeamsEntry.Replay`), never a score.
- **Loading**: Home holds the row's place and title while the days load (`loading`), so rows never shift; it lets go
  400 ms after loading ends with nothing to show. Empty: the row is simply absent.
- The strip heading counts "N replays".

# Actions
| Key (basic D-pad) | State | Does |
|---|---|---|
| OK | Home card / strip card | plays the replay at once (`playReplay`), from where it was left, never the addon's page or Stream screen |
| OK | replay offered by several sources | a picker, one button per source named by the source only; OK plays that source's best stream |
| OK | replay with no stream found | a "no stream" message (`NoStream`) |
| Hold OK | Home card / strip card | the More sheet: Start over (only with a place to resume), Game stats (score behind Reveal), Watch later (no spoilers) / Reveal result, Mark as watched ("Remove from Your teams" on the strip) |
| Back | picker, sheet or resolving dialog | closes it (Back cancels the lookup) |
| Left / Right | row or strip | card by card |

# Rules
- **Matchday Catch Up** (#263) is a separate, all-teams list (Today + Yesterday finals and replays, [Matchday](/sports-live/matchday.md)); it reuses this row's resume and watched marks, not its selection. This row is unchanged.
- **Lifetime** (`ReplayLifetime.keeps`, summarised in [Replays](/sports-live/replays.md)): leaves when watched past half
  of the game's length or to its end; when the result is known; when the team's next game (from the days loaded) has
  started; or 48 h after the estimated end (4 days for a big or close game). Watch later keeps it until watched or 7 days
  after saving. Checked again on every open.
- **Estimated end** = start plus the sport's length (`SportsLiveGameLength`); ESPN gives no end time.
- **"Since"** (`CatchUp.since`): the last visit; opening again within 30 min is the same visit. Never opened: 4 days back.
  Days reload on a resume at most every 10 min, never on a timer, at most two days in parallel.
- **Spoiler-safe playback**: `spoilerSafeReplay` renames the replay to ESPN's matchup and clears its description, release
  info and artwork, so the player shows none of them. The Game page opens with the score behind Reveal
  (`catchUpGameRequest`, `revealed = false`) whatever the Scores setting.
- **Strip**: replays newest first, at most 3 (`MAX_REPLAYS`), one per followed team (a newer game supersedes); kept games
  are chosen first and always stay.
- **Per profile**: marks, visit and played time belong to the active profile; a profile switch starts over.
- **Switches** (`SportsLiveSetting.CATCH_UP_ROW`, default on): the Settings "Catch-up row" switch. Nothing loads and the
  list is empty when the switch is off, Scores is Off (no score data at all), the section is off, its Home row is off, or no
  team is followed. The switch is greyed with the reason when Scores is Off or the Home row is off.

# Related specs
* [Replays](/sports-live/replays.md)
* [Live Now](/sports-live/live-now.md)
* [Home Live now row](/sports-live/home-live-row.md)
* [Settings](/sports-live/settings.md)
* [Scores modes](/sports-live/scores-modes.md)

# Known gaps
* The Settings subtitle says the row is "on Home and Live Now", but `rowOn` also requires the Home row switch, so
  turning Home's row off also removes the replay cards from Live now's strip (code wins). The off-reason text calls it
  the "Live now" row on Home.
* [Replays](/sports-live/replays.md) listed Catch up's selection rules as not specified; they are here.
* Unverified: the order of the stage buttons, and where a replay starts on a TV (the code registers the resume place with
  `prepareReplay`; the player's use of it was not read).
