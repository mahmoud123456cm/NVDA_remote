package com.example.nvdapocket

/**
 * Punctuation and symbol keys you can say, such as "left bracket", "slash", "backslash" or "question mark".
 * vk is the Windows virtual-key code of the key; shift says the character needs Shift held (a parenthesis is Shift+9).
 * Names are tried longest first, so "left square bracket" wins over "left". The first name of each symbol is the one
 * the voice recogniser is offered; the others are alternatives the parser also understands.
 */
object Symbols {
    class Sym(val id: Int, val ch: Char, val vk: Int, val shift: Boolean, val names: List<String>)

    private val table = ArrayList<Sym>()
    private fun s(ch: Char, vk: Int, shift: Boolean, vararg names: String) {
        table.add(Sym(table.size, ch, vk, shift, names.toList()))
    }

    init {
        // keys that need no Shift
        s('-', 0xBD, false, "minus", "dash", "hyphen", "minus sign")
        s('=', 0xBB, false, "equals", "equal", "equals sign", "equal sign")
        s('[', 0xDB, false, "left bracket", "open bracket", "left square bracket", "open square bracket", "openbracket")
        s(']', 0xDD, false, "right bracket", "close bracket", "right square bracket", "close square bracket", "closebracket")
        s('\\', 0xDC, false, "backslash", "back slash")
        s(';', 0xBA, false, "semicolon", "semi colon")
        s('\'', 0xDE, false, "quote", "apostrophe", "single quote")
        s(',', 0xBC, false, "comma")
        s('.', 0xBE, false, "period", "dot", "full stop")
        s('/', 0xBF, false, "slash", "forward slash")
        s('`', 0xC0, false, "backtick", "grave", "back tick", "grave accent")
        // characters typed with Shift
        s('!', 0x31, true, "exclamation mark", "exclamation point", "exclamation", "bang")
        s('@', 0x32, true, "at sign", "at symbol")
        s('#', 0x33, true, "hash", "hashtag", "hash sign", "pound sign", "number sign")
        s('$', 0x34, true, "dollar sign", "dollar")
        s('%', 0x35, true, "percent sign", "percent", "per cent")
        s('^', 0x36, true, "caret", "circumflex")
        s('&', 0x37, true, "ampersand", "and sign")
        s('*', 0x38, true, "asterisk", "star")
        s('(', 0x39, true, "left parenthesis", "left paren", "open parenthesis", "open paren", "left round bracket", "open round bracket")
        s(')', 0x30, true, "right parenthesis", "right paren", "close parenthesis", "close paren", "right round bracket", "close round bracket")
        s('_', 0xBD, true, "underscore", "under score")
        s('+', 0xBB, true, "plus sign", "plus symbol")
        s('{', 0xDB, true, "left brace", "open brace", "left curly bracket", "open curly bracket", "left curly brace", "open curly brace")
        s('}', 0xDD, true, "right brace", "close brace", "right curly bracket", "close curly bracket", "right curly brace", "close curly brace")
        s('|', 0xDC, true, "pipe", "vertical bar", "vertical line")
        s(':', 0xBA, true, "colon")
        s('"', 0xDE, true, "double quote", "quotation mark", "double quotes")
        s('<', 0xBC, true, "less than", "less than sign", "left angle bracket", "open angle bracket")
        s('>', 0xBE, true, "greater than", "greater than sign", "right angle bracket", "close angle bracket")
        s('?', 0xBF, true, "question mark")
        s('~', 0xC0, true, "tilde")
    }

    val all: List<Sym> get() = table

    fun byId(id: Int): Sym? = table.getOrNull(id)

    /** Every spoken name of every symbol (English). */
    val allNames: Set<String> by lazy { table.flatMap { it.names }.toSet() }

    /** One regex per spoken name, longest names first. A match is swapped for a token "§id" that the parser resolves. */
    val replacers: List<Pair<Regex, String>> by lazy {
        val out = ArrayList<Pair<String, Int>>()
        for (sym in table) for (n in sym.names) out.add(n to sym.id)
        out.sortByDescending { it.first.length }
        out.map { (name, id) ->
            val body = name.split(' ').joinToString("\\s+") { Regex.escape(it) }
            Regex("(?<![\\p{L}\\p{N}§])$body(?![\\p{L}\\p{N}§])") to " §$id "
        }
    }

    /** Swaps every spoken symbol name in the text for its token. */
    fun tokenize(text: String): String {
        var s = text
        for ((re, rep) in replacers) s = re.replace(s, rep)
        return s
    }

    // ---- French and Arabic names (spoken form to the English name above) ----
    val frNames: List<Pair<String, String>> = listOf(
        "barre oblique inverse" to "backslash", "antislash" to "backslash", "anti slash" to "backslash",
        "barre oblique" to "slash", "slash" to "slash",
        "crochet ouvrant" to "left bracket", "crochet gauche" to "left bracket", "ouvrir crochet" to "left bracket",
        "crochet fermant" to "right bracket", "crochet droit" to "right bracket", "fermer crochet" to "right bracket",
        "parenthèse ouvrante" to "left parenthesis", "parenthèse gauche" to "left parenthesis", "ouvrir parenthèse" to "left parenthesis",
        "parenthèse fermante" to "right parenthesis", "parenthèse droite" to "right parenthesis", "fermer parenthèse" to "right parenthesis",
        "accolade ouvrante" to "left brace", "accolade gauche" to "left brace",
        "accolade fermante" to "right brace", "accolade droite" to "right brace",
        "point virgule" to "semicolon", "deux points" to "colon",
        "point d'interrogation" to "question mark", "point d' interrogation" to "question mark", "point interrogation" to "question mark",
        "point d'exclamation" to "exclamation mark", "point d' exclamation" to "exclamation mark", "point exclamation" to "exclamation mark",
        "virgule" to "comma", "tiret bas" to "underscore", "tiret" to "minus", "égal" to "equals",
        "arobase" to "at sign", "dièse" to "hash", "pourcentage" to "percent sign", "esperluette" to "ampersand",
        "astérisque" to "asterisk", "barre verticale" to "pipe", "guillemet" to "double quote", "apostrophe" to "apostrophe",
        "inférieur à" to "less than", "supérieur à" to "greater than", "tilde" to "tilde", "dollar" to "dollar sign")

    val arNames: List<Pair<String, String>> = listOf(
        "شرطة مائلة عكسية" to "backslash", "شرطة مائلة" to "slash", "خط مائل" to "slash",
        "قوس مربع مفتوح" to "left bracket", "قوس مربع مغلق" to "right bracket",
        "قوس معقوف مفتوح" to "left brace", "قوس معقوف مغلق" to "right brace",
        "قوس مفتوح" to "left parenthesis", "قوس مغلق" to "right parenthesis",
        "فاصلة منقوطة" to "semicolon", "نقطتان" to "colon", "فاصلة" to "comma",
        "علامة استفهام" to "question mark", "علامة تعجب" to "exclamation mark",
        "شرطة سفلية" to "underscore", "شرطة" to "minus", "يساوي" to "equals", "علامة الجمع" to "plus sign",
        "هاشتاق" to "hash", "نجمة" to "asterisk", "علامة الاقتباس" to "double quote",
        "بالمئة" to "percent sign", "دولار" to "dollar sign", "نقطة" to "period")
}
