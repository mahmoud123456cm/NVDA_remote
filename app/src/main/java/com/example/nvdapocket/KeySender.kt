package com.example.nvdapocket

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** Sends key presses and typed text to the PC, and keeps track of the modifier keys toggled on in the Control tab. */
object KeySender {
    @Volatile var recording: MutableList<String>? = null     // set by the macro recorder: every key sent is also noted here

    val held = mutableSetOf<Int>()                       // modifier keys toggled on in the Control tab; always access under synchronized(held)
    private val staleHeld = mutableSetOf<Int>()           // were held when the link dropped: released on the PC as soon as we are back
    var heldListener: (() -> Unit)? = null               // lets the Control tab untick its toggles when keys are released
    private val ui = Handler(Looper.getMainLooper())

    fun setHeld(vk: Int, on: Boolean) { synchronized(held) { if (on) held.add(vk) else held.remove(vk) } }
    fun isHeld(vk: Int): Boolean = synchronized(held) { vk in held }

    private fun rawKeyUp(vk: Int) =
        Connection.sendJson(JSONObject().put("type", "key").put("vk_code", vk).put("extended", KeyCodes.isExtendedModifier(vk)).put("pressed", false))

    /**
     * Lets go of every toggled-on modifier. sendUps = tell the PC now (the link is up). When the link is down the keys are
     * remembered and released on the PC right after the next connect, so Ctrl/Shift/Alt/Win/NVDA can never stay stuck there.
     */
    fun releaseHeld(sendUps: Boolean) {
        val snap = synchronized(held) { val l = held.toList(); held.clear(); l }
        if (snap.isEmpty()) return
        if (sendUps && Connection.connected) snap.forEach { rawKeyUp(it) }
        else synchronized(staleHeld) { staleHeld.addAll(snap) }
        ConnLog.add("Released held keys (" + snap.joinToString(", ") { "0x" + Integer.toHexString(it) } + ")")
        ui.post { heldListener?.invoke() }
    }

    /** Releases keys that were left held before the connection dropped. Called right after a reconnect. */
    fun flushStale() {
        val snap = synchronized(staleHeld) { val l = staleHeld.toList(); staleHeld.clear(); l }
        if (snap.isNotEmpty()) { snap.forEach { rawKeyUp(it) }; ConnLog.add("Released keys that were left held before the connection dropped") }
    }

    fun sendKey(vk: Int, ext: Boolean, pressed: Boolean) {
        recording?.let { r -> synchronized(r) { r.add("$vk,${if (ext) 1 else 0},${if (pressed) 1 else 0}") } }
        Connection.sendJson(JSONObject().put("type", "key").put("vk_code", vk).put("extended", ext).put("pressed", pressed))
    }

    fun tap(vk: Int, ext: Boolean = false) { sendKey(vk, ext, true); sendKey(vk, ext, false) }
    fun combo(mod: Int, vk: Int, ext: Boolean = false) { sendKey(mod, false, true); tap(vk, ext); sendKey(mod, false, false) }

    /** Types the text as key presses. Returns how many characters could not be typed. */
    fun sendText(s: String): Int {
        var skipped = 0
        for (c in s) {
            val k = KeyCodes.charToKey(c)
            if (k == null) { skipped++; continue }
            val (vk, shift) = k
            val needShift = shift && !isHeld(KeyCodes.VK_SHIFT)
            if (needShift) sendKey(KeyCodes.VK_SHIFT, false, true)
            tap(vk)
            if (needShift) sendKey(KeyCodes.VK_SHIFT, false, false)
        }
        return skipped
    }
}
