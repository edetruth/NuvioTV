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
  - resource: issue:#683
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayGate.kt
  - resource: issue:#117
  - resource: issue:#459
  - resource: issue:#362
  - resource: issue:#638
  - resource: notes:plan-117-256.md
  - resource: issue:#787
  - resource: issue:#1073
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/EspnLeagueIndex.kt
  - resource: issue:#686
  - resource: issue:#705
  - resource: notes:plan-live32-item1.md
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayRecords.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayWayBack.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveReplayResume.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveReplayExclude.kt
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
  title. No Follow per side on this tab. A replay left part-way shows "Resume 40:00" in place of its time.
- **Stage** (360 dp): the matchup and the buttons **Watch replay** (primary; "Resume from 40:00" on a replay left
  part-way) and **More...**.
- The sport filter applies (Replays is one of the three My-sports-scoped tabs; its header filter reads "My sports" while My sports scopes the tab, and "All sports" only when it does not: `SportsLiveScreen` checks `mySportsScoped` first).
- **Empty**: "No replays yet" / "Finished games show here once your sources post them", action "See Results".
- A team folder (a series-type item from an addon) opens its detail page; a game replay plays at once.

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | row by row |
| OK | row | plays the replay, spoiler-safe, from where it was left (a team folder opens its detail page instead) |
| OK | stage **Watch replay** / **More...** | plays / opens the card menu |
| CH+ / CH- (Page up / down) | row | previous / next day (shortcut only) |
| Hold OK | row | the card menu (shared rules, 7-entry cap and `Teams...` in [Live Now](/sports-live/live-now.md)): Start over (a replay left part-way), Choose stream, Game stats and Team pages from the replay's strict ESPN game, Watch later (reads Reveal result on a saved game), **Reveal result** (any game whose result is hidden for the profile, below; never a team folder, never under Never show; never the first focus; a short "Result revealed" confirmation), Details, Report last; no Follow per side here. With Start over or Reveal result making an 8th entry, Details leaves the menu (it stays on the stage's More... of other tabs) |
| Back | list | focus to the tab |

# Rules
- Replays refresh only when the tab opens and its last fetch is more than 10 minutes old (no timer).
- **Lifetime of a followed team's replay** in Your teams and Catch up (`ReplayLifetime.keeps`): it leaves when the replay
  was watched past half of the game; or the result is known (watched live 20 min, the final score was shown in Results, a
  Full time alert or the Game page); or the team's next game has started; or 48 h after the game's end (4 days for a big
  game). **Watch later** overrides all of these except "watched": it stays until the replay is watched or its protection
  ends (7 days after saving, `WATCH_LATER_MS`).
- Saving a game for later hides its result for 7 days; "Reveal result" undoes it.
- Replay link names must not leak the result while it is hidden (`sportsLiveHidesReplayLinks`, the replay gate's own
  rule, below). An open link list whose replay becomes hidden meanwhile is masked in place.
