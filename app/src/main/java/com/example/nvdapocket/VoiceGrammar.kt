package com.example.nvdapocket

/**
 * Builds the list of phrases the offline recogniser is limited to. Vosk silently throws away every word that is not in
 * the voice model's word list, which used to leave commands that could never be heard. So each command is offered in
 * several spoken forms ("nvda", "n v d a", "insert"), only the forms the model knows are used, and a command with no
 * usable form is reported so it can be shown to the user.
 */
object VoiceGrammar {
    /** phrases = what the recogniser may hear; missingWords = command words the model does not know. */
    class Result(val phrases: List<String>, val missingWords: List<String>)

    private enum class Role { KEY, MOD, STAND }
    private class Group(val alts: List<String>, val role: Role, val report: Boolean = true, val meaning: String = "")

    private fun groups(lang: String, macros: List<Store.Macro>): List<Group> {
        val g = ArrayList<Group>()
        fun one(role: Role, report: Boolean, vararg alts: String) { g.add(Group(alts.toList(), role, report)) }
        // the user's own macro phrases
        for (m in macros) for (p in listOf(m.name) + m.phrases()) {
            val t = p.trim().lowercase()
            if (t.isNotEmpty()) g.add(Group(listOf(t), Role.STAND))
        }
        if (lang == "fr" || lang == "ar") {
            val list = if (lang == "fr") Voice.fr else Voice.ar
            val standMeanings = Symbols.allNames + Voice.appCommandPhrases
            for ((spoken, meaning) in list) {
                val first = meaning.trim().split(' ').firstOrNull().orEmpty()
                when {
                    meaning.isBlank() || meaning.contains(' ') || meaning in standMeanings -> g.add(Group(listOf(spoken), Role.STAND))
                    Voice.modWords.containsKey(first) -> g.add(Group(listOf(spoken), Role.MOD, meaning = meaning))
                    else -> g.add(Group(listOf(spoken), Role.KEY))
                }
            }
            return g
        }
        // ---- English ----
        one(Role.KEY, true, "enter", "return"); one(Role.KEY, true, "tab"); one(Role.KEY, true, "escape", "esc")
        one(Role.KEY, true, "space", "spacebar", "space bar"); one(Role.KEY, true, "backspace", "back space")
        one(Role.KEY, true, "delete", "del")
        for (d in listOf("up", "down", "left", "right", "home", "end")) one(Role.KEY, true, d)
        one(Role.KEY, true, "page up", "pageup"); one(Role.KEY, true, "page down", "pagedown")
        one(Role.KEY, true, "caps lock", "capslock"); one(Role.KEY, true, "menu", "context menu", "applications")
        one(Role.KEY, true, "print screen")
        one(Role.KEY, true, "numpad plus", "num pad plus", "number pad plus", "keypad plus")
        one(Role.KEY, true, "numpad minus", "num pad minus", "number pad minus", "keypad minus")
        for (c in 'a'..'z') one(Role.KEY, false, c.toString())
        for (w in Voice.nato.keys) one(Role.KEY, false, w)
        for (w in Voice.numWords.keys.filter { it != "eleven" && it != "twelve" }) one(Role.KEY, false, w)
        for (n in 1..12) one(Role.KEY, false, "f " + (Voice.numWords.entries.firstOrNull { it.value == n }?.key ?: n.toString()))
        one(Role.MOD, true, "control", "ctrl"); one(Role.MOD, true, "alt"); one(Role.MOD, true, "shift")
        one(Role.MOD, true, "windows", "windows key", "win")
        one(Role.MOD, true, "nvda", "n v d a", "nvidia", "insert")
        // symbols and punctuation
        for (sym in Symbols.all) g.add(Group(sym.names, Role.STAND))
        // everything that is a command on its own
        for (p in Voice.builtinPhrases()) {
            // "nvda menu" can also be said as the letters: "n v d a menu"
            if (p.startsWith("nvda ")) one(Role.STAND, true, p, "n v d a " + p.substring(5))
            else one(Role.STAND, !(p.contains("ctrl") || p == "send sas"), p)
        }
        return g
    }

    private fun wordsIn(phrase: String) = phrase.trim().lowercase().split(' ').filter { it.isNotEmpty() }

    /** Every word that may appear in the vocabulary, so the model's word list only has to be read once. */
    fun wantedWords(wake: String, lang: String, macros: List<Store.Macro>): Set<String> {
        val s = HashSet<String>()
        for (g in groups(lang, macros)) for (a in g.alts) s.addAll(wordsIn(a))
        s.addAll(wordsIn(wake)); s.add("times")
        return s
    }

    fun build(wake: String, lang: String, macros: List<Store.Macro>, known: (String) -> Boolean): Result {
        val out = LinkedHashSet<String>()
        val missing = LinkedHashSet<String>()
        fun ok(p: String): Boolean { val ws = wordsIn(p); return ws.isNotEmpty() && ws.all { known(it) } }

        val gs = groups(lang, macros)
        val survivors = ArrayList<List<String>>(gs.size)
        for (g in gs) {
            val good = g.alts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().filter { ok(it) }
            survivors.add(good)
            out.addAll(good)
            if (good.isEmpty() && g.report) wordsIn(g.alts.first()).firstOrNull { !known(it) }?.let { missing.add(it) }
        }
        val w = wake.trim().lowercase()
        if (w.isNotEmpty()) { if (ok(w)) out.add(w) else wordsIn(w).firstOrNull { !known(it) }?.let { missing.add(it) } }

        val mods = ArrayList<String>(); val keys = ArrayList<String>(); val triple = ArrayList<String>()
        val baseMods = ArrayList<String>()
        val namedTriple = setOf("enter", "tab", "escape", "space", "backspace", "delete", "up", "down", "left", "right",
            "home", "end", "page up", "page down")
        val baseMeanings = setOf("control", "alt", "shift", "windows")
        gs.forEachIndexed { i, g ->
            val sv = survivors[i]
            if (sv.isEmpty()) return@forEachIndexed
            when (g.role) {
                Role.MOD -> {
                    mods.addAll(sv)
                    val isBase = if (lang == "en") g.alts.first() in baseMeanings || g.alts.first() == "windows"
                                 else g.meaning in baseMeanings
                    if (isBase) baseMods.add(sv.first())
                }
                Role.KEY -> {
                    keys.addAll(sv)
                    val a = g.alts.first()
                    val plain = lang != "en" || a.length == 1 || a in namedTriple || a.startsWith("f ") || Voice.numWords.containsKey(a)
                    if (plain && !Voice.nato.containsKey(a)) triple.addAll(sv)
                }
                Role.STAND -> {}
            }
        }
        // the keys that need no Shift can follow a modifier too (control slash)
        if (lang == "en") for (sym in Symbols.all.filter { !it.shift }) {
            val name = sym.names.firstOrNull { ok(it) } ?: continue
            keys.add(name)
        }
        val m1 = mods.distinct().take(8)
        val k1 = keys.distinct()
        for (m in m1) for (k in k1) out.add("$m $k")
        val bm = baseMods.distinct()
        val k3 = triple.distinct()
        for (a in bm) for (b in bm) if (a != b) for (k in k3) out.add("$a $b $k")

        if (lang == "en" && known("times")) {
            val nums = listOf("two", "three", "four", "five", "six", "seven", "eight", "nine", "ten").filter { known(it) }
            val navs = listOf("up", "down", "left", "right", "tab", "enter", "backspace", "delete", "page up", "page down").filter { ok(it) }
            for (n in nums) for (k in navs) { out.add("$k $n"); out.add("$k $n times") }
        }
        return Result(out.toList(), missing.toList())
    }
}
