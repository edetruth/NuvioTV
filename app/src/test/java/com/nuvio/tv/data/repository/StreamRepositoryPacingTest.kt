package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.network.AddonHostPacer
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.StreamDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.util.concurrent.atomic.AtomicInteger

/**
 * #754: the repository's add-on requests go through the per-host pacer, and an add-on that is refused, cooling down or
 * not sent is unknown, never "no links" (QA C1's cooling add-on is now decided inside the one shared search).
 */
class StreamRepositoryPacingTest {

    private val pacer = AddonHostPacer(random = { 0.0 })
    private val states = AddonSourceStates()

    @Test
    fun `a cooling host is not asked, reads as unknown, and every other add-on still answers`() = runTest {
        val api = answering { url -> success(url) }
        val repository = newRepository(api, listOf(addon("cooling", COOLING_URL), addon("other", OTHER_URL)))
        pacer.coolDown(COOLING_URL, minutes = 7)

        val results = repository.getStreamsFromAllAddons("sport", "game").toList()

        val groups = (results.last() as NetworkResult.Success).data
        assertEquals(listOf("other"), groups.map { it.addonName })
        coVerify(exactly = 0) { api.getStreams(match { it.startsWith(COOLING_URL) }) }
        assertEquals(AddonSourceStates.State.RATE_LIMITED, states.of("sport", "game")["cooling"])
        assertEquals(AddonSourceStates.State.OK, states.of("sport", "game")["other"])
        assertTrue(states.hasUnknown("sport", "game"))
    }

    @Test
    fun `a refusal with a short wait is asked once more inside the search`() = runTest {
        val calls = AtomicInteger(0)
        val api = answering { url -> if (calls.getAndIncrement() == 0) refused() else success(url) }
        val repository = newRepository(api, listOf(addon("other", OTHER_URL)))

        val results = repository.getStreamsFromAllAddons("sport", "game").toList()

        assertEquals(listOf("other"), (results.last() as NetworkResult.Success).data.map { it.addonName })
        assertEquals(2, calls.get())
        assertEquals(AddonSourceStates.State.OK, states.of("sport", "game")["other"])
    }

    @Test
    fun `a refusal with a long wait is unknown, never no streams`() = runTest {
        val api = answering { url ->
            // What the interceptor reads from the response: a Retry-After of 10 minutes.
            pacer.onResponse(url, 429, "600", fromCache = false, kind = "stream")
            refused()
        }
        val repository = newRepository(api, listOf(addon("busy", COOLING_URL)))

        val last = repository.getStreamsFromAllAddons("sport", "game").toList().last()

        assertTrue(last is NetworkResult.Error)
        assertNotEquals(NetworkResult.STREAMS_NOT_FOUND_CODE, (last as NetworkResult.Error).code)
        coVerify(exactly = 1) { api.getStreams(any()) }
        assertEquals(AddonSourceStates.State.RATE_LIMITED, states.of("sport", "game")["busy"])
    }

    @Test
    fun `an add-on that answered with nothing is final, not unknown`() = runTest {
        val api = answering { Response.success(StreamResponseDto(streams = emptyList())) }
        val repository = newRepository(api, listOf(addon("empty", OTHER_URL)))
        coEvery { api.getMeta(any()) } returns Response.error(404, "".toResponseBody())

        repository.getStreamsFromAllAddons("sport", "game").toList()

        assertEquals(AddonSourceStates.State.EMPTY, states.of("sport", "game")["empty"])
        assertTrue(!states.hasUnknown("sport", "game"))
    }

    @Test
    fun `every add-on request spends one token of its host`() = runTest {
        val api = answering { url -> success(url) }
        val repository = newRepository(api, listOf(addon("a", OTHER_URL), addon("b", COOLING_URL)))

        repository.getStreamsFromAllAddons("sport", "game").toList()

        assertEquals(listOf(1, 1), pacer.stats().map { it.sent }.sorted())
    }

    private fun answering(answer: (String) -> Response<StreamResponseDto>) = mockk<AddonApi>().also { api ->
        coEvery { api.getStreams(any()) } answers { answer(firstArg()) }
    }

    private fun success(url: String) =
        Response.success(StreamResponseDto(streams = listOf(StreamDto(name = "Live", url = url.replace("/stream/", "/media/")))))

    private fun refused(): Response<StreamResponseDto> = Response.error(429, "".toResponseBody())

    private fun newRepository(api: AddonApi, addons: List<Addon>): StreamRepositoryImpl {
        val addonRepository = mockk<AddonRepository>()
        every { addonRepository.getInstalledAddons() } returns flowOf(addons)
        val pluginManager = mockk<PluginManager>(relaxed = true)
        every { pluginManager.enabledScrapers } returns flowOf(emptyList())
        every { pluginManager.pluginsEnabled } returns flowOf(false)
        every { pluginManager.groupStreamsByRepository } returns flowOf(false)
        every { pluginManager.repositories } returns flowOf(emptyList())
        val profileManager = mockk<ProfileManager>(relaxed = true)
        every { profileManager.activeProfileId } returns MutableStateFlow(1)
        val debridSettingsDataStore = mockk<DebridSettingsDataStore>()
        every { debridSettingsDataStore.settings } returns flowOf(DebridSettings())
        val presentation = mockk<DebridStreamPresentation>()
        every { presentation.apply(any(), any<DebridSettings>(), any(), any()) } answers { firstArg<List<AddonStreams>>() }
        val availability = mockk<LocalDebridAvailabilityService>()
        coEvery { availability.markChecking(any()) } coAnswers { firstArg<List<AddonStreams>>() }
        coEvery { availability.annotateCachedAvailability(any()) } coAnswers { firstArg<List<AddonStreams>>() }
        return StreamRepositoryImpl(
            context = mockk<Context>(relaxed = true),
            api = api,
            addonRepository = addonRepository,
            pluginManager = pluginManager,
            profileManager = profileManager,
            debridSettingsDataStore = debridSettingsDataStore,
            tmdbService = mockk<TmdbService>(relaxed = true),
            debridStreamPresentation = presentation,
            localDebridAvailabilityService = availability,
            usenetSourceSettings = mockk<UsenetSourceSettings> {
                every { read(any()) } returns UsenetSourceConfiguration()
            },
            builtInUsenetService = mockk<BuiltInUsenetService>(relaxed = true),
            serverStreams = mockk {
                every { isNativeRequest(any()) } returns false
                every { revision } returns 0
                every { sources(any(), any(), any(), any(), any()) } returns emptyList()
            }
        ).also {
            it.pacer = pacer
            it.sourceStates = states
        }
    }

    private fun addon(name: String, baseUrl: String) = Addon(
        id = name,
        name = name,
        version = "1.0.0",
        description = null,
        logo = null,
        baseUrl = baseUrl,
        catalogs = emptyList(),
        types = emptyList(),
        resources = listOf(AddonResource(name = "stream", types = listOf("sport"), idPrefixes = null))
    )

    private companion object {
        const val COOLING_URL = "https://cooling.example.invalid"
        const val OTHER_URL = "https://other.example.invalid"
    }
}
