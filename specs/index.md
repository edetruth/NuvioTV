---
okf_version: "0.3"
title: Nuvio Live specs
description: "Source of truth for what the Nuvio Live app (Sports & Live section of the NuvioTV fork) does, per screen and rule, checked against the code. Use it before changing or testing a feature."
---

# Sports & Live

* [Live Now](/sports-live/live-now.md) - the section's Live now tab: groups, row states, OK and Hold OK
* [Matchday](/sports-live/matchday.md) - the opt-in preview look of Live Now: poster stage, shelves, states, focus, Full guide
* [Home Live now row](/sports-live/home-live-row.md) - the synthetic Live now row on Home, its hero line and card menu
* [Scores modes](/sports-live/scores-modes.md) - Show, Hide until I reveal, Off (Never show): what each shows, loads and times
* [Score-derived tags](/sports-live/hidden-score-tags.md) - a tag or close-finish alert from the score shows only where the score shows; programme titles are no game
* [Replay gate](/sports-live/replay-gate.md) - Search, Library, Continue Watching, Calendar and launcher rows hide a replay whose result the profile hides; kept 70 days
* [Player panel](/sports-live/player-panel.md) - the live games guide opened inside the full player
* [Upcoming](/sports-live/upcoming.md) - the Agenda by day and start time, day bar, Remind me and Watch
* [Results](/sports-live/results.md) - finished games by day, Jump to, hidden scores and reveals, Watch replay
* [Replays](/sports-live/replays.md) - replays by day, Saved for later, how long a replay stays
* [Channels](/sports-live/channels.md) - Favorites, Recent, Popular now and the browse view
* [Catch up](/sports-live/catch-up.md) - Home's Catch up row and the Your teams replay cards: what qualifies, how long it stays
* [Hover preview](/sports-live/hover-preview.md) - the muted preview on a focused game or channel, and its handoff
* [Mini player](/sports-live/mini-player.md) - the docked or corner mini player and Picture-in-picture: keys, start and stop
* [Player cards](/sports-live/player-cards.md) - starting, waiting, recovery and end-of-game cards over a sports stream
* [Alerts](/sports-live/alerts.md) - reminders, kickoff cards (also over a movie), score and full-time cards, toasts, the two homes
* [Dual screen](/sports-live/dual-screen.md) - two games side by side: layouts, sound, key model, pane cards
* [Game page](/sports-live/game-page.md) - header, actions, Game / Box score / Standings / Highlights, hidden scores
* [Team page](/sports-live/team-page.md) - record, Next games, Last 5, Leaders, Follow
* [Player card](/sports-live/player-card.md) - season tiles and last 5 games, spoiler rules
* [Link verdict](/sports-live/link-verdict.md) - the one rule for "is this link live" shared by the start probe, kickoff check and ended check
* [Add-on request pacing](/sports-live/source-pacing.md) - stream requests paced per host by priority; a refused or unsent add-on is unknown, never "no links" (#754)
* [Settings](/sports-live/settings.md) - Settings > Sports & Live: sections, rows, when a row is greyed out
* [Setup](/sports-live/setup.md) - the five-step first-run setup
* [Baseline profile](/sports-live/startup-profile.md) - fork-only ART profile rules that precompile the Sports & Live code (#1171)

# Writing a spec

To write a spec, copy `_template.md` (it is not a concept, so it is not listed above); conventions are in the private notes (docs/design/okf-conventions.md).
