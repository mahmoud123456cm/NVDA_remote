package com.example.nvdapocket.tabs

import android.widget.LinearLayout
import com.example.nvdapocket.MainActivity
import com.example.nvdapocket.ui.Ui

/**
 * One main tab of the app. A tab with several [pages] shows a second row of sub-tabs under the main row, and each page is
 * its own screen, so long screens are split by tabs instead of by headings.
 * MainActivity creates one panel per page, calls [buildPage] for each once, and forwards lifecycle events.
 */
abstract class Tab(protected val act: MainActivity, protected val ui: Ui) {
    /** The label in the main tab row. */
    abstract val title: String

    /** Sub-tab names. A single entry (the default) means the tab has one page and no sub-tab row is shown. */
    open val pages: List<String> get() = listOf(title)

    /** One panel per page, in the order of [pages]. Set by MainActivity before the pages are built. */
    lateinit var panels: List<LinearLayout>

    /** Single-page tabs just override this. */
    open fun build(p: LinearLayout) {}

    /** Multi-page tabs override this instead and fill the page with that index. */
    open fun buildPage(i: Int, p: LinearLayout) { build(p) }

    open fun onResume() {}
    open fun onPause() {}
    open fun onDestroy() {}
}
