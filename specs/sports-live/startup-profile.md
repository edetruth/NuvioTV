---
type: feature-spec
title: Sports & Live baseline profile
description: "The fork-only ART baseline profile file that precompiles the Sports & Live code at install, so the first open of Live now, Matchday and the Game page does not run interpreted."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-12-10T02:00:00Z" }
owners: none
sources:
  - resource: repo:app/src/main/generated/baselineProfiles/sportslive-prof.txt
  - resource: repo:app/build.gradle.kts
  - resource: issue:#1171
---

# What it does today

- The file `app/src/main/generated/baselineProfiles/sportslive-prof.txt` holds wildcard rules (class plus `HSPL...->**(**)**`) for `core/sportslive`, `ui/screens/sportslive`, the `SportsLive*` classes in `data/local` and `data/repository`, and `ui/screens/settings/Sports*`.
- It sits next to upstream's generated `baseline-prof.txt` and `startup-prof.txt`, but is a separate file: regenerating the upstream profile (baselineprofile module) never touches it, and an upstream merge has nothing to conflict on.
- AGP merges every file in that folder into the release profile, and the in-app updater's `.dm` file carries it, so install and update both precompile the Sports code.
- Idea and rule shape are from Nuvio One (livetv-prof.txt, GPL-3.0).

# Notes

- Debug builds have no ART profile (AGP skips debuggable variants).
- A full-AOT compile on a TV (`cmd package compile -m speed -f`) is an upper bound only; the profile gives `speed-profile` coverage.
