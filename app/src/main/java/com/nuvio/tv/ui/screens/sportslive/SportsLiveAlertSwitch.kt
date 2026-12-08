package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSwitchGate
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.core.sportslive.alerts.SwitchStep
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Make before break for an alert's Watch (#481), on every screen: OK on a card ([begin]) reads the card that will play
 * ([freshCard]: the newest load's copy, live) and decides by [SportsLiveAlertSwitchGate], checking the game ([check], capped
 * at [SportsLiveAlertSwitchGate.CHECK_CAP_MS]) when the gate asks for it, while the countdown runs. The switch then
 * [await]s that decision. One decision at a time: a newer OK or [cancel] (Back) cancels the older one. Main thread only.
 */
internal class SportsLiveAlertSwitch(
    private val scope: CoroutineScope,
    private val freshCard: suspend (SportsLiveItem) -> SportsLiveItem,
    private val readiness: SportsLiveGameReadiness,
    private val check: suspend (SportsLiveItem) -> SwitchCheck,
    /** Whether a switch may start the game in the background and show it at its first frame (#804), read at decision time. */
    private val backgroundStart: () -> Boolean = { false }
) {
    /** What the switch does: [step] with [card], the copy of the game that is read, checked and played. */
    data class Decision(val card: SportsLiveItem, val step: SwitchStep)

    private class Pending(val cardId: Long, val decision: Deferred<Decision>)

    private var pending: Pending? = null

    /** OK on card [cardId] about [item]: its decision starts now; [protects]: something plays that it would replace. */
    fun begin(cardId: Long, item: SportsLiveItem, protects: Boolean) {
        if (pending?.cardId == cardId) return
        pending?.decision?.cancel()
        pending = Pending(cardId, scope.async { decide(item, protects) })
    }

    /** True when card [cardId]'s decision is known (the switch need not wait). */
    fun done(cardId: Long): Boolean = pending?.takeIf { it.cardId == cardId }?.decision?.isCompleted == true

    /** The decision for card [cardId], begun at OK, or now when it was not. */
    suspend fun await(cardId: Long, item: SportsLiveItem, protects: Boolean): Decision {
        begin(cardId, item, protects)
        val mine = checkNotNull(pending)
        try {
            return mine.decision.await()
        } finally {
            if (pending === mine) pending = null
        }
    }

    /** Back: the decision under way stops; nothing switches. */
    fun cancel() {
        pending?.decision?.cancel()
        pending = null
    }

    private suspend fun decide(item: SportsLiveItem, protects: Boolean): Decision {
        // Nothing plays (Q4): nothing to protect, so no load, no limit and no check; Watch goes as before #481.
        if (!protects) return Decision(item, SwitchStep.SWITCH)
        var card = item
        // One cap for the whole decision, the fresh card's load included (#481 review); past it: busy, stay.
        val step = withTimeoutOrNull(SportsLiveAlertSwitchGate.CHECK_CAP_MS) {
            // Only a fresh card ever switches (#481 fix-check): the alert's own may not be live (a kickoff's), and over a
            // movie it would stop the movie for a stream list. Not loaded in time, or failed: can't confirm, stay.
            card = withTimeoutOrNull(SportsLiveAlertSwitchGate.FRESH_CARD_MS) { orNull { freshCard(item) } }
                ?: return@withTimeoutOrNull SwitchStep.STAY_BUSY
            val before = SportsLiveAlertSwitchGate.before(
                readiness.of(card),
                readiness.heldWithin(card, SportsLiveAlertSwitchGate.READY_FRESH_MS),
                protects,
                backgroundStart()
            )
            if (before != SwitchStep.CHECK) {
                before
            } else {
                // A check that broke proves nothing: stay, never switching blind.
                SportsLiveAlertSwitchGate.after(orNull { check(card) } ?: SwitchCheck.BUSY, backgroundStart())
            }
        } ?: SwitchStep.STAY_BUSY
        return Decision(card, step)
    }

    /**
     * [block], or null when it fails: the decision runs in the screen's scope, where nothing may fail it (a failed child
     * would cancel that scope). Cancellation passes.
     */
    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/**
 * The switch itself (#481), one place for Watch and Watch both on every screen: a game cleared to switch goes beside the
 * game playing ([watchBoth], Watch both) or plays here ([watch]); one that stays reaches no screen, and the viewer is told
 * why ([say]). A game cleared to switch at its first frame (#804) goes the same way: the screen it plays on starts it in
 * the background. Watch both replaces nothing (the game playing goes on beside it), so a game whose links cannot be checked
 * still opens beside it (#804 plan, T3).
 */
internal fun sportsLiveAlertSwitchTo(
    decision: SportsLiveAlertSwitch.Decision,
    both: Boolean,
    watchBoth: (SportsLiveItem) -> Boolean,
    watch: (SportsLiveItem, proven: Boolean) -> Unit,
    say: (SwitchStep, SportsLiveItem) -> Unit
) {
    val card = decision.card
    when (decision.step) {
        // #892: only a plain SWITCH is proven (the gate verified the link); a game cleared at its first frame is not, so a TV
        // with no second decoder still checks it before it replaces what plays.
        SwitchStep.SWITCH, SwitchStep.SWITCH_ON_FIRST_FRAME -> if (!(both && watchBoth(card))) watch(card, decision.step == SwitchStep.SWITCH)
        SwitchStep.STAY_UNVERIFIABLE -> if (!(both && watchBoth(card))) say(decision.step, card)
        SwitchStep.STAY_DEAD, SwitchStep.STAY_BUSY -> say(decision.step, card)
        SwitchStep.CHECK -> Unit
    }
}
