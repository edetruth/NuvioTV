---
type: feature-spec
title: Matchday (preview look of Live Now)
description: "The opt-in Matchday look of Live Now: a poster stage for the top confirmed game, shelves of game cards, every state, focus and Back, and Full guide."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-12-08T00:00:00Z" }
verified_against: d8f6e0598
owners: none
sources:
  - resource: issue:#1219
  - resource: issue:#262
  - resource: issue:#322
  - resource: issue:#333
  - resource: issue:#712
  - resource: issue:#714
  - resource: issue:#716
  - resource: issue:#986
  - resource: issue:#990
  - resource: issue:#989
  - resource: issue:#998
  - resource: issue:#263
  - resource: issue:#1249
  - resource: issue:#344
  - resource: notes:plan-md1-catchup.md
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveCatchUpToday.kt
  - resource: issue:#1002
  - resource: issue:#1104
  - resource: notes:md2-confirmed-live-design.md
  - resource: issue:#1012
  - resource: issue:#1013
  - resource: issue:#1058
  - resource: issue:#1029
  - resource: issue:#1057
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveMatchdayFace.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayFocus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayHold.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayLayout.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayHub.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayStatus.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/matchday/MatchdayCards.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveFace.kt
  - resource: notes:docs/design/matchday/principles.md
  - resource: issue:#1292
  - resource: issue:#1293
  - resource: issue:#714
  - resource: issue:#322
  - resource: notes:m4-design-rev-20261210.md
---

# Purpose
Classic's Live Now is a long list. Matchday is a calmer first screen: one big poster for the top live game and up to three rows of
game cards. The main card plays its game live (with sound by default) only while it has focus; nothing else plays until OK. It is an opt-in preview ("Try Matchday (preview)" in Settings), off for everyone until they choose it.

# Where it appears
Same route and side-rail entry as Live Now ([Live Now](/sports-live/live-now.md), "One dispatch point"). Only for a profile that
switched the preview on, on this TV. **Full guide** (header button) opens today's screen with every other tab; Back returns here.

# What it shows
- **Header**: `Live Now`, `LIVE N` (confirmed games on screen only, so it drops when the stage game ends), `N new` (when new
  games arrived while browsing; OK applies them), `Full guide`.
