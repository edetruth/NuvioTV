package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.core.sportslive.alerts.SwitchStep
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CoroutineScope

/** RED STUB (#481): replaced by the implementation. */
internal class SportsLiveAlertSwitch(
    private val scope: CoroutineScope,
    private val freshCard: suspend (SportsLiveItem) -> SportsLiveItem,
    private val readiness: SportsLiveGameReadiness,
    private val check: suspend (SportsLiveItem) -> SwitchCheck
) {
    data class Decision(val card: SportsLiveItem, val step: SwitchStep)

    fun begin(cardId: Long, item: SportsLiveItem, protects: Boolean) = Unit

    fun done(cardId: Long): Boolean = false

    suspend fun await(cardId: Long, item: SportsLiveItem, protects: Boolean): Decision = Decision(item, SwitchStep.SWITCH)

    fun cancel() = Unit
}

internal fun sportsLiveAlertSwitchTo(
    decision: SportsLiveAlertSwitch.Decision,
    both: Boolean,
    watchBoth: (SportsLiveItem) -> Boolean,
    watch: (SportsLiveItem) -> Unit,
    say: (SwitchStep, SportsLiveItem) -> Unit
) = Unit
