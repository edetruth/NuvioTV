---
type: feature-spec
title: Home Live now row
description: "The Live now row Sports & Live adds to Home, with its cards, hero line, OK and Hold OK behaviour, and when it appears or leaves."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:53:33Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: issue:#1219
  - resource: issue:#808
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeRow.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeMeta.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeSeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeCardMenu.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeFocus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeTodayLine.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/HomeViewModelSportsLive.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveHomeLiveNow.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/navigation/SportsLiveNavGraph.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/home/SportsLiveHomeTruthWork.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTruthViewModel.kt
  - resource: issue:#524
  - resource: issue:#256
---

# Purpose
Put the games that are live right now one press from the home screen, without opening the section. It is the same list
as Live Now, trimmed to the user's sports.

# Where it appears
Home, as a catalog row titled "Live now" (sentinel ids `nuvio.sportslive` / `live_now`), placed with the Catch up row
under Continue Watching, ahead of the addon catalogs. Hidden when Settings > Sports & Live "Show Live now row on Home" is
off. In the Modern layout a muted line "2 games tonight · 1 ready" shows above the row on a day with the user's games
not over yet. The row also exists as the entry to the section: its last card is always See all.

# What it shows
- **Cards**: up to 20 live games (`LIVE_NOW_ROW_LIMIT`). Each game card is drawn by the section (two sides, or a neutral
  card when no two sides are named); an addon's art is never used, so no baked-in score. A channel keeps its own art.
- **Order and scope**: Live Now's own rules (`SportsLiveHomeLiveNow.of`): hidden titles and "A vs B" listings that are no
  game drop out; followed teams first, then My sports by importance; other sports and unplaced games belong to More live,
  not Home. With nothing picked in My sports, everything stays listed.
- **Card footer** (one line, `SportsLiveHomeMeta.cardFooter`), in priority: Postponed/Cancelled/Suspended (ESPN's word,
  whatever the Scores mode, as it carries no score; under Off the feed only ever supplies Postponed and Cancelled,
  [Scores modes](/sports-live/scores-modes.md)) > "Probably ended" > waiting ("Starts 7:00 PM", "Started 7:00 PM" or "Checking score...") > the chip: red
  clock + score (Show), "Live" + "Score hidden" (Hide), "Live" alone (Off) > "Starts <time>" for a game ESPN has not
  started > "Live" + "Watching" for the game playing now > "Live" + "Listed live" or "No score yet" (Show only).
