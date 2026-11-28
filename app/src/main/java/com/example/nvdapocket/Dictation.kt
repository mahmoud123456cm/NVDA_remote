package com.example.nvdapocket

/**
 * Turns what you dictate into what gets typed. With spoken punctuation on, "hello comma how are you question mark"
 * becomes "hello, how are you?", "new line" presses Enter, and words like "dot", "slash" or "at sign" are joined
 * to their neighbours ("name at sign mail dot com" becomes name@mail.com).
 * The space between two utterances is added only when the next word arrives, so there is never a stray space
 * before a comma or at the end of a line.
 */
object Dictation {
    /** Either some text to type, or (text == null) a key to press. */
    class Op(val text: String?, val key: Int = 0)

    private enum class Kind { END, JOIN, OPEN, CLOSE, QOPEN, QCLOSE, QTOGGLE, ENTER, ENTER2 }
    private class P(val kind: Kind, val ch: String = "")

    @Volatile private var needSpace = false
    @Volatile private var quoteOpen = false

    fun reset() { needSpace = false; quoteOpen = false }

    private fun end(vararg names: String, ch: String) = names.map { it to P(Kind.END, ch) }
    private fun join(vararg names: String, ch: String) = names.map { it to P(Kind.JOIN, ch) }
    private fun open(vararg names: String, ch: String) = names.map { it to P(Kind.OPEN, ch) }
    private fun close(vararg names: String, ch: String) = names.map { it to P(Kind.CLOSE, ch) }
    private fun one(name: String, p: P) = listOf(name to p)

    private val en: Map<String, P> = (
        end("comma", ch = ",") + end("period", "full stop", ch = ".") + end("question mark", ch = "?") +
        end("exclamation mark", "exclamation point", ch = "!") + end("colon", ch = ":") + end("semicolon", "semi colon", ch = ";") +
        end("ellipsis", ch = "...") +
        join("dot", ch = ".") + join("dash", "hyphen", "minus sign", ch = "-") + join("slash", "forward slash", ch = "/") +
        join("backslash", "back slash", ch = "\\") + join("underscore", "under score", ch = "_") + join("at sign", ch = "@") +
        join("hash", "hashtag", "hash sign", "pound sign", ch = "#") + join("dollar sign", ch = "$") +
        join("percent sign", ch = "%") + join("ampersand", ch = "&") + join("asterisk", ch = "*") +
        join("equals sign", "equal sign", ch = "=") + join("plus sign", ch = "+") + join("tilde", ch = "~") +
        join("caret", ch = "^") + join("pipe", "vertical bar", ch = "|") + join("apostrophe", ch = "'") +
        join("less than sign", ch = "<") + join("greater than sign", ch = ">") + join("backtick", ch = "`") +
        open("open parenthesis", "left parenthesis", "open paren", "left paren", ch = "(") +
        open("open bracket", "left bracket", "left square bracket", "open square bracket", ch = "[") +
        open("open brace", "left brace", "left curly bracket", "open curly bracket", ch = "{") +
        close("close parenthesis", "right parenthesis", "close paren", "right paren", ch = ")") +
        close("close bracket", "right bracket", "right square bracket", "close square bracket", ch = "]") +
        close("close brace", "right brace", "right curly bracket", "close curly bracket", ch = "}") +
        one("open quote", P(Kind.QOPEN)) + one("close quote", P(Kind.QCLOSE)) + one("end quote", P(Kind.QCLOSE)) +
        one("unquote", P(Kind.QCLOSE)) + one("quote", P(Kind.QTOGGLE)) + one("double quote", P(Kind.QTOGGLE)) +
        one("quotation mark", P(Kind.QTOGGLE)) +
        one("new line", P(Kind.ENTER)) + one("newline", P(Kind.ENTER)) + one("next line", P(Kind.ENTER)) +
        one("new paragraph", P(Kind.ENTER2))
        ).toMap()

