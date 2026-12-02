package com.personalaiagent.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Whether any of this app's screens are actually in front of the user.
 *
 * The agent keeps running when the app goes to the background (that is the whole
 * point of `AgentRunService`), so a finished answer needs a notification — but
 * only when the user cannot see it happen. Deriving that from the Activity
 * lifecycle is exact and needs no extra dependency.
 */
object AppVisibility : Application.ActivityLifecycleCallbacks {

    @Volatile
    var isForeground: Boolean = false
        private set

    private var started = 0

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        started += 1
        isForeground = started > 0
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        isForeground = started > 0
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
