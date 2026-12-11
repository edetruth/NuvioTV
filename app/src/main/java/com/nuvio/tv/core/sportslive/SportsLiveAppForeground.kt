package com.nuvio.tv.core.sportslive

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * #1209: whether the app has a started activity. The live scores' return grace (LiveScoresRepository) polls on for a while
 * after the last screen leaves, never in the background. Installed once from the application (one-line seam).
 */
object SportsLiveAppForeground : Application.ActivityLifecycleCallbacks {
    private var startedActivities = 0
    private val state = MutableStateFlow(false)

    /** True while an activity is started; false before the first one and once the last one stops. */
    val started: StateFlow<Boolean> = state.asStateFlow()

    fun install(app: Application) = app.registerActivityLifecycleCallbacks(this)

    override fun onActivityStarted(activity: Activity) {
        startedActivities++
        state.value = true
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0 && !activity.isChangingConfigurations) state.value = false
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
