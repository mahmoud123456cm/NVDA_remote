package com.example.nvdapocket

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Everything about the phone's text-to-speech: the engine, the voice, speed and pitch, and the queue of speech from the PC. */
object SpeechOutput {
    @Volatile private var _enabled = true
    val enabled: Boolean get() = _enabled
    var rate = 1f
    var pitch = 1f

    /** Called on the main thread when a (new) speech engine has finished starting. */
    var listener: (() -> Unit)? = null

    private var appCtx: Context? = null
    private val speaker = Executors.newSingleThreadExecutor()   // speech runs here so a slow engine can never stall reading from the server
    private val pending = AtomicInteger(0)
    private const val MAX_BACKLOG = 5                            // beyond this, old queued speech is dropped so you hear the latest text
    private val ui = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var gen = 0               // bumps each time the engine is recreated, so a late start-up callback of an old one is ignored
    private var engineId: String? = null        // package name of the chosen engine, null = the system default
    private var voiceId: String? = null         // chosen voice, null = the engine's default

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        if (tts == null) {
            val p = Store.prefs(app)
            engineId = p.getString("ttsEngine", null)?.ifEmpty { null }
            voiceId = p.getString("ttsVoice", null)?.ifEmpty { null }
            create()
        }
    }

    /** (Re)creates the speech engine from the saved choice. This is what makes a new engine or voice take effect. */
    private fun create() {
        val app = appCtx ?: return
        val g = ++gen
        ready = false
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        val initListener = TextToSpeech.OnInitListener { st ->
            if (g == gen) {
                ready = st == TextToSpeech.SUCCESS
                if (ready) {
                    applyRatePitch(); applyVoice()
                    try {
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            private fun done(id: String?) { if (id != null && id.startsWith("pc") && pending.get() > 0) pending.decrementAndGet() }
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) = done(utteranceId)
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) = done(utteranceId)
                            override fun onError(utteranceId: String?, errorCode: Int) = done(utteranceId)
                            override fun onStop(utteranceId: String?, interrupted: Boolean) = done(utteranceId)
                        })
                    } catch (e: Exception) { CrashLog.log("tts listener", e) }
                    ui.post { listener?.invoke() }
                }
                else if (engineId != null) ui.post { fallBackToDefaultEngine() }   // the chosen engine would not start
            }
        }
        val eng = engineId
        tts = try {
            if (eng == null) TextToSpeech(app, initListener) else TextToSpeech(app, initListener, eng)
        } catch (e: Exception) { CrashLog.log("tts", e); null }
    }

    private fun fallBackToDefaultEngine() {
        val c = appCtx ?: return
        ConnLog.add("The chosen speech engine would not start, using the system default")
        engineId = null; voiceId = null
        Store.prefs(c).edit().remove("ttsEngine").remove("ttsVoice").apply()
        create()
    }

    private fun applyVoice() {
        val name = voiceId ?: return
        try { tts?.voices?.firstOrNull { it.name == name }?.let { tts?.setVoice(it) } } catch (e: Exception) { CrashLog.log("tts voice", e) }
    }

    fun applyRatePitch() { tts?.setSpeechRate(rate); tts?.setPitch(pitch) }

    /** True while the phone is speaking. */
    fun isBusy(): Boolean = try { tts?.isSpeaking == true } catch (_: Exception) { false }

    fun isReady() = ready
    fun engineName(): String? = engineId
    fun voiceName(): String? = voiceId

    /** Installed speech engines as (package, label). */
    fun engines(): List<Pair<String, String>> = try {
        tts?.engines?.map { it.name to it.label } ?: emptyList()
    } catch (e: Exception) { CrashLog.log("tts engines", e); emptyList() }

    fun currentEngineLabel(): String {
        val e = engineId ?: try { tts?.defaultEngine } catch (_: Exception) { null }
        return engines().firstOrNull { it.first == e }?.second ?: (e ?: "System default")
    }

    /** null = the system default engine. */
    fun setEngine(pkg: String?) {
        val c = appCtx ?: return
        engineId = pkg; voiceId = null
        val ed = Store.prefs(c).edit().remove("ttsVoice")
        if (pkg == null) ed.remove("ttsEngine") else ed.putString("ttsEngine", pkg)
        ed.apply()
        create()
    }

    /** The voices of the running engine (empty until it has finished starting). */
    fun voices(): List<Voice> = try {
        tts?.voices?.sortedWith(compareBy({ it.locale.displayName }, { it.name })) ?: emptyList()
    } catch (e: Exception) { CrashLog.log("tts voices", e); emptyList() }

    /** null = the engine's default voice. */
    fun setVoice(name: String?) {
        val c = appCtx ?: return
        voiceId = name
        val ed = Store.prefs(c).edit()
        if (name == null) ed.remove("ttsVoice") else ed.putString("ttsVoice", name)
        ed.apply()
        if (name == null) create() else applyVoice()   // there is no way to unset a voice, so go back to the engine default by restarting it
    }

    /** Restarts the speech engine, for example after the user changed the default in Android's own settings. */
    fun restart() { create() }

    fun setEnabled(on: Boolean) { _enabled = on; if (!on) tts?.stop() }

    fun stopSpeaking() { tts?.stop() }

    /** Speaks on the phone (gesture practice, voice-cue fallbacks). flush = cut off anything still being spoken. */
    fun say(msg: String, flush: Boolean = false) {
        if (ready) tts?.speak(msg, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "local")
    }

    /** Speaks text from the PC on its own thread, unless muted. If the engine falls behind, older waiting speech is dropped. */
    fun speakFromPc(t: String) {
        if (!enabled || !ready) return
        speaker.execute {
            try {
                val e = tts ?: return@execute
                val behind = pending.get() >= MAX_BACKLOG
                if (behind) pending.set(0)
                pending.incrementAndGet()
                e.speak(t, if (behind) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "pc" + System.nanoTime())
            } catch (ex: Exception) { CrashLog.log("speak", ex) }
        }
    }

    /** The PC asked to cancel its speech. */
    fun cancelPcSpeech() {
        if (ready) speaker.execute { try { pending.set(0); tts?.stop() } catch (_: Exception) {} }
    }
}
