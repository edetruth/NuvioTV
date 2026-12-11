package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewSetting
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sports & Live settings of THIS TV, shared by every profile and never synced (#714, ruling Q-D: Matchday's main card
 * preview is a hardware and shared-room choice). The profile stores ([SportsLivePreferencesDataStore]) are per profile.
 */
@Singleton
class SportsLiveDevicePreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
            androidx.datastore.preferences.core.emptyPreferences()
        }
    ) {
        context.preferencesDataStoreFile("sports_live_device_prefs")
    }

    private val mainCardPreviewKey = stringPreferencesKey("main_card_preview")

    /** Matchday's main card preview: With sound (default), Muted or Off. */
    val mainCardPreview: Flow<MainCardPreviewSetting> = store.data.map { MainCardPreviewSetting.fromStored(it[mainCardPreviewKey]) }

    suspend fun setMainCardPreview(setting: MainCardPreviewSetting) {
        store.edit { it[mainCardPreviewKey] = setting.name }
    }
}
