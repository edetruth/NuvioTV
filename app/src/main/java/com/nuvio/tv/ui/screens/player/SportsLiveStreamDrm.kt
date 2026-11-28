package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import com.nuvio.tv.core.sportslive.SportsLiveStreamLicence

/**
 * The DRM one stream plays with: one choice per stream, so the media source factories get a single
 * session manager provider and never two competing ones.
 *
 * - [ClearKey]: the stream carries its own keys (`behaviorHints.clearKeys`, upstream): answered
 *   locally by [ClearKeyDrmSessionManager]. Wins when a stream also names a licence server, since
 *   local keys need no network round trip.
 * - [Licence]: the addon named a licence server for the link (`drm` / `license`, fork #166/#464):
 *   Media3's DefaultDrmSessionManager, the item's DrmConfiguration naming the server.
 * - null: plain playback.
 */
internal sealed interface StreamDrm {
    data class ClearKey(val keys: String) : StreamDrm
    data class Licence(val licence: SportsLiveStreamLicence) : StreamDrm
}

internal fun streamDrmFor(clearKeys: String?, licence: SportsLiveStreamLicence?): StreamDrm? = when {
    !clearKeys.isNullOrBlank() -> StreamDrm.ClearKey(clearKeys)
    licence != null -> StreamDrm.Licence(licence)
    else -> null
}

/**
 * The provider for [drm]. [licenceDataSourceFactory] builds the licence request factory for a licence
 * url (the stream's request headers, fork #464 login-header rule); only called on the licence path.
 */
internal fun streamDrmSessionManagerProvider(
    drm: StreamDrm?,
    licenceDataSourceFactory: (licenseUrl: String) -> DataSource.Factory
): DrmSessionManagerProvider? = when (drm) {
    is StreamDrm.ClearKey -> {
        Log.i("PlayerMediaSource", "DRM: ClearKey with ${drm.keys.count { it == ',' } + 1} key(s)")
        val manager = ClearKeyDrmSessionManager(drm.keys)
        DrmSessionManagerProvider { manager }
    }
    is StreamDrm.Licence -> DefaultDrmSessionManagerProvider().apply {
        setDrmHttpDataSourceFactory(licenceDataSourceFactory(drm.licence.licenseUrl))
    }
    null -> null
}