- **Hero** (the focused card): eyebrow "NBA - Live now" (league or sport word; "Starts 7:00 PM" or the waiting/ended word
  replaces "Live now"; a listed-live game ESPN does not confirm reads "Probably live" under the classic list too, as its card, #1337), title cleaned of pipes, status line "● 4:12 - Q4 - BOS 91-88 NYK" (Show only), last line
  "★ Your team - 2 streams".
- **Count**: See all reads "N live" once the first pass has landed (every live game but channels, over games, and cards
  still waiting for ESPN); no count before then.
- **Leaving**: a game ESPN confirms final leaves the row at once (never "Live now" over a final). Probably ended and
  postponed/cancelled games stay labelled and are left out of the count and the zap list. With no games left, the row
  disappears. Home's row is rebuilt in place, never waiting for the full catalog rebuild.
- **Focus**: on a fresh start, while the user has not moved from Home's own first pick, the first Sports & Live row above it
  takes focus; a row the user chose or a restored focus is never moved.

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down / Left / Right | any | Home's own focus movement (upstream); not changed by this feature |
| OK | on a game card | starts a zap session over Home's live games and plays the best stream (or opens the Stream screen per setting); Back from there returns to Home |
| OK | on See all | opens the Sports & Live section |
| Back | row focused | Home's own Back (upstream) |
| Hold OK | on a game card | the section's card menu, defined once in [Live Now](/sports-live/live-now.md) (7-entry cap, `Teams...` collapse); on Home it offers: Game stats (strict ESPN match), Follow / `Teams...`, Watch later (strict match, not a channel), Watch with another game (a live partner exists, the game not over; opens the picker), Report a problem last |
| Hold OK > the Watch later entry | game already saved | reads **Reveal result** and reveals its result (protection) |

# Rules
- Scores: Home shows scores only under Show; Home has no reveal, so under Hide every card reads "Score hidden" and under
  Off only the status words ([Scores modes](/sports-live/scores-modes.md)).
- "A wrong LIVE is worse than none": a game in an ESPN-covered league reads its start time, not LIVE, until ESPN answered or
  10 s passed; under Off ESPN's "started" decides (see Scores modes).
- Status is the one `GameStatus` answer shared with Live Now, the panel and the cards.
- The 30 s section clock re-evaluates labels and finals without recomposing all of Home.
- Home keeps its last pass so a return to Home starts from it; a kept pass is used only for the same profile and Scores mode
  and while at most 10 minutes old (`HOME_LIVE_WORK_MAX_AGE_MS`).
- Two profiles can install the same addon under their own addresses (#256): the list loaded for one install is never
  shown or reused (60 s list cache) for the other; after such a switch the row is empty until the new profile's own load.

# ESPN-first row (live.29 step 7a, #524; classic stays the default)
Under the ESPN-first list ("Live Now: classic list" off for the profile) Home reads the truth pass with Live now's one
producer (`homeTruthWork` over `SportsLiveTruthLiveNow.rows`): a game reads the same status and counts the same on Live
now and on Home (#496). Under the classic list nothing above changes (`SportsLiveTruthViewModel.truth` is null and the
classic pass runs).
- **Demand**: Home demands every game it lists (`HOME`: the row's cards, the hero and the count; keyed on the whole list,
  so a change past the row's first 20 cards counts too) from the truth hub, shown while Home is resumed and hidden
  (judged, neither polled nor link-checked) while paused (HOME key, another app, the screensaver) or covered by another
  screen; cleared when Home's view models go.
- **Return to Home**: starts from Home's last ESPN-first pass of the same profile (at most 10 min old), never from a
  classic verdict and never with a "Checking" flash; a pass made for another profile is never shown.
- **Hero = card**: a game not started, postponed or over reads its card's words in the hero (one formatter).
- **Card footer, one mapping** (status -> footer; never red unless ESPN serves it in play, `homeTruthFooter`):

| Truth status | Card footer | Hero eyebrow | In the row | In "N live" / zap list |
|---|---|---|---|---|
| Confirmed.Live | red clock + score (Show) / "Live · Score hidden" (Hide) / "Live" (Off) | "Live now" | yes | counted / zapped |
| Probably live | "Probably live" (grey, no score) | "Probably live" | yes | not counted / zapped |
| Checking (or not judged yet) | "Started 2:00 PM" / "Checking score..." | the same words | yes | not counted / zapped |
| Confirmed.Pre, Probably not started | "Starts 7:00 PM" / "3:30 PM · in 2 h" | "Starts 7:00 PM" | yes | not counted / zapped |
| Delay after play started | ESPN's word ("Rain Delay") | the same word | yes | counted / zapped |
| Postponed, cancelled | ESPN's word | the same word | yes | not counted / not zapped |
| Probably ended | "Probably ended" | "Probably ended" | yes | not counted / not zapped |
| Confirmed.Final, past its linger, no game | — | — | leaves at once | not counted / not zapped |

- **States x events** (Home is rebuilt in place, never waiting for the catalog rebuild):

| Card now | Event | Reads |
|---|---|---|
| Probably live | ESPN serves it in play | red clock and score; counted |
| Live | hold expired or ESPN down | "Probably live", no score; not counted |
| Live / Probably live | ESPN final | leaves the row at once |
| Probably live | a clock turn ends it (cap, untimed max, no or dead link) | "Probably ended"; leaves the count |
| any | profile switch | "Checking score..." / its start until the new profile's pass (never red, never the old profile's) |
| any | classic list turned on or off | the other list's rules at the next pass |
| any | Home covered by another screen | kept as is (judged, not polled); fresh on return |

- **Count**: See all's "N live" is Live now's count (games ESPN serves in play, and a delay after play started); with none
  confirmed See all shows no number, never "0 live" (plan §1.7).
- **Order** (#580, decision #487): games ESPN serves in play first, then "Probably live", then the rest (not started,
  postponed, probably ended, channels), each tier in the feed's importance order (`homeConfirmedFirstKeys`, over every live
  game, before the row's 20-card cap). The order is recomputed only while the Live now row does NOT hold Home's focus
  (`liveNowRowFocused`) and once no game waits for ESPN; while it holds focus the last order is kept and no card moves,
  whatever ESPN confirms. A game listed while focused joins at the end. Focus leaving the row (or a return to Home with
  focus elsewhere) re-sorts it. The order belongs to one profile (another's is never applied); under the classic list the
  feed's importance order stays.

# Decisions
- An untimed add-on card no score source confirms leaves Home's row once past its sport's cap (it is Live now's Other stream), rebuilt at that moment with no polling; one rule with Live now (2026-12-04, #808)
- Watch on a Live now card while the mini player plays follows the make-before-break rule of alerts.md (2026-12-04, #804)
- Home re-sorts confirmed-first only while the Live now row is not focused and keeps the order while it is; design-lead call (the Live now rule: graduation in place, never a card moved under focus), easy to undo, for the user's TV check (2026-11-26, #580)
- MD3 (owner 2026-12-10, #1219): under the classic list a listed live card with no ESPN game of its own reads "Probably live" (no dot, no score), never "● Live · No score yet"; same rule as Live now and Matchday

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Player panel](/sports-live/player-panel.md)
* [Catch up](/sports-live/catch-up.md)

# Known gaps
* With Settings > When I open a game = Let me choose, OK opens the Stream screen instead of auto-play (setting `OPEN_GAME`); the Stream screen's own keys are upstream.
* Back/Up/Down inside the row are upstream Home behaviour. The Catch up row beside it is in [Catch up](/sports-live/catch-up.md).
