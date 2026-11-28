package com.example.nvdapocket

/**
 * Repairs words a speech recogniser got slightly wrong, so "coffee" becomes copy and "tap" becomes tab.
 * Only words the command parser does not know are touched, and only when another command word is a clear match.
 * level 0 = off, 1 = normal (careful), 2 = forgiving (accepts bigger differences).
 */
object Fuzzy {
    /** Slips that come up again and again with small speech models. */
    val aliases: Map<String, String> = mapOf(
        "coffee" to "copy", "copied" to "copy", "copies" to "copy", "copying" to "copy", "copey" to "copy",
        "taps" to "tab", "tub" to "tab", "tabs" to "tab", "tap" to "tab",
        "escaped" to "escape", "escapes" to "escape", "scape" to "escape",
        "inter" to "enter", "entered" to "enter", "enters" to "enter", "entry" to "enter",
        "spaced" to "space", "spaces" to "space",
        "deleted" to "delete", "deletes" to "delete",
        "pace" to "paste", "paced" to "paste", "pasted" to "paste", "pays" to "paste",
        "saved" to "save", "saves" to "save", "safe" to "save",
        "undone" to "undo", "redone" to "redo",
        "finds" to "find", "fine" to "find",
        "cuts" to "cut", "cat" to "cut",
        "ends" to "end", "downs" to "down", "town" to "down", "lest" to "left", "write" to "right", "light" to "right",
        "controls" to "control", "controlled" to "control", "alts" to "alt", "shifts" to "shift",
        "pages" to "page", "paige" to "page",
        "invidia" to "nvda", "nvidea" to "nvda", "envidia" to "nvda",
        "backspaced" to "backspace", "escaping" to "escape", "homes" to "home")

    /** A rough sound key (a simplified Soundex): words that sound alike get the same key. */
    fun phonetic(w: String): String {
        val s = w.lowercase().filter { it in 'a'..'z' }
        if (s.isEmpty()) return ""
        fun code(c: Char): Char = when (c) {
            'b', 'f', 'p', 'v' -> '1'
            'c', 'g', 'j', 'k', 'q', 's', 'x', 'z' -> '2'
            'd', 't' -> '3'
            'l' -> '4'
            'm', 'n' -> '5'
            'r' -> '6'
            else -> '0'
        }
        val sb = StringBuilder().append(s[0])
        var last = code(s[0])
        for (i in 1 until s.length) {
            val c = code(s[i])
            if (c != '0' && c != last) sb.append(c)
            last = c
            if (sb.length == 4) break
        }
        while (sb.length < 4) sb.append('0')
        return sb.toString()
    }

    /** Edit distance between a and b, or limit+1 as soon as it is clear it is bigger than limit. */
    fun distance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return limit + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private fun isPlainWord(w: String) = w.length >= 3 && w.all { it in 'a'..'z' }

    /** The command word closest to w, or null when none is a clear match. */
    fun nearest(w: String, targets: Collection<String>, level: Int): String? {
        if (level <= 0 || !isPlainWord(w)) return null
        val len = w.length
        val maxD = when {
            len == 3 -> 1
            len in 4..7 -> if (level >= 2) 2 else 1
            else -> if (level >= 2) 3 else 2
        }
        val wp = phonetic(w)
        class Hit(val word: String, val d: Int, val sound: Boolean)
        val hits = ArrayList<Hit>()
        for (t in targets) {
            if (t.length <= 2 || !isPlainWord(t)) continue
            val d = distance(w, t, maxD)
            if (d > maxD) continue
            val sound = phonetic(t) == wp
            // a three-letter word must also sound the same, or a one-letter slip would change the meaning
            val ok = if (len == 3) sound else (d <= 1 || sound || level >= 2)
            if (ok) hits.add(Hit(t, d, sound))
        }
        if (hits.isEmpty()) return null
        val minD = hits.minOf { it.d }
        var best = hits.filter { it.d == minD }
        if (best.size > 1) best = best.filter { it.sound }.ifEmpty { best }
        val words = best.map { it.word }.distinct()
        return if (words.size == 1) words[0] else null
    }

    /**
     * Repairs every word of text that is not in known. Returns the repaired text, or null when nothing was changed.
     * known = every word the parser understands (these are never touched), targets = the words a repair may become.
     */
    fun repairText(text: String, known: Set<String>, targets: Collection<String>, level: Int): String? {
        if (level <= 0) return null
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var changed = false
        val out = words.map { w ->
            if (w in known || w.any { it.isDigit() }) w
            else {
                val fix = aliases[w] ?: nearest(w, targets, level)
                if (fix != null && fix != w) { changed = true; fix } else w
            }
        }
        return if (changed) out.joinToString(" ") else null
    }
}
