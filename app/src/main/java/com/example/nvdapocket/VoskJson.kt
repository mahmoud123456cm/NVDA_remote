package com.example.nvdapocket

import org.json.JSONObject

/** Small helpers for reading what the Vosk recogniser returns (JSON text). */
object VoskJson {
    /** Below this the grammar recogniser's answer is tried after the open recogniser's. */
    const val CONF_OK = 0.6

    fun textOf(json: String): String = try { JSONObject(json).optString("text", "") } catch (_: Exception) { "" }

    fun partialOf(json: String): String = try { JSONObject(json).optString("partial", "") } catch (_: Exception) { "" }

    /** The recognised text and the lowest confidence of its words (1.0 when the recogniser gave none). */
    fun textAndConf(json: String): Pair<String, Double> = try {
        val o = JSONObject(json)
        var min = 1.0
        val arr = o.optJSONArray("result")
        if (arr != null) for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            if (w.optString("word") == "[unk]") continue
            val c = w.optDouble("conf", 1.0)
            if (c < min) min = c
        }
        Pair(o.optString("text", ""), min)
    } catch (_: Exception) { Pair("", 1.0) }

    /** True when the wake word is among the words that were heard (whole words, so "text" does not match JSON keys). */
    fun hasWake(heard: String, wake: String): Boolean {
        val h = " " + heard.trim().lowercase().replace(Regex("\\s+"), " ") + " "
        return wake.isNotEmpty() && h.contains(" " + wake.trim().lowercase() + " ")
    }

    /**
     * The texts to try, best first. A confident grammar answer goes first; a doubtful or partly unknown one goes after
     * the open recogniser's text, and the unknown parts are cut out of the last candidate.
     */
    fun candidates(cmdText: String, conf: Double, open: String): List<String> {
        val out = LinkedHashSet<String>()
        val cmd = cmdText.trim()
        val solid = cmd.isNotEmpty() && !cmd.contains("[unk]")
        val clean = cmd.replace("[unk]", " ").trim().replace(Regex("\\s+"), " ")
        if (solid && conf >= CONF_OK) out.add(cmd)
        if (open.trim().isNotEmpty()) out.add(open.trim())
        if (solid) out.add(cmd)
        if (clean.isNotEmpty()) out.add(clean)
        return out.toList()
    }
}