- **Stage** (main card): a focusable poster card (165 dp, #1316) for one confirmed-live game (#1293): a followed team's game first; else the
  highest pre-game big-game rating (`BigGame.pregameScore`: ranks, records, playoffs, national channel, event note, tennis rankings and
  round; never a score, margin, clock, spread, standings or the followed boost, so it is the same before kickoff and in play and under
  every Scores mode); a tie or nothing rated: Classic's order. Probably live never. Fixed for the visit. It does not follow focus and its game is not repeated in a shelf. No confirmed game: no stage. A protected
  game may be on it, with no score and no clock. OK plays.
- **Main card preview** (#714 M4-C): while the main card has focus (and the All N grid is closed), after the hover preview's settle
  time (2 s) its live stream plays in a 16:9 box at the card's end with the "Preview" tag; sound on by default (audio focus asked).
  The main card (only it, never a card merely focused) is looked up ahead whether or not its game is followed, so its stream is found
  by the time the preview needs it (#1377; Classic checks ahead only my games); Data saver still stops the lookup.
  The box is mounted as soon as the stream loads, under a poster cover until the first frame (tag and hint from then;
  `mainCardVideoOf`), and takes the stage's own height (16:9 from the height), so the card never grows and rows never move (#1292 r2).
  It stops and frees its decoder at once when the stage is obscured: focus leaves (Down, Up to the header), the grid opens, any
  Dialog window is up (stream picker, Resolving, menus, sheets), OK was pressed (play host not idle, hand-over or not) or the
  Hold OK sheet is up (one signal, `mainCardStageFree`, #1292 r2; alert cards over Matchday: #1366); also when the screen pauses
  or leaves, the screensaver shows, the mini player plays, or after the idle time with no key (#71); back to free waits the settle time again.
  OK hands the playing stream to the full player (no new lookup). Poster only (no lookup, no frame) when: the Scores setting is
  not read yet (cold open, profile switch), any Hide, Never show, a protected game (my teams, Watch later), a game with no
  snapshot while my teams are protected (the #1299 gate `sportsLivePreviewSpoilerSafe`, the same one Classic's hover preview uses,
  re-read on every scores change so Hide or protection mid-visit stops it); the setting Off or not read yet; Data saver on or
  not read yet; a low-class box (`isLowClassBox`: low-RAM flag or <= 2 GB) until the weak-box check passes
  (`LOW_CLASS_PREVIEW_PASSED`). With sound plays muted while a screen reader is on and under the debug test mute (silent TV tests).
  One rule: `preview/SportsLiveMainCardPreview.kt:mainCardPreviewPlay`; one player: `matchday/MatchdayStagePreview.kt`.
- **Shelves** (cards 235 x 97 dp with an 11 dp gap, 13.5 sp team names and 10 sp status or league lines, all from `SportsLiveTokens.Matchday` and `Type.Matchday*` = the design's px / 2 (#1316, #1291), focus lift 1.055, a shelf clips at the 48 dp safe edge so the peeking 4th card never shows past it, shelf titles near-white and black weight, lazy rows with stable keys), by row key (M4-A, #1292), none empty, each game in exactly one: **Your teams** (every followed game live, Probably live or soon; absent with no follows), then **one row per league** (the game identity's tag, `boardTagText`'s; rows in order of the league's first appearance in Classic's order; only leagues with 2+ games left after the stage and Your teams), **More live** (leagues left with one game and games with no tag, owner 2026-12-11), **Starting soon** (not followed). Inside a row: confirmed, then Probably live, then soon; then the pre-game rating; then Classic's order (no score is a sort key). A row draws at most 10 cards (`MATCHDAY_ROW_CAP`), then a focusable **All N** tile (N = the full row) whose OK opens a full-screen grid of the whole row (4 per line, same cards and order; Back closes it with focus on that tile; OK on a card plays it). A game only the grid draws is restored, after the player, onto its row's All N tile, never the top (`MatchdayLayout.slotOf`). The title line is the row's name and a subtitle derived from its own full list, first match wins (`matchdayRowSubtitleOf`): `N live` (confirmed games), else `Probably live`, else `Starting soon`, else none; Scores off: `N games` on every row. Counts and subtitles read the full lists, never the drawn 10, so LIVE N and a row's `N live` agree with Classic (M4-B, #1292). Each card
  is worded by its own tier (`matchdayStatusOf`), never its shelf's: only a confirmed game reads LIVE or shows a score and clock; a
  listed-live game with no ESPN match reads "Probably live" with its start; hidden or protected: "Score hidden", no clock; a game
  that ended while on screen reads "Ended" in place; one called off while on screen keeps its card with ESPN's word (Postponed,
  Cancelled; #986), never a score. Games that ended or were called off before the screen showed them are not shown.
- **Catch Up** (#263, MD1; data built in live.38 part A, the pill and pane in part B): a second header pill beside Live now. Shelves
  **Your teams**, **Today**, **Yesterday**, **Other replays** (none empty, at most 30 each; saved for later first, then followed
  teams, then newest), built by one pure function (`catchUpTodayOf`) from ESPN's Today and Yesterday finals and the Replays
  bucket, never the schedule. A final and its replays are one card; a final with none reads "Final · No replay yet"; a
  replay no game matched goes to Other replays when it starts on Today or Yesterday. A card has no score, note, clock or
  duration under any setting (#1249): ESPN's "Away at Home" or the replay's own title with any result masked, ESPN logos
  without records, no addon art. Scores Off: no finals, replays listed masked. Nothing drawn before the setting is read.
  Team folders never. OK on a replay plays it full screen through the masked replay path (#344), no zap session (no mini
  player; Hold OK is the app-wide sheet); OK on a final with no replay says its word. Cards: the word ("Replay", "Resume
  12:34", "Final · No replay yet") then the teams. Pills pick on OK only; the chosen pill is filled; "N new" is Live now's.
  Back on Catch Up returns to Live now (focus on its pill). The pane is kept across the player (focus back on the card
  left) and resets to Live now for another profile; finals load only while Catch Up is shown and the screen resumed.
  "Nothing to catch up on" with See upcoming when there is nothing. Rollback: `MATCHDAY_CATCH_UP_ON`.
- Channels and other streams are never on the stage or in a shelf (#330). Followed teams come first through Classic's order;
  with no followed team there is no empty shelf and no gate (#333).
- **Zap lineup** (#342): OK on a card opens the player with CH+ / CH- (and the panel and guide) walking the games as Matchday
  draws them: the stage first, then each shelf top to bottom, read from the layout on screen when the player opens (so a held
  layout's order, ended cards in place). Channels and other streams are not in it. Classic's Live Now still walks its own list.
- **A live game with no score and no clock** never reads a bare LIVE (#1027): while our mini player plays it, its score
  and clock are withheld on purpose (the picture runs behind) and the card says "▶ Watching"; any other live game without them says
  "No score yet". A Probably live game our player plays reads "Watching" too, with its start under it (MD2, #1104). Both end by themselves when the player closes or the score arrives.
- **Events with no score feed by nature** (#331, owner 2026-12-09): a live race (motorsport), golf event or fight (MMA, boxing),
  decided from the game identity's sport and never from a missing score, reads LIVE with "Started 8:30 PM" under it (the
  Started wording of a past start; "No start time" when none is known). Its card and the stage have no score slot and no crest
  boxes: the sport's own icon (the one Classic's single-line rows use) and the title, and it asks for no crest pair at all (`matchdayLogoArt`, #1158). This refines #1027: the start time backs
  the word, so it is never a bare LIVE and never "No score yet" (team sports keep that). The same under Hide and for a protected
  game (the start time says nothing of the result). Cricket's wide score slot ("245/6 (42.3)" in full) is not built: the app has
  no cricket score feed (ESPN's boards exclude cricket) and the score model holds whole numbers only (follow-up issue).
- **Card words**: a card is narrow, so its status word and detail stack (word on the first line, "Started 8:55 PM", clock or
  countdown under it) and neither is cut off (#1002; the stage, which is wide, keeps them on one line). A Starting soon card past its start (a held layout keeps it) reads "Started 8:30 PM" with no blank countdown line (#1029). A confirmed live tennis match
  shows its set columns in place of the score (games per set, the set in play bold, a dot before the server), on the card and
  on the stage; none when Scores are hidden or the game is protected, and never for a game that is not confirmed live (#989).
  **One tennis score wording (#1215, owner 2026-12-10)**: wherever a tennis score is one line of text it reads "Sets 0–0 · Games 0–3"
  (sets won, then the games of the set in play; a match not in play reads "Sets 2–1" alone), the same on the card's and stage's
  status line, the stage preview, the title (with the players, "A – B · Sets …"), the guide row, the player panel row, the More
  sheet, Home and Your Teams. One formatter: `ChipScore.text` fed by `TennisSets.score` (the chip carries the sets flag and the
  games). Scores Off, Hide until focused and spoiler protection hide it exactly as the chip does. The per-set game columns stay as the grid.
- **League tag** (#1002): a small muted tag on the status word's line, right aligned (max 72 dp, one line, ellipsis), Classic's own word 
  (`boardTagText`, the game identity's tag in the shared short vocabulary: ESPN's league, the card's sport, else the sport its text tells; a live tennis match its tour) on the cards and on the stage alike (#1057 F2). A card under Probably live says its tag in place of the words "Probably live", which the shelf title already says; no tag: the words stay (#1029). It names a competition only,
  never a round, stage or result, so it is the same under Hide and for a protected game. Names are never
  shortened to fit it: the word and the tag give way first.
- **Long shelf**: a row with more than 4 cards shows `n of N` at the end of its title line while one of its cards holds focus (`matchdayPositionOf`, position in the full row; derived from the focused card on read, not stored; replaces the old `· 7` count, M4-B #1292). Catch Up shelves keep their `name · N` count.

# System states
| State | Shows | Focus |
|---|---|---|
| Loading | Header plus empty slots in the final layout, "Loading games" | Full guide; a card takes it when games arrive, if no key was pressed |
| Loading over 10 s | Adds "Still loading" and Try again (one timer) | stays |
| No add-ons | Classic's card: title, line, Open add-ons | its button |
| Offline, all sources failed | Classic's card: Try again, Sources | Try again |
| Nothing at all | Classic's "Nothing live right now" card (next game, More live or See Upcoming, and Remind me when no stream is offered first); its buttons open Full guide on that view | its button |
| Nothing live, some starting soon | No stage, "Nothing live right now", Starting soon. Said only while no game on screen is live or may be live, by each game's own tier: a held game that went live keeps its shelf but the line goes (#997) | first card |
| Scores off | Nothing confirmed: no stage, no `LIVE N`; games under Probably live. "Nothing live" is not said over games that may be live | first card |
| Scores hide | LIVE badge, "Score hidden", no clock | as Classic: resting on a card reveals |
| Profile or Scores changed | Loading until a matching board exists; another profile drops the held layout (#990) | as Loading |
The look draws Classic until the stored choice is read and says Matchday (also across a profile switch): never a blank first frame (#994). First run: the setup gate runs before this screen. The empty card offers Remind me for the next game as Classic's does (#995; the screen uses a fourth shared view model, `SportsLiveRemindersViewModel`, `MatchdaySeamTest` counts four on purpose).

# Focus entry and return
- First focus: the stage, else the first card, else the state's button. Never moves after a key press (a card never takes focus from the user).
- OK on a card plays it (a mini player's own game goes back full screen); on a card that reads Ended or called off (Postponed, Cancelled) it plays nothing and shows the toast with that word (#998 F5, #1057 F4; Probably ended and a delay that may resume still play as in Classic); the game our mini player plays goes back full screen first, whatever its card reads (#1057 F3). Back from the player: focus returns to the card left, else
  the nearest one still listed (`sportsLiveKeyAfterRemoval`), else the stage. After 90 s the board is refused first (Loading), and focus waits for the games.
- Until the first key press every board lays out afresh (a cold open whose ESPN answer comes late still gets its stage, #986), but
  only for 8 s after the first games are drawn (not while the screen is empty: games arriving later are laid out afresh with a stage, #1013); a viewer who presses nothing then gets the same hold, so nothing moves under
  someone just looking (#1002). Only keys that move, pick or leave count as the first press: volume and mute do not (#998 F3).
  With no key pressed, focus follows its game when the layout moves it (a card ESPN confirms late becomes the stage; #998 F1).
  From then on the layout is held: cards never move under focus, a tier change changes the badge in place, and a game the layout
  does not have (new, or one that only now got a card) is not drawn: it is counted in `N new` (with the games the board holds back),
  so a shelf's count never grows on its own. OK on `N new` lays out afresh with every game, once: the board's rows when it has new ones (its own bump also lays out the withheld games), else only the withheld games (#1028, #1058 F1).
- OK on `N new` (or Try again) removes the focused button: focus goes to the stage, else the first card, once the new layout is
  there (#998 F2, #1002); Try again from loading ends the redo on the first card drawn, and on the Offline card (also No add-ons,
  nothing at all) focus stays on the state's button (#1012). The remembered card is forgotten when another profile opens (#998 F7).
- Back from Full guide: one press returns to Matchday (the guide's own list Back, which only moved to its tab row, no longer comes
  first; #1002), and focus rests on its button. The mini player takes the corner (no docking slot).

# Actions
| Key (basic D-pad) | State | Does |
|---|---|---|
| OK | stage or card | plays (a held or double OK within 1.5 s plays once) |
| OK | `N new` | applies the new games |
| OK | Full guide | opens today's screen (Upcoming, Results, Channels, Replays) |
| Back | Full guide | returns to Matchday, in one press |
| Back | Matchday | as Classic today |
| Up / Down / Left / Right | | Header, stage, shelves by position; Left from the first card reaches the side rail (hidden on this screen, #1204: Left from the leftmost item slides it in, Right or Back as before) |
No Hold OK action: nothing is hidden from a plain D-pad (#328); a source test fails on any long-press handler in the Matchday files.
One OK plays once (`MatchdayPlayGuard`); the header (Full guide, `N new`) is drawn in every state, so the top bar is a D-pad press away (#326, #327).

# Settings
Two switches act together (Settings, More): **Try Matchday (preview)** picks the look and always wins for it; **Live Now: classic list**
(debug builds only for now) picks which games count as live. On, every game an add-on lists live is kept (Probably live where
ESPN has no match); off, ESPN's check decides, and games it does not support are dropped or marked. Matchday's help line says so
where the classic row is listed (#1002). A release build has no classic row and always runs the classic list (a stored ESPN-first reads as classic), and
Matchday judges that same list: confirmed (red LIVE, clock, score, the LIVE count, the stage) only when ESPN has the game in play and it is matched
(`GameStatus.confirmedLive`, option A); every other listed-live game is Probably live. Matchday does not wait for the ESPN-first list to be the
default (#530 stays in Later; MD2, #1104).

# Rules
Spoiler and score rules are Classic's ([Scores modes](/sports-live/scores-modes.md)); a wrong score is worse than none. Scores come only
from the row's own chip, never a raw event. One score feed and the section's own engine are shared with Classic (contract in `SportsLiveMatchdayFace` KDoc).

# Hard invariants
- The preview is never the default: `MATCHDAY_PREVIEW` only offers the switch; the stored value is absent = off per profile.
- Only tier LIVE reads LIVE or shows a score. Matchday's only player is the main card preview in `MatchdayStagePreview.kt`, reached through the #1299 gate (`MatchdaySeamTest`).
- No card leaves a shelf under focus. The view model entry steps (`selectTab(LIVE_NOW)`, `selectFilter(null)`, `closeMoreLive()`) run only when the state differs.

# Decisions
* Full guide opens today's screen; the poster stays on the top live game; "Next up" waits until after first feedback but must be in before Matchday is the default (2026-12-08, #262, #333)
* Classic's "LIVE" for unconfirmed games and Matchday's "Probably live" must be aligned before Matchday becomes the default (2026-12-08, #262)
* Cold open: lay out afresh until the first key press (2026-12-08, #986)
* Matchday judges Classic's list with option A (confirmed = ESPN in play and matched) for good; "the ESPN-first list must be the default first" is dropped from the default gate. The gate becomes: classic list plus option A, the replay gate, a TV pass on the release list, the screen wording alignment (live.38) and the #1209 return fix (owner, 2026-12-10, #1104, #955)
* Catch Up (owner 2026-12-10, #263): Today + Yesterday shelves; Classic's five catch-up places stay until Matchday is the default (M11); Reveal result in Hold OK and the duration/OT tells of the player wait for the live.39 spoiler model (#710)
* Rows: Your Teams, one per league in Classic's order, More live, Starting soon; main card = followed confirmed game, else highest pre-game rating, else Classic's first (owner 2026-12-10 "Yes to all", #1292 #1293)
* Leagues with only one live game (counted after the main card and Your Teams took theirs) share one "More live" row (owner 2026-12-11, #1292)
* Main card preview plays live WITH sound by default while the main card has focus; stops on leaving it; poster for protected games and under Hide; setting With sound / Muted / Off on this TV (owner 2026-12-10 23:28, #714, #322)
- MD3 (owner 2026-12-10, #1219): Matchday's Live / Probably live reading is the one rule every other surface now follows (`gameLabelOf`)

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Settings](/sports-live/settings.md)
* [Scores modes](/sports-live/scores-modes.md)

# Known gaps
Nothing here has been seen on a TV yet (draft): focus map, sizes, the mini player against a focused card, open and Back timings (#715).
Names show as the addon wrote them (capitals for some, no crest): never rewritten or re-cased (owner, #1002 item 2). OK on an Ended card does not play (see Cards). A key pressed before ESPN answers leaves no stage that visit (#986). "Next up" is not built (#333). Main card preview (#714, #1364): the hint, the muted-under-TalkBack path and the card's label have not been seen on a TV (the label says "with sound" only while it plays with sound, so TalkBack, which plays muted, never reads it: decide whether it needs a muted label); the weak-box check has no 2 GB reference box (#714 TV pass); the video box has not been seen on a TV.
