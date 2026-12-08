package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveFace
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** #957: the app-wide face holder starts on a drawable value and follows the stored choice; the view model hands it on. */
class SportsLiveFaceStoreTest {
    private val profileStore = TestPreferencesStore()
    private val factory = mockk<ProfileDataStoreFactory> {
        every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns profileStore
    }
    private val profiles = mockk<ProfileManager> { every { activeProfileId } returns MutableStateFlow(1) }

    private fun prefs(available: Boolean) = SportsLivePreferencesDataStore(factory, profiles).also { it.matchdayPreviewAvailable = available }

    @Test
    fun `while unavailable the first value is already Classic`() = runBlocking {
        val store = SportsLiveFaceStore(prefs(available = false))
        assertEquals(SportsLiveFace.CLASSIC, store.face.value)
        assertEquals(SportsLiveFace.CLASSIC, withTimeout(5_000) { store.face.first { it != null } })
    }

    @Test
    fun `while available the first value is unknown, then the stored choice`() = runBlocking {
        val prefs = prefs(available = true)
        prefs.setMatchdayPreview(true)
        val store = SportsLiveFaceStore(prefs)
        assertEquals(null, store.face.value)
        assertEquals(SportsLiveFace.MATCHDAY, withTimeout(5_000) { store.face.first { it != null } })
    }

    @Test
    fun `the view model hands on the store's face`() {
        val store = SportsLiveFaceStore(prefs(available = false))
        assertSame(store.face, SportsLiveFaceViewModel(store).face)
    }
}
