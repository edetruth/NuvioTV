package com.nuvio.tv.core.sportslive.scores

/**
 * #650/#651: whether a page shows a final the score delay still holds. A held final ([ResultsRepository.heldFinals]: Live
 * now's own hold, a game being watched included, and the gate's rule for finals the live scores never served; or a game
 * the lists still serve in play) hides on every page as on Live now, until it is due or a Reveal pressed on that very
 * page ([revealedHere], #646). Never the Reveal or Scores Show state the page was opened with: under Scores Show too a
 * watched game's final waits (owner ruling on #651, 2026-12-02); under Real-time scores nothing is held (owner 2026-12-03). The one rule of the Team page, the Player card and the
 * Game page (source guard: SportsLiveHeldFinalGuardTest).
 */
internal object HeldFinal {
    fun hides(held: Boolean, revealedHere: Boolean): Boolean = held && !revealedHere
}