- A hidden replay's link text (a link's name, title and description, the file name in Stream info and the system media
  controls, the link name an internal or external player is handed) keeps ONLY an allow-list of parts
  (`sportsLiveReplayLinkName`, #683 item 4): a TV channel or network's name with its number (`SPORTS_LIVE_BROADCASTERS`, a data list; never an add-on or provider), quality, language, audio / video codec, source, container and size, neutral
  parts (Full Match, 1st / 2nd Half, Part 1 / 2, pre-match, a link index such as "Server 2") and "Highlights" (so a
  viewer can avoid them). Everything else is dropped, team names and unknown channel names included; a link left with no part shows as
  a link with no name. A source's notice keeps its message (masked as a title). Titles keep their team names and drop
  scores, result words and how a game ended or what followed (extra time, pens, Set 4 / 5, Game 7, post-match, trophy
  ceremony, winners).
- **The way back** (#686, owner D1): a hidden replay comes back (in the section and, with the gate, everywhere) when
  1) Reveal result is picked on its Replays card (an unmatched replay gets its own record, named by a hash of its stream
  key, never an add-on id; a matched one ends its ESPN game, as Results' Reveal does), 2) it is **watched**: played for
  half of its length by time actually played (seeking past half never counts: the seek bar is blind, #364) or to its
  end, recorded for the profile that started it even after a switch; or 3) its window ends (Show + my teams: 48 h from
  the later of its start and when Sports & Live first listed it). A game saved for later stays hidden after a reveal or
  watch of the same two teams' other game (both starts known and within 6 h, else only its strict ESPN game ends it);
  the card revealed or watched itself comes back even so (its own record beats a save its reveal cannot end: the same
  teams' game a day later, or an undated card), so Reveal is never a dead button. A Full-Time alert that shows the
  score ends the game's protection too (as Reveal result). Results' 1 s focus peek never brings a replay back. Never
  show: nothing brings it back for the whole keep.
- **Resume** (#686 W3): every replay start (Replays tab, Results, Live Now's strip, Home's Catch up, the Game page, the
  Full-Time alert; OK, Choose stream, Start over) goes through one entry point (`SportsLiveReplayStarts`): it saves the
  replay's place for the profile that started it, by its ESPN game (`sportsLiveReplayEventId`, #743: the surface's strict
  match, else the game Catch up attached to the gate's record of the card or a copy; Results passes its row's game) else
  by its own hashed key, resumes there, and counts the watch; Hold OK → Start over plays from the beginning. The same id
  names the watched record and Reveal result, so the Replays card and Catch up share one place and one reveal state for
  any game Catch up matched, however old. A place saved under the hashed key before the game was known still shows
  (Replays and Catch up cards) and moves to the game's id on the next start.
- A replay's player has no zap session, so Hold OK there opens the app-wide Hold OK sheet (Report a problem and Cancel only, `SportsLiveHoldOkHost`).
- **Replay gate** (`SportsLiveReplayGate`, #117, #686): every replay the Replays tab lists (and its other sources' copies),
  whether or not the section was opened (Home's background load teaches it too), is remembered on the device for 70 days (at least the Calendar look-back, #776; [Replay gate](/sports-live/replay-gate.md))
  after it was last listed (newest 3,000), with its first listing, start, sides and strict ESPN game, the same after a
  restart. Opened from anywhere else (Search, the
  Library, Continue Watching, Home rows, a back stack restored after the app was closed) it is masked whenever the
  active profile's Scores setting and protection would hide it: Detail page, Stream screen, player (titles, link names,
  file name, next episode, Sources, no length), no Add to Library, no watch progress, and its cards in Search, the Library,
  Home rows and Continue Watching show the title score-masked with no artwork, blurb or release info. The rule is the
  section's own (`ReplayRule.hidden`): Hide until I reveal: masked until revealed or watched; Never show: masked; Show:
  masked only for a game saved for later, or a followed team's game under "my teams" protection inside its 48 h. A
  profile with Sports & Live off hides nothing. A team folder (judged by sport: a followed team's sport, or any sport
  when its sport is unknown) is never ended by a reveal; its episodes go with their folder.
- The gate fails closed for a remembered replay: masked until the active profile's setting is read and right after a
  profile switch. For a replay the gate knows, the gate alone decides: the section's day-long marks never outlive a
  reveal, a window's end or a switch to a Show profile; a replay opened hidden this session stays masked for that
  profile only until its result is revealed or watched (an ended entry, wherever it was written). Titles the section never listed are never masked.
- The player masks by the video it plays when only that one is a hidden folder's (#638).
- **Hidden replays are left out outside the section** (`SportsLiveReplayExclude.kt`, #686 stage C): while the gate hides
  a replay for the active profile it is not listed in Search (results, suggestions, See all), Discover, the Library
  (grid, type counts, genre and year chips), folders, Home (rows, hero, grid, Continue Watching, Up next; Modern,
  Classic and Grid) or the ambient slideshow. The Android TV Watch next and channel rows leave out a replay ANY profile
  hides (D6: the launcher is shared; every known replay before the profiles' settings are read). It stays watchable in
  Sports & Live > Replays. Each list owner keeps what it loaded and publishes it filtered, again on every gate change
  and in the same read as a profile switch, so it disappears at once and comes back when shown again, without a reload.
  A row left with no card is dropped (a loading row stays); Home's own Sports & Live rows are never filtered. An open
  long-press dialog, the Classic focus artwork, a trailer and the ambient slide on screen of a replay that becomes hidden
  close at once. Search and Discover's no-results message adds "Sports replays you've chosen not to spoil are only in
  Sports & Live > Replays." for a profile with sports add-ons whose Scores rule can hide a replay (never a count, never
  depending on whether something was hidden). A route built before (an old launcher row, a restored back stack) still
  opens: the Stream screen, both players (an external one too) and the system media controls get its title, episode
  and file name masked and no art, year or length.

# Decisions
- Matchday's Catch Up lists this tab's replays (Today and Yesterday, team folders out) masked under every setting, named by ESPN's matchup when strictly matched; the replay title has one source, `sportsLiveReplayTitle` (2026-12-10, #263)
- Hide Add to Library on hidden replays only; other titles unchanged (2026-11-24, #426)
- A replay's Details opens MASKED, not hidden (2026-11-24, #243)
- A hidden replay's player shows the elapsed time only: no total length and no "Ends at" (a long match or extra time would
  hint the result). The seek bar stays for seeking but has no proportional fill or buffered mark (the fill would show the length; orchestrator call, #364). Same mask as the link names (`SportsLiveExtraSources.isSpoilerSafe`);
  live games and ordinary titles are unchanged (2026-11-26, #364; design call, for the user's TV check: seek a hidden replay, the bar stays empty)
- Search, Library and Continue Watching mask only replays the app has seen in Sports & Live, never other titles from a
  sports addon (owner, 2026-12-01, #117 #459 #362)
- #117 re-aimed at the replay gate; the original per-screen refactor closed as done in live.29 (owner, 2026-12-01, #117)
- D1 option A: a replay comes back by Reveal result on its card, by being watched past half (time played) or to its end,
  or when its 48 h window ends (Show + my teams; from the later of its start and its first listing); saved for later
  wins over a reveal of the same teams' other game (owner, 2026-12-01, #705 #686)
- D4: no count anywhere; one fixed line "Sports replays you've chosen not to spoil are only in Sports & Live → Replays."
  under Settings → Scores (help line and picker) (owner, 2026-12-01, #705)
- D6: the Android TV launcher rows leave out a replay any profile hides (owner, 2026-12-01, #705)
- A profile with Sports & Live off hides nothing; team folders are judged by sport (owner, 2026-12-01, #686)
- Excluded outside the section, not masked; only replays Sports & Live knows are touched (owner, 2026-12-01, #686 #117)
- D4 also under Search's and Discover's no-results message, for a profile with sports add-ons whose rule can hide a
  replay (owner, 2026-12-01, #705 #686)
- Hidden replays' link names keep only allowed parts (quality, language, codec, neutral parts, Highlights), never a
  deny-list of score formats (live.32 plan item 3 categories, owner 2026-12-01, #683)
- Known TV channel and network names stay in a hidden replay's link names (a fixed data list); the title rule stays as built
  (owner, 2026-12-02, #683)

# Related specs
* [Results](/sports-live/results.md)
* [Game page](/sports-live/game-page.md)
* [Home Live now row](/sports-live/home-live-row.md)
* [Catch up](/sports-live/catch-up.md)

# Known gaps
* Catch up's own selection rules (`CatchUp.select`) are in [Catch up](/sports-live/catch-up.md).
- A competition of ESPN's league list written after a team ("Sassuolo Coppa Italia", "Feyenoord UEFA Champions League Football") comes off the side and is the row's league; the crest is looked up on the clean name, so Today rows get crests like Yesterday rows. Women's and youth competitions are never cut; a team no list names gets no crest. Behind TITLE_CLEANUP_V2 (live.37 L1, #787 #1073)
