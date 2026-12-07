package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.sportslive.SportsLiveFace
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * The look of the Sports & Live section for the active profile (#321), read from app start (it is injected into
 * [SportsLiveActivityServices]) so the root destination never draws a blank first frame: while Matchday is unavailable the
 * first value is already [SportsLiveFace.CLASSIC]. null only while an available choice is still being read.
 */
@Singleton
class SportsLiveFaceStore @Inject constructor(prefs: SportsLivePreferencesDataStore) {
    val face: StateFlow<SportsLiveFace?> = prefs.sportsLiveFace.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        SharingStarted.Eagerly,
        SportsLiveFace.of(null, prefs.matchdayPreviewAvailable)
    )
}

/** Hands the section's root destination the [SportsLiveFaceStore] face. */
@HiltViewModel
class SportsLiveFaceViewModel @Inject constructor(store: SportsLiveFaceStore) : ViewModel() {
    val face: StateFlow<SportsLiveFace?> = store.face
}
