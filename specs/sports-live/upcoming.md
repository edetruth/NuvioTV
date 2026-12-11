---
type: feature-spec
title: Upcoming (Sports & Live tab)
description: "The Upcoming tab, an Agenda of games by day and start time: grouping, headers, day tabs, the stage buttons, reminders and when it refreshes."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:51:23Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAgenda.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAgendaView.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveAgendaDayBar.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveEmptyStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveMoreSheet.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/GameReminders.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/GamesToWatch.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveUpcomingLanding.kt
  - resource: issue:#608
---

# Purpose
Answer "what is on, and when" for the coming days: games in start order, the user's teams first, with a way to set a
reminder or start watching one that is about to begin.

# Where it appears
Sports & Live section, second tab (Live now / Upcoming / Channels / Replays / Results). Live now's empty state and its
"Next" line lead here ("See Upcoming").

# What it shows
- **Agenda** (`SportsLiveAgenda.of`): timed games sorted by start (ESPN's start when matched, else the card's, only when it
  has a time of day), under sticky **day headers** (Today, Tomorrow, then "Wed 18 Nov") and **time-slot headers**
  ("3:30 PM - in 2 h 21 m" for one game, "6:00 PM - 4 games" for several; the countdown only inside 24 h). Inside one
  minute a followed team's game goes first, then the listed order. A start already passed (a late game still waiting)
  stays under Today.
- **Games to watch** (`GamesToWatch`): each day opens with up to three big games, heading "Games to watch", or "Tonight's
  best" on Today in the evening. They are also listed again in their time slot.
