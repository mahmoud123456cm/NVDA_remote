package com.example.nvdapocket

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** Vibration feedback. Needs init() once with any context. */
object Haptics {
    private var appCtx: Context? = null

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    fun vibrate(ms: Long) {
        val c = appCtx ?: return
        val v = c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        else v.vibrate(ms)
    }
}
