package com.example.nvdapocket

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** The offline speech models (Vosk) used for silent wake-word listening: where they come from, and download/unpack/delete. */
object VoiceModels {
    /** large = the bigger, more accurate model of a language (only English has one). */
    class Info(val lang: String, val label: String, val url: String, val dir: String, val mb: Int, val large: Boolean = false)

    val all = listOf(
        Info("en", "English", "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", "vosk-model-small-en-us-0.15", 40),
        Info("en", "English (larger, more accurate)", "https://alphacephei.com/vosk/models/vosk-model-en-us-0.22-lgraph.zip", "vosk-model-en-us-0.22-lgraph", 128, true),
        Info("fr", "Français", "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip", "vosk-model-small-fr-0.22", 41),
        Info("ar", "العربية (Tunisian)", "https://alphacephei.com/vosk/models/vosk-model-small-ar-tn-0.1-linto.zip", "vosk-model-small-ar-tn-0.1-linto", 158))

    /** The models offered for a language: small first, then the larger one if there is one. */
    fun variants(l: String): List<Info> = all.filter { it.lang == l }.ifEmpty { listOf(all[0]) }

    /** The model the user asked for (the small one unless they chose the larger one). */
    fun preferred(c: Context, l: String): Info {
        val large = Store.prefs(c).getBoolean("vlarge_$l", false)
        return variants(l).firstOrNull { it.large == large } ?: variants(l)[0]
    }

    fun setPreferLarge(c: Context, l: String, large: Boolean) { Store.prefs(c).edit().putBoolean("vlarge_$l", large).apply() }

    /** The model to listen with: the preferred one if it is installed, otherwise any installed one of the language. */
    fun current(c: Context, l: String): Info {
        val p = preferred(c, l)
        if (isInstalled(c, p)) return p
        return variants(l).firstOrNull { isInstalled(c, it) } ?: p
    }

    private fun root(c: Context) = File(c.applicationContext.filesDir, "vosk")
    fun dir(c: Context, i: Info) = File(root(c), i.dir)

    fun isInstalled(c: Context, i: Info): Boolean {
        val d = dir(c, i)
        return File(d, "am").isDirectory && File(d, "conf").isDirectory
    }

    /** True when any model of this language is installed. */
    fun installed(c: Context, lang: String): Boolean = variants(lang).any { isInstalled(c, it) }

    fun delete(c: Context, i: Info) { try { dir(c, i).deleteRecursively() } catch (_: Exception) {} }

    class Task { @Volatile var cancelled = false; fun cancel() { cancelled = true } }

    /** Downloads and unpacks a model on its own thread. progress gets a readable line, done gets null on success or the error text. Both are called from that thread. */
    fun download(c: Context, info: Info, progress: (String) -> Unit, done: (String?) -> Unit): Task {
        val app = c.applicationContext
        val t = Task()
        Thread {
            var err: String? = null
            val tmp = File(app.cacheDir, "voskmodel.zip")
            val staging = File(root(app), info.dir + ".part")
            try {
                root(app).mkdirs()
                val conn = URL(info.url).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} from ${info.url}")
                val total = conn.contentLengthLong
                conn.inputStream.use { ins ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var got = 0L
                        var lastUi = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            if (t.cancelled) throw IOException("Cancelled")
                            out.write(buf, 0, n)
                            got += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 500) {
                                lastUi = now
                                progress("Downloading: " + (got / 1_000_000) + (if (total > 0) " of " + (total / 1_000_000) else "") + " MB")
                            }
                        }
                    }
                }
                progress("Unpacking...")
                staging.deleteRecursively()
                staging.mkdirs()
                val base = staging.canonicalPath + File.separator
                ZipInputStream(BufferedInputStream(FileInputStream(tmp))).use { zin ->
                    var e = zin.nextEntry
                    while (e != null) {
                        if (t.cancelled) throw IOException("Cancelled")
                        val out = File(staging, e.name)
                        if (!out.canonicalPath.startsWith(base)) throw IOException("The download contains an unsafe file name")
                        if (e.isDirectory) out.mkdirs()
                        else { out.parentFile?.mkdirs(); FileOutputStream(out).use { zin.copyTo(it) } }
                        zin.closeEntry()
                        e = zin.nextEntry
                    }
                }
                val inner = File(staging, info.dir)           // the zip holds one folder named like the model
                val src = if (inner.isDirectory) inner else staging
                val target = dir(app, info)
                target.deleteRecursively()
                if (!src.renameTo(target)) throw IOException("Could not move the model into place")
                staging.deleteRecursively()
                if (!isInstalled(app, info)) throw IOException("The download does not look like a voice model")
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
                if (!t.cancelled) CrashLog.log("model download", e)
                try { staging.deleteRecursively() } catch (_: Exception) {}
            } finally {
                try { tmp.delete() } catch (_: Exception) {}
            }
            done(err)
        }.start()
        return t
    }
}
