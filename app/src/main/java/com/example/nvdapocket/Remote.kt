package com.example.nvdapocket

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.Voice

/**
 * The one entry point the rest of the app uses for the PC connection. It owns no logic of its own: it wires together
 *  - [Connection]      the TLS link to the relay (reconnecting, keep-alive, pinning)
 *  - [SpeechOutput]    the phone's text-to-speech
 *  - [ClipboardBridge] clipboard text in both directions
 *  - [KeySender]       key presses, typed text and held modifiers
 *  - [Haptics]         vibration feedback
 * and keeps the calls the screens already use. New code can call the pieces directly.
 */
object Remote {
    private val ui = Handler(Looper.getMainLooper())

    /** Hands what the connection receives to the right part of the app. */
    private val wiring = object : Connection.Listener {
        override fun speechMuted() = !SpeechOutput.enabled
        override fun onLinkUp() = KeySender.flushStale()
        override fun onLinkDown() = KeySender.releaseHeld(false)
        override fun onPcSpeech(text: String) { if (!ClipboardBridge.offerSpeech(text)) SpeechOutput.speakFromPc(text) }
        override fun onPcSpeechCancel() = SpeechOutput.cancelPcSpeech()
        override fun onPcClipboard(text: String) = ClipboardBridge.onRemoteText(text)
    }

    init { Connection.listener = wiring }

    // ---------- state ----------
    val active: Boolean get() = Connection.active
    val connected: Boolean get() = Connection.connected
    val peers: Int get() = Connection.peers
    val speak: Boolean get() = SpeechOutput.enabled
    val lastStatus: String get() = Connection.lastStatus
    val lastPcClip: String? get() = ClipboardBridge.lastPcClip

    var recording: MutableList<String>?
        get() = KeySender.recording
        set(v) { KeySender.recording = v }
    var clipIn: Boolean
        get() = ClipboardBridge.clipIn
        set(v) { ClipboardBridge.clipIn = v }
    var ttsRate: Float
        get() = SpeechOutput.rate
        set(v) { SpeechOutput.rate = v }
    var ttsPitch: Float
        get() = SpeechOutput.pitch
        set(v) { SpeechOutput.pitch = v }

    var ttsListener: (() -> Unit)?
        get() = SpeechOutput.listener
        set(v) { SpeechOutput.listener = v }
    var clipListener: ((String) -> Unit)?
        get() = ClipboardBridge.clipListener
        set(v) { ClipboardBridge.clipListener = v }
    var heldListener: (() -> Unit)?
        get() = KeySender.heldListener
        set(v) { KeySender.heldListener = v }
    var statusListener: ((String) -> Unit)?
        get() = Connection.statusListener
        set(v) { Connection.statusListener = v }
    var serviceListener: ((String) -> Unit)?
        get() = Connection.serviceListener
        set(v) { Connection.serviceListener = v }

    // ---------- setup ----------
    /** Safe to call as often as you like (every Activity does). */
    fun initTts(ctx: Context) {
        Connection.listener = wiring
        Haptics.init(ctx)
        Connection.init(ctx)
        ClipboardBridge.init(ctx)
        SpeechOutput.init(ctx)
    }

