package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.scores.ScoreMatcher

/**
 * #1174 replay gate: [CrossSportReplayRun]'s per-card before/after with the score step's stated-sport veto
 * ([ScoreMatcher.statedSportVetoOn]) off vs on, cross-sport inference on in both. A `C` line is a card whose attached ESPN
 * event differs: the veto only removes, so every one is a removed pick to check (wrong before = good; right = lost).
 */
class StatedSportVetoReplayRun : CrossSportReplayRun() {
    override fun toggle(on: Boolean) {
        ScoreMatcher.statedSportVetoOn = on
    }
}
