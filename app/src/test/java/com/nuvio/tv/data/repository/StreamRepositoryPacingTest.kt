package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.network.AddonHostPacer
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonRequestPriority
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.core.sportslive.SportsLiveAddonFetch
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.MetaResponseDto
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

    /** One way a request to an add-on can end (#754 B1, S1), and whether it is a sure answer. */
    private enum class Outcome(val final: Boolean) {
        STREAM_LINKS(true),
        STREAM_EMPTY_META_404(true),
        STREAM_EMPTY_META_NO_STREAMS(true),
        STREAM_EMPTY_META_429(false),
        STREAM_EMPTY_META_500(false),
        STREAM_EMPTY_META_NOT_SENT(false),
        STREAM_EMPTY_META_BROKEN(false),
        STREAM_404(true),
        STREAM_400(true),
        STREAM_429(false),
        STREAM_500(false),
        STREAM_BROKEN(false),
        HOST_COOLING(false)
    }

    @Test
    fun `every request outcome is either a sure answer or unknown, on the sports and the plain path`() = runTest {
        // #754 B1 as a class: only a real answer is final; unsent, refused, failed, broken is unknown on every path,
        // the meta fallback included, and an unknown add-on is never learned as having no inline streams.
        for (sports in listOf(false, true)) {
            for (outcome in Outcome.values()) {
                val host = "https://${outcome.name.lowercase().replace('_', '-')}-${if (sports) "s" else "p"}.example.invalid"
                val videoId = "game-${outcome.name}-$sports"
                if (sports) SportsLiveAddonFetch.shared.markSports(videoId)
                val api = mockk<AddonApi>()
                coEvery { api.getStreams(any()) } answers {
                    val url = firstArg<String>()
                    when (outcome) {
                        Outcome.STREAM_LINKS -> success(url)
                        Outcome.STREAM_404 -> Response.error(404, "".toResponseBody())
                        Outcome.STREAM_400 -> Response.error(400, "".toResponseBody())
                        Outcome.STREAM_429 -> {
                            pacer.onResponse(url, 429, "600", fromCache = false, kind = "stream")
                            refused()
                        }
                        Outcome.STREAM_500 -> Response.error(500, "".toResponseBody())
                        Outcome.STREAM_BROKEN -> throw java.io.IOException("connection reset")
                        Outcome.STREAM_EMPTY_META_NOT_SENT -> {
                            // The host refuses right after this answer: the meta request is not sent.
                            pacer.onResponse(url, 429, "600", fromCache = false, kind = "stream")
                            Response.success(StreamResponseDto(streams = emptyList()))
                        }
                        else -> Response.success(StreamResponseDto(streams = emptyList()))
                    }
                }
                coEvery { api.getMeta(any()) } answers {
                    when (outcome) {
                        Outcome.STREAM_EMPTY_META_429 -> {
                            pacer.onResponse(firstArg(), 429, "600", fromCache = false, kind = "meta")
                            Response.error(429, "".toResponseBody())
                        }
                        Outcome.STREAM_EMPTY_META_500 -> Response.error(500, "".toResponseBody())
                        Outcome.STREAM_EMPTY_META_BROKEN -> throw java.io.IOException("connection reset")
                        Outcome.STREAM_EMPTY_META_NO_STREAMS -> Response.success(MetaResponseDto(meta = null))
                        else -> Response.error(404, "".toResponseBody())
                    }
                }
                if (outcome == Outcome.HOST_COOLING) pacer.coolDown(host, minutes = 7)
                val repository = newRepository(api, listOf(addon("addon", host)))

                val last = repository.getStreamsFromAllAddons("sport", videoId).toList().last()

                val state = states.of("sport", videoId)["addon"]
                val label = "$outcome sports=$sports state=$state"
                assertTrue(label, state != null && !state.pending)
                assertEquals(label, !outcome.final, state!!.unknown)
                if (!outcome.final) {
                    assertTrue(label, states.hasUnknown("sport", videoId))
                    // Never "no streams for this id": a probe would read that as ended.
                    assertTrue(label, last !is NetworkResult.Error || last.code != NetworkResult.STREAMS_NOT_FOUND_CODE)
                }
            }
        }
    }

    @Test
    fun `a meta fallback that was not answered is not learned as no inline streams`() = runTest {
        // #754 B1: a deferred or refused meta request used to mark the add-on "no inline streams" for the app run.
        val host = "https://inline-learning.example.invalid"
        val videoId = "game-learning"
        SportsLiveAddonFetch.shared.markSports(videoId)
        val api = mockk<AddonApi>()
        coEvery { api.getStreams(any()) } returns Response.success(StreamResponseDto(streams = emptyList()))
        coEvery { api.getMeta(any()) } answers {
            pacer.onResponse(firstArg(), 429, "1", fromCache = false, kind = "meta")
            Response.error(429, "".toResponseBody())
        }
        newRepository(api, listOf(addon("addon", host))).getStreamsFromAllAddons("sport", videoId).toList()
        coVerify(exactly = 1) { api.getMeta(any()) }

        // Later the meta answers: it is asked again, because the refusal taught nothing.
        pacer.clear()
        coEvery { api.getMeta(any()) } returns Response.error(404, "".toResponseBody())
        newRepository(api, listOf(addon("addon", host))).getStreamsFromAllAddons("sport", "$videoId-2").also {
            SportsLiveAddonFetch.shared.markSports("$videoId-2")
        }.toList()
        coVerify(exactly = 2) { api.getMeta(any()) }
    }

    @Test
    fun `every add-on request spends one token of its host`() = runTest {
        val api = answering { url -> success(url) }
        val repository = newRepository(api, listOf(addon("a", OTHER_URL), addon("b", COOLING_URL)))

        repository.getStreamsFromAllAddons("sport", "game").toList()

        assertEquals(listOf(1, 1), pacer.stats().map { it.sent }.sorted())
    }

    @Test
    fun `a deferred add-on is asked again, alone, when ok joins its search`() = runTest {
        // #754 A2: re-queue of a deferred add-on; the add-on that answered is not asked again.
        var pacerNow = 0L
        val clockPacer = AddonHostPacer(nowMs = { pacerNow }, random = { 0.0 })
        val videoId = "a2-repo-deferred-${System.nanoTime()}"
        SportsLiveAddonFetch.shared.markSports(videoId)
        val api = answering { url -> success(url) }
        val repository = newRepository(api, listOf(addon("busy", COOLING_URL), addon("other", OTHER_URL)), clockPacer)
        clockPacer.coolDown(COOLING_URL, minutes = 1)
        // The cool-down is over, the 5-minute pause for prefetch is not: a background search defers that add-on.
        pacerNow = 61_000L

        val background = repository.getStreamsFromAllAddons(
            "sport", videoId, priority = AddonPriorityRequest(AddonRequestPriority.BACKGROUND)
        ).toList().last()
        assertEquals(listOf("other"), (background as NetworkResult.Success).data.map { it.addonName })
        assertEquals(AddonSourceStates.State.DEFERRED, states.of("sport", videoId)["busy"])

        val ok = repository.getStreamsFromAllAddons("sport", videoId).toList().last()

        assertEquals(setOf("other", "busy"), (ok as NetworkResult.Success).data.map { it.addonName }.toSet())
        coVerify(exactly = 1) { api.getStreams(match { it.startsWith(OTHER_URL) }) }
        coVerify(exactly = 1) { api.getStreams(match { it.startsWith(COOLING_URL) }) }
        assertEquals(AddonSourceStates.State.OK, states.of("sport", videoId)["busy"])
    }

    @Test
    fun `a server error is asked once more after a short jittered wait, then unknown`() = runTest {
        val calls = AtomicInteger(0)
        val api = answering { calls.incrementAndGet(); Response.error(502, "".toResponseBody()) }
        val repository = newRepository(api, listOf(addon("flaky", OTHER_URL)))

        val last = repository.getStreamsFromAllAddons("sport", "a2-server-error").toList().last()

        assertEquals(2, calls.get())
        assertEquals(AddonSourceStates.State.FAILED, states.of("sport", "a2-server-error")["flaky"])
        assertTrue(last !is NetworkResult.Error || last.code != NetworkResult.STREAMS_NOT_FOUND_CODE)
    }

    @Test
    fun `a background search does not retry a refusal inside the search`() = runTest {
        // #754 A2: attempts by priority: background asks once; the next real ask tops it up.
        val calls = AtomicInteger(0)
        val api = answering { url ->
            calls.incrementAndGet()
            pacer.onResponse(url, 429, "1", fromCache = false, kind = "stream")
            refused()
        }
        val repository = newRepository(api, listOf(addon("busy", OTHER_URL)))

        repository.getStreamsFromAllAddons(
            "sport", "a2-background-refused", priority = AddonPriorityRequest(AddonRequestPriority.BACKGROUND)
        ).toList()

        assertEquals(1, calls.get())
        assertEquals(AddonSourceStates.State.RATE_LIMITED, states.of("sport", "a2-background-refused")["busy"])
    }

    private fun answering(answer: (String) -> Response<StreamResponseDto>) = mockk<AddonApi>().also { api ->
        coEvery { api.getStreams(any()) } answers { answer(firstArg()) }
    }

    private fun success(url: String) =
        Response.success(StreamResponseDto(streams = listOf(StreamDto(name = "Live", url = url.replace("/stream/", "/media/")))))

    private fun refused(): Response<StreamResponseDto> = Response.error(429, "".toResponseBody())

    private fun newRepository(api: AddonApi, addons: List<Addon>, pacer: AddonHostPacer = this.pacer): StreamRepositoryImpl {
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
                every { sources(any(), any(), any(), any(), any(), any()) } returns emptyList()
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
