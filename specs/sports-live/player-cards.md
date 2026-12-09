---
type: feature-spec
title: Player cards (starting, waiting, recovery, end of game)
description: "The cards over a Sports & Live stream in the full player: starting, waiting, reconnecting and recovery, the end-of-game card with countdown and Still watching, Next live game, and Settings When a game ends."
status: draft
verified: { by: claude/sonnet-5.5, at: "2026-11-25T16:53:23Z" }
verified_against: de13b7aa435e67adfa38b62ffd30d17b3161c9b0
owners: none
sources:
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveGameEnd.kt
  - resource: issue:#524
  - resource: issue:#721
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveAutoStart.kt
  - resource: issue:#581
  - resource: issue:#286
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveStartingCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveWaitingCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLivePlayerErrorCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveEndCard.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/SportsLiveZapViewModel.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/sportslive/dual/SportsLiveNextGame.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/SportsLiveZapOverlay.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/SportsLivePlayerCards.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/SportsLivePlayerLayers.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerScreen.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveGameEnd.kt
  - resource: repo:app/src/main/java/com/nuvio/tv/core/sportslive/SportsLiveStillWatching.kt
---

# Purpose
A game stream is never an error page: while it starts, waits for kickoff, recovers, fails or ends, one calm card says what is
happening and offers the next step. All work with the basic D-pad.

# Where it appears
The full player of a game or channel started from Sports & Live. Cards sit bottom left (`SportsLiveTokens.Player.CornerStart/CornerBottom`),
except the end card, centered. Only one card owns the screen (`SportsLivePlayerLayers`, highest first): kickoff prompt, recovery,
end card, waiting, starting, pause screen; the others wait and return. Dual screen panes use smaller forms of the starting and end cards.

# What it shows
- **Starting:** spinner, "Starting <game>", then "Link N of M - 0:07" (time after 3 s; never a source name, #676). Buttons **Try next link** (primary,
  hidden when M is 1) and **Sources**. There is no "Playing from <source>" toast any more, and no screen names a source in a toast or card (#286, #676,
  principle 9); only lists the viewer opens to pick a stream do.
- **Waiting** (`SportsLiveKickoffWait`): "Waiting for the stream to start..." with game, "Starts <time>", "Checking every 30 s". Buttons **Sources**
  and, with a zap session, **Next live game**. Only within 30 min of a timed start or while ESPN shows it not started; never once in play or
  over. It goes by itself when a link plays.
- **Reconnecting:** a small top-left chip over the last frame; the player is not stopped meanwhile.
- **Recovery** (stream could not be played): amber "Couldn't play this stream", a plain message, last frame dimmed. Buttons **Try next
  link** (when M is not 1) or **Retry**, **Choose stream**, and **Next live game** with a zap session.
- **No other live game:** "No other live game is playing right now" with **Try again** and **Back to Live Now**.
- **End of game:** title "Final - <side> n-n <side>" under Scores Show with ESPN's final, else "Game over"; then UP NEXT <game>, or
  "Nothing else live" (with "Next: <game> <time>" when one is upcoming). Over the dimmed last frame when the stream stopped.

