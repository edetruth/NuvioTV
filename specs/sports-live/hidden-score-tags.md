---
type: feature-spec
title: Score-derived tags and programme titles
description: "A tag or alert that comes from the score shows only where the score shows; a title whose side is a date or a programme word is no game."
status: draft
verified: { by: claude/opus-5.5, at: "2026-12-08T19:00:00Z" }
verified_against: 2f99b77dc
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScoreboard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlertEngine.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/alerts/SportsLiveAlerts.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveOtherStreams.kt
  - resource: issue:#1032
  - resource: issue:#1036
---

# Purpose
Under Hide until I reveal (or for a protected game) a tag such as "Close game" tells how the game is going, which is a
spoiler. And a programme listed with a date or a show name as a "team" is not a game.

# Where it appears
Live now rows (classic and Matchday), the in-player panel, the stage, guide marks, Home's Live now row (all read the
same row model), the close-finish alert card, Settings > Sports & Live > Close-game alerts.

# Rules
## Rule 1: a tag that comes from the score shows only where the score shows
- Score-derived: "Close game", "Close - late", "Just scored", lead change, overtime from the score, red zone, bases
  loaded, the close-finish alert ("CLOSE FINISH", "final minute").
- Schedule-derived tags (league, round name, time, sport) are always fine.
- "Where the score shows" = the row's chip is Live or Final (the same chip rule as the score itself), so Hide before the
  reveal, protected games and held results show no tag; after the reveal the tag comes with the score.
- Rows: `ScoreboardRow.closeGame` needs a Live/Final chip; `scoreboardRows` drops an excitement tag from a row that is
  not `scoreShown`. Guide marks, panel and stage read these fields.
- Excitement tags (whyTags) are built under Scores = Show only.
- Close-game alerts (crunch) run under Show only (not names-only under Hide: the words say the game is close): tracking,
  evaluation and `stillShowable`. The Close-game alerts setting is enabled only under Show, as Score alerts; its
  subtitle says "Only when Scores is Show".

## Rule 2: a programme is no game
- A side that is a date or weekday with a number ("TUE, 12/8", "Tuesday 8 December", "2026-12-08") or that holds a
  programme word (show, highlight(s), magazine, recap, preview, review, replay, documentary, pre/post show) makes the
  title a programme: `SportsLiveOtherStreams.isNotGameTitle` -> Other streams (classic and ESPN-first lists), no codes,
  no stage.
- Data-driven word lists, no add-on or title names. A club such as "Connecticut Sun" or "1860 Munich" is not a date
  side (needs a number and only weekday/month/number words).

# Hard invariants
- No score-derived word on a row, card or alert whose score is hidden.
- Show behaviour unchanged.

# Decisions
* A not-started game has no score, so it has no "Score hidden" chip and its tags follow the start time (owner 2026-12-08, #1076)
* Score-derived tags follow the score's own chip rule; close-finish alerts Show only (2026-12-08, #1032)

# Related specs
* [Scores modes](/sports-live/scores-modes.md)
* [Alerts](/sports-live/alerts.md)
* [Live Now](/sports-live/live-now.md)
* [Settings](/sports-live/settings.md)

# Known gaps
- Upcoming/Matchday listings of a programme title are not routed (isNotGameTitle acts on Live now rows only), #1036.
- Under Hide the greyed Close-game alerts row's help line names the wrong reason (see #1032 verifier comment).
