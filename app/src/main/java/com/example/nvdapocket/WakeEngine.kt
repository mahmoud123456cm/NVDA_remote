package com.example.nvdapocket

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.os.SystemClock
import org.json.JSONArray
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException

/**
 * Silent, always-on listening (like a smart speaker). The microphone is read continuously and recognised on the phone,
 * so nothing restarts and Android never plays its "listening" beep, and the phone's volume is never touched.
 *
 * Two recognisers share the one audio stream:
 *  - a tiny "gate" that only knows the wake word (cheap, runs all the time while waiting);
 *  - a full one that takes over when the gate hears the wake word. It is first fed the last 1.5 s of audio, so
 *    "computer, select all" said in one breath works, and then runs until the sentence is finished.
 * With the wake word switched off, or in dictation, only the full recogniser runs. Every finished sentence goes to
 * VoiceEngine.onVoiceText, the same path the Android recogniser uses.
 * In the command stage a third recogniser (the "command" one) is restricted to the words that can be a command, which
 * is what makes short commands reliable with the small offline models. The open one still runs next to it, and its
 * text is used for anything outside the command vocabulary ("type hello", dictation).
 * The command vocabulary is built from the words the voice model really knows (see Lexicon and VoiceGrammar) and is
 * ready before the microphone starts, so the first words after the wake word are never lost to a slow build.
 * While one of the app's own cues (or, if chosen, the phone's speech) is playing, the audio is thrown away so the
 * phone never hears itself.
 */
object WakeEngine {
    private const val RATE = 16000
    private const val CHUNK = 1600          // 100 ms
    private const val PRE_ROLL = 24000      // 1.5 s
    private const val TRIGGER_MS = 12000L   // after the wake word, give up if no sentence ends within this time

    @Volatile private var running = false
    private var thread: Thread? = null

    private class Ring(val size: Int) {
        val d = ShortArray(size)
        var pos = 0
        var fill = 0
        fun push(src: ShortArray, n: Int) {
            for (i in 0 until n) { d[pos] = src[i]; pos = (pos + 1) % size }
            fill = minOf(size, fill + n)
        }
        fun clear() { pos = 0; fill = 0 }
        fun snapshot(): ShortArray {      // oldest to newest
            val out = ShortArray(fill)
            val start = (pos - fill + size) % size
            for (i in 0 until fill) out[i] = d[(start + i) % size]
            return out
        }
    }

    fun ensureStarted(c: Context, lang: String) {
        if (running && thread?.isAlive == true) return
        running = false
        try { thread?.join(800) } catch (_: InterruptedException) {}
        running = true
        val app = c.applicationContext
        val t = Thread { runLoop(app, lang) }
        t.name = "wake-engine"
        thread = t
        t.start()
    }

    fun stop() { running = false }

