package io.github.michaelgomeh.hyprlauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** All of the launcher's settings and layout, kept on the phone in one preferences file. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    /** What was opened and other things about this one phone. Android's own backup leaves this file out. */
    private val here = ctx.getSharedPreferences("local", Context.MODE_PRIVATE)

    init {
        // Before version 0.9 these were in the main file.
        val old = listOf("opened", "times", "recognizer", "welcomed").filter { p.contains(it) }
        if (old.isNotEmpty()) { here.edit().apply { old.forEach { k -> when (val v = p.all[k]) { is Boolean -> putBoolean(k, v); is String -> putString(k, v) } } }.apply(); p.edit().apply { old.forEach(::remove) }.apply() }
    }
    /** True once, on the very first start. */
    fun firstTime(): Boolean = !here.getBoolean("welcomed", false).also { if (!it) here.edit().putBoolean("welcomed", true).apply() }

    init {
        // Before version 3 the home workspace was the second one and nobody had to choose it.
        if (!p.contains("v")) p.edit().apply { if (p.getBoolean("seeded", false) && !p.contains("start")) putInt("start", 1); putInt("v", 3) }.apply()
    }
    init {
        // Version 0.5 has no window switcher, so what it remembered goes too.
        if (p.contains("homes") || p.contains("cleared")) p.edit().remove("homes").remove("cleared").apply()
    }
    /** Values of the settings listed in [SECTIONS]. */
    fun on(k: String) = p.getBoolean(k, (SETTINGS.getValue(k) as Toggle).default)
    fun num(k: String) = (SETTINGS.getValue(k) as Range).let { p.getInt(k, it.default).coerceIn(it.min, it.max) }
    fun pick(k: String) = (SETTINGS.getValue(k) as Choice).let { c -> p.getString(k, null)?.takeIf { v -> c.options.any { it.first == v } } ?: c.default }
    fun set(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun set(k: String, v: Int) = p.edit().putInt(k, v).apply()
    fun set(k: String, v: String) = p.edit().putString(k, v).apply()

    var seeded: Boolean get() = p.getBoolean("seeded", false); set(v) = set("seeded", v)
    val cols get() = num("cols"); val rows get() = num("rows"); val gap get() = num("gap"); val icon get() = num("icon")
    val count get() = num("workspaces"); val start get() = num("start").coerceAtMost(count - 1)

    fun backup() = Backup.write(p)
    fun restore(text: String) = Backup.read(text, p)
    /** Puts every listed setting back and leaves the layout, dock and gestures alone. */
    fun resetSettings() = p.edit().apply { SETTINGS.keys.forEach(::remove); remove("pack"); remove("icons") }.apply()

    var speech: String get() = pick("speech"); set(v) = set("speech", v)
    /** The icon pack in use, or empty. */
    var pack: String get() = p.getString("pack", "")!!; set(v) = set("pack", v)
    var hidden: Set<String>
        get() = kept("hidden set", "hidden") { strings("hidden").toSet() }; set(v) = p.edit().putString("hidden", JSONArray(v.toList()).toString()).apply()
    /** Component to the name the person gave it. */
    var names: Map<String, String>
        get() = kept("names") { obj("names").let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }; set(v) = p.edit().putString("names", JSONObject(v).toString()).apply()
    /** Component and gesture ("dt", "1u", "1d"), as "component|gesture", to what it does on that app's icon. */
    var iconDoes: Map<String, String>
        get() = kept("iconDoes") { obj("iconDoes").let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }; set(v) = p.edit().putString("iconDoes", JSONObject(v).toString()).apply()
    /** Component to the kind of app the person moved it to. */
    var kinds: Map<String, String>
        get() = kept("kinds") { obj("kinds").let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }; set(v) = p.edit().putString("kinds", JSONObject(v).toString()).apply()
    /** Package to how often it was opened from here. Used until usage access is on. */
    var times: Map<String, Int>
        get() = obj("times", here).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } }; set(v) = here.edit().putString("times", JSONObject(v).toString()).apply()
    var wsNames: List<String>
        get() = kept("wsNames") { strings("wsNames").let { l -> List(MAX_WORKSPACES) { l.getOrElse(it) { "" } } } }; set(v) = p.edit().putString("wsNames", JSONArray(v).toString()).apply()
    fun wsName(n: Int) = wsNames[n].ifEmpty { "Workspace ${n + 1}" }
    fun wsShort(n: Int) = wsNames[n].ifEmpty { "${n + 1}" }
    /** The speech service the phone used before this app became its assistant. */
    var recognizer: String get() = here.getString("recognizer", "")!!; set(v) = here.edit().putString("recognizer", v).apply()

    var rules: List<Rule> get() = kept("rules") { Rule.read(p.getString("rules", "[]")!!) }; set(v) = set("rules", Rule.write(v))
    /** The theme and the dock that a rule has put in place for now. They are never saved. */
    var themeNow: String? = null; var dockNow: List<String>? = null
    var dock: List<String>
        get() = kept("dock") { strings("dock") }; set(v) = p.edit().putString("dock", JSONArray(v).toString()).apply()
    var hiddenCalendars: Set<Long>
        get() = strings("hiddenCals").mapNotNull { it.toLongOrNull() }.toSet(); set(v) = p.edit().putString("hiddenCals", JSONArray(v.map { it.toString() }).toString()).apply()
    /** Package to the last time it was opened from here. Used until usage access is on. */
    var opened: Map<String, Long>
        get() = obj("opened", here).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }; set(v) = here.edit().putString("opened", JSONObject(v).toString()).apply()
    /** Component to an icon from a pack, as "package|name". */
    var icons: Map<String, String>
        get() = kept("icons") { obj("icons").let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }; set(v) = p.edit().putString("icons", JSONObject(v).toString()).apply()
    var gestures: Map<String, String>
        get() = kept("gestures") { DEFAULTS + obj("gestures").let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }; set(v) = p.edit().putString("gestures", JSONObject(v).toString()).apply()

    var items: List<List<Item>>
        get() {
            val a = runCatching { JSONArray(p.getString("items", "[]")) }.getOrDefault(JSONArray())
            return List(MAX_WORKSPACES) { i -> a.optJSONArray(i)?.let { l -> (0 until l.length()).mapNotNull { read(l.getJSONObject(it)) } } ?: emptyList() }
        }
        set(v) = p.edit().putString("items", JSONArray(v.map { l -> JSONArray(l.map(::write)) }).toString()).apply()

    private fun write(i: Item) = JSONObject().put("id", i.id).put("kind", i.kind.name).put("x", i.x).put("y", i.y).put("w", i.w).put("h", i.h)
        .put("apps", JSONArray(i.apps)).put("name", i.name).put("widget", i.widgetId)

    private fun read(o: JSONObject): Item? = runCatching {
        val a = o.getJSONArray("apps")
        Item(o.getString("id"), Kind.valueOf(o.getString("kind")), o.getInt("x"), o.getInt("y"), o.getInt("w").coerceAtLeast(1), o.getInt("h").coerceAtLeast(1), List(a.length()) { a.getString(it) }, o.optString("name"), o.optInt("widget"))
            // An app or a group without an app can't be drawn.
            .takeIf { it.apps.isNotEmpty() || it.kind != Kind.APP && it.kind != Kind.GROUP }
    }.getOrNull()

    private val memo = HashMap<String, Pair<String?, Any>>()
    /** Lists and maps are asked for many times on one screen, so each is read again only once its text has changed. */
    @Suppress("UNCHECKED_CAST") private fun <T : Any> kept(name: String, k: String = name, read: () -> T): T {
        val raw = p.getString(k, null); synchronized(memo) { memo[name]?.takeIf { it.first == raw }?.let { return it.second as T } }
        return read().also { synchronized(memo) { memo[name] = raw to it } }
    }
    private fun obj(k: String, from: android.content.SharedPreferences = p) = runCatching { JSONObject(from.getString(k, "{}")!!) }.getOrDefault(JSONObject())
    private fun strings(k: String) = runCatching { JSONArray(p.getString(k, "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())

    companion object {
        val DEFAULTS = mapOf("1u" to "drawer", "1d" to "notif", "1l" to "next", "1r" to "prev", "2u" to "none", "2d" to "last", "2l" to "mvnext", "2r" to "mvprev",
            "pi" to "grid", "po" to "gest", "dt" to "role:camera", "hd" to "menu", "sb" to "assist")
        val GESTURES = listOf(
            Triple("1u", "One finger up", R.drawable.u_g_1u), Triple("1d", "One finger down", R.drawable.u_g_1d), Triple("1l", "One finger left", R.drawable.u_g_1l), Triple("1r", "One finger right", R.drawable.u_g_1r),
            Triple("2u", "Two fingers up", R.drawable.u_g_2u), Triple("2d", "Two fingers down", R.drawable.u_g_2d), Triple("2l", "Two fingers left", R.drawable.u_g_2l), Triple("2r", "Two fingers right", R.drawable.u_g_2r),
            Triple("pi", "Pinch in", R.drawable.u_g_pi), Triple("po", "Pinch out", R.drawable.u_g_po), Triple("dt", "Double tap", R.drawable.u_g_dt), Triple("hd", "Hold empty space", R.drawable.u_g_hd), Triple("sb", "Hold side button", R.drawable.u_g_sb))
        /** The gestures one icon can have of its own. */
        val ICON = listOf("dt" to "Double tap", "1u" to "Swipe up", "1d" to "Swipe down")
        val ACTIONS = linkedMapOf("none" to "Nothing", "next" to "Next workspace", "prev" to "Previous workspace", "drawer" to "App search", "notif" to "Notifications", "quick" to "Quick settings", 
            "mvnext" to "Move tile to next", "mvprev" to "Move tile to previous", "last" to "Last app", "assist" to "Assistant", "feed" to "Google feed", "music" to "Play or pause", "menu" to "Desktop menu", "grid" to "Grid and bars", "gest" to "Gesture settings", "settings" to "Launcher settings", "setup" to "Phone access", "flash" to "Torch", "volume" to "Volume",
            *Array(MAX_WORKSPACES) { "w${it + 1}" to "Go to workspace ${it + 1}" })
    }
}
