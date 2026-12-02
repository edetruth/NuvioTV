---
type: feature-spec
title: Replays (Sports & Live tab)
description: "The Replays tab: finished games' replay links grouped by day, spoiler-safe rows, Saved for later, how long a replay stays listed, and what OK does."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:54:16Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAgenda.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveEmptyStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveCatchUp.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ReplayLifetime.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/CatchUp.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/GameDay.kt
  - resource: issue:#426
  - resource: issue:#243
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayGate.kt
  - resource: issue:#117
  - resource: issue:#459
  - resource: issue:#362
  - resource: issue:#638
  - resource: notes:plan-117-256.md
---

# Purpose
Watch a finished game later without learning how it ended first. Rows never show a score.

# Where it appears
Sports & Live section, fourth tab. The Catch up strip on Live now and the Catch up row on Home list followed teams'
replays with their own lifetime rule (below).

# What it shows
- **List by day** (`SportsLiveAgenda.ofReplays`): sticky day headers newest first: Today, Yesterday, then dates; within a
  day newest first. Replays with no date close the list under "Other replays". No time-slot headers.
- **Saved for later** comes first: the replays of games saved with Watch later, newest first, under that heading.
- A replay's day is the game's day (`GameDay`): its ESPN game's when strictly matched, as on the Game page and Results. A
  replay dated in the future reads as Today.
- **Row**: the two sides with logos and league when strictly matched to ESPN (never its score), else the addon's clean
  title. No Follow per side on this tab.
- **Stage** (360 dp): the matchup and the buttons **Watch replay** (primary) and **More...**.
- The sport filter applies (Replays is one of the three My-sports-scoped tabs; its header filter reads "My sports" while My sports scopes the tab, and "All sports" only when it does not: `SportsLiveScreen` checks `mySportsScoped` first).
- **Empty**: "No replays yet" / "Finished games show here once your sources post them", action "See Results".
- A team folder (a series-type item from an addon) opens its detail page; a game replay plays at once.

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | row by row |
| OK | row | plays the replay, spoiler-safe (a team folder opens its detail page instead) |
| OK | stage **Watch replay** / **More...** | plays / opens the card menu |
| CH+ / CH- (Page up / down) | row | previous / next day (shortcut only) |
| Hold OK | row | the card menu (shared rules, 7-entry cap and `Teams...` in [Live Now](/sports-live/live-now.md)): Choose stream, Game stats and Team pages from the replay's strict ESPN game, Watch later (reads Reveal result on a saved game), Details, Report last; no Follow per side here |
| Back | list | focus to the tab |

# Rules
- Replays refresh only when the tab opens and its last fetch is more than 10 minutes old (no timer).
- **Lifetime of a followed team's replay** in Your teams and Catch up (`ReplayLifetime.keeps`): it leaves when the replay
  was watched past half of the game; or the result is known (watched live 20 min, the final score was shown in Results, a
  Full time alert or the Game page); or the team's next game has started; or 48 h after the game's end (4 days for a big
  game). **Watch later** overrides all of these except "watched": it stays until the replay is watched or its protection
  ends (7 days after saving, `WATCH_LATER_MS`).
- Saving a game for later hides its result for 7 days; "Reveal result" undoes it.
- Replay link names must not leak the result while it is hidden (`sportsLiveHidesReplayLinks`, the same rule as Results).
- A replay's player has no zap session, so Hold OK there opens the app-wide Hold OK sheet (Report a problem and Cancel only, `SportsLiveHoldOkHost`).
- **Replay gate** (`SportsLiveReplayGate`, #117): every replay the Replays tab lists (and its other sources' copies) is
  remembered on the device for 14 days after it was last listed (newest 3,000). Opened from anywhere else (Search, the
  Library, Continue Watching, Home rows, a back stack restored after the app was closed) it is masked whenever the
  active profile's Scores setting and protection would hide it: Detail page, Stream screen, player (titles, link names,
  file name, next episode, Sources, no length), no Add to Library, no watch progress, and its cards in Search, the Library,
  Home rows and Continue Watching show the title score-masked with no artwork, blurb or release info. The rule is the
  section's own for a replay with no ESPN game: Hide until I reveal / Never show: masked; Show: masked only for a game
  saved for later or a followed team under "my teams" protection. A team folder's episodes go with their folder.
- The gate fails closed for a remembered replay: masked until the active profile's setting is read, right after a profile
  switch, and (read back after the app was closed, without its card) under Show whenever any game could be hidden (the
  team folder rule). A replay the section opened with its result shown (revealed on Results) stays unmasked elsewhere
  until that profile's setting or protection changes. Titles the section never listed are never masked.
- The player masks by the video it plays when only that one is a hidden folder's (#638).

# Decisions
- Hide Add to Library on hidden replays only; other titles unchanged (2026-11-24, #426)
- A replay's Details opens MASKED, not hidden (2026-11-24, #243)
- A hidden replay's player shows the elapsed time only: no total length and no "Ends at" (a long match or extra time would
  hint the result). The seek bar stays for seeking but has no proportional fill or buffered mark (the fill would show the length; orchestrator call, #364). Same mask as the link names (`SportsLiveExtraSources.isSpoilerSafe`);
  live games and ordinary titles are unchanged (2026-11-26, #364; design call, for the user's TV check: seek a hidden replay, the bar stays empty)
- Search, Library and Continue Watching mask only replays the app has seen in Sports & Live, never other titles from a
  sports addon (owner, 2026-12-01, #117 #459 #362)
- #117 re-aimed at the replay gate; the original per-screen refactor closed as done in live.29 (owner, 2026-12-01, #117)

# Related specs
* [Results](/sports-live/results.md)
* [Game page](/sports-live/game-page.md)
* [Home Live now row](/sports-live/home-live-row.md)
* [Catch up](/sports-live/catch-up.md)

# Known gaps
* Not yet read from code: where a replay starts (start or last position), and resume for a partly watched replay (the Resume
  chip is specified for Live now and Channels only).
* Catch up's own selection rules (`CatchUp.select`) are in [Catch up](/sports-live/catch-up.md).
