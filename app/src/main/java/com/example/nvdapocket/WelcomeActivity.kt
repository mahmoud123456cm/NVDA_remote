package com.example.nvdapocket

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.example.nvdapocket.ui.Ui

/** Decides whether the welcome screen is shown. */
object Welcome {
    /**
     * Only people who have not chosen yet are asked: not those who already have a voice model, or who picked a
     * voice engine themselves. They are marked as done, so the question never comes up for them.
     */
    fun shouldShow(c: Context): Boolean {
        val p = Store.prefs(c)
        if (p.getBoolean("welcomeDone", false)) return false
        val lang = p.getString("vlang", "en") ?: "en"
        if (p.contains("vengine") || VoiceModels.installed(c, lang)) {
            p.edit().putBoolean("welcomeDone", true).apply()
            return false
        }
        return true
    }
}

/**
 * The first screen: how should voice commands listen? Download the offline voice model (recommended), or use the online
 * Android recognizer. Everything here can be changed later in the Voice tab.
 */
class WelcomeActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var downloadBtn: Button
    private var lang = "en"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        title = "Welcome to " + App.name(this)
        ui = Ui(this)
        lang = Store.prefs(this).getString("vlang", "en") ?: "en"

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16)) }
        val heading = TextView(this).apply { text = "Welcome to " + App.name(this@WelcomeActivity); textSize = 26f }
        if (Build.VERSION.SDK_INT >= 28) heading.isAccessibilityHeading = true
        col.addView(heading)
        col.addView(ui.note("You can control your PC with NVDA Remote, and give commands by voice. Before you start, choose how voice commands should listen."))

        col.addView(ui.label("Voice language"))
        val langs = VoiceModels.all
        val sp = Spinner(this)
        sp.contentDescription = "Voice language"
        sp.adapter = ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, langs.map { it.label })
        sp.setSelection(maxOf(0, langs.indexOfFirst { it.lang == lang }))
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                lang = langs[pos].lang
                downloadBtn.text = downloadLabel()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        col.addView(sp)

        col.addView(ui.label("Offline voice model (recommended)"))
        col.addView(ui.note("Download it once. Listening is then silent and private, works without internet, and never beeps or restarts. Best on Wi-Fi."))
        downloadBtn = ui.button(downloadLabel()) { download() }
        col.addView(downloadBtn)

        col.addView(ui.label("Online recognizer"))
        col.addView(ui.note("Nothing to download, but on most phones it needs an internet connection, restarts every few seconds and may beep."))
        col.addView(ui.button("Use the online recognizer") { choose("android") })

        col.addView(ui.label("Not sure yet?"))
        col.addView(ui.button("Not now") { choose(null) })
        col.addView(ui.note("You can change all of this later in the Voice tab."))

        setContentView(ScrollView(this).apply { addView(col) })
        if (Build.VERSION.SDK_INT >= 35) {
            val root = findViewById<View>(android.R.id.content)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
                insets
            }
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
    }

    private fun downloadLabel() = "Download the voice model (about ${VoiceModels.forLang(lang).mb} MB)"

    /** Saves the choice and goes back to the app, which rebuilds itself so every screen shows it. */
    private fun choose(engine: String?) {
        val p = Store.prefs(this)
        val e = p.edit().putString("vlang", lang).putBoolean("welcomeDone", true).putBoolean("welcomeRefresh", true)
        if (engine != null) e.putString("vengine", engine)
        e.apply()
        Voice.lang = lang
        // opened from Settings while voice is listening: restart it so the new choice takes effect
        if (VoiceEngine.on) { VoiceEngine.stop(false); VoiceEngine.start() }
        finish()
    }

    private fun download() {
        val info = VoiceModels.forLang(lang)
        val tv = TextView(this).apply {
            text = "Starting..."; setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        var task: VoiceModels.Task? = null
        val dlg = AlertDialog.Builder(this).setTitle("Downloading the voice model").setView(tv).setCancelable(false)
            .setNegativeButton("Cancel") { _, _ -> task?.cancel() }.create()
        dlg.show()
        task = VoiceModels.download(this, info,
            { line -> runOnUiThread { tv.text = line } },
            { err -> runOnUiThread {
                try { dlg.dismiss() } catch (_: Exception) {}
                if (err == null) {
                    ui.toast("Voice model installed")
                    choose("silent")
                } else if (err != "Cancelled") {
                    AlertDialog.Builder(this).setTitle("Download failed")
                        .setMessage("$err\n\nYou can try again, or use the online recognizer.")
                        .setPositiveButton("Close", null).show()
                }
            } })
    }
}
