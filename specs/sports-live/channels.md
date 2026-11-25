---
type: feature-spec
title: Channels (Sports & Live tab)
description: The Channels tab: favorites, recent plays, Popular now, and the browse view with Find a channel and the region filter.
status: stable
verified: { by: claude/sonnet-5.5, at: "2026-11-25T17:15:00Z" }
verified_against: 00cb0dc22e862fb540ff4ed08d018b69d557b5b6
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveChannelList.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveChannelFavorites.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveChannelGrouper.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveChannelBrowse.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveChannelSections.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveScreen.kt
---

# Purpose
Reach a live TV channel in a few presses: the ones the user already uses first, then the popular ones, then everything.

# Where it appears
Sports & Live section, third tab. Live now also lists channels in its CHANNELS group.

# What it shows
- **Sections, in order**: **Favorites** (gold star; with none, a muted line says how to add one), **Recent** (3 shown, 10 kept),
  **Popular now** (12 rows), then entry rows: "See all popular - N >", "Sports - N >", "All channels - N >".
- Favorites and Recent keep the order taken when the tab opened, a section came back or a refresh was asked, so a row
  never moves under focus; the star shows live.
- **One row per channel across addons** (`merge`): copies with one country-and-name key become alternates, so Choose stream
  lists every link.
- **Popular now** (`popular`): channels of a listed brand in the selected countries, one row per brand family and feed, at
  most 3 feeds per family on the tab, links that all failed this session left out. Order: channels played 2+ times in the
  last 30 days on this TV first (most played first), then curated tier, rank and feed.
- **No favorite, recent or popular channel**: the tab lists every channel A to Z instead (the fallback).
- **Browse view** (OK on an entry row): the list for Popular, Sports or All, A to Z with letter sections, a **Find a
  channel** field and a country panel. Back leaves browse for the tab.
- **Region filter** in the header (default "All regions"): narrows the countries; a channel with no country shows under
  "No country listed", and in Popular only for an international brand.
- **Empty**: "No channels listed" / "Your sources list no live channels right now", action "See Live now".
- A channel whose links all failed this session carries "Didn't work" marks (`SportsLiveLinkMarks`).

# Actions
| Key | State | Does |
|---|---|---|
| Up / Down | list | row by row |
| OK | channel row | plays the channel (best link; falls over to alternates) |
| OK | entry row | opens that browse view |
| Hold OK | channel row | the card menu: Add to favorites (or remove), Choose stream, Watch with another game, Details, Report last (unverified: full set) |
| Back | browse view | back to the Channels tab |
| Back | tab content | focus to the tab bar |

# Rules
- Channels show no scores; spoiler rules do not apply.
- Plays on this TV feed Popular now (up to 30 plays kept per channel, 100 channels); favorites and recent sync with the
  account per profile, plays do not (this TV only).
- A pick is found again by addon and id, else by name key in the same addon; never in another addon (a different stream).
  A pick found nowhere is hidden and kept.
- Channels reload on a manual refresh only (no timer).
- The Resume chip appears here after Back from a paused channel, as on Live now.
- Every action works with the D-pad.

# Related specs
* [Live Now](/sports-live/live-now.md)
* [Dual screen](/sports-live/dual-screen.md)

# Known gaps
* Unverified: how a favorite is removed from its row (a menu entry is assumed), the country panel's key handling, and the
  voice input flow on devices without a microphone.
