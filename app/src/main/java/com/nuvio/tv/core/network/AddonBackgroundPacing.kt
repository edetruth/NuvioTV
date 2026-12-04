package com.nuvio.tv.core.network

/**
 * Runs [block], one HTTP request to [url], through this pacer as [AddonRequestPriority.BACKGROUND] work (#109, #774):
 * bulk jobs such as the calendar's per-series schedule fetch ask like a re-probe does, one by one at the host's refill
 * pace, and give way to every viewer-driven request. Null when it was not sent (the host is cooling down, or the
 * job fell out of the bounded background queue): unknown, never "empty". Pass-through when the pacer is off.
 */
suspend fun <T> AddonHostPacer.pacedInBackground(url: String, block: suspend () -> T): T? {
    val handle = AddonPriorityHandle().also { it.join(AddonPriorityRequest(AddonRequestPriority.BACKGROUND)) }
    return when (val outcome = withPermit(url, handle, block)) {
        is AddonHostPacer.Outcome.Sent -> outcome.value
        is AddonHostPacer.Outcome.NotSent -> null
    }
}
