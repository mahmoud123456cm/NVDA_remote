package com.example.nvdapocket

import android.content.Context
import android.content.Intent

/** The voice commands that run the app itself: connect, disconnect, status and gesture mode. */
object AppCommands {
    /** Connects with the profile used last, the same as the Connect tile does. */
    fun connect(c: Context): Boolean {
        if (Remote.active) return status(c)
        val ps = Store.profiles(c)
        val last = Store.prefs(c).getString("last", null)
        val pr = ps.firstOrNull { it.name == last } ?: ps.firstOrNull()
        if (pr == null) {
            Cue.play("not_connected")
            Remote.setStatus("No saved connection. Add one on the Connect tab.")
            return false
        }
        Remote.start(c, pr.host, pr.port, pr.key, pr.trust)
        return true
    }

    fun disconnect(c: Context): Boolean {
        if (!Remote.active) { Cue.play("not_connected"); return true }
        Remote.stop(c)
        return true
    }

    /** Says the connection state aloud, for example "Connected, PC online". */
    fun status(c: Context): Boolean {
        Remote.initTts(c)
        Remote.say(Remote.lastStatus.replace("|", ","), true)
        return true
    }

    /**
     * Opens gesture mode. Android does not let an app open a screen from the background, so when the app is not on
     * screen a notification is posted instead and one tap on it opens gesture mode.
     */
    fun gestureMode(c: Context): Boolean {
        val i = Intent(c, GestureModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (AppState.visible) c.startActivity(i)
        else Notify.tap(c, 20, "Tap to start gesture mode", i)
        return true
    }
}
