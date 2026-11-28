package com.example.nvdapocket

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Knows whether one of the app's screens is showing. Android only lets an app open screens or start the microphone service while it is. */
object AppState {
    @Volatile var visible = false
        private set
    private var started = 0

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { started++; visible = true }
            override fun onActivityStopped(a: Activity) { started = maxOf(0, started - 1); visible = started > 0 }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }
}
