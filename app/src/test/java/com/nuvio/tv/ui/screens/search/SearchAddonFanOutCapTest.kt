package com.nuvio.tv.ui.screens.search

import android.content.Context
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.SearchHistoryDataStore
import com.nuvio.tv.data.local.WatchedSeriesStateHolder
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.posteroptions.PosterOptionsController
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** #789: Search sends at most 4 requests at once to one add-on, and every search catalog still completes. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchAddonFanOutCapTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `eight search catalogs on one add-on run at most four at once and all complete`() = runTest {
        val catalogs = (1..8).map {
            CatalogDescriptor(type = ContentType.MOVIE, id = "c$it", name = "C$it", extra = listOf(CatalogExtra(name = "search")))
        }
        val addon = Addon(
            id = "addon", name = "Addon", version = "1", description = null, logo = null,
            baseUrl = "https://example.invalid", catalogs = catalogs, types = listOf(ContentType.MOVIE), resources = emptyList()
        )
        val gate = CompletableDeferred<Unit>()
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        val completed = AtomicInteger()
        val catalogRepository = object : CatalogRepository {
            override fun getCatalog(
                addonBaseUrl: String, addonId: String, addonName: String, catalogId: String, catalogName: String,
                type: String, skip: Int, skipStep: Int, extraArgs: Map<String, String>, supportsSkip: Boolean,
                posterScreen: com.nuvio.tv.core.poster.CustomPosterScreen
            ): Flow<NetworkResult<CatalogRow>> = flow {
                maxInFlight.accumulateAndGet(inFlight.incrementAndGet()) { a, b -> maxOf(a, b) }
                try {
                    gate.await()
                    emit(NetworkResult.Error("none"))
                } finally {
                    inFlight.decrementAndGet()
                    completed.incrementAndGet()
                }
            }
        }
        val viewModel = newViewModel(addon, catalogRepository)

        viewModel.onEvent(SearchEvent.QueryChanged("Deep"))
        viewModel.onEvent(SearchEvent.SubmitSearch)
        runCurrent()
        assertEquals(4, inFlight.get())

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(4, maxInFlight.get())
        assertEquals(8, completed.get())
        assertFalse(viewModel.uiState.value.isSearching)
    }

    private fun newViewModel(addon: Addon, catalogRepository: CatalogRepository): SearchViewModel {
        val layoutPreferences = mockk<LayoutPreferenceDataStore>()
        every { layoutPreferences.discoverLocation } returns flowOf(com.nuvio.tv.domain.model.DiscoverLocation.OFF)
        every { layoutPreferences.posterCardWidthDp } returns flowOf(126)
        every { layoutPreferences.posterLabelsEnabled } returns flowOf(true)
        every { layoutPreferences.catalogAddonNameEnabled } returns flowOf(true)
        every { layoutPreferences.posterCardHeightDp } returns flowOf(189)
        every { layoutPreferences.posterCardCornerRadiusDp } returns flowOf(12)
        every { layoutPreferences.catalogTypeSuffixEnabled } returns flowOf(true)
        every { layoutPreferences.hideUnreleasedContent } returns flowOf(false)
        val history = mockk<SearchHistoryDataStore>(relaxed = true)
        every { history.recentSearches } returns flowOf(emptyList())
        val watchProgress = mockk<WatchProgressRepository>()
        every { watchProgress.observeWatchedMovieIds() } returns flowOf(emptySet())
        val watchedSeries = mockk<WatchedSeriesStateHolder>()
        every { watchedSeries.fullyWatchedSeriesIds } returns MutableStateFlow(emptySet())
        val addonRepository = object : AddonRepository {
            override fun getInstalledAddons(): Flow<List<Addon>> = flowOf(listOf(addon))
            override suspend fun fetchAddon(baseUrl: String): NetworkResult<Addon> = error("unused")
            override suspend fun addAddon(url: String) = error("unused")
            override suspend fun removeAddon(url: String) = error("unused")
            override suspend fun setAddonOrder(urls: List<String>) = error("unused")
            override suspend fun setAddonEnabled(url: String, enabled: Boolean) = error("unused")
        }
        return SearchViewModel(
            addonRepository = addonRepository,
            catalogRepository = catalogRepository,
            metaRepository = mockk(relaxed = true),
            discoverSelectionDataStore = mockk(relaxed = true),
            layoutPreferenceDataStore = layoutPreferences,
            searchHistoryDataStore = history,
            watchProgressRepository = watchProgress,
            watchedSeriesStateHolder = watchedSeries,
            posterOptions = mockk<PosterOptionsController>(relaxed = true),
            serverCatalog = mockk { every { searchAddons } returns flowOf(emptyList()) },
            context = mockk<Context>(relaxed = true)
        )
    }
}
