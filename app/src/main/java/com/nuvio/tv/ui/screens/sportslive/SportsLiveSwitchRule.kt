package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSwitchGate
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.core.sportslive.alerts.SwitchStep
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException

/**
 * #892 / #894 (principle 13): the ONE place that turns "something plays" into stay or go for a switch that has no
 * background start (the fallback B, and the fallback after a TV with no second decoder). Watch, a pick and a zap all end
 * here, so no entry can skip the check by its own shortcut. [proven]: the link plays now (Dual Screen's pane) or the alert
 * gate just verified it ([SwitchStep.SWITCH]); only then is nothing checked. A check that breaks proves nothing: stay.
 */
internal suspend fun sportsLiveStepBeforeSwitch(proven: Boolean, check: suspend () -> SwitchCheck): SwitchStep {
    if (proven) return SwitchStep.SWITCH
    val found = try {
        check()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SwitchCheck.BUSY
    }
    return SportsLiveAlertSwitchGate.after(found)
}

/**
 * What a zap (CH+/CH-, a panel pick) does with [stream], found for [item], while something plays (#804, #894): nothing to
 * protect, or a second press soon after "Couldn't check" ([forced]): goes. A background start ([mode] BACKGROUND) is its own
 * proof; where none may run, or the TV had no second decoder for it (#840), the game is checked first
 * ([sportsLiveStepBeforeSwitch]) and goes only when the check says ready.
 */
internal suspend fun sportsLiveZapStartFirst(
    mode: SportsLiveSwitchMode,
    forced: () -> Boolean,
    stream: Stream,
    startInBackground: suspend () -> SportsLiveStartFirst,
    check: suspend () -> SwitchCheck
): SportsLiveStartFirst {
    if (mode == SportsLiveSwitchMode.NONE || forced()) return SportsLiveStartFirst.Go(stream)
    val outcome = if (mode == SportsLiveSwitchMode.BACKGROUND) startInBackground() else SportsLiveStartFirst.NoDecoder
    if (outcome != SportsLiveStartFirst.NoDecoder) return outcome
    return when (sportsLiveStepBeforeSwitch(proven = false, check)) {
        SwitchStep.SWITCH, SwitchStep.SWITCH_ON_FIRST_FRAME -> SportsLiveStartFirst.Go(stream)
        SwitchStep.STAY_UNVERIFIABLE -> SportsLiveStartFirst.Unverifiable
        SwitchStep.STAY_DEAD, SwitchStep.STAY_BUSY, SwitchStep.CHECK -> SportsLiveStartFirst.Failed
    }
}
