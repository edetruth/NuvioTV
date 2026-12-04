package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.domain.model.Stream

/**
 * The one rule for "Sports & Live may start this stream on its own" (zap, readiness, race, failover; #721).
 * Upstream [StreamAutoPlaySelector.isPlayable] also accepts external nuvio:// page links (they open a page inside
 * Nuvio); the player cannot play them, so no automatic path may pick one. Every Sports & Live auto-start site
 * goes through here instead of calling isPlayable or filtering externals on its own.
 */
object SportsLiveAutoStart {
    fun mayAutoStart(stream: Stream): Boolean = !stream.isExternal() && StreamAutoPlaySelector.isPlayable(stream)
}
