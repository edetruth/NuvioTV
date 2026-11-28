---
type: feature-spec
title: First-run setup
description: "The five-step setup shown the first time a profile opens Sports & Live: when it appears, each step, what each Next saves, how Skip and Back end it, and where it returns to."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:55:21Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveSetupScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveSetupViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/local/SportsLivePreferencesDataStore.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/navigation/SportsLiveNavGraph.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveTeamSearchScreen.kt
  - resource: issue:#572
---

# Purpose
Get a new profile to a Sports & Live that fits it in three quick choices (sports, teams, scores), every one skippable, and
never block it from reaching Live now.

# Where it appears
Once per profile, when Sports & Live opens and the profile has not been set up. Setup then opens over the section. It can
be run again from Settings > Sports & Live > Run setup again ([Settings](/sports-live/settings.md)).

# What it shows
A fixed footer on every step: **Skip setup** (text button, left; not on the last step), step dots, **Back**, and **Next**
(primary). Focus starts on the step's main control and Down out of the step reaches Next. The header reads "STEP n OF 5".
1. **Welcome** ("Set up Sports & Live": "Three quick choices. Skip any of them; everything stays in Settings."), three lines:
   live games, schedules and results from your addons; your teams first with a reminder at kickoff; scores your way. Button
   "Get started".
2. **Sports and leagues**: sports list on the left (check mark), the focused sport's leagues on the right; Right enters the
   leagues, Left returns to the sport. The picks are a draft; the last sport stays on; soccer has "All competitions".
3. **Your teams** ("Pick your teams"): team search with the sport filter on My sports (the sports just saved); OK follows
   in place. See the team search in [Settings](/sports-live/settings.md) (My teams > "+ Add a team").
4. **Scores and spoilers**: four cards, each drawing a sample game row as it would read, then the score delay pills:
   **Show**, **Only my teams** (= "Hide scores for my teams only"), **Hide until I reveal**, **Never show**; delay choices 0, 15,
   30, 60, 90 s. Sample teams are drawn, not addon data.
5. **Done** ("You're set"): chips for the sports, the scores choice and the delay, the line "Kickoff reminders are on for
   your teams", and where to run setup again. Button "Go to Live now" (no Skip here).

# Actions
| Key | State | Does |
|---|---|---|
| OK / Next | steps 1-5 | saves what the user changed on this step (below) and shows the next; on Done leaves for Live now |
| Back | step 2-5 | goes a step back, keeping its picks |
| Back | Welcome | the same as Skip |
| OK | Skip setup | leaves, saving nothing more; what earlier Nexts saved stays |
| Left / Right | sports step | between a sport and its leagues |
| Left / Right | scores step | between cards / delay pills (order not yet read from code) |

# Rules
- **When it shows** (`firstRunSetup`): a profile not yet marked done shows it only if it has no My sports change and follows
  no team; one that already changed My sports or follows a team is marked done silently. Either way the profile is marked
  done the first time, so it is offered once.
- **Each Next saves its step**: step 2 saves My sports; step 4 saves the Scores choice and the delay; step 3 follows teams in
  place as they are picked. Leaving halfway keeps what was saved; steps not reached keep today's defaults.
- **Next saves only what the user changed** (#572): each field is written only when it differs from the saved setting, so an
  untouched step writes nothing and stamps nothing for the account sync. Picking a card and going back to the saved one is no
  change. Why: on a new TV or after a reinstall setup can open before the account's settings arrive (`sports_live_setup_done`
  is not synced); saving untouched defaults then would be stamped as the newest change and the sync would copy them to every
  TV, turning an account's Hide into Show (a spoiler).
- Drafts start from what is saved, so a re-run from Settings shows the current choices, and **follow the saved settings while
  setup is open** where the user changed nothing: settings the sync brings mid-setup show in the steps. A field the user
  picked stays theirs and its Next saves it (a later change than the account's, so it wins).
- **Where it returns** (`sportsLiveSetupExitTarget`): opened by the section: Skip or Done returns to it (it opens on Live
  now). Run from Settings: Skip returns to Settings; Go to Live now opens the section.
- A double press on Next is ignored while a step saves. Next is also ignored until the saved settings were first read (a slow box), so the default drafts are never saved (#572).
- Works with the D-pad alone; nothing needs a hold or a special key.

# Related specs
* [Settings](/sports-live/settings.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Live Now](/sports-live/live-now.md)

# Decisions
* 2026-11-27 #626: the two college basketball leagues are named in full, "Men's college basketball" and "Women's college basketball" (ESPN's own naming), everywhere a league name shows (setup rows, sport summary, team search). One string table (`strings_sports_live.xml`, `myLeagueLabel`); long names ellipsize on one line instead of clipping. College football has no women's feed; there is no college hockey or other men's/women's league pair in My sports (women's soccer competitions already say Women's in their own names).
* 2026-11-27 #626 style rule (user-approved names): (1) pickers and settings use league names as the league writes them, descriptive names in sentence case ("Men's college basketball"), one name per sport everywhere (American Football, Soccer); (2) chips are upper case, at most 10 characters, a name fans use, never truncated, else country or sport word (#217); (3) say gender when a men's and women's version exist (WORLD CUP / WOMEN'S WC); (4) no sponsor names, current official name, one spelling per brand (LALIGA). Changed: sport word Football to American Football; chips EFL CHAMP, SCOT PREM, WOMEN'S WC, ACL ELITE, EFL CUP, J1 LEAGUE, LALIGA (also LALIGA 2 unchanged); picker National teams, LPGA Tour, LALIGA.

# Known gaps
* Not yet read from code: the left-right order of the Scores step's cards and pills, and the exact wording of the step 2 and 4 subtitles.
* On a new TV setup can still show before the first account pull (the claim reads only this TV's store); since #572 it no
  longer overwrites the account, but a profile set up elsewhere may see setup once more. Not gated on the pull.
