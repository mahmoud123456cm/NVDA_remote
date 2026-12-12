package com.example.nvdapocket

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.nvdapocket.tabs.ConnectTab
import com.example.nvdapocket.tabs.ControlTab
import com.example.nvdapocket.tabs.NvdaTab
import com.example.nvdapocket.tabs.SettingsTab
import com.example.nvdapocket.tabs.Tab
import com.example.nvdapocket.tabs.VoiceTab
import com.example.nvdapocket.ui.Ui

/**
 * The shell of the app: the Connect/Mute header, the tab strip, intents from the quick tile, and lifecycle
 * forwarding. Each screen lives in its own class under tabs/.
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    lateinit var prefs: SharedPreferences
        private set
    private lateinit var ui: Ui
    private lateinit var status: TextView
    private lateinit var connectBtn: Button
    private lateinit var muteBtn: Button
    private lateinit var content: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var mainBox: LinearLayout     // the row(s) of main tabs
    private lateinit var subBox: LinearLayout      // the row(s) of sub-tabs of the shown main tab
    private val tabs = mutableListOf<Tab>()
    private val mainBtns = mutableListOf<Button>()
    private val subBtns = mutableListOf<Button>()
    private var curTab = -1
    private val curPage = HashMap<Int, Int>()      // the page last shown in each main tab

    private lateinit var connectTab: ConnectTab
    private lateinit var voiceTab: VoiceTab
    private lateinit var settingsTab: SettingsTab

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Store.prefs(this)
        ui = Ui(this)
        Remote.initTts(this)
        Voice.init(this)
        Remote.ttsRate = prefs.getFloat("rate", 1f)
        Remote.ttsPitch = prefs.getFloat("pitch", 1f)
        Remote.applyTts()
        Voice.lang = prefs.getString("vlang", "en") ?: "en"
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        migrateOldConnection()

        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        applySystemBarInsets(outer)
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(8), ui.dp(8), ui.dp(8), 0) }
        status = TextView(this).apply { textSize = 16f; setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8)) }
        showStatus(Remote.lastStatus)
        connectBtn = Button(this).apply { text = "Connect"; isAllCaps = false }
        connectBtn.setOnClickListener {
            if (Remote.active) { Remote.stop(this); updateUi() } else connectTab.connectFromFields()
        }
        muteBtn = Button(this).apply { text = "Mute speech"; isAllCaps = false }
        muteBtn.setOnClickListener { Remote.toggleMute(); updateUi() }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(connectBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(muteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        header.addView(top)
        outer.addView(header)

        connectTab = ConnectTab(this, ui)
        voiceTab = VoiceTab(this, ui)
        settingsTab = SettingsTab(this, ui)
        tabs.add(connectTab)
        tabs.add(ControlTab(this, ui))
        tabs.add(NvdaTab(this, ui))
        tabs.add(voiceTab)
        tabs.add(settingsTab)

        // Two fixed rows, never in a scroller, so a swipe can't push Connect or Settings off screen: the main tabs, and under
        // them the sub-tabs (pages) of the main tab that is shown. A main tab with one page has no sub-tab row.
        mainBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(6), ui.dp(4), ui.dp(6), 0) }
        tabs.forEachIndexed { i, t -> mainBtns.add(ui.tabButton(t.title, i, tabs.size) { showTab(i) }) }
        ui.fillRows(mainBox, mainBtns, ui.tabsPerRow(tabs.size))
        outer.addView(mainBox)
        subBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(6), 0, ui.dp(6), 0) }
        outer.addView(subBox)

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroller = ScrollView(this).apply { addView(content) }
        outer.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(outer)

        for (t in tabs) {
            // one panel per page; the pane title makes TalkBack say the page's name when it appears
            val panels = t.pages.map { name ->
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
                    ui.spaced(this)
                    visibility = View.GONE
                    if (Build.VERSION.SDK_INT >= 28) accessibilityPaneTitle = name
                    content.addView(this)
                }
            }
            t.panels = panels
            panels.forEachIndexed { idx, panel -> t.buildPage(idx, panel) }
        }
        showTab(1)
        updateUi()

        if (CrashLog.consumeCrashFlag(this)) ui.toast("The app closed unexpectedly last time. See Settings, Help.")
        if (prefs.getBoolean("auto", false) && !Remote.active) connectTab.connectLast()
        handleIntent(intent)
        val fromTile = intent?.getBooleanExtra("connect_last", false) == true || intent?.getBooleanExtra("start_voice", false) == true
        if (!fromTile && Welcome.shouldShow(this)) {
            // first run: ask how voice commands should listen (the update check waits until this has been answered)
            startActivity(Intent(this, WelcomeActivity::class.java))
        } else if (!fromTile && prefs.getBoolean("autoUpdate", true)) {
            // look for a new build once in a while, but not when the app was only opened by a tile
            Updater.autoCheck(this)
        }
    }

    /** With target SDK 35 Android draws apps edge to edge, so keep the content clear of the system bars and keyboard. */
    private fun applySystemBarInsets(root: LinearLayout) {
        if (Build.VERSION.SDK_INT < 35) return
        root.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }
        window.insetsController?.setSystemBarsAppearance(
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }

    /** Older versions saved a single connection; turn it into a profile. */
    private fun migrateOldConnection() {
        val oldHost = prefs.getString("host", "") ?: ""
        if (Store.profiles(this).isEmpty() && oldHost.isNotEmpty()) {
            Store.saveProfiles(this, listOf(Store.Profile("Default", oldHost,
                (prefs.getString("port", "6837") ?: "6837").toIntOrNull() ?: 6837,
                prefs.getString("key", "") ?: "", prefs.getBoolean("trust", false))))
            prefs.edit().putString("last", "Default").apply()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("connect_last", false) == true) {
            i.removeExtra("connect_last")
            if (!Remote.active) connectTab.connectLast()
            handler.postDelayed({ moveTaskToBack(true) }, 500)
        }
        if (i?.getBooleanExtra("start_voice", false) == true) {
            i.removeExtra("start_voice")
            // the tile brought the app forward so the microphone may start; then it steps back again
            if (voiceTab.startFromOutside()) handler.postDelayed({ moveTaskToBack(true) }, 600)
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("welcomeRefresh", false)) {
            // the welcome screen changed the voice language or engine: rebuild the screens so they show it
            prefs.edit().remove("welcomeRefresh").apply()
            recreate()
            return
        }
        Remote.statusListener = { s -> showStatus(s); updateUi() }
        showStatus(Remote.lastStatus)
        updateUi()
        tabs.forEach { it.onResume() }
    }

    override fun onPause() {
        Remote.statusListener = null
        tabs.forEach { it.onPause() }
        super.onPause()
    }

    override fun onDestroy() {
        tabs.forEach { it.onDestroy() }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        voiceTab.onPermissionResult(requestCode, grantResults)
    }

    // ---------- used by the tabs ----------
    /** Shows a main tab on the page that was last open in it. */
    fun showTab(i: Int) = showPage(i, curPage[i] ?: 0)

    /** Shows page [page] of main tab [i]. */
    fun showPage(i: Int, page: Int) {
        val t = tabs[i]
        val pg = page.coerceIn(0, t.pages.size - 1)
        curPage[i] = pg
        if (i != curTab) buildSubTabs(i)
        curTab = i
        tabs.forEachIndexed { ti, tab ->
            tab.panels.forEachIndexed { pi, p -> p.visibility = if (ti == i && pi == pg) View.VISIBLE else View.GONE }
        }
        mainBtns.forEachIndexed { idx, b -> ui.styleTab(b, idx == i) }
        subBtns.forEachIndexed { idx, b -> ui.styleTab(b, idx == pg) }
        scroller.scrollTo(0, 0)
    }

    private fun buildSubTabs(i: Int) {
        val names = tabs[i].pages
        subBtns.clear()
        if (names.size <= 1) { subBox.removeAllViews(); subBox.visibility = View.GONE; return }
        names.forEachIndexed { idx, name -> subBtns.add(ui.tabButton(name, idx, names.size) { showPage(i, idx) }) }
        ui.fillRows(subBox, subBtns, ui.tabsPerRow(names.size))
        subBox.visibility = View.VISIBLE
    }

    fun setStatusText(s: String) = showStatus(s)

    private fun showStatus(s: String) {
        status.text = s
        ui.styleBanner(status, s)
    }

    fun updateUi() {
        connectBtn.text = if (Remote.active) "Disconnect" else "Connect"
        muteBtn.text = if (Remote.speak) "Mute speech" else "Unmute speech"
        settingsTab.syncSpeak()
    }

    // ---------- volume keys as Up / Down arrows ----------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        VolKeys.handle(this, event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        VolKeys.handle(this, event) || super.onKeyUp(keyCode, event)
}
