---
type: feature-spec
title: Scores modes (Show, Hide until I reveal, Off)
description: "What the Settings > Sports & Live > Scores choice does on every surface, including the Off rule (a game is live once ESPN says it started, ends only by the clock)."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:52:55Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: issue:#808
  - resource: issue:#1209
  - resource: issue:#954
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ScoreSettings.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SpoilerPolicy.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SpoilerProtection.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/SportsLiveOffStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/LiveScoresRepository.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/CoveredLeagues.kt
  - resource: issue:#536
  - resource: issue:#654
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/GameStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/truth/SportsLiveTruth.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/truth/SportsLiveTruthHub.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/truth/SpineReturn.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/settings/SportsLiveSettingsSections.kt
  - resource: repo:app/src/main/res/values/strings_sports_live.xml
  - resource: issue:#572
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/EspnFeedHealth.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveResultsViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTeamViewModel.kt
  - resource: issue:#550
  - resource: issue:#244
  - resource: issue:#459
  - resource: issue:#256
  - resource: issue:#720
  - resource: issue:#707
  - resource: issue:#705
  - resource: issue:#686
  - resource: issue:#720
  - resource: issue:#707
  - resource: issue:#749
  - resource: issue:#748
  - resource: issue:#751
  - resource: issue:#650
  - resource: issue:#651
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/HeldFinal.kt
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
| Hide until I reveal | a game in play or over reads "Score hidden", a not-started game its start time (no chip, as under Show; #1076); a focused row reveals after a dwell or via Reveal, per surface (matrix below); Home never reveals | polled as for Show | same words, scores masked |
| Off (Never show) | never on a card, row, chip or Home; only a page's Reveal loads a result (Game, Team, Player card); the Results tab is not shown at all | no score feed; only start times, see Rules | "started" (red LIVE), "Postponed", "Cancelled" (delays and suspensions are dropped) |

Option "Hide scores for my teams only" is stored as Show plus the "my teams" switch (nothing else changes in storage).
Per surface switches live in `SpoilerSurface`; Home has no reveal (`HOME_HERO`: Show only). Under Off, season record,
standing and stats follow the same load rule: Game page hides them with the score, Team page and Player card show them
whenever data may load; their Reveal button is what loads data under Off (they request nothing before it).

**Hide until I reveal, surface by surface** (what a focused row does; "guard" = only after a key was pressed on the screen,
so arriving on a row gives nothing away):

| Surface | Reveals after | Key-press guard | Hides again |
|---|---|---|---|
| Home | never ("Score hidden") | n/a | n/a |
| Live now, Your teams strip, player panel, dual screen (picker and panes) | 1 s of focus (`ResultSpoilerReveal`), only on a row that reads "Score hidden", whose game is under way or over and is not protected (`ScoreSnapshot.revealsOnRest`, #915 #916): a rest on an upcoming or delayed card reveals nothing, so its score stays hidden once it starts (#888); Upcoming never reveals, only Live now's list and the strip do; a Probably live or Checking row (the truth pass has not confirmed it live) and a protected game store nothing; a game being watched still reveals ("Score on the video", dual panes). The row decides from the data it draws (`revealable` on `ScoreboardRow` and `ZapPanelRow`), not the raw snapshot; the panel reads its drawn board, so a Probably ended row stores nothing | no | no: stays revealed while the screen's view model lives. Each surface keeps its own set: a score revealed on Live now still reads "Score hidden" in the player panel until rested on there (#921) |
| Results | 1 s of focus (`ResultsRevealGuard`) | yes | no: stays while the view is open; a fresh open clears it. Same key handling as the Team page (`teamListKeyDown`, #553): only a D-pad press arms the guard and starts the focused row's dwell (a lone row can reveal), OK or opening a row stops a pending dwell so it never lands during the exit fade |
| Player card (last games) | 1 s of focus (Results' `ResultSpoilerReveal` + `ResultsRevealGuard`, #549), so focus passing a row shows nothing | yes (D-pad only, as the Team page) | no: stays while the card's view model lives; a pending reveal stops when focus leaves the list. Never for a protected game or under spoiler-safe |
| Team page (Last 5) | 1 s of focus (Results' `ResultSpoilerReveal` + `ResultsRevealGuard`, #538) | yes | no: stays while the page's view model lives; a pending reveal stops when focus leaves the list, a next game takes focus, OK opens a page or the page goes off screen. Only a D-pad press arms the guard, and each one starts the focused row's dwell (a lone or edge row can still reveal); any other key (OK, Back, volume, media) stops a pending dwell, so OK held late never reveals. Dwells count only while the row reveals on focus (not under Show, Off, spoiler-safe or a protected game); a setting or Reveal change stops a pending one |
| Game page | never by focus: Reveal / the opening row's reveal, only for a game under way or over (#888) | n/a | n/a |

A protected game (Watch later, your team with the protection on) is never revealed by focus anywhere.

Every focus-reveal set (`ResultSpoilerReveal`, all rows above) belongs to the Scores setting it was made under (#744): a
dwell is recorded only under Hide until I reveal, and any change of the setting empties the set and stops a pending
dwell, so a card focused under Show never shows its final after a switch to Hide.

**A list kept from before a settings change** (#954): the section keeps its last list while Settings is open. Each kept
list carries the setting it was built under (`SpoilerStamp`: the Scores mode and the two my-teams switches) and is drawn
only if it shows no more than the setting now allows (`mayDrawUnder`): Live now, Upcoming and the other boards, Results'
list, and Matchday's tiers. Refused, it reads as loading until built again. Same setting, Hide to Show, Reveal result,
Watch later and a list built before the setting was read are always drawn. The Scores mode is read also while no screen
watches it, and Home clears the hero's score line when it leaves the screen. Tests: `SportsLiveKeptSpoilersTest`.
On the Player card a protected last game's row says why ("Saved to watch later" / "Your team: hidden until you watch")
and OK on it opens a menu with **Reveal result** (#550), as Results' More… › Reveal result and the Game page's Reveal result:
the row shows at once and the protection ends for good on every surface (`SpoilerProtectionStore.reveal`).

**How long a protected game stays hidden** (`SpoilerProtection`; user decision 2026-11-25, #550):

| Protection | Starts | Ends on its own | Ends early |
|---|---|---|---|
| Watch later (no spoilers) | when saved | 7 days after it was saved (`PROTECT_MS`) | Reveal result (Results More…, a card menu, Game page, Player card); its replay played to the end |
| Your teams ("Hide scores of my teams' games", or "Hide my teams' results" for finals only) | the game's start | 48 h after the game's start (`MY_TEAMS_PROTECT_MS`) | Reveal result as above; the game watched live |

A profile switch (#256) drops the profile before's scores before anything of the new one is read, and an automatic end
of protection (a game watched live) is written to the profile that watched it, even when the profile changes meanwhile.

An ended entry is kept 8 days (`KEEP_ENDED_MS`) so it syncs to the profile's other TVs and the my-teams rule does not
hide the game again, then dropped. Why 48 h for your teams: a replay is listed only 36 h after the start
(`REPLAY_WINDOW_MS`), so a longer automatic hide guards a game that can no longer be watched here; Watch later is the
viewer's explicit choice, so it keeps 7 days. Results' own "Hide my teams' results" branch (`resultHiddenReason`) uses the
same 48 h (`SpoilerProtection.inMyTeamsWindow`; an unknown start stays hidden), so a followed final unhides on every
surface at once; the Settings help lines say "up to 48 hours after the start".

**Reaching a Game page under Off**: no ESPN match is kept (`scores` is empty), so Game stats is not offered on Live now,
Home or the player panel (`strictGame` is null under Off); the Game page is reached only from pages that carry an ESPN
event (Team page rows, Standings rows).

# Actions
| Key | State | Does |
|---|---|---|
| OK on the Scores row | Settings | opens the picker; OK picks, Back closes without change |
| Up / Down | picker | moves between the three choices |
| focus dwell (no key) | Hide, on a row that reveals on focus | shows that game's result (timing and re-hide per surface in the matrix above) |
| OK on Reveal / "Reveal result" | Hide or Off, on a Game, Team or Player card page, or a card menu on a saved game ("Reveal result" takes the place of Watch later), or Results' "Reveal all for this day" | reveals the result (Off: loads it) |

# Rules
- **Return grace (#1209)**: scores are polled only while some screen collects them; when the last one stops (Game Details,
  another screen) the tracked cards keep being polled for 3 min (`LiveScoresRepository.RETURN_GRACE_MS`, the length of the
  live hold) and a left screen's cards stay tracked for that time, so a return within it finds fresh scores. After the grace,
  or at once when the app goes to the background, polling stops and every served score is cleared (nothing old is shown).
- Spoiler policy: `SpoilerPolicy.visibility(mode, revealed, context)`. Mode unknown (null) shows nothing. A postponed or
  unknown game has no result, so its status shows in every mode. A protected game never shows a score.
- **Off rule (live.29 step 2c, "C-start")**, from `SportsLiveOffStatus`: ESPN may tell an Off profile only that a game
  has started. A game turns red LIVE once ESPN says it is in play. It ends only by the clock (expected game length for the
  sport + late start + buffer, from its start; from first seen if ESPN gave no time), never early from a final, a grey or
  a feed that stops answering. No score, clock or result is ever kept. The only other words are "Postponed" and
  "Cancelled" (delays and suspensions are dropped).
- **No score delay under Off**: the Score delay row is greyed out under Off but stays focusable, its help line saying why
  (`SCORE_DELAY` needs mode != Off, [Settings](/sports-live/settings.md)), and the status is served at once (`served(..., delayMs = 0)`; review finding F9). Once ESPN said "started" the game is not asked for a status
  again until its clock end.
- Polling under Off: schedule reads every 15 min (`SCHEDULE_CHECK_MS`); a game started per its addon but not yet
  confirmed is asked again every 2 min (`SportsLiveOffStatus.CHECK_MS`), about 10-60 requests an hour.
- **live.29 truth pass (drawn on Live now under ESPN-first since step 6, #528)**: `SportsLiveTruth` (step 4) reads only SERVED statuses (after the
  score delay and the watched game's hold), so a status never runs ahead of the picture or the chip. Red LIVE only from a
  served IN (or a final the delay still holds back for a watched game); nothing else, and no clock turn, makes a row red.
  Under Off a remembered final is never shown and there is no "Checking" wait. A remembered final never ends a game ESPN
  still serves (held or in play). While ESPN is down only a served final, postponement or cancellation stands; everything
  else is shown by start time, never red, and a row read as not started (Upcoming, Starting soon) draws no live or final
  score left in the score map, only ESPN's pre-game snapshot (#617). A delay before play started waits under Starting soon, not LIVE. Its spoiler table (every served state x
  Show / Hide / Off x watched, `SportsLiveTruthSpoilerTest`): the status line carries no score outside Show, no result
  under Off, and a game graduating to red in place shows the red dot only. Surfaces move onto it in steps 6-8 behind the
  "Live Now: classic list" switch (default classic).
- **live.29 truth hub (step 5; Live now draws it under ESPN-first since step 6)**: `SportsLiveTruthHub` runs the pass per profile, only under the ESPN-first
  list (idle under classic: no extra request). It chains the #490 hold (`SpineHold`), the return from the player
  (`SpineReturn`) and the pass over one memory, and wakes at the earliest of their next changes. A profile switch drops
  the old profile's memory and demand, reads that profile's own list choice, ignores whatever the score repository still
  holds for the old profile, and never hands out its snapshot. Back from the player: only a game whose board nobody asked
  while a player played is paused (a failing or over-budget board is the #490 hold's, a kept score never); the game
  played keeps its last status until its first answer (at most 10 s after the return), other games stay live only while
  their usual length runs, then read Checking (at most 4 s, even past their cap) until ESPN answers; only in-play
  statuses are kept, so no result shows early. The pass itself keeps the last over answer it was served for a listed
  row (an ESPN final, or postponed/cancelled with no resume; never a held final, never under Off) while nothing is
  served for it, so a final never turns Checking then Probably live because the player polls no board (#793); a new
  answer replaces it, a card listed for a game starting after it does not inherit it. A no-stream lookup or a dead link ends a game only once it is untimed or
  past its usual length, and never one ESPN saw in play. Under Off neither the hold nor the return runs, only a start or
  a postponement/cancellation is read (never a final, even before the repository cleared Show's), and there is no ESPN
  outage state. An untimed row's first sighting is kept per profile across restarts
  (`sportslive/lists/<profile>.untimed`).
- Show / Hide delay: Score delay choices 0, 15, 30, 60, 90 s; a profile that never set it gets 60 s (addon streams run
  about a minute behind ESPN); "Real-time scores" (opt-in) has no delay even while video plays. The Game page of the game being watched holds its score while the viewer is behind live (paused or more than 10 s), by the player's rule (#1049, game-page.md).
- Under Off: Score delay, full-time and close-game alerts, my-teams switches and the Catch up row are disabled with the
  reason "Off because Scores is set to Never show"; score alerts need Show.
- **ESPN unreachable** (`LiveScoresRepository.espnUnreachable`: every league a card routes to has its latest request failed):
  Live now, Home and the panel skip the 10 s wait for that card (an answer is not coming). After 10 minutes of every feed
  failing while the section or panel is in use, a one-time outage toast shows per app session (`ScoresOutageNotice`; never
  under Off).
- First-run setup writes Scores and Score delay only when the user picks a different card or delay (#572), so setup on a new
  TV never turns the account's Hide / Only my teams / Never show into Show ([Setup](/sports-live/setup.md)).
- "Listed live" (addon lists it, ESPN cannot place it) is never shown under Off. Live now without an ESPN answer: a game in a
  feed-covered league reads its start time, not LIVE, for up to 10 s ([SportsLiveScoreWait]); under Off no wait applies.
- Covered leagues (#536): one helper (`CoveredLeagues`) says which ESPN leagues cover a card: its routing minus the leagues the
  loaded team lists veto (neither side names any team of the league, list or teams learned from fetched scoreboards). The truth
  pass, the estimate gate, the score wait, "No score yet", the spine demand, the unreachable check and classic score tracking all
  read it. A card routed only to vetoed leagues (a EuroLeague game tagged "Basketball", a Czech game tagged "Hockey") is plainly
  uncovered: shown by start time as Probably live, never a 10 s wait, no feed polled for it, never stuck LIVE. A league whose
  list is not loaded is never vetoed. College and women's fallbacks count (a misfiled women's game stays covered through its
  women's league), but a card on a fallback alone is matched with both sides STRONG, and on a women's league only to its game near
  the card's start, as the fallback always was (#629). When a scoreboard teaches a league new teams, or a list loads, vetoed cards are routed again.
- Squads a card does not state (#720, #707): a card's women's, youth or reserve squad comes from its own texts only (its
  sides' markers, its own sport and genres). Sport and genres are read in their parts ("EPL & WSL" is two): a part naming a
  competition with no squad beside a squad's own competition ("EPL" and "WSL", "NBA / WNBA") names none, while a bare squad
  tag beside a competition qualifies it ("World Cup" + "U-17", "Bundesliga" + "Women"). Its catalog's squad only vetoes, and
  only when every part of the catalog names it ("WSL", not "EPL & WSL" or "EPL - WSL"): such a card never takes another
  squad's game, and the catalog never makes a plain side women's. A squad word written anywhere in a title or side where it
  is no marker ("WSL Coventry", "U-21 Championship Coventry", a "League:" heading, a "WSL - " heading or "- Women's FA Cup"
  tail; #748: never a marker one side carries, "Fleetwood Town vs Leeds United U21" vetoes only the Leeds side) vetoes the same way, at every match level, and keeps two copies of a game apart (merging) unless the other copy says
  that squad too. A game on a women's feed (WNBA, NWSL, WSL), whose teams carry no marker, still fits a plain card: the feed
  says the squad (also for the "starts later" and time-off finders). The same reading decides a card's gender for routing
  and merging: its own texts first; its catalog only when every part says one ("Women's Basketball" routes to the women's
  feeds, "EPL & WSL" decides nothing). One-digit tokens are no age ("U2 United").
- Sport a card does not state (#719, owner 2026-12-02): a card no copy of which names its sport in its own texts (sport,
  title, genres; never the catalog's name, never a sport the lists inferred from ESPN's team lists or a team search) takes
  a game only within ±45 min of its start, on every path (routed, no-sport near match, Scores Off's start check, Results,
  team page); never the ±14 h time-off match. A later game is a start hint only ("Starts 21:00"), never LIVE or a score.
  Such a card with an inferred sport and no time of day takes no game. A stated sport is a sport word ("Soccer",
  "Handball"; not a decorated "Other Sports" or "PPV") or a competition in its title or genres; the lists' inference never
  marks a sport the card stated. A stated sport no feed covers ("Handball") is never given another sport's game by the
  team lists. #749 (owner 2026-12-02): such a card may also take a game within ±3 h of its start (a source whose clock is
  a fixed 1-3 h off) when it is the pair's only meeting that ESPN day on every board loaded, of every sport and league
  (names read loosely: a men's and a women's game, or a second sport, are two meetings), both names exact, never a women's
  feed for a plain card; when a board that could hold a second meeting has not answered for those days (soccer/all for
  soccer, the game's own league, women's college basketball for men's, every league whose team list holds the pair), it
  stays at ±45 min. Read by the no-sport near match and by a card routed by an inferred sport; Scores Off, Results and the
  team page keep ±45 min. #751: a card with NO start (one the matcher leaves alone, an inferred sport, or one whose feeds
  do not all fit the feed budget) takes ESPN's FINAL of (Eastern) today when it is the pair's only game on its own boards
  that day and its sole meeting that day on every board loaded, by the same rule (both names exact, fails closed while a
  board that could hold a second meeting has not answered for today); never a game scheduled or in play, never
  yesterday's board, so last night's final of a back-to-back pair never lands on it. #769: a pair whose two names also play
  another sport (two EuroLeague clubs, two bare US or Canadian cities; see Live now) takes no soccer game by these wider
  rules: ±45 min only, no final of today, no later start, and no kickoff for its cap clock.
- Held-final gate fails closed (#654): when the gate (`ResultsRepository.heldFinals`, used by Results, the Team page, the
  Player card and the Game page) cannot read the score settings, it holds a just-ended final by the longest Score delay
  (90 s, longer while video plays), never by none. A failed read in Settings > Scores status > Retry now skips that retry
  instead of crashing.
- A held final is held on every surface (#650, #651): the held-final gate never shows a final before Live now does. It
  reads the live scores' own hold (`LiveScoresRepository.withheldResults`: a final the score delay still serves withheld
  or not final yet, and a game being watched, asked again every 15 s so it stays held until the viewer stops watching,
  also while no screen collects the live scores (a page over the mini player: the playing card's matched game is kept, #1020);
  never under Real-time scores, which hold no final anywhere but the watched card's own mask). The game being watched is one
  answer for every surface (#1031): what plays is read from the players at the moment of asking, the playing card's game is
  its last match (a kept score drawn counts; it stays after the card leaves the list), so Live now also masks another card of
  that game; the gate passes the settings it just read (Real-time scores changed while no screen collects counts at once);
  its own rule (#646) covers finals the live scores never
  served. Results, Catch up, the Team page, the Player card and the Game page read it; Live now, Your teams, the Home row,
  alerts, the in-player guide and Replays read the delayed scores themselves. On a page, a held final shows only after a
  Reveal pressed on that page (`HeldFinal`), never by the Reveal or Scores Show state it was opened with. Source guard:
  `SportsLiveHeldFinalGuardTest`.

# Decisions
- After the last screen stops collecting scores, polling goes on for 3 min (not in the background), so a return finds fresh scores; the release (classic) path is the target (owner 2026-12-10, #1209, MD2 q4)
- Under Hide until I reveal a not-started game (state PRE, also a delay before play, also a protected one) shows its start time, not "Score hidden", on every surface: `ScoreChips.of` gives it no chip, the one place the chip rule lives (owner 2026-12-08, #1076)
- Under the classic list too, an untimed listing no score source confirms ends: past its sport's cap from its first sighting it is an Other stream, never LIVE (rules in live-now.md; 2026-12-04, #808)
- A card with no start takes ESPN's final of today when it is the pair's sole meeting that day on every loaded board, over the feed budget or not (one narrow exception to #719's "an inferred-sport card with no time of day takes no game") (2026-12-02, #751)
- A card whose sport is not stated may take a game within ±3 h when it is the pair's only ESPN meeting that day in any sport on every loaded board; a slate not loaded keeps ±45 min (owner 2026-12-02, #749)
- A squad marker in a title applies only to the side it is attached to; only a heading or tail no side keeps vetoes both sides (2026-12-02, #748)
- My teams' games stay protected 48 h after their start; Watch later 7 days after saving (2026-11-25, #550)
- AET / pens / OT / SO tags are masked together with the score (Final 1:0 AET shows Final -) (2026-11-24, #244)
- Hidden final: if a score card for that game already showed, the final shows the score too; otherwise "result hidden" (2026-11-23, notes:tasks/BATCH.md)
- One covered-leagues helper decides coverage everywhere; vetoed rows are uncovered, not waiting (2026-11-26, #536)
- A card whose routed leagues are all vetoed is held to the strict matcher on its college/women's fallback (2026-11-28, #629)
- Team page, Player card and Game page hold finals through the same held-final gate as Results, with the delay the live scores apply now (longer while video plays), starting when the live scores first served the final; Reveal shows a held final (2026-11-28, #361 C3, #632 B1 B2, #646)
- A held final (a watched game) stays held on the Player card and Game page under Scores Show too, until the viewer finishes watching or presses Reveal on that page, the same as Live now (owner 2026-12-02, #651)
- Real-time scores hold no final: under Real-time a watched game's final is not held on Results, Catch up, the Team page, the Player card or the Game page; the hold applies only under a Score delay (Show, Hide until I reveal) (owner 2026-12-03, #650 #651)
- Player card last games reveal by dwell, not at once on focus: Down through the rows no longer flashes each score (2026-11-26, #549)
- Results mid-dwell OK and a lone row use the Team page's key handler (2026-11-26, #553)
- live.28 shipped with Search and Library unmasked; the fix is the data-layer gate in live.29 (2026-11-24, #459 #117)
- The data-layer gate is built as the replay gate: replays seen in Sports & Live only, the active profile's rule read at call time, fail closed (2026-12-01, #117; see [Replays](/sports-live/replays.md))
- D1 option A: a hidden replay comes back by Reveal result on its Replays card, watched past half (time played) or to its end, or its 48 h window's end; Results' focus peek does not (2026-12-01, #705 #686; see [Replays](/sports-live/replays.md))
- D4: Settings → Scores says, with no count, "Sports replays you've chosen not to spoil are only in Sports & Live → Replays." (help line and picker) (2026-12-01, #705)
- D6: the launcher rows leave out a replay any profile hides (2026-12-01, #705)

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Home Live now row](/sports-live/home-live-row.md)
* [Player panel](/sports-live/player-panel.md)

# Known gaps
* The `ScoresMode.OFF` doc comment in `ScoreSettings.kt` still says "no polling at all"; since step 2c Off does read
  statuses (above). The Settings help text says "only start times are checked", which is the same idea.
* Results shows nothing under Off: the tab is hidden and a selected Results tab redirects to Live now.
* The step 2c TV check (silent, real device) is not recorded in this spec.