# Actions
| Key | State | Does |
|---|---|---|
| OK | starting / waiting / recovery card | the focused button (first button focused); Left/Right move between buttons |
| OK | **Next live game** | the next game never tried this session, a ready one first; none left shows the No other live game card |
| OK | end card **Watch next** (focused first) | zaps to Up next |
| OK | end card **Box score** | opens the Game page on Box Score (only with a strict ESPN match, Scores not Off) |
| OK | end card **Remind me** / **Back to Live Now** | nothing live: reminder toggle for the upcoming game / leaves the player |
| OK | end card **Stay** | closes the card; the postgame plays on |
| any key | end card countdown | stops it; the card waits for OK |
| Back | end card with countdown / without | stops the countdown first / closes the card (Stay) |
| Right (short) | end card, controls hidden | Watch next |
| Back | recovery or other card | leaves the player (the player's Back) |

# Rules
- **"When a game ends"** (Settings, `SportsLiveGameEndAction`): **Move** (default) counts down 10 s "Switching in n s - any key to stop", only into
  one of my games (followed, reminded, not saved for later) marked ready; **Ask** never counts down; **Stay** over a stream still playing shows
  only the toast "Staying for the postgame" for 10 s, no buttons. Any other next game waits for OK.
- **Still watching?** An automatic move stops after 3 in a row, or 3 h with no key press (`SportsLiveStillWatching`); the card then reads
  "Are you still watching? OK to switch" instead of counting.
- **Up next order** (`SportsLiveNextGame.pick`): my ready game, followed team, big game in the same league or sport (Scores Show only, never a
  spoiler-protected one), top big game, then the lineup forward. Never a game over, with no working stream, tried and failed, saved for later, or a channel.
- **Next live game** marks the game playing as tried; after exhaustion Try again clears the tried list. Tried games are in memory only.
- A game stream that stops within 20 min of its expected end or later, with no ESPN in-play match, is the game ending: no recovery ladder, the end card shows.
- **ESPN-first list** (live.29 step 7b, G4a, #524; classic as above): only ESPN's final ends a game (`SportsLiveGameEnd.failureIsEnd`
  with `espnFirst`); a Probably ended estimate or a dead link never stops recovery, and a game the truth pass serves in
  play (a final held by the score delay too) is never over. Near the expected end a failure is the end only once the
  player's own ladder is used up (its CHOICES step: full player and dual panes), so a dead primary with a playing
  alternate that stalls runs the ladder first. "Used up" is the ladder's CHOICES step or the failover finding no link
  left, in the full player, the dual panes and the mini player alike ([Mini player](/sports-live/mini-player.md)).

| Stream fails | Truth / ESPN | Classic | ESPN-first |
|---|---|---|---|
| any time | ESPN final (score out) | end card | end card |
| any time | served in play (or a held final) | ladder | ladder |
| past the estimate | Probably ended, no ESPN final | end card | ladder; end card once the ladder is used up (or no link left) near the end |
| near the expected end | no ESPN game | end card at once | ladder; end card once used up (or no link left) |
| mid-game | no ESPN game | ladder | ladder (choices when used up) |
  An ESPN final claims the card once per game; the card is dropped if not shown within 60 s while the stream plays.
- **Up next under the ESPN-first list** (live.29 #581; classic as above): Up next, Next live game (the end card and the
  recovery panel), the panel's dual pick and Second game pass over only what the truth pass calls over
  (`SportsLiveTruthOver`): an ESPN final, Probably ended (its sport's length or cap, a dead link or no link, as the pass
  judges them) and postponed or cancelled; also an Other stream (no game, or no sport and no start: #605), as the panel
  and Home leave it out, and the section's "Watch with another game" from More live passes over it too. The probe's no-stream verdict, dead link checks and Live now's classic
  estimates are not read again; a game with no working stream is still skipped as a stream (tried and failed, "No stream
  yet"), never as a game over. A game the pass does not judge yet is not over (Checking).
  The pass keeps a served final (or postponement) while a player covers every screen and nobody polls (#793), so Up
  next never offers a game Live now lists under Just ended.

| Game in the lineup | Truth status | Classic | ESPN-first |
|---|---|---|---|
| ESPN final (in its grace too) | Confirmed.Final | skipped | skipped |
| final the score delay still holds | Confirmed.Live | offered | offered |
| delay that may resume (in play or before) | Confirmed.Off, may resume | skipped (ESPN off) | offered |
| postponed or cancelled | Confirmed.Off | skipped | skipped |
| past its length or cap, no ESPN game | Probably ended | skipped (estimate) | skipped |
| dead link or no link, no ESPN game | Probably ended | skipped | skipped |
| probe or link check found nothing, ESPN serves it in play | Confirmed.Live | skipped | offered (no-stream rules still apply) |
| probably live, Checking, not judged yet | Probably live / Checking | classic rules | offered |

- **One end time per game** (live.29 #581, review #524a L3): the truth pass keeps when it first saw each game over
  (`TruthGame.endedAtMs`: an ESPN final's first sighting or remembered time, a remembered final's release, a Probably
  ended's own time or first sighting). Live now, Home, the panel and the dual picker linger a final 30 min and an estimate
  6 h from that one time, so a game leaves every list together; the picker no longer re-dates a final on each build.
- Dual screen pane end cards offer only Watch next; Back closes the card.
- **End card behind live** (#1079 #1085, `SportsLiveEndCard.drawnIn/drawnBehind`, one rule for the full player and the
  dual panes): a card built while the viewer was behind live (paused or > 10 s back) has no score and no Box score for
  good, also once the pause clears; a card built at live is drawn as the viewer is now: no score and no Box score while
  behind live, back once at live (a pending one waits, `endCardHeld`). Raises are serialized; "built behind" = behind as
  the end arrives, when its raise gets its turn, or as the card is made (any read). A stopped card is never
  replaced by a final arriving later, and once closed (Stay, Back) no final raises a card of its own (#1125); it wins
  from the moment it is asked for, so a final still being built ahead of it never shows (#1131). A dual pane reads
  behind live before its next-link look-up too (#1132), and at every step of a recovery that takes several (reload, next
  link, choices): behind at any step until the pane shows a frame again counts as built behind (#1137).
- **No automatic nuvio:// page** (#721, `SportsLiveAutoStart.mayAutoStart`): no automatic pick for Sports & Live content
  (zap, readiness, race, failover, the Stream screen's autoplay and fallback, next episode, an expired link's
  refresh that finds no fresh copy) ever opens a nuvio:// page link; the origin is the Sports & Live mark set at every
  entry (`markSportsPlayback`). Such a link still opens when picked by hand; movies and series keep upstream autoplay.
  Backstop at the sinks (`sportsLiveRefusesAutoExternal`): where the player and the Stream screen open an external
  link, one not picked by the viewer is refused for Sports & Live whatever path chose it - the player goes to the
  Sports & Live recovery (episode autoplay: the episode's stream list), the Stream screen ends its autoplay and keeps
  the list. An expired link's refresh never picks an external entry.

# Related specs
* [Player panel](/sports-live/player-panel.md)
* [Mini player](/sports-live/mini-player.md)
* [Dual screen](/sports-live/dual-screen.md)
* [Game page](/sports-live/game-page.md)
* [Scores modes](/sports-live/scores-modes.md)
* [Alerts](/sports-live/alerts.md)
* [Settings](/sports-live/settings.md)

# Known gaps
* Code vs string: `sports_live_setting_game_end_help` and the `SportsLiveGameEndAction` KDoc say Move "else it asks"; the code
  (`SportsLiveEndCountdown.move`) waits for OK without any ask prompt. The code wins.
* The setting "Stay" and the end card's **Stay** button share a name but differ: the setting shows a toast over a live stream, the button closes the card.
* Unverified on a TV: card placement against scorebug, focus order on the real remote, and the dual pane's selection keys.
