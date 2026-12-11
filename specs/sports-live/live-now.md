---
type: feature-spec
title: Live Now (Sports & Live tab)
description: "The Live now tab of the Sports & Live section: what is listed, how rows are grouped and worded, empty and error states, and what OK, Back and Hold OK do."
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:53:18Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: issue:#1265
  - resource: issue:#1219
  - resource: issue:#808
  - resource: issue:#954
  - resource: issue:#769
  - resource: issue:#266
  - resource: issue:#1226
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayHub.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScoreboard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveBoard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveEmptyStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveYourTeams.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/GameStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveItemBucketer.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveEndedGames.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveScoreWait.kt
  - resource: issue:#551
  - resource: issue:#555
  - resource: issue:#375
  - resource: issue:#366
  - resource: issue:#487
  - resource: issue:#454
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/truth/SportsLiveTruthHub.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTruthLiveNow.kt
  - resource: issue:#528
  - resource: issue:#581
  - resource: issue:#534
  - resource: issue:#596
  - resource: issue:#597
  - resource: issue:#598
  - resource: issue:#578
  - resource: issue:#506
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveLeagueStreams.kt
  - resource: issue:#562
  - resource: issue:#579
  - resource: issue:#719
  - resource: issue:#749
  - resource: issue:#751
  - resource: issue:#1174
  - resource: issue:#1201
  - resource: notes:plan-live32-719-720.md
  - resource: issue:#563
  - resource: issue:#628
  - resource: issue:#666
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveStreamStart.kt
  - resource: issue:#616
  - resource: issue:#621
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveStageInfo.kt
  - resource: notes:research-628-data-ready.md
  - resource: repo:app/src/test/java/com/nuvio/tv/core/sportslive/nightly/NightlySeries.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveSourceBudget.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveCalmOpen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/SportsLiveRepositoryImpl.kt
  - resource: issue:#657
  - resource: issue:#655
  - resource: notes:tvqa-655.md
  - resource: issue:#659
  - resource: issue:#256
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/scores/ScoreMatcher.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveSourceClock.kt
  - resource: issue:#683
  - resource: notes:audit-narrow-fixes.md
---

# Purpose
Show every game that is live now, ranked so the user's teams come first, and play one with a single press. Truth over
speed: a game reads LIVE only when we have reason to believe it.