    private val fr: Map<String, P> = (
        end("virgule", ch = ",") + end("point", "point final", ch = ".") +
        end("point d'interrogation", "point d' interrogation", "point interrogation", ch = "?") +
        end("point d'exclamation", "point d' exclamation", "point exclamation", ch = "!") +
        end("deux points", ch = ":") + end("point virgule", ch = ";") +
        join("tiret", ch = "-") + join("barre oblique", "slash", ch = "/") + join("arobase", ch = "@") +
        open("ouvrir la parenthèse", "ouvre la parenthèse", "parenthèse ouvrante", ch = "(") +
        close("fermer la parenthèse", "ferme la parenthèse", "parenthèse fermante", ch = ")") +
        one("ouvrir les guillemets", P(Kind.QOPEN)) + one("ouvrez les guillemets", P(Kind.QOPEN)) +
        one("fermer les guillemets", P(Kind.QCLOSE)) + one("fermez les guillemets", P(Kind.QCLOSE)) +
        one("guillemets", P(Kind.QTOGGLE)) +
        one("à la ligne", P(Kind.ENTER)) + one("a la ligne", P(Kind.ENTER)) + one("nouvelle ligne", P(Kind.ENTER)) +
        one("nouveau paragraphe", P(Kind.ENTER2))
        ).toMap()

    private val ar: Map<String, P> = (
        end("فاصلة", ch = ",") + end("نقطة", ch = ".") + end("علامة استفهام", ch = "?") + end("علامة تعجب", ch = "!") +
        end("نقطتان", ch = ":") + end("فاصلة منقوطة", ch = ";") +
        join("شرطة", ch = "-") + join("شرطة مائلة", ch = "/") +
        open("قوس مفتوح", ch = "(") + close("قوس مغلق", ch = ")") +
        one("سطر جديد", P(Kind.ENTER)) + one("فقرة جديدة", P(Kind.ENTER2))
        ).toMap()

    /** What to type for this utterance. punctuation = false keeps every word as a word. */
    fun process(text: String, lang: String, punctuation: Boolean): List<Op> {
        val toks = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val table: Map<String, P> = if (!punctuation) emptyMap() else when (lang) { "fr" -> fr; "ar" -> ar; else -> en }
        val ops = ArrayList<Op>()
        val sb = StringBuilder()
        fun flush() { if (sb.isNotEmpty()) { ops.add(Op(sb.toString())); sb.setLength(0) } }
        var i = 0
        while (i < toks.size) {
            var hit: P? = null
            var n = 0
            for (len in minOf(4, toks.size - i) downTo 1) {
                val p = table[toks.subList(i, i + len).joinToString(" ").lowercase()]
                if (p != null) { hit = p; n = len; break }
            }
            if (hit == null) {
                if (needSpace) sb.append(' ')
                sb.append(toks[i]); needSpace = true; i++
                continue
            }
            var kind = hit.kind
            if (kind == Kind.QTOGGLE) kind = if (quoteOpen) Kind.QCLOSE else Kind.QOPEN
            when (kind) {
                Kind.END -> { sb.append(hit.ch); needSpace = true }
                Kind.JOIN -> { sb.append(hit.ch); needSpace = false }
                Kind.OPEN -> { if (needSpace) sb.append(' '); sb.append(hit.ch); needSpace = false }
                Kind.CLOSE -> { sb.append(hit.ch); needSpace = true }
                Kind.QOPEN -> { if (needSpace) sb.append(' '); sb.append('"'); needSpace = false; quoteOpen = true }
                Kind.QCLOSE -> { sb.append('"'); needSpace = true; quoteOpen = false }
                Kind.ENTER -> { flush(); ops.add(Op(null, 0x0D)); needSpace = false }
                Kind.ENTER2 -> { flush(); ops.add(Op(null, 0x0D)); ops.add(Op(null, 0x0D)); needSpace = false }
                Kind.QTOGGLE -> {}
            }
            i += n
        }
        flush()
        return ops
    }
}