    // ---------- connection ----------
    fun start(ctx: Context, host: String, port: Int, chan: String, trust: Boolean) {
        initTts(ctx)
        val app = ctx.applicationContext
        KeySender.releaseHeld(true)
        Connection.start(app, host, port, chan, trust) {
            val svc = Intent(app, RemoteService::class.java)
            // Android refuses to start a service from the background (for example a voice command while the app is closed).
            // The connection still works then, because the voice service keeps the app alive.
            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(svc) else app.startService(svc)
            } catch (e: Exception) { CrashLog.log("connection service", e) }
            // "Start voice commands automatically when I connect" (the app is on screen now, so the microphone may start)
            try {
                if (Store.prefs(app).getBoolean("voiceAuto", false) && !VoiceEngine.on && AppState.visible && VoiceEngine.hasMic(app)) VoiceEngine.start()
            } catch (e: Exception) { CrashLog.log("voice auto start", e) }
        }
    }

    fun stop(ctx: Context) {
        val wasActive = Connection.active
        KeySender.releaseHeld(true)          // while the link is still up
        ClipboardBridge.cancelCapture()
        Connection.close(ctx)
        SpeechOutput.stopSpeaking()
        Connection.setStatus("Disconnected")
        if (wasActive) { ConnLog.add("Disconnected"); Cue.play("disconnected") }
    }

    fun publish() = Connection.publish()
    fun setStatus(s: String) = Connection.setStatus(s)
    fun sendJson(o: org.json.JSONObject) = Connection.sendJson(o)

    // ---------- speech ----------
    fun applyTts() = SpeechOutput.applyRatePitch()
    fun ttsBusy() = SpeechOutput.isBusy()
    fun ttsIsReady() = SpeechOutput.isReady()
    fun ttsEngineName(): String? = SpeechOutput.engineName()
    fun ttsVoiceName(): String? = SpeechOutput.voiceName()
    fun ttsEngines(): List<Pair<String, String>> = SpeechOutput.engines()
    fun ttsVoices(): List<Voice> = SpeechOutput.voices()
    fun currentEngineLabel() = SpeechOutput.currentEngineLabel()
    fun setEngine(pkg: String?) = SpeechOutput.setEngine(pkg)
    fun setVoice(name: String?) = SpeechOutput.setVoice(name)
    fun reinitTts() = SpeechOutput.restart()
    fun say(msg: String, flush: Boolean = false) = SpeechOutput.say(msg, flush)

    fun applySpeak(b: Boolean) { SpeechOutput.setEnabled(b); Connection.publish() }
    fun toggleMute() { applySpeak(!speak); Haptics.vibrate(60); Cue.play(if (speak) "unmuted" else "muted") }

    /** Mutes or unmutes on purpose (the voice commands "mute" and "unmute"), whatever the state was. */
    fun setMuted(muted: Boolean) { applySpeak(!muted); Haptics.vibrate(60); Cue.play(if (speak) "unmuted" else "muted") }

    fun vibrate(ms: Long) = Haptics.vibrate(ms)

    // ---------- keys ----------
    fun setHeld(vk: Int, on: Boolean) = KeySender.setHeld(vk, on)
    fun isHeld(vk: Int): Boolean = KeySender.isHeld(vk)
    fun releaseHeld(sendUps: Boolean) = KeySender.releaseHeld(sendUps)
    fun sendKey(vk: Int, ext: Boolean, pressed: Boolean) = KeySender.sendKey(vk, ext, pressed)
    fun tap(vk: Int, ext: Boolean = false) = KeySender.tap(vk, ext)
    fun combo(mod: Int, vk: Int, ext: Boolean = false) = KeySender.combo(mod, vk, ext)
    fun sendText(s: String): Int = KeySender.sendText(s)

    /** True when this character can be typed as key presses (accented and Arabic letters cannot). */
    fun canType(c: Char): Boolean = KeyCodes.canType(c)

    // ---------- clipboard ----------
    fun copyToPhone(text: String): Boolean = ClipboardBridge.copyToPhone(text)
    fun recopyLastPcClip(): Boolean = ClipboardBridge.recopyLastPcClip()
    fun fetchPcClipboard(copySelectionFirst: Boolean) = ClipboardBridge.fetchPcClipboard(copySelectionFirst)
    fun pushClipboard(ctx: Context): Boolean = ClipboardBridge.pushClipboard(ctx)
    fun pushText(t: String) = ClipboardBridge.pushText(t)

    /** mode: "clip" = PC clipboard only, "paste" = clipboard then Ctrl+V, anything else = type as keys. */
    fun deliver(mode: String, text: String): String {
        if (!Connection.connected) { Cue.play("not_connected"); return "Not connected" }
        return when (mode) {
            "clip" -> { pushText(text); Haptics.vibrate(40); Cue.play("to_pc_clip"); "Copied to the PC clipboard" }
            "paste" -> { pushText(text); ui.postDelayed({ KeySender.combo(KeyCodes.VK_CONTROL, 0x56) }, 400); Haptics.vibrate(40); Cue.play("pasting"); "Pasting on the PC" }
            else -> {
                val skipped = sendText(text)
                Cue.play("typed")
                if (skipped > 0) "Typed. $skipped characters could not be typed (use the clipboard for those)" else "Typed on the PC"
            }
        }
    }
}