    private fun runLoop(app: Context, lang: String) {
        var model: Model? = null
        var gate: Recognizer? = null
        var free: Recognizer? = null
        var cmd: Recognizer? = null
        var agc: AutomaticGainControl? = null
        var ar: AudioRecord? = null
        var failure: String? = null
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            val modelDir = VoiceModels.dir(app, VoiceModels.forLang(lang))
            model = Model(modelDir.absolutePath)
            val full = Recognizer(model, RATE.toFloat())
            free = full

            val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) throw IOException("this phone cannot record at 16 kHz")
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, CHUNK * 2 * 4))
            ar = rec
            try { if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(rec.audioSessionId)?.also { it.enabled = true } } catch (_: Exception) {}
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IOException("the microphone could not be opened (is another app using it?)")

            val buf = ShortArray(CHUNK)
            val ring = Ring(PRE_ROLL)
            var wakeOn = true
            var wake = ""
            var ignoreSelf = true
            var lastPrefs = 0L
            var gateWord = ""
            var triggered = false
            var triggerAt = 0L
            var inGate = false
            var wasDeaf = false
            var shown = ""
            var cmdStamp = 0
            var cmdWake = ""
            var cmdBroken = false
            var openAcc = ""          // text the open recogniser finished before the command recogniser did

            fun loadPrefs() {
                val p = Store.prefs(app)
                wakeOn = p.getBoolean("wakeOn", true)
                wake = (p.getString("wake", "computer") ?: "").trim().lowercase()
                ignoreSelf = p.getBoolean("ignoreSelf", true)
            }

            fun checkWake() {
                if (wakeOn && wake.isNotEmpty() && Lexicon.available && !Lexicon.phraseKnown(wake))
                    throw IOException("the wake word \"$wake\" is not in the voice model. Choose a common word in the Voice tab, Wake word page")
            }

            /** The restricted command recogniser, rebuilt when the wake word, language or macros change. */
            fun ensureCmd(): Recognizer? {
                if (cmdBroken) return null
                val stamp = Voice.grammarStamp()
                val c = cmd
                if (c != null && cmdStamp == stamp && cmdWake == wake) return c
                try { c?.close() } catch (_: Exception) {}
                cmd = null
                return try {
                    // only words the model knows: Vosk would drop the others without a word of warning
                    val res = VoiceGrammar.build(wake, lang, Voice.macros()) { Lexicon.known(it) }
                    VoiceEngine.setMissing(res.missingWords)
                    val json = JSONArray()
                    for (p in res.phrases) json.put(p)
                    json.put("[unk]")
                    val r = Recognizer(model, RATE.toFloat(), json.toString())
                    r.setWords(true)            // word confidences, to tell a sure match from a guess
                    cmd = r; cmdStamp = stamp; cmdWake = wake
                    r
                } catch (e: Throwable) {
                    cmdBroken = true        // this model has no restricted mode: keep using the open recogniser
                    CrashLog.log("command grammar", e)
                    null
                }
            }

            loadPrefs()
            val lexOk = Lexicon.open(modelDir, VoiceGrammar.wantedWords(wake, lang, Voice.macros()))
            ConnLog.add(if (lexOk) "Voice model word list read" else "Voice model word list not available, every command word is offered")
            checkWake()
            if (!VoiceEngine.dictation) ensureCmd()      // ready before anyone speaks
            lastPrefs = SystemClock.uptimeMillis()
            rec.startRecording()

            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) throw IOException("microphone read error $n")
                if (n == 0) continue
                val now = SystemClock.uptimeMillis()

                if (now - lastPrefs > 1000) {          // settings can change while listening
                    lastPrefs = now
                    loadPrefs()
                }

                // never listen to ourselves
                val deaf = Cue.busy || (ignoreSelf && Remote.ttsBusy())
                if (deaf) {
                    if (!wasDeaf) { wasDeaf = true; gate?.reset(); full.reset(); cmd?.reset(); openAcc = ""; ring.clear(); triggered = false; inGate = false }
                    continue
                }
                wasDeaf = false

                // settings or macros changed: rebuild the command vocabulary now, while nobody is speaking
                if (!triggered && !VoiceEngine.dictation && !cmdBroken) ensureCmd()

                val gateWanted = wakeOn && wake.isNotEmpty() && !VoiceEngine.dictation && now >= VoiceEngine.awaitUntil
                if (gateWanted && (gate == null || gateWord != wake)) {
                    try { gate?.close() } catch (_: Exception) {}
                    checkWake()
                    gate = Recognizer(model, RATE.toFloat(), JSONArray().put(wake).put("[unk]").toString())
                    gateWord = wake
                }

                val status = when {
                    gateWanted && !triggered -> "Voice: silent, waiting for \"$wake\""
                    VoiceEngine.dictation -> "Voice: dictation on (say stop dictation to end)"
                    else -> "Voice: listening for your command..."
                }
                if (status != shown) { shown = status; VoiceEngine.setStatus(status) }

                val g = gate
                if (gateWanted && !triggered && g != null) {
                    if (!inGate) { inGate = true; full.reset(); g.reset(); ring.clear() }
                    ring.push(buf, n)
                    val fin = g.acceptWaveForm(buf, n)
                    val heard = if (fin) VoskJson.textOf(g.result) else VoskJson.partialOf(g.partialResult)
                    if (VoskJson.hasWake(heard, wake)) {
                        triggered = true
                        triggerAt = now
                        inGate = false
                        full.reset()
                        val pre = ring.snapshot()
                        if (full.acceptWaveForm(pre, pre.size)) full.result    // discard: it was only the lead-in
                        openAcc = ""
                        val cr = cmd
                        if (cr != null) { cr.reset(); if (cr.acceptWaveForm(pre, pre.size)) cr.result }
                        g.reset()
                    }
                } else {
                    inGate = false
                    val cr = if (VoiceEngine.dictation) null else cmd
                    if (cr != null) {
                        // command stage: restricted recogniser decides, the open one covers free text
                        val cEnd = cr.acceptWaveForm(buf, n)
                        val fEnd = full.acceptWaveForm(buf, n)
                        if (fEnd) openAcc = (openAcc + " " + VoskJson.textOf(full.result)).trim()
                        if (cEnd) {
                            val (cText, cConf) = VoskJson.textAndConf(cr.result)
                            if (!fEnd) openAcc = (openAcc + " " + VoskJson.textOf(full.finalResult)).trim()
                            val open = openAcc.trim()
                            val gated = triggered
                            full.reset(); cr.reset(); g?.reset(); ring.clear(); triggered = false; openAcc = ""
                            // every reading of the sentence, best first: the command list's, the open one's, the cleaned-up one
                            val cands = VoskJson.candidates(cText, cConf, open)
                            if (cands.isNotEmpty()) VoiceEngine.onVoiceText(cands, gated)
                        } else if (triggered && now - triggerAt > TRIGGER_MS) {
                            full.reset(); cr.reset(); g?.reset(); ring.clear(); triggered = false; openAcc = ""
                        }
                    } else {
                        val end = full.acceptWaveForm(buf, n)
                        if (end) {
                            val text = VoskJson.textOf(full.result).trim()
                            val gated = triggered
                            full.reset(); g?.reset(); ring.clear(); triggered = false
                            if (text.isNotEmpty()) VoiceEngine.onVoiceText(text, gated)
                        } else if (triggered && now - triggerAt > TRIGGER_MS) {
                            full.reset(); g?.reset(); ring.clear(); triggered = false
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            if (running) {
                failure = e.message ?: e.javaClass.simpleName
                CrashLog.log("wake engine", e)
            }
        } finally {
            running = false
            try { ar?.stop() } catch (_: Exception) {}
            try { ar?.release() } catch (_: Exception) {}
            try { gate?.close() } catch (_: Exception) {}
            try { cmd?.close() } catch (_: Exception) {}
            try { agc?.release() } catch (_: Exception) {}
            try { free?.close() } catch (_: Exception) {}
            try { model?.close() } catch (_: Exception) {}
        }
        if (failure != null) VoiceEngine.engineFailed(failure)
    }
}
