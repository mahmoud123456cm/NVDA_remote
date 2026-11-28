package com.example.nvdapocket

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** A notification you tap to do something Android will not let the app do on its own while it is in the background. */
object Notify {
    fun tap(c: Context, id: Int, text: String, intent: Intent) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("actions", "Actions", NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "actions") else Notification.Builder(c)
            b.setSmallIcon(R.drawable.ic_stat_link).setContentTitle(App.name(c)).setContentText(text)
                .setContentIntent(pi).setAutoCancel(true)
            nm.notify(id, b.build())
        } catch (e: Exception) { CrashLog.log("notify", e) }
    }
}
