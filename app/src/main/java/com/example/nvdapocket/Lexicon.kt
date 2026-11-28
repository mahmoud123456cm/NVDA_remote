package com.example.nvdapocket

import java.io.File

/**
 * The words a voice model knows (its graph/words.txt). A word that is not in this list can never be recognised, and
 * Vosk drops such words from a command list without a word of warning, so the app checks the list itself.
 */
object Lexicon {
    private var file: File? = null
    private val cache = HashMap<String, Boolean>()
    @Volatile var available = false
        private set

    /**
     * Reads the model's word list once and remembers which of the wanted words it holds.
     * Returns false (and checks nothing later) when the list is missing or looks unusable.
     */
    fun open(modelDir: File, wanted: Collection<String>): Boolean {
        cache.clear(); file = null; available = false
        val f = listOf(File(modelDir, "graph/words.txt"), File(modelDir, "words.txt")).firstOrNull { it.isFile } ?: return false
        val want = HashSet<String>()
        for (w in wanted) { val k = w.trim().lowercase(); if (k.isNotEmpty()) want.add(k) }
        var found = 0
        try {
            f.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val sp = line.indexOf(' ')
                    val w = (if (sp > 0) line.substring(0, sp) else line).lowercase()
                    if (w in want && cache.put(w, true) == null) found++
                }
            }
        } catch (_: Exception) { return false }
        // none of hundreds of common words found: the file is not what we expect, so do not trust it
        if (found == 0) { cache.clear(); return false }
        for (w in want) if (!cache.containsKey(w)) cache[w] = false
        file = f
        available = true
        return true
    }

    /** True when the model knows the word (always true when no word list could be read). */
    fun known(word: String): Boolean {
        if (!available) return true
        val k = word.trim().lowercase()
        if (k.isEmpty()) return false
        cache[k]?.let { return it }
        val r = scanFor(k)
        cache[k] = r
        return r
    }

    fun phraseKnown(p: String): Boolean = p.trim().split(' ').filter { it.isNotEmpty() }.all { known(it) }

    private fun scanFor(w: String): Boolean {
        val f = file ?: return true
        return try {
            f.bufferedReader().useLines { lines ->
                lines.any { line ->
                    val sp = line.indexOf(' ')
                    (if (sp > 0) line.substring(0, sp) else line).lowercase() == w
                }
            }
        } catch (_: Exception) { true }
    }

    fun close() { cache.clear(); file = null; available = false }
}
