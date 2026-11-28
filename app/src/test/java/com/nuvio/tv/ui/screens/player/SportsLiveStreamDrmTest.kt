package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import com.nuvio.tv.core.sportslive.SportsLiveStreamLicence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLiveStreamDrmTest {

    private val keys = "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"
    private val licence = SportsLiveStreamLicence(
        SportsLiveStreamLicence.Scheme.WIDEVINE,
        "https://example.invalid/licence"
    )

    @Test
    fun `a stream with clear keys plays with ClearKey`() {
        assertEquals(StreamDrm.ClearKey(keys), streamDrmFor(keys, null))
    }

    @Test
    fun `a stream with a named licence server plays with the licence DRM`() {
        assertEquals(StreamDrm.Licence(licence), streamDrmFor(null, licence))
    }

    @Test
    fun `clear keys win over a licence server on the same stream`() {
        assertEquals(StreamDrm.ClearKey(keys), streamDrmFor(keys, licence))
    }

    @Test
    fun `a stream with neither, or blank keys, plays without DRM`() {
        assertNull(streamDrmFor(null, null))
        assertNull(streamDrmFor("  ", null))
        assertEquals(StreamDrm.Licence(licence), streamDrmFor("", licence))
    }

    @Test
    fun `the ClearKey path hands every media item the same ClearKey session manager`() {
        var licenceFactoryCalls = 0
        val provider = streamDrmSessionManagerProvider(StreamDrm.ClearKey(keys)) {
            licenceFactoryCalls++
            DataSource.Factory { throw AssertionError("no licence requests on the ClearKey path") }
        }!!
        val manager = provider.get(MediaItem.EMPTY)
        assertTrue(manager is ClearKeyDrmSessionManager)
        assertSame(manager, provider.get(MediaItem.EMPTY))
        assertEquals(0, licenceFactoryCalls)
    }

    @Test
    fun `the licence path uses Media3's provider with the licence url's request factory`() {
        val asked = mutableListOf<String>()
        val provider = streamDrmSessionManagerProvider(StreamDrm.Licence(licence)) { url ->
            asked += url
            DataSource.Factory { throw AssertionError("not opened in this test") }
        }
        assertTrue(provider is DefaultDrmSessionManagerProvider)
        assertEquals(listOf("https://example.invalid/licence"), asked)
    }

    @Test
    fun `no DRM gives no provider`() {
        assertNull(streamDrmSessionManagerProvider(null) { throw AssertionError("not called") })
    }
}
