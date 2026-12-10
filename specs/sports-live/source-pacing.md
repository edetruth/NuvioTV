---
type: feature-spec
title: Add-on request pacing (never make an add-on refuse us)
description: "How stream requests to add-ons are paced per host, served by priority, and how a refused, unsent or timed-out add-on is shown as unknown instead of 'no links'."
status: draft
verified: { by: claude/opus-5.5, at: "2026-12-03T00:00:00Z" }
verified_against: c790ddea6
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonHostPacer.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonTrafficInterceptor.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonSourceStates.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonRequestPriority.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/StreamRepositoryImpl.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/StreamSearchSessionCache.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/data/repository/StreamSearchTopUp.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapResolver.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveAddonBudget.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveHostLimiter.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/network/AddonBackgroundPacing.kt
  - resource: issue:#754
  - resource: issue:#109
  - resource: issue:#733
  - resource: issue:#774
---

# Purpose
Opening Sports & Live used to send about 30 stream requests to one add-on in about 11 seconds (each listing of a
game is its own search). The add-on refused most of them (HTTP 429) and the app dropped the refusals silently, so a
rate-limited add-on looked like an empty one. This is phases A1 and A2 of #754 (plan: tasks/plan-754.md in the notes).

# Pacing (every title, movies and series included)
- One pacer per host (scheme, host, port; memory only, never logged). Every add-on stream request and the meta
  fallback spend one token each.
- Starting values: a bucket of 4, refilling one token per 6 s. Only PLAY may spend the whole bucket; FOCUS leaves
  2 tokens; NEAR and BACKGROUND go only from a full bucket, one by one. At least 150 ms (PLAY) or 250 ms between
  starts to one host.
- The last token is always PLAY's (#782): nothing below PLAY takes it, so a start never waits a refill behind
  background work. When refusals have shrunk a host's bucket to 1, only PLAY and the essential checks (the focused
  game's ended re-probe, the kickoff probe; ended games must leave Live on time) are sent there; the rest is not
  sent (unknown, no verdict) until the bucket grows again. A cool-down still holds a start too: the add-on itself
  refused, so a start goes first when the cool-down is over, never during it.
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
  search finishes on time. A server error (502, 504, or 503 without Retry-After) is asked once more after a jittered
  1-2 s, then unknown.
- Retries are limited: per add-on per search at most 3 requests for PLAY and FOCUS, 2 for NEAR, 1 for BACKGROUND (the
  next real ask tops it up); per host, automatic retries stay within 10 % of the requests sent there over the last
  2 minutes (at least 1). OK/Watch joining a search is never held back by that budget.