- **Any time**: the closing group for games with a date but no time, and channels (dated first, then as listed).
- **Day bar** above the list: "Today - Tomorrow - Sat 22 - Any time" tabs plus "Earlier" and "Later".
- **Pending day**: a later date whose games are not sorted yet shows as its own tab with nothing under it until the viewer
  goes there; going there (day tab, Later past the last sorted day, the list's end) sorts that day and every day before
  it, once per load (`showUpcomingDay`), never further than 60 days (`MAX_UPCOMING_DAYS`).
- **Row**: two sides with logos, league tag, source count, followed star, **Remind bell** (outline off, filled blue on;
  none for a game that cannot be reminded), "no streams yet" dimming. Score chips on this tab follow the Scores setting (Upcoming is a scored tab in `SportsLiveScreen`, but an unstarted game has no score to show).
- **Stage** (right, 360 dp): drawn matchup, title, "When", "Stream ready" or "No streams now", then the buttons below.
- **Empty states**: NOTHING_UPCOMING "Nothing coming up yet" / "Your sources list games a few hours before they start",
  action "See Live now". The My sports filter applies (a filter with no games offers Show all).

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | game by game; headers are never focused; Up from the first game goes to the day bar |
| Right | any row | enters the stage (its primary button); Left from the stage returns to the list |
| Focus (no key) | day tab | selects that day and shows its first game; on a pending day it sorts that day now |
| Focus (no key) | a game on the last sorted day | sorts the next pending day ahead of the scroll |
| Left / Right | day bar | between the day tabs, Earlier and Later |
| Fast-forward / next, rewind / previous | row | next or previous time slot (shortcut only; the day bar does the same) |
| CH+ or Page up / CH- or Page down | row | previous (earlier) or next day (shortcut only; CH+ goes back) |
| OK | day tab, Earlier, Later | moves focus to that day's first game / the slot before or after |
| OK | row | does the stage's primary at once: toggles the reminder while **Remind me** leads, else plays (`agendaOk`) |
| OK | stage **Remind me** / **Reminder on** | sets or cancels the reminder for this game |
| OK | stage **Watch** | plays the game's best stream |
| OK | stage **More...** | the card menu |
| Hold OK | row | the same card menu (Remind me, Game preview, Choose stream, Watch with another game, Teams..., Details, Hide from Live Now, Report a problem last) |
| Back | list or day bar | focus goes to the active tab (a further Back leaves the section per default navigation) |

The stage's first button is **Remind me** while the timed start is more than 15 min away and a reminder can be set
(`upcomingStageButtons`, `REMIND_LEAD_MS`); inside 15 min, or when no reminder can be set, it is **Watch**. **More...** is
always second.

# Rules
- Reminders and what they raise: [Alerts](/sports-live/alerts.md). A reminder is offered only for a game with a timed start.
- Upcoming refreshes every 10 minutes while open (`SportsLiveRefreshPlan`); opening it with a stale sort sorts again at once.
- **First landing** (#608, `SportsLiveUpcomingLanding.kt` + the board key in `SportsLiveViewModel`): each visit of
  Upcoming (a tab or chip chosen, a manual Refresh on it, a profile or setting change) builds once and shows once. With
  Scores on, its first board waits until its Today games are all answered by the score feeds (matched or confirmed
  absent) or its Games to watch is full, at most 1.5 s after the open (the tab chip is selected at once; the list area
  shows its loading rows). A recent board of the same games kept from a real build shows at
  once when it is ready. Once shown, the order is frozen for the whole visit: rows update in place, a game that left is
  dropped where it was (an emptied day goes), a game whose start moved keeps its time slot and that slot's time, a pick
  no longer big leaves Games to watch, and new games and late picks wait for the next visit. Back from the player keeps
  the visit.
- Upcoming built ahead (from Live now, after Live now has drawn) waits for its scoreboards' answers (at most 5 s) before it builds.
- A start time never comes from an add-on's `released` when that is the time of the request (milliseconds in it, at most 2 min after now and at most 30 min before it, no start in releaseInfo; a start on a whole second is a real kickoff before, at and after it, and a start further ahead always is, #694): such a row has no start, so it is never live by the clock (`SportsLiveTimeParser.parseStart` with nowMs, #546).
- Scores, where any apply, follow [Scores modes](/sports-live/scores-modes.md).
- Games hidden with Hide from Live Now are filtered out of Live now and Upcoming only.
- **ESPN-first list** (live.29 step 7c, #524; classic unchanged): a game leaves Upcoming once the truth pass serves its ESPN
  game in play (`upcomingTruthLiveEvents`, the games Live now shows red), not on a probably live reading; the other rules
  (own start passed, ESPN final, a late start's grace, a past date-only row) are as before. Rows beyond the truth pass's
  window stay time-based: Upcoming demands nothing from it.
- Every action works with the basic D-pad; the rewind, fast-forward and CH keys are shortcuts only.

# Decisions
* 2026-11-26 (#607 #612): Games to watch are listed by start time, soonest first; the stakes score only decides which games (up to three) are picked. Equal starts keep the stakes order.

* 2026-12-04 (#812): **Game preview** is always in the card menu of an Upcoming game (not a channel), in the same slot after Remind me, matched to an ESPN game yet or not (`sportsLiveAlwaysOffersGamePreview`). Matched: it opens the Game page. Not matched yet: it opens the Game page on a pending preview (`SportsLivePendingPreview`, #846): the card's name and "Loading the game preview..." (`sports_live_game_preview_loading`) while ESPN has not answered for the card (#850: never "No preview" while loading); the page tracks the card's scores itself and, once matched, the full Game page replaces it. "No preview for this game" (`sports_live_no_preview`) shows only once ESPN confirmed it has no game for the card, the match is an individual sport, or Scores is Off (`sportsLivePreviewMatch`), or ESPN is unreachable for the card, or it has not answered within 30 s (`SPORTS_LIVE_PREVIEW_WAIT_MS`, one score-feed retry cycle, #852): the page then stops asking. Back always works. Other tabs keep the match gate.

* 2026-12-06 (#905): A big game's reason line and the stage's tennis round never show a round or event name that is a game status word by itself (`RoundLabel`). "Final"/"Finals" reads "Tournament final", so a scheduled tennis final never reads as over. Any other status word ("Live", "Postponed", "Full time"...) is dropped.
* 2026-11-26 (#607 #608): Upcoming builds once, holds an open up to 1.5 s for its Today to be answered, and never re-sorts during a visit; a moved game keeps its slot and slot time; late picks and new games wait for the next visit (full freeze).

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Alerts](/sports-live/alerts.md)
* [Game page](/sports-live/game-page.md)

# Known gaps
* Sorting the next day is triggered by focus (a game on the last sorted day, or Later past it), not by reaching the list's end.
* A code comment in SportsLiveScreen.kt (agendaJump) says the left and right arrows jump a time slot; the code binds media rewind / fast-forward, not the arrows (follow-up).
* Home's Live now card menu and the player panel keep the match gate (they list live games only).
* The Agenda's row copy for non-two-team events (races, fights) is not specified here.
