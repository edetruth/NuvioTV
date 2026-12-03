---
type: feature-spec
title: Add-on request pacing (never make an add-on refuse us)
description: "How stream requests to add-ons are paced per host, served by priority, and how a refused, unsent or timed-out add-on is shown as unknown instead of 'no links'."
status: draft
verified: { by: claude/opus-5.5, at: "2026-12-03T00:00:00Z" }
verified_against: b290113bc
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonHostPacer.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonTrafficInterceptor.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonSourceStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonRequestPriority.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/StreamRepositoryImpl.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/StreamSearchSessionCache.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapResolver.kt
  - resource: issue:#754
---

# Purpose
Opening Sports & Live used to send about 30 stream requests to one add-on in about 11 seconds (each listing of a
game is its own search). The add-on refused most of them (HTTP 429) and the app dropped the refusals silently, so a
rate-limited add-on looked like an empty one. This is phase A1 of #754 (plan: tasks/plan-754.md in the notes).

# Pacing (every title, movies and series included)
- One pacer per host (scheme, host, port; memory only, never logged). Every add-on stream request and the meta
  fallback spend one token each.
- Starting values: a bucket of 4, refilling one token per 6 s. Only PLAY may spend the whole bucket; FOCUS leaves
  2 tokens; NEAR and BACKGROUND go only from a full bucket, one by one. At least 150 ms (PLAY) or 250 ms between
  starts to one host.
- Priorities: PLAY (OK, Watch, a settled zap, a list the user opened, every movie or series search), FOCUS (a
  rested row, a hover preview), NEAR (zap neighbours, kickoff alerts, the ready check within 10 min of kickoff;
  served as FOCUS after 20 s), BACKGROUND (re-probes, ended re-checks, the periodic ready check; at most 6 queued
  per host, oldest dropped). A search goes at the highest priority of its current callers; OK on a game being
  prefetched raises the prefetch to PLAY; when every caller left, what is not sent yet is not sent.
- Learning per host: a refusal halves the refill rate once per refusal episode (floor 1 a minute) and lowers the
  bucket by one; 10 accepted requests in a row raise the rate by 25 % (ceiling 20 a minute), 20 raise the bucket by
  one (up to 5). Quiet time raises nothing.
- Cool-down: a 429 (or 503 with Retry-After) cools the host for the full Retry-After; without one, a jittered
  backoff (at least 1 s). An add-on's own rate-limit notice cools it for the minutes it names. During a cool-down
  nothing is sent to the host; a request that would wait more than 3 s is not sent (unknown).
- After any refusal, only PLAY and the essential checks (the focused game's ended re-probe, the kickoff probe) go to
  that host for 5 minutes (owner decision 2026-12-02).
- An answer from the HTTP cache gives its token back.

# Unknown is never empty
- Each add-on's state in a search is kept beside the result: queued, loading, OK, empty (final), or unknown:
  rate-limited, deferred (not sent), timed out (45 s from the send, not from the queue), failed, cancelled.
- A real answer is final: links, an empty answer, or a client error such as 404 (no streams for this id). A refusal,
  a server or network failure, a timeout, an unsent request and a meta fallback with no sure answer are unknown;
  an unknown meta fallback never teaches that the add-on has no inline streams.
- Only requests the pacer sent raise its rate; catalog and meta-page answers never do. A forced refresh of a sports
  listing joins a search of it that started under 10 s ago instead of cancelling it.
- A refusal with a wait of 3 s or less is asked once more inside the search; otherwise the add-on is unknown and the
  search finishes on time.
- An unknown add-on never ends a game, never makes a game "No stream yet", and a lookup with nothing playable while
  an add-on is unknown says "A source is busy right now · Try again shortly" (no add-on named, #676) instead of "No streams found".
- A sports search that ended with an unknown add-on is kept 1 minute instead of 15, so the next open asks again (movies and series keep 15).
- A search is never cancelled by a narrower search: a cooling add-on is decided inside the one shared search of a
  listing. The cache holds 48 searches and never evicts a running one.

# Not yet (A2, B)
Fresh-since-T for forced refreshes, top-ups of only the unknown add-ons, a retry budget and jittered retries beyond
3 s (A2); per-source rows in the Sources list, chips and the report block (B).

# Debug
`adb shell setprop debug.nuvio.fake429_addon <n>` (debug builds) makes the n-th asked add-on answer 429 with a 30 s
Retry-After. Debug log lines under `NuvioTiming`: `pace send`, `pace notSent`, `addon429`, `addonRetry`,
`addonTimeout`.

# Decisions
- 2026-12-02 (#754, owner): after a refusal, prefetch to that host pauses 5 minutes; the focused game's ended re-probe and the kickoff probe stay exempt once the host's own cool-down is over.
- 2026-12-02 (#754, owner Q3): movies and series are paced and retried too; their search timing and forced refresh stay as they were.
