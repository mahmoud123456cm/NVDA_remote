package com.example.nvdapocket.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.example.nvdapocket.Voice

/** Small helpers for building the screens in code, shared by every tab. */
class Ui(val act: Activity) {
    fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()
    fun toast(m: String) = Toast.makeText(act, m, Toast.LENGTH_SHORT).show()

    fun label(t: String) = TextView(act).apply { text = t; textSize = 16f; setPadding(0, dp(12), 0, dp(4)) }
    fun note(t: String) = TextView(act).apply { text = t }

    fun field(hint: String, value: String, numeric: Boolean = false) = EditText(act).apply {
        this.hint = hint; setText(value); setSingleLine(); contentDescription = hint
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
    }

    fun check(t: String, on: Boolean) = CheckBox(act).apply { text = t; isChecked = on }

    fun button(t: String, onClick: () -> Unit) = Button(act).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick() }
    }

    fun row(vararg v: View) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEach { addView(it, LinearLayout.LayoutParams(0, dp(56), 1f)) }
    }

    fun grid(p: LinearLayout, items: List<Pair<String, String>>, per: Int) {
        var i = 0
        while (i < items.size) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in i until minOf(i + per, items.size)) {
                val (l, a) = items[j]
                r.addView(button(l) { Voice.run(a, false) }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, dp(56), 1f))
            }
            p.addView(r); i += per
        }
    }

    fun seekRow(p: LinearLayout, max: Int, progress: Int, fmt: (Int) -> String, onChange: (Int) -> Unit) {
        val tv = TextView(act).apply { text = fmt(progress) }
        val sb = SeekBar(act).apply { this.max = max; this.progress = progress }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { tv.text = fmt(v); onChange(v) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        p.addView(tv); p.addView(sb)
    }

    fun askText(title: String, hint: String, onOk: (String) -> Unit) {
        val et = EditText(act); et.hint = hint
        AlertDialog.Builder(act).setTitle(title).setView(et)
            .setPositiveButton("Save") { _, _ -> val t = et.text.toString().trim(); if (t.isNotEmpty()) onOk(t) }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------- navigation ----------

    /**
     * A flat tab button. TalkBack reads it as "Name, 2 of 5, tab, selected": the role and the selected state are set on the
     * node itself, so nothing depends on how the button looks.
     */
    fun tabButton(text: String, index: Int, count: Int, onClick: () -> Unit): Button = Button(act).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        maxLines = 2
        minHeight = dp(48); minimumHeight = dp(48)
        minWidth = 0; minimumWidth = 0
        setPadding(dp(2), dp(4), dp(2), dp(4))
        contentDescription = "$text, ${index + 1} of $count"
        setOnClickListener { onClick() }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isSelected = host.isSelected
                info.extras.putCharSequence("AccessibilityNodeInfo.roleDescription", "tab")
            }
        }
        styleTab(this, false)
    }

    /** Selected tabs are filled dark with white bold text, the others light with dark text (both well above the contrast minimum). */
    fun styleTab(b: Button, selected: Boolean) {
        b.isSelected = selected
        val shape = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(if (selected) 0xFF0D47A1.toInt() else 0xFFE3E6EA.toInt())
        }
        b.background = RippleDrawable(ColorStateList.valueOf(0x33000000), shape, null)
        b.stateListAnimator = null
        b.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFF14181F.toInt())
        b.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** Lays the buttons out in rows of [perRow] (equal widths, the last row padded) inside a vertical container. */
    fun fillRows(box: LinearLayout, buttons: List<Button>, perRow: Int) {
        box.removeAllViews()
        var i = 0
        while (i < buttons.size) {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in i until i + perRow) {
                val child: View = if (j < buttons.size) buttons[j] else View(act)
                r.addView(child, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
            box.addView(r)
            i += perRow
        }
    }

    /** How many tab buttons fit in a row: fewer when the user has made the system font large. */
    fun tabsPerRow(count: Int): Int = if (act.resources.configuration.fontScale > 1.3f) minOf(count, 3) else minOf(count, 5)

    /** Colours the status line: green connected, amber trying, red when a certificate problem stopped it, grey otherwise. */
    fun styleBanner(tv: TextView, status: String) {
        val bg: Int; val fg: Int
        when {
            status.startsWith("Connected") -> { bg = 0xFFC8E6C9.toInt(); fg = 0xFF1B5E20.toInt() }
            status.contains("certificate", ignoreCase = true) -> { bg = 0xFFFFCDD2.toInt(); fg = 0xFF8E0000.toInt() }
            status.startsWith("Connecting") || status.startsWith("Connection lost") -> { bg = 0xFFFFE0B2.toInt(); fg = 0xFF4E2A00.toInt() }
            else -> { bg = 0xFFECEFF1.toInt(); fg = 0xFF1C2127.toInt() }
        }
        tv.background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(bg) }
        tv.setTextColor(fg)
    }

    /** Puts a little space between the children of a vertical page, so buttons and fields do not touch. */
    fun spaced(p: LinearLayout, gapDp: Int = 4) {
        p.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        p.dividerDrawable = GradientDrawable().apply { setSize(1, dp(gapDp)); setColor(0) }
    }
}
