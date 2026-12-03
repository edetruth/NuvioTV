---
type: feature-spec
title: Is this link live (the link verdict)
description: "The one rule that the start probe, the kickoff check and the ended check share to say a stream link is live, dead or unknown, and what each answer changes."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-12-02T21:30:00Z" }
verified_against: 205cba545
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveLinkVerdict.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/SportsLiveLinkProber.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveLiveCheck.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveLinkCheck.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/SportsLiveManifestFetcher.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapResolver.kt
  - resource: issue:#586
---

# Purpose
Three places look at a game's stream link: the start probe (before OK / CH+- plays a link), the kickoff check ("Watch now?" and the in-player wait) and the ended check (the "Probably ended" strip, Home, the player panel). They used to disagree, so a link could be live in one place and dead in another. One rule now answers for all three.

# The rule
- Dead only for: 404 or 410, a DNS failure while the network is demonstrably up (the host does not exist, see below), an empty or segment-less playlist, a finished playlist (ENDLIST) for a live game, and, when read settled, segments that are older than 2 minutes.
- Unknown for everything else that is not a clean answer: 401, 403, 429, any 5xx, a timeout, a refused connection, a redirect that may not be followed, a body that is not a playlist. Unknown never ends a game, lowers a source's learned speed, quarantines a link, writes a "Didn't start" mark or removes "Ready".
- A DNS failure is dead only when the network is demonstrably up (#755): the device has a validated connection (Android's VALIDATED capability) and at least one other host answered within the last 5 minutes (any HTTP answer: the ESPN feed, another link, a manifest read). Offline, DNS down, or no other host seen lately: unknown, so a game past its estimated end is never shown "Probably ended" because the TV lost its connection. The same rule answers for all three callers; the evidence is host names and times only, in memory.
- A master playlist alone is never live: its first variant is read and judged.
- Freshness is judged against the server's own clock (the HTTP Date header plus Age) when it gave one, else the device clock, so a TV with the wrong time is not misled.

# Two speeds
- One read (the 3 second start race and the check-ahead): an undated playlist with segments is live; a dated one that is stale says nothing (unknown, never dead).
- Settled (the kickoff check and the ended check): an undated playlist is read twice, one target duration apart, and is live only if it moved on; a stale dated one is dead. The second read follows the same rules (a 404 there is dead, and so is a DNS failure while the network is up).

# Replays
A replay's playlist is finished by nature. For a replay (a replay item, or a finished event from an override-included catalog, by the Replays tab's own rule) a playlist with segments plays: it is neither ended nor stale. A 404/410, a DNS failure and an empty playlist are still dead. The kickoff and ended checks are for live games only.

# What each answer changes
- Start race and check-ahead: live wins the race and marks the game "Ready"; dead lowers the source's learned speed, quarantines the link for 2 minutes and leaves a "Didn't start" mark in the stream lists; unknown changes nothing.
- Kickoff check: live shows "Watch now?"; dead holds it; unknown fires it unchecked.
- Ended check: dead moves a game past its estimated end to "Probably ended" (never hidden); live clears it; unknown changes nothing. A check writes only if its link is still the newest for that game, and a cancelled check is run again.

# Not in this rule
A per-host 429 cool-down (next release), DRM (only the start probe treats a protected playlist as dead), and URL/header normalisation in the kickoff and ended checks.
