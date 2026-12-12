package com.example.nvdapocket

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/** Moves text between the phone's clipboard and the PC's. */
object ClipboardBridge {
    @Volatile var clipIn = true        // copy text the PC puts on its clipboard to this phone automatically
    @Volatile var lastPcClip: String? = null
    var clipListener: ((String) -> Unit)? = null
    @Volatile private var lastSentClip: String? = null
    private const val MAX_CLIP = 200_000
    private var appCtx: Context? = null
    private val ui = Handler(Looper.getMainLooper())

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        clipIn = Store.prefs(app).getBoolean("clipIn", true)
    }

    // ---------- PC clipboard -> phone ----------
    /** Puts text on the phone's clipboard. Must run on the main thread. */
    fun copyToPhone(text: String): Boolean {
        val c = appCtx ?: return false
        return try {
            val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("PC clipboard", text))
            true
        } catch (e: Exception) { CrashLog.log("clipboard", e); false }
    }

    /** Copies the last text received from the PC to the phone clipboard again. */
    fun recopyLastPcClip(): Boolean {
        val t = lastPcClip
        if (t == null) { Cue.play("clip_none"); Haptics.vibrate(150); return false }
        val ok = copyToPhone(t)
        if (ok) { Haptics.vibrate(40); Cue.play("clip_to_phone") } else Haptics.vibrate(150)
        return ok
    }

    /** The relay delivered clipboard text from the PC (any thread). Text we just sent ourselves is ignored. */
    fun onRemoteText(t: String) {
        if (t.isNotEmpty() && t != lastSentClip) ui.post { onPcClipboard(t, false) }
    }

    /** explicit = the user asked for it, so it is copied even when automatic copying is switched off. */
    private fun onPcClipboard(text: String, explicit: Boolean) {
        if (text.length > MAX_CLIP) { Haptics.vibrate(150); Cue.play("clip_too_big"); return }
        lastPcClip = text
        clipListener?.invoke(text)
        if (explicit || clipIn) {
            if (copyToPhone(text)) { Haptics.vibrate(40); Cue.play("clip_to_phone") } else Haptics.vibrate(150)
        } else {
            Haptics.vibrate(40); Cue.play("clip_not_copied")
        }
    }

    // Fallback that works with the stock NVDA Remote add-on, which does not send its clipboard to the controlling side:
    // ask NVDA to read the clipboard aloud (NVDA+C) and collect the speech it sends us. The text is what NVDA
    // speaks, so symbols and line breaks can differ a little from the original.
    private val capLock = Any()
    private var capture: StringBuilder? = null
    private var captureLast = 0L
    private var captureStart = 0L
    @Volatile private var captureToken = 0

    /** copySelectionFirst = press Ctrl+C on the PC first, so the current selection is what comes back. */
    fun fetchPcClipboard(copySelectionFirst: Boolean) {
        if (!Connection.connected) { Haptics.vibrate(150); Cue.play("not_connected"); return }
        val token = ++captureToken
        if (copySelectionFirst) KeySender.combo(KeyCodes.VK_CONTROL, 0x43)
        ui.postDelayed({ beginCapture(token) }, if (copySelectionFirst) 350L else 0L)
        Cue.play(if (copySelectionFirst) "clip_selection" else "clip_getting")
    }

    private fun beginCapture(token: Int) {
        if (token != captureToken || !Connection.connected) return
        synchronized(capLock) { capture = StringBuilder(); captureStart = SystemClock.uptimeMillis(); captureLast = 0L }
        KeySender.sendKey(KeyCodes.VK_INSERT, true, true); KeySender.tap(0x43); KeySender.sendKey(KeyCodes.VK_INSERT, true, false)   // NVDA+C
        ui.postDelayed({ pollCapture(token) }, 400)
    }

    /** Called for every piece of PC speech. Returns true when the speech was taken as clipboard text (so it must not be read aloud). */
    fun offerSpeech(t: String): Boolean = synchronized(capLock) {
        val c = capture ?: return@synchronized false
        if (c.isNotEmpty()) c.append(' ')
        c.append(t)
        captureLast = SystemClock.uptimeMillis()
        true
    }

    private fun pollCapture(token: Int) {
        if (token != captureToken) return
        val now = SystemClock.uptimeMillis()
        val (done, text) = synchronized(capLock) {
            val c = capture
            val got = c != null && c.isNotEmpty()
            val finished = (got && now - captureLast > 1000) || now - captureStart > 15000
            val result = if (finished) c?.toString()?.trim() else null
            if (finished) capture = null
            Pair(finished, result)
        }
        if (!done) { ui.postDelayed({ pollCapture(token) }, 300); return }
        if (text.isNullOrEmpty()) { Haptics.vibrate(150); Cue.play("clip_nothing"); return }
        if (text.contains("no text on the clipboard", ignoreCase = true)) { Haptics.vibrate(150); Cue.play("clip_empty"); return }
        onPcClipboard(text, true)
    }

    fun cancelCapture() {
        captureToken++
        synchronized(capLock) { capture = null }
    }

    // ---------- phone -> PC ----------
    fun pushClipboard(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val t = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx)?.toString() else null
        if (t.isNullOrEmpty()) { Haptics.vibrate(150); Cue.play("clip_empty"); return false }
        if (!Connection.connected) { Haptics.vibrate(150); Cue.play("not_connected"); return false }
        pushText(t)
        Haptics.vibrate(40)
        Cue.play("clip_sent")
        return true
    }

    fun pushText(t: String) {
        lastSentClip = t
        Connection.sendJson(JSONObject().put("type", "set_clipboard_text").put("text", t))
    }
}
