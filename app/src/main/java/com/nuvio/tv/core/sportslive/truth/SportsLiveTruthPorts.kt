package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * "Live Now: classic list" (plan §3, step 5): which logic decides what is live. Per profile, on this TV only (never synced).
 * CLASSIC (default until step 11): today's lists, and the truth hub stays idle. ESPN_FIRST: the hub runs the truth pass.
 */
enum class LiveNowLogic {
    CLASSIC,
    ESPN_FIRST;

    companion object {
        val DEFAULT = CLASSIC

        /** The stored name read back; an unknown or missing one is [DEFAULT]. */
        fun fromStored(name: String?): LiveNowLogic = entries.firstOrNull { it.name == name } ?: DEFAULT

        /**
         * live.29 release prep (#530): the "Live Now: classic list" preference is listed only in debug/test builds.
         * A release build has no way to choose ESPN-first, so whatever is stored there reads as [DEFAULT].
         */
        val PREFERENCE_VISIBLE: Boolean get() = com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD

        /** The logic that runs for a [stored] choice: the stored one when the preference is visible, else [DEFAULT]. */
        fun effective(stored: LiveNowLogic, preferenceVisible: Boolean = PREFERENCE_VISIBLE): LiveNowLogic =
            if (preferenceVisible) stored else DEFAULT
    }
}

/**
 * The link verdicts the truth pass reads (#60 phase 2, #275), and the link checks the hub schedules (plan §1.6: verdicts
 * no longer depend on which screen is open). The app's is [com.nuvio.tv.ui.screens.sportslive.SportsLiveTruthLinks].
 */
interface TruthLinks {
    /** Card key → when its link check found every link dead. */
    val dead: Flow<Map<String, Long>>

    /** Source keys every stream lookup found nothing for ([SportsLiveItem.hasEnded] reads them). */
    val endedKeys: Flow<Set<String>>

    /** Links were found lately for [row] or one of its sources: the sport cap never ends it. */
    fun hasRecentLinks(row: SportsLiveItem): Boolean

    /** Looks, in [scope], at the freshly resolved links of [rows] (games past their usual length that ESPN does not decide). */
    fun check(rows: List<SportsLiveItem>, scope: CoroutineScope)

    /** Drops the dead verdict of each of [rows] whose links were resolved afresh since (no request; #532 review F4). */
    fun clearSuperseded(rows: List<SportsLiveItem>) = Unit

    companion object {
        /** No link data (tests). */
        val NONE: TruthLinks = object : TruthLinks {
            override val dead: Flow<Map<String, Long>> = flowOf(emptyMap())
            override val endedKeys: Flow<Set<String>> = flowOf(emptySet())
            override fun hasRecentLinks(row: SportsLiveItem): Boolean = false
            override fun check(rows: List<SportsLiveItem>, scope: CoroutineScope) = Unit
        }
    }
}

/**
 * Where each profile's untimed rows' first sightings ([TruthMemory.firstSeenUntimed], [TruthMemory.encodeUntimed]) are kept
 * across restarts (F11). The app's is [com.nuvio.tv.data.local.SportsLiveTruthUntimedFiles].
 */
interface TruthUntimedStore {
    /** [profileId]'s stored text, or null (none, unreadable). */
    suspend fun read(profileId: Int?): String?

    /** Keeps [text] as [profileId]'s (written a moment later; a burst costs one write). */
    fun write(profileId: Int?, text: String)

    companion object {
        /** Nothing kept (tests). */
        val NONE: TruthUntimedStore = object : TruthUntimedStore {
            override suspend fun read(profileId: Int?): String? = null
            override fun write(profileId: Int?, text: String) = Unit
        }
    }
}
