package com.quillandcell.orbitden.domain

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * settings.tsv in a backup (pure JVM, unit-tested). One line each:
 *   pref <type> <name> <value>          type: b f i s, or S for a set of strings
 *   game <group key> <field=value>...   per-game choices
 * Names and values are URL-encoded, so tabs and line breaks can't break the format.
 */
object SettingsFormat {
    data class Parsed(val prefs: Map<String, Any>, val games: Map<String, Map<String, String>>)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String): String = URLDecoder.decode(s, "UTF-8")

    fun encode(prefs: Map<String, Any>, games: Map<String, Map<String, String>>): String = buildString {
        for ((k, v) in prefs.toSortedMap()) {
            val (type, text) = when (v) {
                is Boolean -> "b" to v.toString()
                is Float -> "f" to v.toString()
                is Int -> "i" to v.toString()
                is String -> "s" to enc(v)
                is Set<*> -> "S" to v.filterIsInstance<String>().sorted().joinToString(",") { "." + enc(it) }
                else -> continue
            }
            append("pref\t$type\t${enc(k)}\t$text\n")
        }
        for ((key, fields) in games.toSortedMap()) if (fields.isNotEmpty())
            append("game\t${enc(key)}\t").append(fields.toSortedMap().entries.joinToString("\t") { "${enc(it.key)}=${enc(it.value)}" }).append('\n')
    }

    /** Damaged lines are skipped, never fatal. */
    fun parse(text: String): Parsed {
        val prefs = LinkedHashMap<String, Any>()
        val games = LinkedHashMap<String, Map<String, String>>()
        for (line in text.lineSequence()) runCatching {
            val f = line.split('\t')
            if (f[0] == "pref" && f.size == 4) {
                val v: Any? = when (f[1]) {
                    "b" -> f[3].toBooleanStrictOrNull()
                    "f" -> f[3].toFloatOrNull()
                    "i" -> f[3].toIntOrNull()
                    "s" -> dec(f[3])
                    "S" -> f[3].split(',').filter { it.startsWith(".") }.map { dec(it.drop(1)) }.toSet()
                    else -> null
                }
                if (v != null) prefs[dec(f[2])] = v
            } else if (f[0] == "game" && f.size >= 3) {
                games[dec(f[1])] = f.drop(2).filter { '=' in it }.associate { dec(it.substringBefore('=')) to dec(it.substringAfter('=')) }
            }
        }
        return Parsed(prefs, games)
    }
}
