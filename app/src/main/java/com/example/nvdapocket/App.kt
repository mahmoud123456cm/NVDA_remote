package com.example.nvdapocket

import android.app.Application
import android.content.Context

class App : Application() {
    companion object {
        /** The app's name as shown on the phone. It lives in res/values/strings.xml, so it is changed in one place. */
        fun name(c: Context): String = try {
            c.applicationInfo.loadLabel(c.packageManager).toString()
        } catch (_: Exception) { "Voxlink" }
    }

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        ConnLog.init(this)
        Cue.init(this)
        AppState.install(this)
        // voice commands can run (for example from the Quick Settings tile) with no screen open, so set these up here too
        val p = Store.prefs(this)
        Voice.init(this)
        Voice.lang = p.getString("vlang", "en") ?: "en"
        Remote.initTts(this)
        Remote.ttsRate = p.getFloat("rate", 1f)
        Remote.ttsPitch = p.getFloat("pitch", 1f)
        Remote.applyTts()
        VoiceEngine.init(this)
        Thread { VoiceModels.removeRetired(this) }.start()
    }
}
