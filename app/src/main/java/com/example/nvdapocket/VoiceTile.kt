package com.example.nvdapocket

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: tap to start voice commands, tap again to stop them. */
class VoiceTile : TileService() {
    override fun onStartListening() { update() }

    private fun update() {
        val t = qsTile ?: return
        val on = VoiceEngine.on
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = getString(R.string.tile_voice)
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "On" else "Off"
        t.updateTile()
    }

    override fun onClick() {
        if (VoiceEngine.on) { VoiceEngine.stop(); return }      // the tile updates itself when the engine has stopped
        // Android only lets the microphone start while the app is on screen, so bring it forward; it goes back by itself
        val i = Intent(this, MainActivity::class.java).putExtra("start_voice", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 6, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }

    companion object {
        /** Asks Android to redraw the tile with the engine's current state. */
        fun refresh(c: Context) {
            try { requestListeningState(c, ComponentName(c, VoiceTile::class.java)) } catch (_: Exception) {}
        }
    }
}
