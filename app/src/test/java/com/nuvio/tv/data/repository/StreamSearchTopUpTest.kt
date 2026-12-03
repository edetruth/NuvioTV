package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonPriorityHandle
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonRequestPriority
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.AddonSourceStates.State
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.SportsLiveAddonFetch
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * #754 A2: a sports listing's search is topped up instead of restarted. A forced caller gets answers sent after it
 * asked without ending anyone else's search; an add-on with no sure answer is asked again (alone) when its host's
 * cool-down ends and someone still follows the search, or when the next caller arrives.
 * Every test runs on the virtual clock with its own states and its own video id (no state shared between tests).
 */
class StreamSearchTopUpTest {

    private val states = AddonSourceStates()

    @Test
    fun `a forced refresh of an older running search re-asks only what answered before it and ends no other caller`() = runTest {
        val id = sports("a2-fresh-running")
        val fake = fake(id).apply {
            answer("A", Links("a1"))
            answer("C", Links("c1", delayMs = 30_000L))
        }
        val cache = cache()
        val plain = async { cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).toList() }
        advanceTimeBy(11_000L)
        runCurrent()
        // The links of A are gone by now: the forced caller (an ended re-probe) must see that.
        fake.answer("A", Empty)
        val forced = cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).toList()

        assertEquals(1, fake.producerRuns.get())
        assertEquals(listOf("A", "A", "C"), fake.asked)
        // The forced caller never sees A's old links, only answers that came after it asked.
        assertTrue(forced.none { result -> groupsOf(result).any { it.addonName == "A" } })
        assertEquals(listOf("C"), groupsOf(forced.last()).map { it.addonName })
        // The plain caller was not ended early: it got C's answer, and A's links are gone for it too.
        assertEquals(listOf("C"), groupsOf(plain.await().last()).map { it.addonName })
    }

    @Test
    fun `an ended re-probe of a finished search sees the links gone`() = runTest {
        val id = sports("a2-fresh-finished")
        val fake = fake(id).apply { answer("A", Links("a1")) }
        val cache = cache()
        cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).toList()
        advanceTimeBy(60_000L)
        fake.answer("A", Empty)

        val last = cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).last()

        assertEquals(1, fake.producerRuns.get())
        assertEquals(NetworkResult.STREAMS_NOT_FOUND_CODE, (last as NetworkResult.Error).code)
        // And the next plain caller sees the same answer.
        val next = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()
        assertTrue(groupsOf(next).isEmpty())
    }

    @Test
    fun `withdrawn links never stay in the cache, even while another add-on is unknown`() = runTest {
        // #754 A2 review B1: the cache kept the last list with links, so a card read "Ready" and OK played a withdrawn
        // link while Sources said no links. Every reader agrees with the add-ons' current answers.
        val id = sports("a2-withdrawn")
        val fake = fake(id).apply {
            answer("A", Links("a1"), Empty)
            answer("B", Refused(10 * 60_000L))
        }
        val cache = cache()
        cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).toList()
        assertEquals(listOf("A"), cache.peek(key(id)).orEmpty().map { it.addonName })
        advanceTimeBy(60_000L)

        // A withdraws its link; B is still refused (unknown): the search is kept, but holds no link.
        val forced = cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).last()

        assertTrue(groupsOf(forced).isEmpty())
        assertTrue(cache.peek(key(id)).orEmpty().none { it.streams.isNotEmpty() })
        val plain = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()
        assertTrue(groupsOf(plain).isEmpty())
        assertNotEquals(NetworkResult.STREAMS_NOT_FOUND_CODE, (plain as NetworkResult.Error).code)
    }

    @Test
    fun `a refused re-ask keeps the add-on's last links, it is unknown, not empty`() = runTest {
        val id = sports("a2-refused-keeps")
        val fake = fake(id).apply { answer("A", Links("a1"), Refused(10 * 60_000L)) }
        val cache = cache()
        cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).toList()
        advanceTimeBy(60_000L)

        cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).toList()

        assertEquals(listOf("A"), cache.peek(key(id)).orEmpty().map { it.addonName })
        val plain = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()
        assertEquals(listOf("A"), groupsOf(plain).map { it.addonName })
    }

    @Test
    fun `a link replaced by another is replaced in the cache too`() = runTest {
        val id = sports("a2-replaced")
        val fake = fake(id).apply { answer("A", Links("a1"), Links("a2")) }
        val cache = cache()
        cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).toList()
        advanceTimeBy(60_000L)

        cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).toList()

        val urls = cache.peek(key(id)).orEmpty().flatMap { it.streams }.map { it.url }
        assertEquals(listOf("https://a2.example.invalid/live"), urls)
    }

    @Test
    fun `the next caller tops up only the add-on that had no sure answer, once its cool-down is over`() = runTest {
        // #754 S10: the 60 s rule of A1 asked every add-on again; a top-up asks only the unknown one.
        val id = sports("a2-next-caller")
        val fake = fake(id).apply {
            answer("A", Links("a1"))
            answer("B", Refused(30_000L), Links("b1"))
        }
        val cache = cache()
        suspend fun search() = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()

        assertEquals(listOf("A"), groupsOf(search()).map { it.addonName })
        assertEquals(State.RATE_LIMITED, states.of(TYPE, id)["B"])
        advanceTimeBy(10_000L)
        // Still cooling down: not asked, and the caller is not kept waiting.
        val start = currentTime
        assertEquals(listOf("A"), groupsOf(search()).map { it.addonName })
        assertEquals(start, currentTime)
        assertEquals(listOf("A", "B"), fake.asked)
        advanceTimeBy(21_000L)

        assertEquals(listOf("A", "B"), groupsOf(search()).map { it.addonName })
        assertEquals(listOf("A", "B", "B"), fake.asked)
        assertEquals(1, fake.producerRuns.get())
    }

    @Test
    fun `a follower of the search gets the late links when the cool-down ends`() = runTest {
        val id = sports("a2-follower")
        val fake = fake(id).apply {
            answer("A", Links("a1"))
            answer("B", Refused(5_000L), Links("b1"))
        }
        val cache = cache()

        val seen = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).untilTopUpsSettled().toList()

        assertEquals(listOf("A", "B"), groupsOf(seen.last()).map { it.addonName })
        assertEquals(5_000L, currentTime)
        assertEquals(listOf("A", "B", "B"), fake.asked)
    }

    @Test
    fun `the upstream screens wait for a top-up due within 20 s, never for a longer one`() = runTest {
        val soon = sports("a2-wrapper-soon")
        val fakeSoon = fake(soon).apply {
            answer("A", Links("a1"))
            answer("B", Refused(5_000L), Links("b1"))
        }
        val later = sports("a2-wrapper-later")
        val fakeLater = fake(later).apply {
            answer("A", Links("a1"))
            answer("B", Refused(60_000L), Links("b1"))
        }
        val cache = cache()

        val start = currentTime
        val lastLater = cache.observe(key(later), false, refresh = fakeLater.refresh, producer = fakeLater.producer)
            .withSportsLiveTopUps(TYPE, later).last()
        assertEquals(start, currentTime)
        assertEquals(listOf("A"), groupsOf(lastLater).map { it.addonName })

        val lastSoon = cache.observe(key(soon), false, refresh = fakeSoon.refresh, producer = fakeSoon.producer)
            .withSportsLiveTopUps(TYPE, soon).last()
        assertEquals(start + 5_000L, currentTime)
        assertEquals(listOf("A", "B"), groupsOf(lastSoon).map { it.addonName })
    }

    @Test
    fun `no automatic top-up without a caller, and no more than the caller's priority allows`() = runTest {
        val alone = sports("a2-no-caller")
        val fakeAlone = fake(alone).apply {
            answer("A", Links("a1"))
            answer("B", Refused(5_000L), Links("b1"))
        }
        val cache = cache()
        cache.observe(key(alone), false, refresh = fakeAlone.refresh, producer = fakeAlone.producer).toList()
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(listOf("A", "B"), fakeAlone.asked)

        // A neighbour (NEAR) gets two attempts in all: the first ask and one top-up.
        val near = sports("a2-near-attempts")
        val fakeNear = fake(near).apply {
            answer("A", Links("a1"))
            answer("B", Refused(5_000L))
        }
        cache.observe(key(near), false, AddonPriorityRequest(AddonRequestPriority.NEAR), refresh = fakeNear.refresh, producer = fakeNear.producer)
            .untilTopUpsSettled().toList()
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(2, fakeNear.asked.count { it == "B" })
    }

    @Test
    fun `a deferred add-on is asked again when ok joins the running search`() = runTest {
        val id = sports("a2-deferred")
        val fake = fake(id).apply {
            answer("B", Deferred, Links("b1"))
            answer("A", Links("a1", delayMs = 20_000L))
        }
        val cache = cache()
        val background = async {
            cache.observe(key(id), false, AddonPriorityRequest(AddonRequestPriority.BACKGROUND), refresh = fake.refresh, producer = fake.producer)
                .toList()
        }
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(State.DEFERRED, states.of(TYPE, id)["B"])

        val ok = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()

        assertEquals(setOf("A", "B"), groupsOf(ok).map { it.addonName }.toSet())
        assertEquals(setOf("A", "B"), groupsOf(background.await().last()).map { it.addonName }.toSet())
        assertEquals(2, fake.asked.count { it == "B" })
        assertEquals(1, fake.producerRuns.get())
    }

    @Test
    fun `a search with no link and an unknown add-on is kept and topped up, never final`() = runTest {
        val id = sports("a2-no-link")
        val fake = fake(id).apply { answer("B", Refused(30_000L), Links("b1")) }
        val cache = cache()

        val first = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()
        assertNotEquals(NetworkResult.STREAMS_NOT_FOUND_CODE, (first as NetworkResult.Error).code)
        advanceTimeBy(31_000L)

        val second = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()
        assertEquals(listOf("B"), groupsOf(second).map { it.addonName })
        assertEquals(1, fake.producerRuns.get())
        assertEquals(1, fake.refreshRuns.get())
    }

    @Test
    fun `a caller joining before the first round marks its add-ons never asks one twice`() = runTest {
        // States left by an earlier search of the same game (refused, cool-down long over) are not this search's.
        val id = sports("a2-stale-states")
        states.set(TYPE, id, "B", State.RATE_LIMITED, untilMs = -1L)
        val fake = fake(id).apply {
            answer("B", Links("b1"))
            markAfterMs = 1_000L
        }
        val cache = cache()
        val first = async { cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last() }
        runCurrent()

        val second = cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).last()

        assertEquals(listOf("B"), groupsOf(second).map { it.addonName })
        assertEquals(listOf("B"), groupsOf(first.await()).map { it.addonName })
        assertEquals(0, fake.refreshRuns.get())
        assertEquals(listOf("B"), fake.asked)
    }

    @Test
    fun `a movie's forced refresh still starts a new search, with no top-up`() = runTest {
        // Non-sports ids keep today's behaviour in phase A (S8.2).
        val id = "a2-movie-${System.nanoTime()}"
        val fake = fake(id).apply {
            answer("A", Links("a1"))
            answer("B", Refused(5_000L), Links("b1"))
        }
        val cache = cache()
        cache.observe(key(id), false, refresh = fake.refresh, producer = fake.producer).untilTopUpsSettled().toList()
        assertEquals(0L, currentTime)
        advanceTimeBy(60_000L)
        cache.observe(key(id), true, refresh = fake.refresh, producer = fake.producer).toList()
        assertEquals(2, fake.producerRuns.get())
        assertEquals(0, fake.refreshRuns.get())
    }

    // ---- fakes ----

    private sealed interface Answer {
        val delayMs: Long
    }

    private data class Links(val url: String, override val delayMs: Long = 0L) : Answer
    private data object Empty : Answer {
        override val delayMs = 0L
    }

    private data class Refused(val waitMs: Long, override val delayMs: Long = 0L) : Answer
    private data object Deferred : Answer {
        override val delayMs = 0L
    }

    /** Add-ons answering a search the way the repository reports them: states beside the results. */
    private inner class FakeAddons(private val videoId: String, private val clock: () -> Long) {
        private val answers = LinkedHashMap<String, ArrayDeque<Answer>>()
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val producerRuns = AtomicInteger(0)
        val refreshRuns = AtomicInteger(0)
        // How long a search takes before it marks its add-ons queued (the repository reads its settings first).
        var markAfterMs = 0L

        /** [name] answers [first], then each of [then] on its next asks (the last one stays). */
        fun answer(name: String, first: Answer, vararg then: Answer) {
            answers[name] = ArrayDeque(listOf(first) + then)
        }

        val producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>> = {
            producerRuns.incrementAndGet()
            run(answers.keys.toList())
        }

        val refresh: (AddonPriorityHandle, StreamSearchRound) -> Flow<NetworkResult<List<AddonStreams>>> = { _, round ->
            refreshRuns.incrementAndGet()
            run(answers.keys.filter { it in round.addons })
        }

        private fun next(name: String): Answer {
            val queue = answers.getValue(name)
            return if (queue.size > 1) queue.removeFirst() else queue.first()
        }

        private fun run(names: List<String>) = flow {
            emit(NetworkResult.Loading)
            if (markAfterMs > 0) delay(markAfterMs)
            names.forEach { states.set(TYPE, videoId, it, State.QUEUED) }
            val picked = names.associateWith { next(it) }
            val groups = mutableListOf<AddonStreams>()
            var waited = 0L
            for (name in names.sortedBy { picked.getValue(it).delayMs }) {
                val answer = picked.getValue(name)
                if (answer.delayMs > waited) {
                    delay(answer.delayMs - waited)
                    waited = answer.delayMs
                }
                asked += name
                states.noteAttempt(TYPE, videoId, name)
                when (answer) {
                    is Links -> {
                        states.set(TYPE, videoId, name, State.OK)
                        groups += group(name, answer.url)
                        emit(NetworkResult.Success(groups.toList()))
                    }
                    Empty -> states.set(TYPE, videoId, name, State.EMPTY)
                    is Refused -> states.set(TYPE, videoId, name, State.RATE_LIMITED, untilMs = clock() + answer.waitMs)
                    Deferred -> states.set(TYPE, videoId, name, State.DEFERRED)
                }
            }
            if (groups.isEmpty()) {
                val allEmpty = picked.values.all { it == Empty }
                emit(NetworkResult.Error("nothing", code = if (allEmpty) NetworkResult.STREAMS_NOT_FOUND_CODE else null))
            }
        }
    }

    private fun TestScope.cache() = StreamSearchSessionCache(
        scope = backgroundScope,
        nowMs = { testScheduler.currentTime },
        sourceStates = states
    )

    private fun TestScope.fake(videoId: String) = FakeAddons(videoId) { testScheduler.currentTime }

    private fun sports(prefix: String): String = "$prefix-${System.nanoTime()}".also { SportsLiveAddonFetch.shared.markSports(it) }

    private fun key(videoId: String) = StreamSearchRequestKey(
        profileId = 1,
        type = TYPE,
        videoId = videoId,
        season = null,
        episode = null,
        sourceConfiguration = "config"
    )

    private fun groupsOf(result: NetworkResult<List<AddonStreams>>): List<AddonStreams> =
        (result as? NetworkResult.Success)?.data.orEmpty()

    private fun group(name: String, url: String) = AddonStreams(
        addonName = name,
        addonLogo = null,
        streams = listOf(
            Stream(
                name = name, title = null, description = null, url = "https://$url.example.invalid/live",
                ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null,
                addonName = name, addonLogo = null
            )
        )
    )

    private companion object {
        const val TYPE = "tv"
    }
}
