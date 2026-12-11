---
type: feature-spec
title: Sports & Live settings
description: "Settings > Sports & Live: sections, every row and its choices, when a row is greyed out and how the help line says why, the sub-pages and the defaults."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:55:14Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsContent.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsRows.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveMySportsScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveScoresStatus.kt
  - resource: issue:#94
  - resource: issue:#339
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLivePlayKeys.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ScoreSettings.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/truth/SportsLiveTruthPorts.kt
---

# Purpose
One place to decide what Sports & Live shows, how it protects against spoilers, what it alerts about and how games play,
with a help line that always says what a row does or why it is off.

# Where it appears
Settings > Sports & Live (one pane). Sub-steps open in the same pane and Back returns to the row that opened them:
My teams, My sports (and a sport's leagues), Teams I'm reminded about, Hidden, Catalogs. Results' "Edit my sports" opens My
sports on its own (Back returns to Results, which reloads).

# What it shows
Flat rows, section titles in caps, a fixed one-line-or-two **help line** at the bottom for the focused row. Switches
read On / Off; other rows show their value or a chevron. Sections in order, rows in order:
- **Scores and spoilers**: **Scores** (Show / Hide until I reveal / Never show), **Score delay** (0, 15, 30, 60, 90 s),
  **Hide scores for my teams only**, **Hide my teams' results until I reveal** (on until the profile sets it).
- **What I follow**: **My teams** (page: "+ Add a team" first, then the teams in follow order; OK on a team asks "Stop
  following <team>?" with Cancel focused), **My sports** (one row per sport; a sport with several leagues opens a leagues
  page, soccer starts with "All competitions").
- **Alerts**: **Remind me for my teams** (switch), **At tip-off** (Remind me / Switch automatically), **Score alerts** (Off /
  Big moments, default / Every score), **Full time alerts**, **Close game alerts** (switches), **Teams I'm reminded about**.
- **Playing**: **When I open a game** (Play best stream / Let me choose), **OK on live** (Show controls, default / Pause),
  **When a game ends** (Move to the next game, default / Ask / Stay), **Hide links this TV can't play**, **Picture-in-picture**
  (plus a row opening the system's own setting, only when the device has one).
- **Home and rows**: **Show Sports & Live section**, **Show "Live now" row on Home**, **Catch-up row**, **Preview games on hover**.
- **Setup**: **Run setup again**, shown only once first-run exists ([Setup](/sports-live/setup.md)).
- **Status**: **Scores status** (is ESPN's data reaching the app; a failure shows since when).
- **More** (collapsed each time the screen opens): **In-player guide** (Side panel / Table smooth, default / Table jump),
  **Data saver**, **Real-time scores**, **Live Now: classic list** (switch, On by default; every build since Live Now
  reads the truth pass, live.29 step 6, #528), **Reset stream memory**, **Hidden** (titles hidden from Live Now; OK shows one again),
  **Catalogs** (only when there are any), **Report a problem** (opens the last report with its QR code, saving one first
  when there is none).

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | row by row; focus lands first on a sub-page's first row, the row that opened another screen, else Scores (or Show Sports & Live while the section is hidden) |
| OK | switch row | toggles it |
| OK | picker row | opens a small choice dialog (`ScorePicker`: Scores, Score delay, When I open a game, When a game ends, OK on live, In-player guide, At tip-off, Score alerts, Scores status) |
| OK | page row | opens the sub-page in the pane |
| OK | greyed row | nothing; the row keeps focus so the help line can say why |
| Back | sub-page | returns to the row that opened it; from the main page, leaves Settings |

# Rules
- A row that cannot be used stays focusable and its help line names the cause and the fix, in this order: the device, the
  hidden section, then the setting that greys it. A setting that is the cause also names what it switches off.
- Almost everything needs **Show Sports & Live section** on. Always usable: Show section, Reset stream memory, My teams, Run
  setup, Hidden, Report a problem.
- Needs Scores not Off: Score delay, Full time alerts, Close game alerts, Hide scores for my teams only, Hide my teams'
  results. **Score alerts** needs Scores = Show. **Catch-up row** needs the Home row on and Scores not Off. **Hover
  preview** is off under Data saver. Picture-in-picture also needs device support.
- **Score delay**: a profile that never set it gets 60 s (addon streams run about a minute behind ESPN); the stored default
  of the setting object is 0. **Real-time scores** (opt-in) removes every delay, also while video plays; the game on screen
  never shows our score.
- **Preview games on hover** is Classic view only: while Try Matchday is on its row reads "Preview games on hover (Classic view only)", is greyed (stays focusable, the help line says why) and keeps its stored value; turning Matchday off makes it usable again with the same value (#339).
- **Never show** keeps no score data and checks only start times; the Results tab disappears and no Game stats entry is offered
  on Live now, Home or the panel, so a Game page (which shows its result on Reveal) is reached only from Team page and
  Standings rows ([Scores modes](/sports-live/scores-modes.md)).
- **Hide scores for my teams only** is coupled to the Scores row (`ScoresChoice`): turning it ON stores Show plus the my-teams
  protection, yet the Scores row then reads "Hide until I reveal" and Score alerts stays enabled (storage is Show); turning it
  OFF switches the profile to Hide until I reveal for all games, not back to Show. First-run setup offers it as its own fourth
  card ([Setup](/sports-live/setup.md)).
- Rows marked "This TV only" in their help (Show section, Home row, Hover preview, PiP, Data saver, Hide unplayable) are
  per device; the rest are per profile (unverified: exact sync set, see `SportsLiveSettingsSync`).
- **Live Now: classic list** (live.29, #532): On keeps today's Live Now (every stream listed as live, no live-score
  check); Off runs the ESPN-first truth hub for that profile. Stored per profile on this TV (`sports_live_live_now_logic`,
  not in the account sync); needs the section shown. Off: Live Now draws the truth pass (lanes LIVE / PROBABLY LIVE,
  see [Live Now](/sports-live/live-now.md), "ESPN-first list"); the change lays the list out afresh.
- **Try Matchday (preview)** (Matchday M1, #321): a switch in More, just before **Live Now: classic list**; help "A new look
  for Live Now. Turn off to go back to the Classic screen. This profile, on this TV only". **Offered since M3** (#262;
  `SportsLiveFace.MATCHDAY_PREVIEW` is true; it only offers the row, the stored choice stays off until the user turns it on). See [Matchday](/sports-live/matchday.md). Stored per
  profile on this TV (`sports_live_matchday_preview`, absent = off), never in the account sync (`SportsLiveSettingsSync`
  is an allow-list and the key is not on it). Needs the section shown.
- **Main card preview** (#1364, #714): a picker in More, right after **Try Matchday**, listed only where Try Matchday is: **With sound** (default) / **Muted** / **Off**. Stored on this TV for every profile (`SportsLiveDevicePreferences`), never synced. Help: "What the big card on Matchday plays while it has focus. With TalkBack on, it plays muted. This TV, every profile". Muted = picture only; Off = poster only. With a screen reader on, With sound plays muted (`mainCardPreviewPlay`). The first 3 Matchday opens that play with sound show "Sound on · move to silence · change in Settings" for 4 s on the video (count on this TV, `mainCardHintOpens`); never muted, never under TalkBack.
- Stopping to follow a team is never one press (Cancel has focus).
- Every row works with the D-pad alone.

# Related specs
* [Scores modes](/sports-live/scores-modes.md)
* [Alerts](/sports-live/alerts.md)
* [Setup](/sports-live/setup.md)
* [Player panel](/sports-live/player-panel.md)

# Decisions
* 2026-12-09 #94 (owner, plan Q2): the white focus ring ships on every Sports & Live screen for every theme, behind a HIDDEN code switch (`SportsLiveFocus.WHITE_RING`, ON; owner 2026-12-09: no Settings row, no stored key); OFF restores the theme ring of live.35 (list cards, mini player). Matchday cards are always white (#1101).
* 2026-12-09 #339: Classic-only rows (today only Preview games on hover) are labelled "Classic view only" and greyed while Matchday is on, values kept (#1101).
* 2026-11-27 #626: the two college basketball leagues are named in full, "Men's college basketball" and "Women's college basketball" (ESPN's own naming), everywhere a league name shows (Settings league rows, scores status). One string table (`strings_sports_live.xml`, `myLeagueLabel`); long names ellipsize on one line instead of clipping. College football has no women's feed; there is no college hockey or other men's/women's league pair in My sports (women's soccer competitions already say Women's in their own names).
* 2026-11-27 #626 style rule (user-approved names): (1) pickers and settings use league names as the league writes them, descriptive names in sentence case ("Men's college basketball"), one name per sport everywhere (American Football, Soccer); (2) chips are upper case, at most 10 characters, a name fans use, never truncated, else country or sport word (#217); (3) say gender when a men's and women's version exist (WORLD CUP / WOMEN'S WC); (4) no sponsor names, current official name, one spelling per brand (LALIGA). Changed: sport word Football to American Football; chips EFL CHAMP, SCOT PREM, WOMEN'S WC, ACL ELITE, EFL CUP, J1 LEAGUE, LALIGA (also LALIGA 2 unchanged); picker National teams, LPGA Tour, LALIGA.

# Known gaps
- **Main card preview** has no TV check yet: the picker, the 3-open hint and the muted-under-TalkBack path have only run in unit tests (#1364).
* Not yet read from code: the exact set of settings synced to the account (`SportsLiveSettingsSync`), and each picker dialog's wording.
* Code comment that contradicts the code (already listed on the issue): `SportsLiveGuideStyle` documentation versus its
  default `TABLE_SMOOTH` (the in-player guide spec follows the code).