# Where it appears
Sports & Live section (side rail entry; the rail is hidden while the section shows, #1204: content starts on the 48 dp safe line, the list column is 480 dp, Left from the leftmost item brings the rail back, `sportsLiveRailHidden`; or See all on Home's Live now row), first of the tabs
Live now / Upcoming / Channels / Replays / Results. Reached from Home, the section, or Back from the player.

# One dispatch point (Matchday M1, #321)
The section is drawn from one place: `SportsLiveRootDestination` (SportsLiveNavGraph.kt) reads the look from
`SportsLiveFaceStore` and draws `SportsLiveClassicFace` (today's screen, unchanged) or `SportsLiveMatchdayFace`. There is one
route (`sports_live`) and one back stack entry, so every way in and back (sidebar, Home See all, setup, Back from a page or the
player) lands on the same look and both share the same view models. The Matchday face draws [Matchday](/sports-live/matchday.md) (preview on, off for everyone
until chosen) and Classic only behind its Full guide flag. Switching the look disposes the old face (its saved focus and scroll are not restored into
the other). Source-checked by `SportsLiveFaceDispatchTest`.

# Matchday tiers (M2, #266; drawn by Matchday since M3)
`matchdayHubOf` (`sportslive/matchday/MatchdayHub.kt`) turns Live now's board rows into tiers from each row's own `status`, never its
group (a settled row keeps its old group after its game ends). LIVE: `GameStatus.confirmedLive` (ESPN in play, a strict match).
PROBABLY_LIVE: listed live with no ESPN match, Probably live, Checking, and a postponed game that may resume (no red). SOON:
Starting soon and Upcoming. ENDED: finals and just ended; CALLED_OFF: postponed or cancelled (both drawn only where the game was
on screen already, #986). OUT: channels (checked first) and anything else. LIVE N counts confirmed games only,
so it can be lower than Classic's count (owner decision). Scores off confirms nothing. The hub is Loading for a stale board
(90 s), another tab, filter or More live view, a board built under another Scores mode (`SportsLiveBoard.mode`) or none, or one built before a my-teams switch went on (#954); it
is NoAddons by Classic's rule. Scores are drawn only from `row.chip` / `row.tennis`. Both looks share one score feed
(`rememberSportsLiveScoreFeed`, `PublishSportsLiveBoardScores`), moved unchanged from the Classic screen. Tests:
`MatchdayHubTest`, `MatchdaySeamTest`.

# What it shows
- **Header filter**: "My sports" dropdown while My sports scopes the list, with "★ My teams" when a followed team plays.
  Games My sports leaves out sit behind the list's last row "More live: <sport counts> >" (its own view; Back returns).
  "All sports" is a view of every live game.
- **Your teams strip** (above the list when there is something): followed teams' live games, replays and later-today games,
  heading "Your teams - 1 live - 2 replays - 3 tonight". Entry focus lands on its first live card, else the list's first row. With more cards than fit, the next one peeks in at the right edge and fades out at the column edge (the same end fade as the Upcoming day chips, `chipsFadeEnd`, #1210); nothing is hard-cut, and the last card (end of scroll) has no fade.
  The live card of the game playing in the mini player (same game rule as OK on it, `SportsLivePlayingGame.isSameGame`) reads
  "Watching" (the list row's pill) alone on its top line: in place of the red dot and clock, or of "Checking score", with no score
  and no Ready corner. A delay or suspension keeps ESPN's word. Other live cards keep theirs (`YourTeams.readsWatching`).
- **Groups, in order** (`ScoreboardGroup`): LIVE, STARTING SOON, CHANNELS, JUST ENDED, NOT PLAYING. Games ESPN still has
  as later count as Starting soon here (no Later group). Suspended or delayed games stay under LIVE; postponed and
  cancelled go to NOT PLAYING. Just ended and Not playing rows are dimmed (60 %) until focused and never zapped to.
- **Row status** (`GameStatus.of`, one answer for every view): Live (ESPN says in play; or, with no strict ESPN match, the
  addon lists it live and its start passed), Starting soon (a timed start within 3 h, with a countdown), Upcoming, Just
  ended (ESPN final kept for 10 min of postgame grace, or "Probably ended" as an estimate by the clock), Final, Postponed,
  Channel. Waiting: an ESPN-covered game without an answer reads its start or "Checking score..." for up to 10 s, then LIVE.
- **Row content**: two sides with logos (or a neutral card), tag (league or sport), source count, score chip per Scores
  mode, Remind bell where it applies, "no streams yet" dimming, followed-team star.
- **Stage pane** (right): the selected game's details and the docked mini player when one plays.
  - Facts line under the status (`SportsLiveStageFactsLine`): "▶ Stream ready" (pill), then one text "Score on the video ·
    Started 7:30 PM" (each part only when it applies), one line with an ellipsis at 1.3x. The game playing (any copy of it:
    `SportsLivePlayingGame.isSameGame`) never reads Stream ready, as its row reads Watching (#621).
  - "Score on the video" (#616, #621, `watchedScoreHidden`): only where Q18 withheld a score: a game (not a channel)
    under LIVE whose strict ESPN match is served masked as watched (by event id, so an unmerged copy or a merged card whose
    primary changed counts too), in play or final, and whose score would show otherwise. Never under Scores Off, "Score
    hidden" (also while the row still reads it, just after a reveal), spoiler protection, with no score feed, Starting soon, Probably live / Probably ended, Just ended or Not
    playing; never for a delayed or suspended game. It only adds words: no score or clock is unmasked.
- **Empty states** (`SportsLiveEmptyKind`): LOADING = skeleton rows (never an empty card; also while Live now's board is
  still being built for rows the list already has, e.g. right after the first cold open's hold, #597); FILTER_EMPTY "Show all";
  UNREACHABLE (every source failed, nothing listed) "Try again" / "Sources"; NOTHING_LIVE "Nothing live right now" naming
  the next upcoming game, with "See Upcoming" and, when remindable, "Remind me" / "Cancel reminder". No addons: a card
  pointing to the addons screen.

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | moves between rows; Up from the top goes to the selected tab on every tab (`sportsLiveColumnTarget`); Down from a tab enters the content: the Resume chip, else the strip's first card, else the list |
| Right | any list row | enters the stage pane's primary button (`watchFocusRequester`) |
| Left | stage pane | back to the list |
| Up | stage pane | the docked mini player when one plays, else the header controls; Down from a header control reaches the stage's primary; only the stage's last button stops Right |
| OK | live or starting game | plays its best stream (or opens its Stream screen per setting) with a zap session over the tab |
| OK | Just ended row with an ESPN-ended match | opens its Game page (box score) instead of playing; a "Probably ended" row plays as usual |
| OK | More live row / See all | opens that view |
| OK | Your teams strip card | a live one plays; a replay card plays the replay (`onPlayCatchUp`, spoiler-safe); a later-today card toggles its reminder, and once it reads Ready plays at once; one that cannot be reminded (`GameReminders.canRemind`, e.g. a Starting-soon game a source lists live early, #696) shows no bell and plays, as its Stage (Watch) and More… (no Remind me) do; Hold OK on it opens the card menu |
| Back | list (`listHasFocus`) | focus goes to the active tab; a further Back leaves the section (default navigation) |
| Back | More live view, from the list or the stage buttons | returns to Live now's list; never out of the section |
| Hold OK | any row | the card menu (below) |

# Card menu (Hold OK; the same menu on Home, Upcoming, Channels, Replays, Results and the panel)
One definition, `sportsLiveMenuSlots`; other specs name only what differs. Top level, in this order, each only where it
applies: Hide this (first, when no sport is known); Watch postgame; Remind me; Choose stream...;
Watch with the <team> game; Watch with another game (the picker); Game stats ("Game preview" for an upcoming game; strict
ESPN match only); Watch later (reads **Reveal result** on a saved game); Reveal all for this day (Results); Add to favorites (channel, #601: a toggle sits after the actions the menu is opened for); the teams entry;
Scores ahead; Details; Hide from Live Now (unmatched items); **Report a problem always last**.
- **Teams...** : when the Follow, per-team reminder and Team page entries add up to more than one they collapse into one
  `Teams...` submenu ("★ Teams... - Lakers" names the followed ones); a lone one is listed as itself.
- **At most 7 top-level entries** (`SPORTS_LIVE_MENU_MAX`), so the sheet never scrolls: where Watch with the <team> game would
  make an 8th, Details leaves the top level.
- The first entry takes focus (never a toggle, #601); the menu never re-orders under focus; the OK that opened it is swallowed until a fresh press.
- Note under the status line: "Why “probably”? ..." (below), else, on Live now, "Score on the video" for a row whose score
  Q18 withheld (the stage's rule, #621); never both.
- **Choose stream sheet, start from the stream** (#666 b): when every link (a source's notices not counted) names an explicitly
  zoned date and time (UTC, GMT, Z, ET/CT/MT/PT, EST/CST/..., +01:00), all later than now and within 15 min of each other, the
  sheet shows one muted line "Starts <local time> (from the stream)" under the count (`SportsLiveStreamStart`). A link
  without one, one already past, or links that disagree show nothing. Display only: the card, Home and the panel keep their status.
- Channels: favorites, Choose stream, Watch with another game, Details, Report. Replays: Game stats and Team pages from the
  replay's strict game, no Follow.

# Rules
- Spoilers and scores: [Scores modes](/sports-live/scores-modes.md). Under Hide a row reveals after 1 s of focus and stays
  revealed while the screen lives (matrix there). Under Scores Off the Results tab is not shown and Game stats is not offered.
- **Hover preview**: a focused card plays muted after a dwell; see [Hover preview](/sports-live/hover-preview.md).
- **ESPN unreachable**: a card whose leagues all fail skips the 10 s wait; see Scores modes.
- "A wrong score is worse than none"; "Listed live" shows for games the feeds confirmed they do not have, Scores on only.
- Under Off a game turns LIVE when ESPN says started and ends only by the clock; no estimate gate, no wait.
- **No-sport card listed live hours early** (#659, owner decision 2026-11-30): a card that names no sport (no feed of its own, #206; "Other Sports" listings whose clock was 5-6 h early) is given the pair's game ESPN has later, found again on every refresh and never kept: it asks for ESPN's soccer/all itself on each ESPN day from 3 h before its listed start to 14 h after (within the feed budget), so the answer never depends on which other cards are tracked (no LIVE/Starts flip when Home or a sibling game drops a board); the game must be on those own boards, other boards at hand can only veto. A failed or slow fetch of an own board keeps its last good answer for this decision for up to 30 min while the game is not started (never a stale score), so the row does not flip back to LIVE; past that, or once the board pauses, the row shows as listed until the board answers again. While ESPN has it scheduled the row reads ESPN's start under STARTING SOON (classic and ESPN-first). #719 (owner 2026-12-02): it is a start hint only, never LIVE or a score: once ESPN has that game in play or final the row is shown as listed (classic LIVE with no score, ESPN-first Probably live), because the card's own game may be another sport ESPN does not cover. The card is not moved: it stays on Live now as listed, so tracking, alerts and its listing's keys are unchanged (`LiveScoresRepository.slippedMatch`). Only when the game can be told to be the card's, else the row stays as listed (classic LIVE, ESPN-first Probably live): no source names any sport (not even "Handball"), not two nations, the team lists don't hold the pair in two sports, across every board at hand of every sport and day the pair meets once, both names exact, 45 min to 14 h after the listed start (a card whose sport is not stated takes a game nearer than that only within ±45 min, #719, or within ±3 h as its full match, score and LIVE included, when that game is the pair's only meeting that ESPN day on every loaded board, #749), the competition is surely not a women's or youth one (a word in any language such as "Vrouwen", "Frauen", "Femminile", "Liga F", "NWSL", "U-17", or soccer/all naming no competition: uncertain), and every one of its own boards has answered (a failing one: stays as listed). A senior side never takes a youth game (the 2026-11-30 TV card "México vs Argentina" vs ESPN's U17 game stays Probably live; #666). Under Scores Off nothing is served, so such a card stays as listed. In classic, no live count counts a Live now game whose ESPN match is not started (it reads its start): the tab count, the chips, Results' "N games live now", Home's "N live" and the panel's chips leave it out, as the LIVE header and the Your teams strip already did (`LiveNowSplit.notStarted`, from the shared classic split); it is still listed and zapped to. More live lists it (its counts are of games listed, in both modes).
- **A source whose clock is hours early** (#683 item 1, owner 2026-12-01; feed lab 2026-11-29: one addon's whole catalogs 5 h early, every sport, rows marked live): each ESPN match of a tracked card (Scores on or off) is a sample of its sources' clocks: the listed start minus ESPN's, per addon catalog, newest per listing, kept 6 h, never stored on the device. A catalog's offset is the samples' median rounded to half an hour, used only with at least 10 listings, at least 95 % of them within 20 min of it, and early by 1 to 14 h (never a late one). It only ever holds a LIVE back: a listing is corrected only while its own listing has it live, so a row it has ended or not started is never made live by it. Then that catalog's listings that ESPN did not match themselves and that ESPN cannot route (no covered league, no tennis tour: cricket, no-league, no-sport cards) or whose ESPN boards answered without them, read the corrected start everywhere the start is read (`SportsLiveItemBucketer.reclock`: the lists and their counts, Home, the panel, alerts, the next clock tick, the truth pass): an early red LIVE waits on Upcoming at the corrected time and goes live from it. A listing ESPN routes keeps its own match (and live.20's ESPN start); a game ESPN matched keeps what its match says. A mixed catalog, too few matches or old ones change nothing; a source that fixes its clock stops agreeing within a few matches.
- **Stated sport vetoes another sport's score** (#1174, owner 2026-12-09): when a card's own texts state its sport (a copy's sport word or genres, its title, description or catalog name, each naming one sport; a bare "Football" is soccer or American football; volleyball, handball, Aussie rules, Gaelic games state a sport with no feed), no path gives it an ESPN game of another sport: score, LIVE, final, sole-meeting match, start hint or cap clock (`ScoreCard.sports`, `ScoreMatcher.allows`). UK hockey "Steelers vs Giants" never takes the NFL game, an NRL "Panthers vs Broncos" never the NFL one, a "College Football" Georgia vs Duke never the basketball one. The veto only removes a pick (two sports' games tied still give none). A refused pick is not kept for the day, and a card whose stated sports change picks again (#1201), so the stated sport's game still shows when its feed answers later. A text listing several sports beside a no-feed one ("Live Sports (Soccer, AFL, Tennis)") states none; beside one sport ("Gaelic Football", "Esports Football") it still vetoes (#1201). Copies stating different sports allow each; a soccer-filed pair the lists moved to another sport (#1091) keeps that sport's game.
- **A soccer card side that is the first word of the club's name** (#1227, 2026-12-10): "KAIRAT" names ESPN's "Kairat Almaty", the mirror of "Sabah Baku" naming ESPN's "Sabah". Soccer only and WEAK, so the other side must match STRONG; the word has 4+ letters, no digit and is no filler ("Real", "Inter", "Sporting"), and the club's second word must read as a city (never "United", "City" or a squad word), so "Manchester" and "Real" never match by it. A pick resting on it gives no score while another team on that board the same ESPN day leads with the same word ("Borussia" with Dortmund and Monchengladbach), checked on every read. Women's, youth and reserve markers and the stated-sport veto still apply.
- **Two pro teams of another sport than the source says** (#1091, owner 2026-12-09): a game card whose source files it under
  soccer (its sport word, texts or a single-sport catalog; #1167: only soccer, as hockey, basketball, baseball and American
  football have leagues abroad with the same nicknames, e.g. UK hockey's "Steelers vs Giants", which keep their sport) while every
  loaded list holding both its sides is a pro list (NFL, NBA, WNBA, G League, NHL, MLB) of one other sport takes that
  sport: that league's tag for one list ("Bills vs Patriots" in a soccer catalog reads NFL and sits under Football in the
  list filters, the panel chips, Live Now and Home), the sport word for several. One side known, two sports holding the
  pair, a college or soccer pair (names many sports share), a sport with no list (rugby "Panthers vs Broncos"), a channel
  or a pro list not loaded yet: the source's sport stays. Decided once in the inference every surface reads.
- **Two names that also play another sport** (#769): a card no source gives a sport takes no league or sport tag and no crests
  from its names when both also name two different teams of another sport: two EuroLeague clubs ("Real Madrid vs
  Barcelona"; ESPN's EuroLeague list, names only, asked for weekly), or two bare cities of one NBA, NFL, NHL or MLB league
  ("Chicago vs Minnesota", also MLS short names). The team lookup's sport and crests are refused too. The card stays
  listed, playable, followed and placed by My sports as before; a matched game within ±45 min brings its league, crests
  and score. A sport any copy states wins. The club list only ever takes a claim away (never resolves or merges a team,
  nor gives a code); while it is missing nothing changes. One club of the two ("Real Madrid vs Alavés") stays football.
- Live now and Home share one bucketing and importance order (followed first, then My sports tiers); copies of one game from
  several addons merge into one row with a stream count. #1228: a national side written in another language ("Danmark",
  "Dänemark", "Tanska" = Denmark; never a word that is also English or a club's, such as "Island" or "Polonia") is one side;
  a feed letter "A" on one side only ("Vikings vs Patriots A") is read without it ("B" and "W" are squads, never cut), and
  the row shows the copy whose sides resolve to ESPN teams.
- **A league name written before a team** (#682, owner 2026-12-02, narrow version): when a side begins with a competition
  of ESPN's league index ("Bundesliga Hertha Berlin", "2. BUNDESLIGA BRAUNSCHWEIG", "SERIE A| LAZIO") or a feed's own name
  for one of those leagues, kept as data and each seen on feed-lab listings ("VALIOLIIGA COVENTRY": Finnish for the Premier
  League; "TANSKAN SUPERLIIGA", "3F SUPERLIGA": the Danish league; "BUNDESLIIGA"), the team after it is one more name of
  that side for every ESPN reader (the match, the double-header guard, the league veto, which side is home). It must still
  equal a team's name; nothing else is cut (no words off the end: a tag such as "NORDICS" stays, so report #44 is still
  open). Refused: a women's or youth competition, a side with a squad marker anywhere, and what leaves only filler ("City",
  "Inter") or a word under three letters. A feed's own league name never routes a card to a feed. Copies then join as one
  row through the shared ESPN game.
- **Title cleanup V2** (live.36 T1, #682 #984 #1094; switch `SportsLiveTitleCleanup.TITLE_CLEANUP_V2`, OFF = the reading
  above; ON since live.36, owner 2026-12-09, after a clean replay: 0 wrong / 0 lost / 0 moved): (1) a date and time glued to the end of a title with no "@"/"at"
  ("Lamar vs VCU Dec 07 7:00PM ET") is no part of the second side, only when the run has a clock and a month or weekday
  (a club's number, a bare clock or a zone word that may be a side stays); (2) a heading written as the first side of a
  whole game ("Quarterfinal vs A vs. B", "<league> vs A vs. B", "College Basketball vs A vs. B") is dropped and the game
  after it read, never when the heading names a squad (women's, youth, reserves) and never for rows with several games
  or doubles; (3) the league heading above is read also by the team lists (a card with no sport gets its sport from both
  teams, only in a league of the heading's sport) and by the copy merge, with the same guards.
- Rows settle: the visible list keeps its order while it is stable, new live rows are announced rather than inserted
  under the focus (`SportsLiveSettledRows`).
- **Slow addons** (#657, folds #655): the first load shows its early list once most catalogs (3 in 4) or every addon but
  one have answered (`SportsLiveCalmOpen.earlyListDue`). When the slow addon's answer lands (the full load), its new live
  rows join the list right away, each in its built place, but only below the focused (or last selected) row: nothing at
  or above the focus moves. A late row whose place is above the focus, a Just ended row, or a merged card standing for a
  row already shown waits behind "N new" as before; focus outside the list's rows (More live, another view) adds nothing.
  Rows from any other load still wait behind "N new". The "N new" line is scrolled into view only while no row has focus
  (#692); with a row focused it goes in above it and Up from the first row reaches it (by its requester while it is on
  screen, else the list's own search scrolls it in, `sportsLiveUpInList`). Each catalog gets 15 s to answer; an addon that timed out in two
  loads in a row (within 10 min of each other) gets 6 s for 10 min from its last timeout, then one full 15 s try; one load
  where all its catalogs answer in time gives it 15 s back (`SportsLiveSourceBudget`, in memory, keyed by the addon's
  address, never logged). The full load reuses the early list's described rows instead of describing them again.
  Refreshes too (#1172, #928 B): a load that has the last load's items for an addon (same install and pin) waits 8 s
  (`REFRESH_MS`) for it, not 15 s, and shows its early list once most catalogs or all addons but one answered; a catalog that
  has not answered (early list) or timed out (full load, still listed as a failure) shows what it listed last load, a load of the last 10 min at most (older: dropped; each catalog keeps the time its items were fetched, `SportsLiveLoad.catalogItemsAtMs`, never the new load's), through the same build, truth pass and #610 rules as any row. An 8 s timeout is a strike like a 15 s one.
  A cold load (nothing kept) keeps 15 s. The load is reused for 3 min (`CACHE_MS`, same as `RETURN_STALE_MS`, #1173); the
  list's sorting is already skipped for the same load (`bucketSkipped`/`bucketResent`).
  Scores, LIVE and spoiler rules are unchanged: a late row goes through the same build as every other row.
  Debug builds log `stage=budget short=N` and `stage=fetched ... timedOut=N`.
- Hold OK works on a basic D-pad; no feature depends on Play/Pause, Info or colour keys.
- **live.29 truth hub**: every row the Live now tab lists is handed to `SportsLiveTruthHub` as its LIVE_NOW demand.
  Under the classic list (the default; Settings > More > "Live Now: classic list", shown in every build since step 6)
  the hub only keeps it: nothing is polled, judged or checked, and this list is as above. Under ESPN-first the hub polls
  those rows' leagues, builds the truth snapshot and checks the links; while the tab is hidden (the player over it) its
  rows stay judged but are not polled nor link-checked ([Scores modes](/sports-live/scores-modes.md)). Live now draws
  that snapshot as below.
- **Tab switch** (#551): focus on a tab selects it at once (underline), and the content area shows loading rows until
  that tab's list is built (seconds on a TV that also plays a game); Results starts loading its day then, and the
  previous tab's filter, day and Updated line leave with it. OK or Down on a tab whose list is not built yet stays on
  the tab (never the previous tab's list, never the docked mini player); once built, OK on Results enters Results.
  The docked mini player keeps its slot until the new tab's stage is drawn (Results: until it has loaded).
  Tabs focus only passes through cost nothing (#558): no list is built for a tab already left (one being built when
  focus moved on is dropped, never shown), no board is built for any tab but the chosen one, and a tab's catalogs
  refresh (and a stale Upcoming is sorted again) on opening only once it has stayed chosen 1.5 s.
  Back from the player (or Dual) with the list unchanged, every tab lands as before: the list kept from before is sent
  again as it is (never sorted again), so no tab is left on loading rows (#604, #599; log `stage=bucketResent`).
  When Live now's list was judged more than 90 s ago (back from the player, however long away), its rows show at once
  but every one reads Checking (no LIVE, Probably live, score, clock or ended word; nothing counted) until the list is
  judged at the current time: the board is built again from that state's inputs with every row unanswered, never the
  board, Resume row or Your teams strip from before (#610; I2 #1265). Matchday draws by the same rule
  (`sportsLiveBoardDrawable`).
- **Saved list and visits** (I2, #1265): the section opens on the saved list at once (no 1 s ready wait, no 3 s hold);
  each row reads Checking until a load of this visit answers for it: the list's load is at most 3 min older than the
  visit start (`SportsLiveCalmOpen.answered`). A visit starts when the section opens or is watched again after 90 s or
  more unwatched (`newVisit`). A row kept on screen (browsed, focused) that this visit's load no longer lists reads
  Checking until "N new". While unanswered rows show and a load runs, the header reads "Updating…" in the slot of
  "Updated ‹time›" (never both). With no saved list Live now shows its loading rows until the first load, as before.
  Those loading rows are no change to the list: once the rows are back, focus and the stage return to the card left,
  else its nearest row still listed, never the tab row or the first row (#1226, `sportsLiveListChange`).
  Focus landing on the tab row before that return ran does not clear the card left (#1266, `sportsLiveTabFocusClearsCard`).
  Back from Settings after it hid more scores (Show to Hide, my teams only or Never show; Hide to Never show; a my-teams
  switch on), the list kept from before is never drawn, not for a frame: loading rows for about one build, on whichever
  tab the section is on (#954, rule in [Scores modes](/sports-live/scores-modes.md)). Any other return draws as before.
  Debug builds log `NuvioTiming sportsBack stage=board ms=N fromPlayer=B rows=R` from coming back to the section to
  Live now's first board after it (#563, the onn's Back-from-player timing).

# ESPN-first list (live.29 step 6, #528; classic stays the default)
`SportsLiveTruthLiveNow` turns the snapshot (read at the build's clock, the active profile's only) into each row's
`GameStatus`; one branch in `SportsLiveViewModel.buildState` uses it in place of the classic producers (ended split,
overdue and link ends, the score wait, the VM's own link checks). The board, stage, chips and counts read it.
- **One answer per build** (#562): a build keeps the score map its statuses came from (`SportsLiveUiState.truthScores`,
  the 3 s coalesced copy); the rows, the stage and the chips draw those scores, never the screen's fresher copy, so a
  row's status, lane, the LIVE count and its score always agree. Scores on screen can lag the feed by up to that
  coalescing (about 3 s) plus one build. Spoiler protection applies to them at once (a Watch later hides the score
  before the next build); a reveal shows at the next build. Classic keeps the screen's own copy (1 s coalesced).
- **The build's profile** (#579): a build hands its rows to the hub as the demand of the profile it took its inputs
  under (`SportsLiveTruthHub.Seam.profile`), so one finishing after a profile switch never feeds the new profile.
  Its list is kept on the device as the profile it started for (#256), and a list loaded from another install of the
  same addon (another profile's own address for it) is never sorted or reused.
- **Red only from ESPN**: the red dot, clock, score, progress bar and the word LIVE only for `Confirmed.Live`. Every
  other row has no score and no dot (a stale ESPN snapshot of a probably-live row is not drawn). A row not started yet
  (Upcoming, Starting soon) keeps only ESPN's pre-game snapshot (logos, records, ranks), never a live or final score
  left from ESPN going down, a reused key's earlier game or a skew: on the rows, the stage, Home's hero and cards and
  the player panel alike (`sportsLiveTruthHides`, #617).
- **Lanes** (`ScoreboardGroup`), in order: LIVE (Confirmed.Live, and a delay after play started) · PROBABLY LIVE
  (Probably live, Checking, and a row the pass has not judged yet) · STARTING SOON (Confirmed.Pre, Probably not
  started, a pre-game delay) · CHANNELS · JUST ENDED (Confirmed.Final, Probably ended) · NOT PLAYING (postponed,
  cancelled). Rows the pass calls not a game (closed world), and rows with no sport and no start time (#605), join
  Other streams under More live; a row that becomes one while Live now is browsed leaves the list at once (as a confirmed
  final does), focused or in the mini player too, so More live lists it once. The pass reads "no sport" from the lists
  (the hub hands it in) and passes again as soon as the team directory or a #168 identity changes; Live now's Other
  streams are offered to the #168 lookup too, so a game whose teams are found comes back. Order inside a lane:
  the shared lineup order.
- **PROBABLY LIVE header**: "PROBABLY LIVE · n" with the muted note "Shown by start time" on the same line; n counts its
  rows that read Probably live or Checking. Row: "Probably live" (grey, no dot) over "Started 2:00 PM", or "No start
  time"; Checking: "Started 2:00 PM" / "Checking score…". Rows are as tall as LIVE rows, so a graduated row has room.
  Such a row has no score, so its words take the scores column too and read in full (#598; a graduated red row has the
  usual columns).
- **Zero confirmed (§1.7)**: no LIVE header when no row is in the LIVE lane; a LIVE lane whose rows all lost their
  confirmation reads "LIVE" with no number (the classic list too, which could read "LIVE · 0" before), and PROBABLY
  LIVE with nothing left to count reads "PROBABLY LIVE"; the "Live" count (Results' "N games live now", the tab's count) counts
  Confirmed.Live (and a delay after play started) only, by a positive list: never a game not started, waiting, probably
  live or over, so it never says "0 live" because of probably rows (they still fill the sport chips, which filter
  what is listed).
- **Why line** (stage, under the status, muted, by `WhyCode`): uncovered league "No live score feed for this league";
  covered no match "Couldn't match a live score · shown by start time"; hold expired or ESPN down "Live scores
  temporarily unavailable"; teamless event "Event status isn't tracked live yet"; no start / zone suspect "Listed live
  by its source". A covered league never reads "No live score feed for this league".
- **Just ended linger** (as classic): an ESPN final leaves Live now 30 min after it was first seen final, a Probably
  ended row 6 h after its turn; the end time stays the same from build to build. Since #581 it is the truth pass's one
  end time (`TruthGame.endedAtMs`), so Home, the panel and the dual picker drop a game together with Live now.
- **Watch with another game** (#581): Second game and the picker pass over only the games the truth pass calls over
  (Just ended, Probably ended, Not playing), never a delay that may resume; see [Player cards](/sports-live/player-cards.md).
- **TalkBack**: a probably row's status reads "Probably live, started 2:00 PM by its listing, no live score" (no start:
  "Probably live, no start time listed, no live score").
- **First cold open**: while no key has been pressed since the section opened, Live now keeps its loading rows until no
  row is Checking, at most 1 s from the section's open (#628 stage A2; first build before, 3 s before stage A), then the list shows and statuses fill in place. On screen, a cold open sorts the other tabs and runs the truth hub's first pass (ESPN is still asked at once) only once Live now's first board is built, at most 2 s (`FIRST_BOARD_WAIT_MS`); the pass never waits while any demanded row already has a status. Once per section
  visit of the view model; never on the way back from the player. A covered row reads Checking while ESPN has given no
  answer of its own for it (no status, no match, not confirmed unmatched), even when its league already answered (today's
  board, while the late game sits on yesterday's): a section open never shows a game ESPN is about to call final as
  Probably live (#596). It waits while its own board is being asked (at most 60 s); with no board of its own being asked
  (over the feed budget, failing or paused, never tracked) only the usual 10 s. Then Probably live with "Live scores
  temporarily unavailable" (a rare late final may then read Probably live until ESPN answers; accepted 2026-11-26).
  Its league failing, ESPN down or a clock end end the wait as before. Debug builds log each row's time on Checking
  (`checkingEnds=` on the `sportsOpen stage=truth` line) for the #505 gate.
- **Graduation in place**: once the list is settled ([settled screens](#rules)), a row keeps the lane it was shown in
  and takes its new status there. A probably row ESPN confirms turns red where it is; the line at the top of the list
  then reads "1 game confirmed · Up, then OK" ("… — OK to show" while the line has focus; with waiting games "2 new · 1
  confirmed …"); OK on it (or any fresh order) moves it into LIVE.
- **Your teams strip** (step 7a, #524): a followed game in the LIVE or PROBABLY LIVE lane is listed; a probably live one
  reads "Probably live" (grey, no score), a waiting one its start; the heading's "N live" counts only games ESPN serves in
  play (and a delay after play started), Live now's own count. A card in the PROBABLY LIVE lane turns red only once ESPN
  serves it in play. Classic builds no PROBABLY LIVE lane, so its strip is unchanged.
- **Other streams for your sports** (step 6b, D6, #578; design call #506): the truth pass lists the bare league streams
  it sets aside as no game (a listing that is only a league, promotion or sport word, "ISL") by their sport chip key
  (`TruthSnapshot.leagueStreams`). Live now shows the ones of the viewer's sports as ONE entry line, not as rows
  (`SportsLiveLeagueStreams`). UI + a11y micro-spec:
  - Text: "Other streams for your sports · 3 ›" with My sports picked and no chip; "Other streams for Soccer · 3 ›"
    under a picked sport chip, on any profile (the bridge for a sport My sports cannot hold, such as cricket). None
    under ★ My teams, in More live's or All sports' view, on Channels, under the classic list, or with nothing picked
    and no chip (those streams are on the "Other streams · N ›" row at the list's end).
  - Place: right under the last LIVE or PROBABLY LIVE row (these streams are on now); with neither lane, above the
    first group's header. The entry-line style of "More live" (muted text, same height, focus ring): no dot, no time,
    never in a LIVE or PROBABLY LIVE count, never on Home or in the panel.
  - Focus: one focus stop that Up and Down walk through like a row; never first focus (entry focus lands on a game);
    Right goes to the stage, which keeps the last game. Text on one line with an ellipsis at 1.3x; TalkBack reads it.
  - OK: More live's view opens with focus on the first of these streams (Back returns to the list).
  - Settled screens: while the settled list is browsed the line never appears above or below the focus and never
    leaves; only its number changes in place. It comes or goes at the next fresh order (or before the list settles).
- **Why "probably"?** (step 6b, brief #487 §5.1): More… on a row that reads Probably live or Probably ended shows,
  under its status line, a muted line "Why “probably”? " + the stage's why text (`sportsLiveWhyText`), up to 2 lines,
  not focusable (TalkBack reads it with the sheet). None for a red, final, Checking, channel or Other streams row.
- **Live-coverage streams** (step 6b, Q-G10): a teamless listing whose title names live coverage rather than one game
  (config `liveCoverageWords`: RedZone, simulcast, multiplex, whip-around, "Court N", Centre Court, "Table N",
  featured groups; a word only as a whole word, "Court" and "Table" only with a number or "Centre") is no game but is
  live: the truth pass puts it with the channels, and Live now lists it in the CHANNELS lane as a channel row (no LIVE,
  no "Probably live", no score). Never counted, never on Home's Live now row, not in the player's panel (as Other
  streams), no alerts. The Channels tab is unchanged. It still ends as other rows do (review #578 M1): the pass judges it
  (untimed max, sport cap, dead or no link; its links are checked), and once it reads Probably ended it leaves Live now.

States × events (lane = where the row is shown; status = what it reads):

| Row now | Event | Reads | Lane |
|---|---|---|---|
| any, list not settled yet (first second, a fresh order) | any status | its status | its status's lane |
| PROBABLY LIVE | ESPN serves it in play | red clock / score, bar | stays; "N confirmed" line; LIVE at the next fresh order |
| PROBABLY LIVE | Checking runs out with no answer | Probably live | stays |
| PROBABLY LIVE | clock turn to Probably ended (cap, untimed max, no or dead link) | Probably ended | stays; JUST ENDED at the next fresh order |
| PROBABLY LIVE | ESPN final, never seen in play | its final | JUST ENDED at once (#484), the focused row too (#596): focus follows it, scrolled into view (the #60 rule) |
| PROBABLY LIVE | ESPN scheduled / start ahead | its start | stays; STARTING SOON at the next fresh order |
| LIVE | hold expired or ESPN down | Probably live, no dot, no score; not counted under LIVE | stays; PROBABLY LIVE at the next fresh order |
| LIVE | ESPN final (seen in play) | its final word (ended in place) | stays; JUST ENDED at the next fresh order |
| LIVE | delayed / suspended | ESPN's word | stays |
| LIVE / PROBABLY LIVE | postponed or cancelled | Postponed / Cancelled | NOT PLAYING at the next fresh order |
| any | browsing (focus in the list) | its status | frozen order; an ESPN final leaves at once (O, live.25) |
| any | profile switch | Checking until the new profile's pass (never red, never the old profile's status) | stays while settled, else PROBABLY LIVE |
| any | classic list turned on or off | the other list | laid out afresh |
| PROBABLY LIVE (confirmed in place) | OK on the "N confirmed" line, Refresh's "N new", a follow or My sports change, leaving and coming back | red | LIVE |
| new row in a load | — | its status | behind "N new" while browsed, else its lane |
| new row of a slow addon (full load after the early list, #657) | — | its status | joins in its built place below the focus; at or above it, behind "N new" |

# Decisions
- Saved list at once, marks blank until this visit answers; old live rows only from a list under 10 min old (stricter rule, no ESPN-schedule door until I3); "Updating…" replaces "Updated ‹time›" in the same slot while unanswered rows show (owner 2026-12-11, #1265 Q1 Q2)
- A card whose own texts state its sport never takes an ESPN game of another sport on any score, status or start path (owner 2026-12-09, #1174)
- An add-on card listed live with no time of day on any source that no score source confirms (#808, #825; owner 2026-12-04, plan-live34 Q4) goes to Other streams (neutral: never LIVE or Probably live, never counted, still playable, never dropped while listed; why line "Listed by add-on, not confirmed", shown from #854) once it has been listed longer than its sport's cap (the #454 overdue table: soccer 3 h 45, basketball 3 h 50, unknown 4 h 50, fights/motorsport 6 h, tennis 8 h, cricket 9 h, golf 12 h), counted from its first sighting (kept across restarts, per source and its two sides, forgotten after two days unseen; the cap is judged on the card as the lists infer its sport and kept with that sighting, so every surface reads the same limit, #857, review B1); an empty stream lookup is no end (#145; Q2's early move applies to a dead-link verdict, which classic runs on timed cards only, #856). Channels, live coverage and timed cards are never capped; a score source's match brings it back. One rule (`SportsLiveUnconfirmedCards`) for Live now, Home, the player panel and alerts; under ESPN-first an untimed row the pass ends is an Other stream too (2026-12-04, #808)
- A score source's match keeps an untimed card out of the cap only while ESPN confirmed it on the current Eastern day or in the last 2 hours (the limit `SportsLiveNoEspnGames` uses); each poll that still confirms it renews that, so a game in play past midnight or its cap stays LIVE. Every surface rechecks when it runs out (Home and the panel wake at that time, Live now rebuilds on the rule's change notice, not only on its 30 s tick), a capped card ESPN matches again and a restore that moves a clock tell every list at once (live.35, #886 #885 #887)
- Which game an untimed card's cap clock belongs to, and when it starts (#863, #867; owner 2026-12-05): a source its add-on's complete loads (every claimed game catalog answered, never the early list) were seen without for 12 h or more and that is then listed again is a new game with a new clock (a reused id for the pair's next meeting); a shorter absence, or one with no load at all (TV off), keeps the clock. The clock starts at the earlier of the first sighting and ESPN's kickoff of the pair's sole meeting in play or over on ESPN's yesterday or today (every board for both days loaded, #751's rule): read for the clock only, never a score, so a card first seen hours after its game ended is an Other stream at once. A card a score source matches is sighted too (never capped while matched), so once the match lapses (Eastern midnight) it keeps its real clock (2026-12-05, #863, #867)
- Watch on a card while something plays (the mini player) never stops it before the game drew its first frame in a hidden
  player, and shows no lookup dialog meanwhile; rules in alerts.md, "True make before break" (2026-12-04, #804)
- A live-listed row with no start that ESPN gives no answer of its own (its board over the feed budget or never asked: never matched, never confirmed unmatched) waits as any row (Checking, then Probably live) and becomes an Other stream 5 min (config `startlessAnswerMaxMs`) after it first needed an answer, never Probably live for its whole 4 h untimed max while Results shows ESPN's final; ESPN's final for it (the scores' sole-final rule) is Final at any time; ESPN down, failing boards, Scores Off and channels keep their rules (2026-12-02, #751)
- A card whose sport is not stated may take ESPN's game within ±3 h (score and LIVE) when it is the pair's only meeting that ESPN day in any sport on every loaded board; else the #719 rule below stands (owner 2026-12-02, #749)
- A card whose sport is unknown or only inferred (no source names it; the lists' inference or a team search does not count) takes ESPN's game only within ±45 min of its start; a later game is a start hint only, never LIVE or a score (reverses that part of #659) (owner 2026-12-02, #719)
- A source whose clock is hours early: its catalog's offset is learned from ESPN-matched games and applied to its listings ESPN cannot route, one start everywhere; thin or mixed evidence changes nothing (owner 2026-12-01, #683)
- Stream picker shows "Starts <time> (from the stream)" when every link names a later zoned time; list status unchanged; a source that labels a game LIVE early is accepted as a data error (2026-12-01, #666)
- Profile switch (#256): small targeted fixes (another install's list never served; scores, list, protection writes and
  alerts stay with their profile), not an "atomic swap" framework; Results' reveals are already rebuilt on a switch (2026-12-01, #256)
- Slow addon: show Live now as soon as the other addons answer; add the slow addon's rows when they arrive, only below the focus; an addon that keeps timing out gets a shorter wait for a while; #655 folds in (owner 2026-11-30, #657)
- Cold open speed (stage A2): settle counted from the section's open; other tabs' sorting and the first truth pass wait for Live now's first board, at most 2 s; target first board with rows <= 2 s, fully drawn <= 3 s on the onn (2026-11-29, #628)
- ESPN-first first cold open: the list shows about 1 s after the section's first build with statuses filling in place, not after up to 3 s of loading rows (2026-11-29, #628 stage A)
- Under the ESPN-first list, a game not started yet never shows a live or final score on any surface, only ESPN's pre-game details; a wrong score is worse than none (2026-11-27, #617)
- A listing with no sport anywhere on it (its sport word, title, genres, description, catalog, teams; nor placed by its teams) and no start time never enters PROBABLY LIVE or LIVE: it goes straight to Other streams, like channel-like rows (#487). No timer, no demotion, no guessed ESPN match; a row ESPN serves or saw in play keeps ESPN's rules; a sport named anywhere (handball, volleyball...) or a start of its own keeps the row a game. Every surface inherits it from the truth pass: Home's Live now row and the player panel leave it out, Now playing and the dual picker read it as Other streams do (no start, no score), and the next-game pickers pass over it. Precise tagging of such rows is live.33 (user 2026-11-26, #605)
- Bare league streams of the viewer's sports show as one entry line "Other streams for your sports · N ›" right under PROBABLY LIVE (also under a picked sport chip), OK opens them in More live; design-lead call, easy to undo, for the user's TV check (2026-11-26, #506 #578)
- Live-coverage streams (RedZone, Court 1, simulcasts) go to Live now's Channels lane, not Other streams (user 2026-11-24, #367 Q-G10; built #578)
- My sports' compact line for bare league streams (user 2026-11-24, #367 D6; built #578)
- The Your teams strip card shows "Watching" for the game in the mini player, the same label as the list row (2026-11-25, #551 #555)
- The watched game keeps its score and clock hidden (Q18) and its stage (also reached by focusing its strip card) carries one line, "Score on the video", so the gap never reads as a bug; the 75 dp row status column has no room for it and keeps "Watching" (2026-11-27, #616). The More… sheet carries the same line as its note (2026-11-29, #621)
- Decision (owner OK 2026-11-29, #621): no "Score on the video" on the list row or the Your teams strip card; both already read "Watching" for the game playing and are too narrow at 1.3x text; the stage and the More… sheet carry it (2026-11-29, #621)
- Home and the player panel also hold back LIVE while waiting for ESPN; probably-ended games are labelled, not hidden (2026-11-24, #375)
- ESPN-covered games show the start time / "Checking score" until ESPN answers; uncovered games show as before; ESPN down falls back to today's behaviour (2026-11-24, #366)
- Unverifiable "live" games get their own lane, worded "Probably live", right under LIVE; Home shows confirmed first, then My sports "Probably live"; the red "LIVE - No score yet" is retired for unconfirmed games (2026-11-24, #487)
- Overdue limit = expected length + late start + 30 min, every sport, never shorter (2026-11-24, #454)
- The My sports pill reads "More live" / "All sports" while that view is open (2026-11-23, notes:tasks/BATCH.md)
- Coming back from the player, the highlight lands on the game that is PLAYING (2026-11-22, notes:tasks/BATCH.md)
- Hold OK menus open on the action the user opened them for, never on a toggle: Add to favorites moved below the watch actions, a toggle (favorite, Watch later / Reveal result, Follow, team reminder) is never the first entry while the menu has a safe one (it moves ahead: a finished Game page opens on Teams..., a channel with no watch action on Details), and the Teams... submenu lists Team page first, then Follow and the team reminders; Remind me stays first on an upcoming game (it is what that menu is opened for); same rule as the Team page's first focus (#561) and Android TV guidance (default focus on the primary, non-destructive action; a reflex OK must not change data). Hide this stays first where no sport is known (it is the item's only purpose there; undoable in Settings). Design-lead call, easy to undo, for the user's TV check (2026-11-26, #601)
- MD3 one rule (owner 2026-12-10, #1219 #1220 #1252, Q1-Q3): red LIVE, the dot, the red fill, a count in LIVE N and the timeline's red block only when ESPN confirms the game in play (`GameStatus.confirmedLive`); the classic list builds `ProbablyLive` for a listed live game ESPN did not match and every surface reads one label (`gameLabelOf`); a delayed game keeps the LIVE lane but is drawn plain and not counted; Scores Off keeps every listed game in the LIVE lane in plain "Probably live" text, not counted (header "LIVE" with no number); under Hide until focused a confirmed game reads red LIVE over "Score hidden" as on Home and Matchday

# Related specs
* [Home Live now row](/sports-live/home-live-row.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Player panel](/sports-live/player-panel.md)
* [Hover preview](/sports-live/hover-preview.md)
* [Catch up](/sports-live/catch-up.md)
* [Mini player](/sports-live/mini-player.md)

# Known gaps
* A multi-sport pair the lists do not hold in the other sport (a domestic basketball game against a club outside the EuroLeague, handball or volleyball between football clubs) is still tagged football (#769).
* Unverified (needs a TV): the stage pane's buttons per state.
* ESPN-first list (#528): not yet checked on the emulator or TV (1.3x text, TalkBack, a graduated red row under PROBABLY LIVE). Step 6b (#578: the league-streams line, the Channels lane for live-coverage streams, More…'s "Why probably?") is not checked on a TV yet; the player panel's More… has no why line (no why codes there). Home and the Your teams strip read the truth pass since step 7a (#524, see [Home Live now row](/sports-live/home-live-row.md)).
* Measured, not shown (#534): the nightly series replay runs the app's describe on raw listings, then the merged truth pass (hold, then the pass) and the classic projection, over captured 15-minute or poll-rate series and reports the #505 gate lines (20:00 headline, Probably share by league, no-two-teams rows, covered no-match, flaps by cause, red to grey while ESPN is up, graduation, probably-live rows ESPN shows upcoming or over at that moment). It does not replay the player's return, the score delay, remembered finals or link verdicts, and a 15-minute series cannot see the hold or flicker. Classic parity against live.28 is a separate run (private nightly tools). No converter from a lab pass to a series yet.
* The other tabs are specified in their own files: [Upcoming](/sports-live/upcoming.md), [Channels](/sports-live/channels.md), [Replays](/sports-live/replays.md), [Results](/sports-live/results.md).

- **No source names off the pick lists** (#680, #676, principle 9): a Live now row's and the stage's info line read sport, state and "N sources" (never an add-on's name); the toast after a user refresh reads "A source is still not responding" (the scores-status header line names no source). The sources sheet (Hold OK on Refresh) is a list the viewer opens to inspect sources, so it keeps their names ("‹Source› hasn't responded since 7:42 PM"). Names stay only in the lists the viewer opens to pick a stream (Stream screen, Sources panel).
