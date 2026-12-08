---
type: feature-spec
title: Replay gate outside Sports & Live
description: "Search, Library, Continue Watching, Calendar, Home and the launcher rows ask one question before showing a sports replay: does the active profile hide its result?"
status: draft
verified: { by: claude/opus-5.5, at: "2026-12-08T20:00:00Z" }
verified_against: beb94343d
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayGate.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayExclude.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayRecords.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/calendar/CalendarPolicy.kt
  - resource: issue:#362
  - resource: issue:#459
  - resource: issue:#776
---

# Purpose
A sports replay's title, art or episode names can carry the result. Outside Sports & Live the app must not show them
to a profile that hides that result.

# Where it appears
Every surface outside Sports & Live that can list or open a replay the section has listed.

| Entry | What a hidden replay does |
|---|---|
| Search results, suggestions strip, keyboard bar | card masked (score-masked title, no art or blurb) or left out; suggestions masked (`sportsLiveSuggestionNames`) |
| Search, Discover, Home and Library cards | `sportsLiveCardPreview`: masked title, no poster, background, logo, description or release info |
| Library list and tabs | left out (`sportsLiveShownLibraryEntries`) |
| Continue Watching (In progress, Next up) | masked title, episode title, thumbnail and blurb (`sportsLiveContinueWatchingItem`) |
| Android TV launcher rows | left out when any profile hides it (`sportsLiveShownProgress`) |
| Calendar and Home premieres | the folder or episode left out (`sportsLiveShownCalendarSeries`) |
| Detail, Stream, Player opened from any of these | masked as when opened from the section (`sportsLiveSpoilerMaskId`, process-death safe) |

# Rules
- One question for every surface: `SportsLiveReplayGate.hides` / `SportsLiveExtraSources.isSpoilerSafe`; the decision
  itself is `ReplayRule.hidden`, shared with the section (see [Replays](/sports-live/replays.md) and
  [Scores modes](/sports-live/scores-modes.md)).
- Only replays the section has listed are known; any other title is never touched.
- Fails closed: a known replay is hidden while the profile's rule is unread.

# Hard invariants
- Persisted (gate data v2) and restored after a restart or process death; not an in-memory list (#362).
- A replay is known for `KEEP_MS` = 70 days after it was last listed, at least the Calendar look-back
  (`CALENDAR_PAST_WINDOW_MS`, 62 days); `SportsLiveReplayKeepTest` pins it (#776).
- At most 3,000 known replays; those listed longest ago go first, never one listed now.

# Decisions
* Keep 70 days so the Calendar never shows a team folder's episode titles the gate has forgotten (2026-12-08, #776)

# Related specs
* [Replays](/sports-live/replays.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Score-derived tags](/sports-live/hidden-score-tags.md)

# Known gaps
* A replay last listed over 70 days ago, or evicted by the 3,000 cap, shows its title like any other (#1016)
* Hidden rows marked synced; alternative-id series (#1017)
