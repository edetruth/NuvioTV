package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #704: empty "no event streaming" slots a channels catalog lists are no channel; real channels and games stay. Synthetic names. */
class SportsLiveEmptySlotsTest {
    private val now = Instant.parse("2026-12-01T16:00:00Z").toEpochMilli()

    @Test
    fun `the empty slot wording is recognised, with decorations and numbers`() {
        for (name in listOf(
            "📺 - NO EVENT STREAMING - | 8K EXCLUSIVE | XX: ACME PPV 13",
            "No Event", "NO EVENTS SCHEDULED", "No game today", "no live event", "No match", "No stream available",
            "Nothing scheduled", "XX| ACME PPV 4 - NO EVENT"
        )) assertTrue(name, SportsLiveEmptySlots.isEmptySlotName(name))
    }

    @Test
    fun `real channels and games are not empty slots`() {
        for (name in listOf(
            "📺 [FR] MELODY", "24/7: SCIFI", "XX| ACME SPORTS 1 HD", "Nonstop Events TV", "Know Your Event",
            "XX| ACME PPV 004 [Celtics vs. 76ers]", "Eventos No Stop", "Casino Channel"
        )) assertFalse(name, SportsLiveEmptySlots.isEmptySlotName(name))
    }

    @Test
    fun `a channels catalog's empty slots leave the described list, channels stay`() {
        val names = listOf(
            "📺 - NO EVENT STREAMING - | 8K EXCLUSIVE | XX: ACME PPV 10",
            "📺 [FR] MELODY",
            "📺 - NO EVENT STREAMING - | XX: ACME PPV 11",
            "📺 24/7: SCIFI"
        )
        val items = SportsLiveItemBucketer.describeCatalog(names.mapIndexed { i, n -> meta("id$i", n) }, claimed(), now)
        assertEquals(listOf("📺 [FR] MELODY", "📺 24/7: SCIFI"), items.map { it.meta.name })
    }

    @Test
    fun `an events catalog's empty slot is dropped even with a live marker, a game naming no event stays`() {
        val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "live", name = "Live Now")
        val addon = Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null, baseUrl = "https://example.invalid",
            catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        )
        val events = ClaimedCatalog(addon, catalog, "a_tv_live", SportsLiveKind.EVENTS, false)
        val metas = listOf(
            meta("s1", "🔴 LIVE: NO EVENT STREAMING - PPV 3"),
            meta("s2", "No Event - LIVE NOW"),
            meta("g1", "Reds vs Blues (no stream yet)")
        )
        val items = SportsLiveItemBucketer.describeCatalog(metas, events, now)
        assertEquals(listOf("g1"), items.map { it.meta.id })
    }

    private fun meta(id: String, name: String) = MetaPreview(
        id = id, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
        posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
        releaseInfo = null, imdbRating = null, genres = emptyList()
    )

    private fun claimed(): ClaimedCatalog {
        val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "channels", name = "Channels")
        val addon = Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null, baseUrl = "https://example.invalid",
            catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        )
        return ClaimedCatalog(addon, catalog, "a_tv_channels", SportsLiveKind.CHANNELS, false)
    }
}
