package com.personalaiagent

import android.app.Application
import com.personalaiagent.platform.AppVisibility
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PersonalAiAgentApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // Used to decide whether a finished run needs a notification (only when the
        // app is not on screen) — see RunNotifier.
        AppVisibility.register(this)
    }
}