- An unknown add-on never ends a game, never makes a game "No stream yet", and a lookup with nothing playable while
  an add-on is unknown says "A source is busy right now · Try again shortly" (no add-on named, #676) instead of "No streams found".

# Top-ups and fresh answers (sports ids, A2)
- A sports listing's search is never restarted for a top-up: it runs in rounds. A later round asks only some
  add-ons again; an add-on's newest answer replaces its group, new groups are added at the end, and an add-on that
  now answers "no links" loses its old links. An add-on with no sure answer keeps what it had. Every reader of the
  cached search (Ready marks, recovery, link counts, Sources) sees the same current list: withdrawn links are never
  served from the cache.
- Top-up: an add-on with no sure answer is asked again, alone, when the next caller of the search arrives (once its
  host's cool-down is over), or automatically when its cool-down ends while someone still follows the search (within
  the attempts and the retry budget above). The search then reads "not finished" again until that round is over.
  A deferred add-on is asked again as soon as a caller joins. A search with no link but an unknown add-on is kept for
  its top-up (one with no link and nothing unknown is dropped as before).
- Fresh since now: a forced refresh of a sports listing (expired link, failover, recovery, ended re-probe, kickoff
  probe) that started 10 s or more ago re-asks every add-on that already answered, inside the same search, without
  ending anyone else's collection. The forced caller sees only answers that came after it asked; so an ended
  re-probe sees links that are gone. Under 10 s it joins the running search.
- Who waits for a top-up: the Sources panel's other sources, the player's own Sources search and the Stream screen
  stay open for a top-up due within 20 s, then finish with the topped-up list; a longer wait finishes at the normal
  time and the next open tops it up. Every other caller (probes, ready checks, prefetch) finishes at the normal time.
- Movies and series: unchanged (a forced refresh restarts the search; no top-ups).
- A search is never cancelled by a narrower search: a cooling add-on is decided inside the one shared search of a
  listing. The cache holds 48 searches and never evicts a running one.

# Other add-on traffic and stream hosts (#109, #733, #774)
The pacer above is the one add-on budget; nothing else paces the same requests twice.
- Catalog loads: one add-on gets at most 4 catalog loads at once (per add-on, so other add-ons still load in
  parallel). A load's wait (15 s; 8 s on a refresh that keeps the add-on's last items, #1172; 6 s for a slow add-on) starts when its slot is taken, not while it queues.
- Background probes (focus probes, ended re-probes, a manual refresh clearing every ended verdict): 3 run, at most 6
  wait, a newer one drops the oldest. A dropped probe changes nothing (the next focus asks again); a dropped
  ended re-check asks nothing and counts nothing (its re-check count and probe time stay) and is tried again after
  the usual 3 minutes.
- Calendar schedule fetches (the per-series meta schedule): sent through the pacer as BACKGROUND work, one by one at
  the host's refill pace. One not sent (host cooling down, queue full) is a failed fetch that the calendar retries
  later, never "no schedule".
- Not paced, only observed (one per user action; a 429 still cools the host for everyone): meta pages, subtitles,
  manifests, events, upstream catalog browsing.
- Stream hosts (link checks, the start race, the live check) have their own limiter, separate from the add-on pacer,
  with two lanes. A start the user waits on (OK, a zap, a prefetch OK or a zap joined: PLAY) is sent at once, never
  behind background checks and never held by a cool-down; its 429 still cools the host for the rest. Everything else
  (link checks, ready checks, prefetches, the kickoff and waiting-screen live checks) is background: one request in
  flight per host (a start in flight counts), and a 429 cools that host for its Retry-After (at most 120 s, 30 s when
  none, on a monotonic clock), during which nothing background is sent and the check reads "no verdict" (never dead,
  never Offline) and is not retried in a loop. A check given up is cancelled at once and frees the host. The prober
  and the manifest fetcher share it. The playing link is never touched.
- In the pacer a start (PLAY) is spaced only from other starts (150 ms), never from a background send.
- Nothing below PLAY takes a host's last token, except the essential checks (#782). A host stuck at capacity 1 regrows to 2 after 10 min without a refusal (time only, nothing is sent, a start is never delayed; a refusal restarts the timer). The timed ended re-check is essential like the focus re-probe (#782 F1).

# Not yet (B, live.33)
Per-source rows in the Sources list ("busy, back in about N min"), "Try busy sources again", the kept busy chips, the
report block; the play card, zap, dual pane and mini player still read a busy source as nothing for now (S11).

# Debug
`adb shell setprop debug.nuvio.fake429_addon <n>` (debug builds) makes the n-th asked add-on answer 429 with a 30 s
Retry-After. Debug log lines under `NuvioTiming`: `pace send`, `pace notSent`, `pace retryBudget spent`, `addon429`,
`addonRetry`, `addonTimeout`.

# Decisions
- 2026-12-03 (#789): Search launches run through a per-add-on slot of 4 (own SportsLiveAddonBudget instance per search screen, not shared with Sports & Live catalog loads); a new query cancels the old jobs and frees their slots; results and order unchanged.
- 2026-12-03 (#786): the add-on HTTP client has its own dispatcher (64 calls, 16 per host; OkHttp's default is 5 per host, shared with all traffic), so a zap's PLAY request, sent at once by the pacer, never queues in the client behind in-flight neighbour or background calls to the same host. Cause is by elimination (the TV log shows the pacer sent it with wait=0, then 7.1 s to the response, and no other limiter on the path); not proven on the device.
- 2026-12-03 (#109 review BLOCK fix): a start never waits behind background work in any limiter: PLAY lane in the stream-host limiter (no turn, no cool-down), PLAY spaced only from PLAY in the pacer.
- 2026-12-03 (#109, builder, owner-approved plan rev 2 narrowed): no second per-add-on token bucket and no 2-lookups cap (the #754 pacer is the budget; a separate in-flight cap inverts priority); catalog fan-out is per add-on; stream hosts get their own limiter.
- 2026-12-02 (#754, owner): after a refusal, prefetch to that host pauses 5 minutes; the focused game's ended re-probe and the kickoff probe stay exempt once the host's own cool-down is over.
- 2026-12-02 (#754, owner Q3): movies and series are paced and retried too; their search timing and forced refresh stay as they were.
- 2026-12-03 (#754, owner): phase A2 (top-ups, fresh since now, retry budget) ships in live.32; phase B (on-screen states) moves to live.33.
