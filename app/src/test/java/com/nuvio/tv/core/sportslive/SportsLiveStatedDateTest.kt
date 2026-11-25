package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** live.29 step 3: a title carrying a date/time that isn't now never counts as live (nightly 2026-11-25, section G). */
class SportsLiveStatedDateTest {

    private val now = Instant.parse("2026-11-25T09:13:00Z").toEpochMilli()

    @Test
    fun `a stated day months away is not now`() {
        assertTrue(SportsLiveStatedDate.notNow("Liverpool - Newcastle United (2026-01-31 19:00:00)", now))
        assertTrue(SportsLiveStatedDate.notNow("Carlos Alcaraz - Novak Djokovic (2026-02-01 07:30:00)", now))
        assertTrue(SportsLiveStatedDate.notNow("Arsenal vs Chelsea 2026-11-23", now))
    }

    @Test
    fun `a stated day or clock that may be now in some zone is now`() {
        // Today, tomorrow and yesterday by date alone.
        assertFalse(SportsLiveStatedDate.notNow("Arsenal vs Chelsea 2026-11-25", now))
        assertFalse(SportsLiveStatedDate.notNow("Arsenal vs Chelsea 2026-11-24", now))
        // A clock 10 h ahead read as UTC could be a UTC+10 listing of a game on now; one 20 h ahead cannot.
        assertFalse(SportsLiveStatedDate.notNow("Sydney vs Perth (2026-11-25 19:00:00)", now))
        assertTrue(SportsLiveStatedDate.notNow("Sydney vs Perth (2026-11-26 05:30:00)", now))
        // A clock 17 h behind: within 12 h of zone and 6 h of play.
        assertFalse(SportsLiveStatedDate.notNow("Late game (2026-11-24 16:30:00)", now))
        assertTrue(SportsLiveStatedDate.notNow("Late game (2026-11-24 14:00:00)", now))
    }

    @Test
    fun `no date, or no real one, says nothing`() {
        assertFalse(SportsLiveStatedDate.notNow("Liverpool vs Newcastle United", now))
        assertFalse(SportsLiveStatedDate.notNow("Movies 1 2025", now))
        assertFalse(SportsLiveStatedDate.notNow("Match 2026-13-45", now))
        assertFalse(SportsLiveStatedDate.notNow("Code 12026-01-31", now))
    }

    @Test
    fun `a live catalog's row stating another day is not live`() {
        val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "live", name = "Live Events (tv)")
        val addon = Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null,
            baseUrl = "https://example.invalid", catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        )
        val claimed = ClaimedCatalog(addon, catalog, "a_tv_live", SportsLiveKind.EVENTS, false)
        fun item(name: String) = SportsLiveItemBucketer.describe(
            MetaPreview(
                id = name, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
                releaseInfo = null, imdbRating = null, genres = emptyList()
            ),
            claimed,
            now
        )
        // An untimed row of a live catalog is live (classic) unless its title states another day.
        assertTrue(item("Liverpool - Newcastle United").isLive)
        assertFalse(item("Liverpool - Newcastle United (2026-01-31 19:00:00)").isLive)
        assertFalse(item("Carlos Alcaraz - Novak Djokovic (2026-02-01 07:30:00)").isLive)
    }
    // --- Review #527 F6-F8 ---

    private val liveCatalog: ClaimedCatalog by lazy {
        val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "live", name = "Live Events (tv)")
        val addon = Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null,
            baseUrl = "https://example.invalid", catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        )
        ClaimedCatalog(addon, catalog, "a_tv_live", SportsLiveKind.EVENTS, false)
    }

    private fun meta(name: String, released: String? = null) = MetaPreview(
        id = name, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
        posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
        releaseInfo = null, imdbRating = null, genres = emptyList(), released = released
    )

    @Test
    fun `the catalog-name fallback never makes a stated-date row live (F6)`() {
        // No row carries a signal of its own: the "Live" catalog name decides, except for the dated row.
        val items = SportsLiveItemBucketer.describeCatalog(
            listOf(meta("Liverpool - Newcastle United (2026-01-31 19:00:00)"), meta("Arsenal - Chelsea")), liveCatalog, now
        )
        assertFalse(items[0].isLive)
        assertTrue(items[1].isLive)
    }

    @Test
    fun `a past stated-date row is no upcoming game (F7)`() {
        val old = SportsLiveItemBucketer.describe(meta("Liverpool - Newcastle United (2026-01-31 19:00:00)"), liveCatalog, now)
        val later = SportsLiveItemBucketer.describe(meta("Arsenal - Chelsea (2026-12-05 19:00:00)"), liveCatalog, now)
        val upcoming = SportsLiveItemBucketer.bucketTab(listOf(old, later), SportsLiveTab.UPCOMING, now)
        assertEquals(listOf(later.streamKey), upcoming.map { it.streamKey })
        assertTrue(SportsLiveItemBucketer.bucketTab(listOf(old), SportsLiveTab.LIVE_NOW, now).isEmpty())
    }

    @Test
    fun `a timed game stating its date still goes live at its start (F8)`() {
        // Loaded a day ahead: the stated day is not now, so not live, but its clock is kept.
        val title = "Arsenal vs Chelsea (2026-11-26 19:00:00)"
        val item = SportsLiveItemBucketer.describe(meta(title, released = "2026-11-26T19:00:00Z"), liveCatalog, now)
        assertFalse(item.isLive)
        assertTrue(item.liveByClock)
        val kickOff = Instant.parse("2026-11-26T19:05:00Z").toEpochMilli()
        assertTrue(SportsLiveItemBucketer.reclock(item, kickOff).isLive)
        // A row stating a long-past day never goes live by its clock.
        val stale = item.copy(meta = item.meta.copy(name = "Arsenal vs Chelsea (2026-01-31 19:00:00)"))
        assertFalse(SportsLiveItemBucketer.reclock(stale, kickOff).isLive)
    }
}
