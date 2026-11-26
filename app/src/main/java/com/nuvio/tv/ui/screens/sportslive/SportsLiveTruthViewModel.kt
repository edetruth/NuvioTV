package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * live.29 step 7 (#524): the truth hub for a screen drawn in Compose (Home's Live now row, the dual picker). [truth] is
 * the active profile's snapshot while that profile runs the ESPN-first list, null under the classic list (the
 * default): the screen then keeps its classic rules, unchanged. Each surface demands the rows it renders through
 * [seam] (by [DemandScope]); the demand is cleared when this view model goes (#532 wiring note: an empty list).
 */
@HiltViewModel
class SportsLiveTruthViewModel @Inject constructor(private val hub: SportsLiveTruthHub) : ViewModel() {

    /** The snapshot the ESPN-first list draws; null under the classic list (or before the profile's choice is read). */
    val truth: StateFlow<TruthSnapshot?> =
        // Review #524 M3: starts from the hub's current answer, so a screen's first frame already knows its list.
        hub.liveNowTruth.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), hub.liveNowTruthNow.value)

    /** [snapshot] read at [nowMs] with the hub's config ([TruthSnapshot.at]): every read goes through it. */
    fun at(snapshot: TruthSnapshot, nowMs: Long): TruthSnapshot = hub.at(snapshot, nowMs)

    private val seams = HashMap<DemandScope, SportsLiveTruthHub.Seam>()

    /** [scope]'s seam to the hub (one per scope for this view model's life). */
    fun seam(scope: DemandScope): SportsLiveTruthHub.Seam = synchronized(seams) {
        seams.getOrPut(scope) { SportsLiveTruthHub.Seam(hub, scope) }
    }

    override fun onCleared() {
        // The screen is gone: its scopes demand nothing any more (each seam keeps the profile it demanded for).
        synchronized(seams) { seams.values.toList() }.forEach { it(emptyList()) }
    }
}
