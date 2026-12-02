package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.SportsLiveItem
import java.util.Locale

/**
 * #704: empty slots a channels catalog lists for events not on yet ("- NO EVENT STREAMING - | ... PPV 13"): no game, no
 * stream, only a number to fill later. One feed listed ~1,400 of them among ~200 real channels. They are no channel, so
 * they never reach Channels, Popular or the A-Z list. Generic: judged by the row's own wording, never by an addon.
 * A row naming a game ([SportsLiveItem.teams]) is never an empty slot.
 */
object SportsLiveEmptySlots {

    private val SLOT = Regex(
        """(?<![a-z])(?:no\s+(?:(?:live|current|scheduled|upcoming)\s+)?(?:events?|games?|matches|match|fixtures?|streams?|streaming|broadcasts?)|nothing\s+(?:scheduled|on|streaming|live))(?![a-z])"""
    )

    private val slotName = Memo(4_096) { name: String -> SLOT.containsMatchIn(lower(name)) }

    /** True when [name] says its slot has no event or stream. */
    fun isEmptySlotName(name: String): Boolean = slotName(name)

    /** True when [item] is a channel row that is an empty slot. */
    fun isEmptySlot(item: SportsLiveItem): Boolean = item.isChannel && item.teams == null && isEmptySlotName(item.meta.name)

    private fun lower(name: String): String = name.lowercase(Locale.ROOT)
}
