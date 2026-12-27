package io.github.michaelgomeh.hyprlauncher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Settings and layout as one readable file. What was opened and when is left out. */
object Backup {
    private val PRIVATE = setOf("opened", "cleared", "recognizer", "welcomed", "homes", "times")

    fun write(p: SharedPreferences): String = JSONObject().put("app", "hypr-launcher").put("version", 1)
        .put("settings", JSONObject(p.all.filterKeys { it !in PRIVATE })).toString(2)

    /** Returns false and changes nothing when the file is not one of ours. */
    fun read(text: String, p: SharedPreferences): Boolean {
        val s = runCatching { JSONObject(text).takeIf { it.getString("app") == "hypr-launcher" }?.getJSONObject("settings") }.getOrNull() ?: return false
        val good = s.keys().asSequence().filter { it !in PRIVATE }.mapNotNull { k ->
            val v = s.get(k); when (val d = SETTINGS[k]) {
                is Toggle -> v as? Boolean; is Range -> (v as? Number)?.toInt()?.coerceIn(d.min, d.max); is Choice -> (v as? String)?.takeIf { o -> d.options.any { it.first == o } }
                // The rest are lists and maps kept as text.
                else -> if (k == "seeded") v as? Boolean else (v as? String)?.let { when (k) { "items" -> layout(it); "iconDoes" -> noWidgets(it); "icons" -> noWidgetIcons(it); else -> it } }
            }?.let { k to it }
        }.toList()
        p.edit().apply {
            p.all.keys.filter { it !in PRIVATE }.forEach(::remove)
            good.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) } }
            putBoolean("seeded", true); putInt("v", 3)
        }.apply()
        return true
    }
    /** Android gives each widget to one launcher once, so widgets from a file can't be shown again. */
    private fun layout(s: String): String? = runCatching {
        val a = JSONArray(s); JSONArray((0 until a.length()).map { i -> val l = a.getJSONArray(i); JSONArray((0 until l.length()).map { l.getJSONObject(it) }.filter { it.getString("kind") !in listOf("WIDGET", "PEEK") }) }).toString()
    }.getOrNull()
    private fun noWidgetIcons(s: String): String? = runCatching { JSONObject(s).apply { keys().asSequence().toList().forEach { if (it.startsWith("widget:")) remove(it) } }.toString() }.getOrNull()
    private fun noWidgets(s: String): String? = runCatching { JSONObject(s).apply { keys().asSequence().toList().forEach { if (getString(it).startsWith("widget:")) remove(it) } }.toString() }.getOrNull()
}
