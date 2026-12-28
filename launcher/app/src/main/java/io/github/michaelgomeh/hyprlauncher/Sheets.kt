package io.github.michaelgomeh.hyprlauncher

import android.Manifest
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** Our own icon pack. Its line icons have no background, so they need the tile behind them. */
private const val LINES = "io.github.michaelgomeh.hypricons"

/** Every panel that opens over the home screen. */
class Sheets(private val a: HomeActivity) {
    private val store get() = a.store; private val apps get() = a.apps
    private var pick: String? = null
    /** The app that the "app", "rename" and "icons" panels are about. */
    var about: String? = null
    private var body: ScrollView? = null
    val scroll get() = body?.scrollY ?: 0
    fun scrollTo(y: Int) { body?.let { b -> b.post { b.scrollTo(0, y) } } }

    fun build(name: String): View? { body = null; if (name == "settings" || name == "menu" || name.startsWith("set:")) from = name.takeIf { it != "menu" }; return make(name) }
    fun closed() { from = null; search = null; within = null; iconOf = null }
    /** The workspace whose name is being changed. */
    var ws: Int? = null
    private fun make(name: String): View? = when (name) {
        "drawer" -> drawer(); "menu" -> menu(); "item" -> item(); "grid" -> grid(); "gest" -> { pick = null; gestures() }; "pick" -> picker()
        "dock" -> dock(); "widgets" -> widgets(); "calendars" -> calendars(); "setup" -> setup(); "icons" -> icons(); "app" -> app(); "rename" -> rename(); "packs" -> packs(); "hidden" -> hidden(); "backup" -> backup(); "wallpaper" -> wallpaper(); "settings" -> settings(); "privacy" -> privacy(); "group" -> group(); "rules" -> rules(); "rule" -> rule(); "ruleapp", "ruledock" -> ruleApps(name == "ruledock")
        "iconges" -> iconGestures(); "resize" -> resize(); "popup" -> widgets(true); "kind" -> kind(); "wsname" -> wsNames()
        else -> if (name.startsWith("peek:")) peek(name.drop(5).toIntOrNull() ?: 0) else if (name.startsWith("set:")) section(name.drop(4)) else if (name.startsWith("why:")) why(name.drop(4)) else null
    }
    /** Back goes up one level where there is one. */
    fun back(): Boolean = when (a.panel) { null -> true; "pick" -> { a.panel(if (pick?.startsWith("icon:") == true) "iconges" else "gest"); true }; "popup" -> { a.panel("pick"); true }; "iconges" -> { a.panel(gesFrom); true }; "icons" -> { a.panel(if (iconOf != null) "item" else "app"); true }; "rename", "kind" -> { a.panel("app"); true }; "packs" -> { a.panel("set:Icons"); true }; "hidden" -> { a.panel("set:App search"); true }; "wallpaper" -> { a.panel("set:Look"); true }
        "gest", "calendars", "backup", "setup", "dock", "wsname", "privacy", "rules" -> if (from == null) false else { a.panel(from!!); true }; "widgets" -> { a.panel("menu"); true }; "rule" -> { a.panel("rules"); true }; "ruleapp", "ruledock" -> { a.panel("rule"); true }; else -> if (a.panel!!.startsWith("why:")) { notNow(); true } else if (a.panel!!.startsWith("set:")) { a.panel("settings"); true } else false
    }
    /** The settings screen that opened a panel which can also be opened on its own. */
    private var from: String? = null

    private fun frameOf(title: String, body: View, full: Boolean, part: Float = 0f): View {
        val head = a.row(a.text(title, 15, C.text, true).sized(0, WRAP_CONTENT, 1f), a.icon(R.drawable.u_close, "Close", 18) { if (!back()) a.closePanel() }.sized(a.dp(46), a.dp(46))).apply { pad(14, 0, 0, 0) }
        // A swipe on the title closes the panel.
        var y0 = 0f; head.setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) y0 = e.rawY else if (e.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(e.rawY - y0) > a.dp(40)) a.closePanel() else if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick(); true }
        return a.column(head).apply { background = a.box(if (full) C.surface else C.alpha(C.surface, .98f), C.accent); clipToOutline = true; isClickable = true; pad(1); addView(body, lin(MATCH_PARENT, if (full) 0 else WRAP_CONTENT, if (full) 1f else 0f))
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, if (part > 0) (a.root.height * part).toInt().coerceAtLeast(a.dp(300)) else if (full) MATCH_PARENT else WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(a.dp(4), a.dp(4), a.dp(4), a.dp(6)) } }
    }
    private fun scroll(v: View) = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(v); body = this }
    private fun title(s: String) = a.text(s, 12, C.muted).pad(4, 14, 4, 6)
    fun field(hint: String) = EditText(a).apply { this.hint = hint; setHintTextColor(C.muted); setTextColor(C.text); textSize = 16f; typeface = Fonts.regular(a); background = a.box(C.container, C.line); pad(12, 0); minHeight = a.dp(46); isSingleLine = true; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; imeOptions = EditorInfo.IME_ACTION_GO }
    fun EditText.changed(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable) = f(s.toString()); override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
    /** The search box above a list. The keyboard's own button only puts the keyboard away, so nothing is chosen by accident. */
    fun finder(hint: String, start: String = "", f: (String) -> Unit) = field(hint).apply {
        imeOptions = EditorInfo.IME_ACTION_SEARCH; if (start.isNotEmpty()) { setText(start); setSelection(start.length) }; changed(f)
        onEnter { a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0); clearFocus() }
    }
    fun under(top: View, list: View) = a.column(FrameLayout(a).apply { pad(10, 0, 10, 6); addView(top, frame(MATCH_PARENT, a.dp(46))) }).apply { addView(list, lin(MATCH_PARENT, 0, 1f)) }
    /** A list with a search box that stays in view. [rows] gives what matches the typed words. */
    private fun searched(hint: String, side: Int = 10, rows: (String) -> List<View>): View {
        val list = a.column().pad(side, 0, side, 12); val sc = scroll(list)
        fun fill(q: String) { list.removeAllViews(); rows(q).ifEmpty { listOf(a.text("Nothing matches that.", 13, C.muted).pad(4, 12)) }.forEach { list.addView(it, it.layoutParams ?: lin(MATCH_PARENT, WRAP_CONTENT)) }; sc.scrollTo(0, 0) }
        fill(""); return under(finder(hint, "", ::fill), sc)
    }
    private fun pic(g: Glyph, size: Number = 24) = object : View(a) { override fun onDraw(c: android.graphics.Canvas) = g.draw(c, width / 2f, height / 2f, minOf(width, height).toFloat()) }.sized(a.dp(size), a.dp(size))
    fun line(g: Glyph?, name: String, sub: String? = null, end: View? = null, run: () -> Unit) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL; background = a.press(0); minimumHeight = a.dp(50); setPadding(a.dp(12), 0, 0, 0); g?.let { addView(pic(it)) }
        addView(a.column(*listOfNotNull(a.text(name, 14.5f), sub?.let { a.text(it, 11.5f, C.muted, lines = 6).top(2) }).toTypedArray()).apply { pad(if (g == null) 0 else 14, 6, 8, 6) }, lin(0, WRAP_CONTENT, 1f)); end?.let { addView(it) }; setOnClickListener { run() }
    }
    fun sign(res: Int, color: Int = C.blue) = Glyph(a.getDrawable(res)!!.mutate(), color, true)
    private fun chips(v: List<View>, per: Int) = a.column(*v.chunked(per).map { r -> a.row(*(r + List(per - r.size) { View(a).sized(0, 1, 1f) }).toTypedArray()).apply { layoutParams = lin(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = a.dp(6) } } }.toTypedArray())

    // ---- app search ----
    private fun appList(from: List<App>, onTap: (App) -> Unit, end: (App) -> View): View {
        var shown = from
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size; override fun getItem(i: Int) = shown[i]; override fun getItemId(i: Int) = shown[i].key.hashCode().toLong()
            override fun getView(i: Int, old: View?, p: ViewGroup): View = shown[i].let { x -> line(apps.glyph(x.key), x.label, null, end(x)) { onTap(x); notifyDataSetChanged() } }
        }
        val none = a.text("No app matches that name.", 13, C.muted).pad(14).apply { visibility = View.GONE }
        val list = ListView(a).apply { divider = null; adapter = ad; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; pad(6, 4); clipToPadding = false }
        val q = field("Type an app name").apply { changed { s -> val k = Commands.clean(s); shown = from.filter { x -> apps.spoken(x).any { Commands.clean(it).contains(k) } }; none.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE; ad.notifyDataSetChanged(); list.setSelection(0) } }
        return a.column(FrameLayout(a).apply { pad(10, 0, 10, 4); addView(q, frame(MATCH_PARENT, a.dp(46))) }, none).apply { addView(list, lin(MATCH_PARENT, 0, 1f)) }
    }
    fun appItem(x: App) = Item("a" + System.nanoTime(), Kind.APP, 0, 0, apps = listOf(x.key))
    private var search: Drawer? = null
    private fun drawer() = frameOf("Apps", Drawer(a, this).also { search = it }.view, true)
    /** The person has answered whether contacts may be read. */
    fun asked() { search?.load() }
    private fun mark(on: Boolean, s: String) = a.text(if (on) s else "", 12, C.accent).pad(8, 0, 14, 0).sized(WRAP_CONTENT, WRAP_CONTENT)
    private fun hidden() = frameOf("Hidden apps", appList(apps.all, { x -> store.hidden = if (x.key in store.hidden) store.hidden - x.key else store.hidden + x.key }, { mark(it.key in store.hidden, "hidden") }), true)

    /** The group in which the app was held. Its settings stay one tap away. */
    private var within: String? = null
    fun member(group: String, key: String) { about = key; within = group; a.panel("app") }
    /** Everything that can be done with one app, wherever it was held. */
    private fun app(): View? {
        val k = about ?: return null; val x = apps[k] ?: return null; val v = ArrayList<View>(); v += shortcuts(k); a.whereIs(k)?.let { v += a.text(it, 12, C.muted, lines = 2).pad(4, 0, 4, 8) }
        v += chips(listOf(a.button("Add to home") { a.add(appItem(x)) }, a.button(if (k in store.dock) "Take out of dock" else "Add to dock") { toggleDock(x); a.panel("app", true) }, a.button("Rename") { a.panel("rename") }, a.button("Change icon") { iconOf = null; a.panel("icons") },
            a.button(if (k in store.hidden) "Show in search" else "Hide from search") { val h = k in store.hidden; store.hidden = if (h) store.hidden - k else store.hidden + k; a.panel("app", true); a.say(x.label + if (h) " is back in search" else " is hidden. Bring it back under Settings, App search.") },
            a.button("Group: " + Sorts.KINDS[apps.kind(x)]) { a.panel("kind") }, *(if (x.shortcut == null) arrayOf(a.button("App info") { a.closePanel(); apps.info(k) }) else emptyArray()), a.button("Gestures on this icon") { gestures(k, "app") }, *(if (k in store.dock) arrayOf(a.button("All dock apps") { a.panel("dock") }) else emptyArray())), 2)
        a.find(within)?.takeIf { it.kind == Kind.GROUP && k in it.apps }?.let { g -> v += a.button("Group settings") { a.focus = g.id; a.panel("item") } }
        if (x.shortcut == null) v += a.button("Uninstall", color = C.red) { a.closePanel(); apps.uninstall(k) }.top(8)
        return frameOf(x.label, scroll(a.column(*v.toTypedArray()).pad(10, 0, 10, 12)), false)
    }
    /** What the app itself offers, such as "New message". */
    private fun shortcuts(key: String): List<View> = apps.shortcuts(key).take(5).map { s -> line(apps.glyph(s), s.shortLabel.toString()) { a.closePanel(); if (!apps.start(s)) a.say("That shortcut can't be opened") }.apply { background = a.press(C.container); layoutParams = lin(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = a.dp(4) } } }
        .ifEmpty { if (apps.canSeeShortcuts()) emptyList() else listOf(a.text("Make this your home app to see the app's own shortcuts here.", 12, C.muted, lines = 2).pad(4, 0, 4, 8)) }
    private fun kind(): View? {
        val x = about?.let { apps[it] } ?: return null; val now = apps.kind(x)
        return frameOf("Group for " + x.label, a.column(chips(Sorts.KINDS.map { (id, n) -> a.button(n, if (id == now) C.select else C.container) { store.kinds = store.kinds + (x.key to id); a.panel("app") }.apply { isSelected = id == now } }, 3), a.button("Sort it for me") { store.kinds = store.kinds - x.key; a.panel("app") }).pad(10, 0, 10, 12), false)
    }
    private fun wsNames(): View {
        val one = ws; ws = null
        val v = (0 until store.count).map { n -> field("Workspace ${n + 1}").apply {
            setText(store.wsNames[n]); filters = arrayOf(android.text.InputFilter.LengthFilter(14)); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; imeOptions = EditorInfo.IME_ACTION_DONE; contentDescription = "Name of workspace ${n + 1}"
            changed { s -> store.wsNames = store.wsNames.mapIndexed { i, o -> if (i == n) s.trim() else o }; a.drawBar() }; onEnter { a.closePanel() }
            if (n == one) post { if (requestFocus()) { setSelection(text.length); a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(this, 0) } }
        }.let { f -> a.row(a.text("${n + 1}", 14, C.muted).apply { gravity = Gravity.CENTER }.sized(a.dp(26), WRAP_CONTENT), f.sized(0, a.dp(46), 1f)).top(if (n == 0) 0 else 6) } }
        return frameOf("Workspace names", scroll(a.column(a.text("Leave one empty to show its number. You can also hold a workspace button to get here.", 12, C.muted, lines = 3).pad(4, 0, 4, 10), *v.toTypedArray()).pad(10, 0, 10, 12)), false)
    }
    /** One widget over the whole screen. */
    private fun peek(id: Int): View {
        val info = a.widgets.getAppWidgetInfo(id); val app = info?.let { i -> apps.all.firstOrNull { it.pkg == i.provider.packageName } }
        val body = a.column().apply { pad(6, 0, 6, 6); addView(a.widgetView(id), lin(MATCH_PARENT, 0, 1f)); app?.let { x -> addView(a.button("Open ${x.label}") { a.closePanel(); a.open(x.key) }.top(6)) } }
        return frameOf(info?.loadLabel(a.packageManager) ?: "Widget", body, true)
    }
    private fun rename(): View? {
        val x = about?.let { apps[it] } ?: return null; val f = field(x.real).apply { setText(x.label) }
        fun save(n: String) { val t = n.trim(); store.names = if (t.isEmpty() || t == x.real) store.names - x.key else store.names + (x.key to t); apps.reload(); a.dropAppViews(); a.refresh(); a.panel("app") }
        f.onEnter { save(f.text.toString()) }
        return frameOf("Rename " + x.label, a.column(f.sized(MATCH_PARENT, a.dp(46)), a.row(a.button("Use the real name") { save("") }, a.button("Save", C.accent, C.surface) { save(f.text.toString()) }).top(8)).pad(10, 0, 10, 12), false)
    }

    private fun dock() = frameOf("Dock", appList(apps.all, { toggleDock(it) }, { x -> mark(x.key in store.dock, "in dock") }), true)
    private fun toggleDock(x: App) {
        val d = store.dock; if (x.key !in d && d.size >= store.num("dockMax")) return a.say("The dock is full. Take one out, or make it bigger under Settings, Bar and dock.")
        store.dock = if (x.key in d) d - x.key else d + x.key; a.drawBar(); a.say(x.label + if (x.key in d) " taken out of the dock" else " added to the dock")
    }

    // ---- menus ----
    private fun menu() = frameOf(store.wsName(a.desk.current), a.column(
        chips(listOf(a.button("Add app") { a.panel("drawer") }, a.button("Add widget") { a.panel("widgets") }), 2),
        chips(listOf(a.button("Grid") { a.panel("grid") }, a.button("Gestures") { a.panel("gest") }, a.button("Dock") { a.panel("dock") }, a.button("Rename workspace") { ws = a.desk.current; a.panel("wsname") }), 2), a.button("All settings") { a.panel("settings") }).pad(10, 0, 10, 12), false)

    private fun item(): View? {
        val i = a.find(a.focus) ?: return null; val v = ArrayList<View>(); val shown = a.desk.pages[a.desk.current].tiles[i.id]?.first ?: i
        if (i.kind == Kind.GROUP) {
            v += field("Group name").apply { setText(i.name); changed { s -> a.edit(i.id) { it.copy(name = s) } } }.sized(MATCH_PARENT, a.dp(46))
            i.apps.forEach { k -> v += line(apps.glyph(k), apps[k]?.label ?: "App", null, a.icon(R.drawable.u_close, "Take ${apps[k]?.label} out of the group", 16, C.muted) { a.edit(i.id) { g -> val left = g.apps - k; if (left.isEmpty()) null else if (left.size == 1) g.copy(kind = Kind.APP, w = 1, h = 1, apps = left, name = "") else g.copy(apps = left) }; if (a.find(i.id) != null) a.panel("item") else a.closePanel() }.sized(a.dp(48), a.dp(48))) { a.closePanel(); a.open(k) } }
        }
        if (i.kind == Kind.APP) v += shortcuts(i.apps[0])
        if (i.kind == Kind.PEEK) v += field(a.nameOf(i)).apply { setText(i.name); contentDescription = "Name"; changed { s -> a.edit(i.id) { it.copy(name = s.trim()) } } }.sized(MATCH_PARENT, a.dp(46))
        val does = ArrayList<View>()
        if (i.kind == Kind.WIDGET || i.kind == Kind.PEEK) does += a.button(if (i.kind == Kind.WIDGET) "Put it inside an icon" else "Show it as a widget") { a.fold(i) }
        if (i.kind == Kind.PEEK) does += a.button("Change icon") { iconOf = i.id; a.panel("icons") }
        if (i.kind != Kind.APP && i.kind != Kind.PEEK) does += a.button("Resize by dragging") { if (store.on("locked")) a.say("The layout is locked") else a.panel("resize") }
        if (does.isNotEmpty()) v += chips(does, does.size).top(6)
        if (i.kind != Kind.APP && i.kind != Kind.PEEK) for ((n, now, max) in listOf(Triple("Columns", shown.w, store.cols), Triple("Rows", shown.h, store.rows))) v += a.row(a.text(n, 13).sized(0, WRAP_CONTENT, 1f),
            a.button("−") { size(i, n, now - 1, max) }.sized(a.dp(48), WRAP_CONTENT), a.text("$now", 14, C.text, true).apply { gravity = Gravity.CENTER }.sized(a.dp(40), WRAP_CONTENT), a.button("+") { size(i, n, now + 1, max) }.sized(a.dp(48), WRAP_CONTENT)).pad(4, 0, 0, 6)
        if (i.kind == Kind.AGENDA || i.kind == Kind.MONTH) v += chips(listOf(a.button(if (i.kind == Kind.AGENDA) "Show month" else "Show agenda") { a.edit(i.id) { it.copy(kind = if (it.kind == Kind.AGENDA) Kind.MONTH else Kind.AGENDA) }; a.closePanel() }, a.button("Choose calendars") { a.panel("calendars") }), 2)
        if (i.kind == Kind.APP) v += chips(listOf(a.button("Rename") { about = i.apps[0]; a.panel("rename") }, a.button("Change icon") { iconOf = null; about = i.apps[0]; a.panel("icons") }, a.button("Gestures on this icon") { gestures(i.apps[0], "item") }, a.button("More") { about = i.apps[0]; a.panel("app") }), 2)
        if ((i.kind == Kind.WIDGET || i.kind == Kind.PEEK) && a.widgets.getAppWidgetInfo(i.widgetId)?.let { it.configure != null && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 } == true) v += a.button("Widget settings") { a.closePanel(); a.reconfigure(i) }
        val here = a.items.indexOfFirst { l -> l.any { it.id == i.id } }
        if (store.wsNames.take(store.count).any { it.isNotEmpty() }) { v += title("Move to"); v += chips((0 until store.count).map { n -> a.button(store.wsShort(n), if (n == here) C.select else C.container) { a.closePanel(); a.moveTo(i, n) }.apply { pad(4, 6); maxLines = 1; contentDescription = store.wsName(n) } }, 3) }
        else v += a.row(a.text("Move to", 13).sized(0, WRAP_CONTENT, 1f), *(0 until store.count).map { n -> a.button("${n + 1}", if (n == here) C.select else C.container) { a.closePanel(); a.moveTo(i, n) }.apply { pad(2, 6); contentDescription = "Workspace ${n + 1}" }.sized(a.dp(if (store.count > 5) 30 else 46), WRAP_CONTENT) }.toTypedArray(), gap = if (store.count > 5) 3 else 6).pad(4, 6, 0, 6)
        v += a.button("Remove from home", color = C.red) { a.remove(i) }
        return frameOf(a.nameOf(i), scroll(a.column(*v.toTypedArray()).pad(10, 0, 10, 12)), false)
    }
    /** What a tap on a group opens: its apps, big enough to hit. */
    private fun group(): View? {
        val i = a.find(a.focus)?.takeIf { it.kind == Kind.GROUP } ?: return null; val per = 4
        val rows = i.apps.chunked(per).map { r -> LinearLayout(a).apply { r.forEach { k -> addView(AppView(a, apps.glyph(k), apps[k]?.label ?: "App", 50, true, true, false, store.num("labelSize"), true, a.dot(k)).apply { setOnClickListener { a.closePanel(); a.open(k, null) }; setOnLongClickListener { member(i.id, k); true } }, lin(0, a.dp(88), 1f)) }; repeat(per - r.size) { addView(View(a), lin(0, 1, 1f)) } } }
        return frameOf(a.nameOf(i), scroll(a.column(*rows.toTypedArray(), a.button("Edit group") { a.panel("item") }.top(6)).pad(10, 4, 10, 12)), false)
    }
    private fun size(i: Item, n: String, to: Int, max: Int) {
        if (to !in 1..max) return; if (store.on("locked")) return a.say("The layout is locked")
        val now = a.desk.pages[a.desk.current].tiles[i.id]?.first ?: return; val w = if (n == "Columns") to else now.w; val h = if (n == "Rows") to else now.h
        // At the right or bottom edge a tile grows the other way.
        val x = minOf(now.x, store.cols - w); val y = minOf(now.y, store.rows - h)
        if (a.resize(i.id, android.graphics.Rect(x, y, x + w, y + h))) a.panel("item", true) else a.say(NO_ROOM)
    }
    /** Handles on the tile itself, with a small sheet where the bar is. */
    private fun resize(): View? {
        val i = a.find(a.focus) ?: return null
        val sheet = frameOf(a.nameOf(i) + ": drag an edge", a.row(a.button("Options") { a.panel("item") }, a.button("Remove", color = C.red) { a.remove(i) }, a.button("Done", C.accent, C.surface) { a.closePanel() }).pad(10, 0, 10, 10), false)
        // The sheet goes to the other end when it would lie on the tile's bottom handle.
        val p = a.desk.pages[a.desk.current]; val t = p.tiles[i.id]?.first; val high = a.dp(112 * maxOf(1f, C.scale)) + a.dp(10)
        if (t != null) { val b = p.bounds(t.x, t.y, t.w, t.h); if (a.desk.top + b.bottom > a.root.height - a.insetBottom - high && a.desk.top + b.top > a.insetTop + high) (sheet.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.TOP }
        return FrameLayout(a).apply { layoutParams = frame(MATCH_PARENT, MATCH_PARENT); addView(ResizeFrame(a, i.id), frame(MATCH_PARENT, MATCH_PARENT)); addView(sheet) }
    }
    /** The widget inside an icon that gets a new picture, or null while the picture is for an app. */
    private var iconOf: String? = null
    /** Every picture in one installed pack, to choose from for one app or for one widget inside an icon. */
    private fun icons(): View? {
        val w = iconOf?.let { a.find(it) }; val key = if (w != null) "widget:${w.widgetId}" else about?.takeIf { apps[it] != null } ?: return null; val name = if (w != null) a.nameOf(w) else apps[key]!!.label; val packs = IconPack.installed(a); val use = packs.firstOrNull { it.first == (iconsFrom ?: store.pack) } ?: packs.firstOrNull(); val pack = use?.let { IconPack.load(a, it.first) }
        fun set(v: String?) { store.icons = if (v == null) store.icons - key else store.icons + (key to v); apps.forgetIcon(key); a.dropAppViews(); a.refresh(); a.panel(if (w != null) "item" else "app") }
        val top = a.column(a.button("Use the normal icon") { set(null) }).pad(10, 0, 10, 4)
        if (packs.size > 1) top.addView(chips(packs.map { p -> a.button(p.second, if (p == use) C.select else C.container) { iconsFrom = p.first; a.panel("icons", true) }.sized(0, WRAP_CONTENT, 1f) }, 2).top(6))
        if (pack == null || pack.names.isEmpty()) { top.addView(a.text(if (use == null) "Install an icon pack to choose another picture. Any pack made for Nova or ADW works." else "${use.second} doesn't share a list of icons that can be read." + if (packs.size > 1) " Choose another pack." else "", 13, C.muted, lines = 4).pad(4, 12)); return frameOf("Icon for $name", scroll(top), false) }
        var shown = pack.names
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size; override fun getItem(i: Int) = shown[i]; override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, p: ViewGroup): View { val n = shown[i]; return android.widget.ImageView(a).apply { layoutParams = android.widget.AbsListView.LayoutParams(MATCH_PARENT, a.dp(60)); pad(8); background = a.press(0); contentDescription = n.replace('_', ' '); setImageDrawable(pack.named(n)); setOnClickListener { set(pack.pkg + "|" + n) } } }
        }
        val grid = android.widget.GridView(a).apply { numColumns = 6; adapter = ad; isVerticalScrollBarEnabled = false; selector = android.graphics.drawable.ColorDrawable(0) }
        top.addView(field("Search this pack").apply { changed { s -> val k = Commands.clean(s).replace(" ", ""); shown = pack.names.filter { it.replace("_", "").lowercase().contains(k) }; ad.notifyDataSetChanged() } }.sized(MATCH_PARENT, a.dp(46)).top(6))
        return frameOf("Icon for $name", a.column(top).apply { addView(grid, lin(MATCH_PARENT, 0, 1f)) }, true)
    }
    private var iconsFrom: String? = null
    private fun packs(): View {
        val all = listOf("" to "No pack") + IconPack.installed(a)
        fun row(p: String, n: String) = line(null, n, null, mark(p == store.pack, "in use")) { if (p == LINES) store.set("plate", true); store.pack = p; apps.usePack(); apps.forgetIcons(); a.restyle() }
        val note = a.text(if (all.size == 1) "No icon pack is installed. Any pack made for Nova or ADW works. Install one and it shows up here." else "Apps the pack does not cover keep their own icon.", 12, C.muted, lines = 4).pad(12, 10)
        if (all.size > 9) return frameOf("Icon pack", searched("Search icon packs") { q -> all.filter { Commands.has(q, it.second) }.map { (p, n) -> row(p, n) } }, true)
        return frameOf("Icon pack", scroll(a.column(*(all.map { (p, n) -> row(p, n) } + note).toTypedArray()).pad(10, 0, 10, 12)), false)
    }

    // ---- settings ----
    private fun settings(): View {
        val list = a.column()
        fun fill(q: String) {
            list.removeAllViews()
            if (q.isEmpty()) SECTIONS.forEach { s -> list.addView(line(sign(s.icon), s.name, s.about) { open(s) }) }
            else {
                val hit = SECTIONS.flatMap { s -> s.items.filter { i -> Commands.clean(i.name + " " + i.hint.orEmpty() + " " + ((i as? Choice)?.options?.joinToString(" ") { it.second } ?: "")).contains(q) }.map { s to it } }
                hit.forEach { (s, i) -> list.addView(line(sign(s.icon), i.name, s.name) { if (i is Link) a.panel(i.panel) else open(s) }) }
                if (hit.isEmpty()) list.addView(a.text("No setting matches that.", 13, C.muted).pad(12))
            }
        }
        fill("")
        return frameOf("Settings", scroll(a.column(field("Search settings").apply { changed { fill(Commands.clean(it)) } }.sized(MATCH_PARENT, a.dp(46)), list.top(6)).pad(10, 0, 10, 12)), true)
    }
    fun open(s: Section) { val only = s.items.singleOrNull() as? Link; a.panel(only?.panel ?: ("set:" + s.name)) }
    /** Leaves part of the home screen in view, so that each change can be seen. */
    private fun section(name: String): View? = SECTIONS.firstOrNull { it.name == name }?.let { s -> frameOf(s.name, scroll(a.column(*s.items.map(::setting).toTypedArray()).pad(10, 0, 10, 12)), true, .6f) }
    private fun setting(s: Setting): View {
        fun hinted(v: View) = if (s.hint == null) v else a.column(v, a.text(s.hint, 11.5f, C.muted, lines = 3).pad(4, 0, 4, 6))
        return when (s) {
            is Toggle -> { val on = store.on(s.key); line(null, s.name, s.hint, SwitchView(a, on).sized(a.dp(52), a.dp(32))) { store.set(s.key, !on); a.restyle() }.apply { setPadding(a.dp(4), 0, a.dp(4), 0); isSelected = on; contentDescription = s.name + if (on) ", on" else ", off" } }
            is Range -> {
                val now = store.num(s.key)
        fun say(v: Int) = "${v + s.plus}${s.unit}"
                val t = a.text(say(now), 13, C.text, true).apply { gravity = Gravity.END }.sized(a.dp(78), WRAP_CONTENT)
                fun put(v: Int) { if (v != store.num(s.key)) { store.set(s.key, v); a.restyle() } }
                val bar = SeekBar(a).apply {
                    min = 0; max = (s.max - s.min) / s.step; progress = (now - s.min) / s.step; contentDescription = s.name; progressTintList = android.content.res.ColorStateList.valueOf(C.accent); thumbTintList = progressTintList
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        private var touching = false
                        override fun onProgressChanged(b: SeekBar, v: Int, u: Boolean) { t.text = say(s.min + v * s.step); if (!touching) put(s.min + v * s.step) }
                        override fun onStartTrackingTouch(b: SeekBar) { touching = true; b.parent.requestDisallowInterceptTouchEvent(true) }; override fun onStopTrackingTouch(b: SeekBar) { touching = false; put(s.min + b.progress * s.step) }
                    })
                }
                hinted(a.column(a.row(a.text(s.name, 14.5f).sized(0, WRAP_CONTENT, 1f), t).pad(4, 10, 4, 0), bar.sized(MATCH_PARENT, a.dp(38))))
            }
            is Choice -> { val now = store.pick(s.key); hinted(a.column(a.text(s.name, 14.5f).pad(4, 12, 4, 8), chips(s.options.map { (v, n) ->
                val th = if (s.key == "theme") THEMES.first { it.id == v }.c else null
                a.button(n, th?.get(0) ?: if (v == now) C.select else C.container, th?.get(4) ?: if (v == now) C.text else C.muted) { if (v != now) { store.set(s.key, v); a.restyle() } }.apply { isSelected = v == now; pad(6, 4); if (v == now) background = a.press(th?.get(0) ?: C.select, C.accent) else if (th != null) background = a.press(th[0], C.line) }.sized(0, WRAP_CONTENT, 1f) }, 3))) }
            is Link -> line(null, s.name, s.hint, a.icon(R.drawable.u_right, s.name, 16, C.muted) { a.panel(s.panel) }) { a.panel(s.panel) }.apply { setPadding(a.dp(4), 0, 0, 0) }
        }
    }
    // ---- rules ----
    private var draft = Rule("", "audio", "")
    private fun hour(h: Int) = java.time.LocalTime.of(h, 0).format(Event.HM)
    fun says(r: Rule): String = when (r.on) { "audio" -> "When headphones or a speaker connect"; "power" -> "While charging"; "low" -> "When the battery is under 20%"; else -> "From ${hour(r.from)} to ${hour(r.to)}" + when (r.days) { "work" -> " on work days"; "free" -> " on days off"; else -> "" } }
    fun effect(r: Rule): String = when (r.kind) { "ws" -> a.label(r.does); "app" -> a.label(r.does); "theme" -> "Use the ${THEMES.firstOrNull { it.id == r.what }?.name ?: "?"} theme"; "dock" -> "Dock: " + r.what.split("|").mapNotNull { apps[it]?.label }.joinToString(", "); else -> "Nothing yet" }
    private fun rules(): View {
        val l = store.rules.map { r -> line(sign(R.drawable.u_bolt, if (r.id in a.holding) C.accent else C.blue), says(r), effect(r) + if (r.id in a.holding) ". On now." else "", SwitchView(a, !r.paused).apply { contentDescription = if (r.paused) "Turn on" else "Turn off"; setOnClickListener { store.rules = store.rules.map { if (it.id == r.id) it.copy(paused = !it.paused) else it }; a.follow(); a.panel("rules", true) } }.sized(a.dp(60), a.dp(50))) { draft = r; a.panel("rule") } }
        return frameOf("Rules", scroll(a.column(a.text(if (l.isEmpty()) "A rule does something by itself. Your music workspace can open when headphones connect, or a dark theme can come on at night." else "Tap a rule to change it.", 12, C.muted, lines = 5).pad(4, 0, 4, 10), *l.toTypedArray(), a.button("New rule", C.accent, C.surface) { draft = Rule("r" + System.nanoTime(), "audio", "w1"); a.panel("rule") }.top(8), a.text("Rules work while the home screen shows. A change that happens inside an app takes effect when you go home, so rules use almost no battery.", 11.5f, C.muted, lines = 4).pad(4, 12, 4, 0)).pad(10, 0, 10, 12)), false)
    }
    private fun rule(): View {
        val r = draft; fun to(n: Rule) { draft = n; val y = scroll; a.panel("rule", true); scrollTo(y) }
        fun b(n: String, on: Boolean, run: () -> Unit) = a.button(n, if (on) C.select else C.container, if (on) C.text else C.muted) { run() }.apply { isSelected = on }
        fun step(n: String, h: Int, set: (Int) -> Unit) = a.row(a.text(n, 13).sized(0, WRAP_CONTENT, 1f), a.button("−") { set((h + 23) % 24) }.apply { contentDescription = "$n an hour earlier" }.sized(a.dp(48), WRAP_CONTENT), a.text(hour(h), 13, C.text, true).apply { gravity = Gravity.CENTER }.sized(a.dp(74), WRAP_CONTENT), a.button("+") { set((h + 1) % 24) }.apply { contentDescription = "$n an hour later" }.sized(a.dp(48), WRAP_CONTENT)).pad(4, 0, 0, 6)
        val v = ArrayList<View>(); v += title("When"); v += chips(Rule.WHEN.map { (k, n) -> b(n, r.on == k) { to(r.copy(on = k)) } }, 2)
        if (r.on == "time") { v += step("From", r.from) { to(r.copy(from = it)) }; v += step("To", r.to) { to(r.copy(to = it)) }; v += chips(listOf("all" to "Every day", "work" to "Work days", "free" to "Days off").map { (k, n) -> b(n, r.days == k) { to(r.copy(days = k)) } }, 3) }
        v += title("Then"); v += chips(listOf(b("Go to a workspace", r.kind == "ws") { if (r.kind != "ws") to(r.copy(does = "w1")) }, b("Open an app", r.kind == "app") { a.panel("ruleapp") }, b("Show another dock", r.kind == "dock") { if (r.kind != "dock") draft = r.copy(does = "dock:"); a.panel("ruledock") }, b("Change the theme", r.kind == "theme") { if (r.kind != "theme") to(r.copy(does = "theme:black")) }), 2)
        when (r.kind) {
            "ws" -> v += chips((0 until store.count).map { n -> b(store.wsShort(n), r.does == "w${n + 1}") { to(r.copy(does = "w${n + 1}")) }.apply { contentDescription = store.wsName(n) } }, if (store.wsNames.take(store.count).any { it.isNotEmpty() }) 3 else 5)
            "theme" -> v += chips(THEMES.map { t -> b(t.name, r.what == t.id) { to(r.copy(does = "theme:" + t.id)) } }, 3)
            else -> v += a.text(effect(r), 13, C.text, lines = 4).pad(4, 4, 4, 8)
        }
        if (r.kind in listOf("dock", "theme")) v += a.text("It goes back by itself afterwards.", 11.5f, C.muted).pad(4, 0, 4, 6)
        val old = store.rules.any { it.id == r.id }
        v += a.row(*listOfNotNull(if (old) a.button("Delete", color = C.red) { store.rules = store.rules.filter { it.id != r.id }; a.follow(); a.panel("rules") } else null, a.button("Save", C.accent, C.surface) {
            if (!r.ready) a.say(if (r.kind == "dock") "Choose the apps for the dock first" else "Choose an app first") else { store.rules = if (old) store.rules.map { if (it.id == r.id) r else it } else store.rules + r; a.panel("rules"); a.follow() } }).toTypedArray()).top(8)
        return frameOf(if (old) "Change rule" else "New rule", scroll(a.column(*v.toTypedArray()).pad(10, 0, 10, 12)), false)
    }
    private fun ruleApps(dock: Boolean): View {
        fun picked() = if (draft.kind == "dock") draft.what.split("|").filter { it.isNotEmpty() } else emptyList()
        val l = appList(apps.all, { x -> if (!dock) { draft = draft.copy(does = "app:" + x.key); a.panel("rule") } else { val p = picked(); if (x.key !in p && p.size >= store.num("dockMax")) a.say("The dock is full") else draft = draft.copy(does = "dock:" + (if (x.key in p) p - x.key else p + x.key).joinToString("|")) } }, { x -> mark(if (dock) x.key in picked() else draft.does == "app:" + x.key, "chosen") })
        return frameOf(if (dock) "Apps for this dock" else "App to open", if (dock) a.column(l.apply { layoutParams = lin(MATCH_PARENT, 0, 1f) }, a.button("Done", C.accent, C.surface) { a.panel("rule") }.apply { layoutParams = lin(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(a.dp(10), a.dp(4), a.dp(10), a.dp(10)) } }) else l, true)
    }
    private fun wallpaper() = frameOf("Wallpaper", a.column(a.button("Use the night hills wallpaper") { moon() }, a.button("Choose another") { a.closePanel(); runCatching { a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) } }.top(6)).pad(10, 0, 10, 12), false)
    private fun moon() { a.say("Setting the wallpaper"); Work.run({ runCatching { WallpaperManager.getInstance(a).setBitmap(BitmapFactory.decodeResource(a.resources, R.drawable.moon), null, true, WallpaperManager.FLAG_SYSTEM) }.isSuccess }) { a.say(if (it) "Wallpaper set" else "The phone refused the wallpaper") } }
    private fun backup(): View {
        /** Asks for a second tap, because these can't be taken back. */
        fun twice(n: String, run: () -> Unit): TextView { var sure = false; lateinit var b: TextView; b = a.button(n, color = C.red) { if (sure) run() else { sure = true; b.text = "Tap again to do it" } }; return b }
        return frameOf("Backup and reset", a.column(a.text("A backup holds your settings, layout, dock and gestures. It leaves out what you opened and other apps' widgets.", 12, C.muted, lines = 4).pad(4, 0, 4, 10),
            a.row(a.button("Save a backup") { a.saveBackup() }, a.button("Restore a backup") { a.loadBackup() }), twice("Reset all settings") { a.resetSettings(); a.closePanel() }.top(14), twice("Clear the home screen and start fresh") { a.startOver() }.top(6)).pad(10, 0, 10, 12), false)
    }

    // ---- grid and bars ----
    private fun grid(): View {
        val note = a.text("", 12, C.yellow, lines = 2).pad(4, 4)
        fun hid() { val n = a.hiddenHere(); note.text = if (n == 0) "" else if (n == 1) "1 tile needs more room and is hidden." else "$n tiles need more room and are hidden."; note.visibility = if (n == 0) View.GONE else View.VISIBLE }
        fun slide(n: String, min: Int, max: Int, now: Int, set: (Int) -> Unit): View {
            val t = a.text("$now", 13, C.text, true).apply { gravity = Gravity.END }.sized(a.dp(32), WRAP_CONTENT)
            return a.row(a.text(n, 13).sized(a.dp(84), WRAP_CONTENT), SeekBar(a).apply { this.min = min; this.max = max; progress = now; contentDescription = n; setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { t.text = "$v"; set(v); a.dropAppViews(); a.refresh(); hid() }; override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {} }) }.sized(0, a.dp(40), 1f), t).pad(4, 0)
        }
        fun flip(n: String, on: Boolean, set: (Boolean) -> Unit) = a.button(n, if (on) C.select else C.container, if (on) C.text else C.muted) { set(!on); a.dropAppViews(); a.refresh(); a.panel("grid") }.apply { isSelected = on; textSize = 12f; pad(4, 6) }.sized(0, WRAP_CONTENT, 1f)
        hid()
        return frameOf("Grid and bars", a.column(slide("Columns", 3, 8, store.cols) { store.set("cols", it) }, slide("Rows", 4, 12, store.rows) { store.set("rows", it) }, slide("Gap", 0, 24, store.gap) { store.set("gap", it) }, slide("Icon size", 32, 64, store.icon) { store.set("icon", it) },
            a.row(*listOf("App names" to "labels", "Info row" to "info", "Dock" to "dockOn").map { (n, k) -> flip(n, store.on(k)) { store.set(k, it) } }.toTypedArray()).top(6), note).pad(10, 0, 10, 12), false)
    }

    // ---- gestures ----
    private fun gestures() = frameOf("Gestures", searched("Search gestures and actions", 8) { q ->
        Store.GESTURES.filter { (k, n, _) -> Commands.has(q, n + " " + a.label(store.gestures[k] ?: "none")) }.map { (k, n, r) ->
            LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; background = a.press(0); minimumHeight = a.dp(50); pad(8, 0)
                addView(android.widget.ImageView(a).apply { setImageDrawable(a.getDrawable(r)!!.mutate().apply { setTint(C.blue) }) }, lin(a.dp(24), a.dp(24))); addView(a.text(n, 13, lines = 2).pad(12, 0, 6, 0), lin(0, WRAP_CONTENT, 1f)); addView(a.text(a.label(store.gestures[k] ?: "none"), 12).apply { background = a.box(C.select); pad(9, 7); maxWidth = a.dp(190) })
                setOnClickListener { pick = k; a.panel("pick") } }
        } + if (q.isBlank()) listOf(a.button("Reset to defaults") { store.gestures = Store.DEFAULTS; a.panel("gest"); a.say("Gestures reset") }.top(10)) else emptyList()
    }, true)
    private fun picker(): View? {
        val k = pick ?: return null; val g = k.removePrefix("icon:").takeIf { it != k }; val key = if (g == null) "" else gesApp ?: return null
        val now = a.resolve((if (g == null) store.gestures[k] else store.iconDoes["$key|$g"]) ?: "none")
        fun choose(v: String) { if (g == null) { store.gestures = store.gestures + (k to v); a.panel("gest") } else { a.setIcon(key, g, v.takeIf { it != "none" }); a.panel("iconges") } }
        fun b(n: String, v: String, g: Glyph? = null) = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = a.dp(46); pad(10, 4); background = a.press(if (v == now) C.select else C.container); isSelected = v == now; g?.let { addView(pic(it, 20)) }; addView(a.text(n, 12.5f, lines = 2).pad(if (g == null) 0 else 10, 0, 0, 0), lin(0, WRAP_CONTENT, 1f)); setOnClickListener { choose(v) } }.sized(0, a.dp(46), 1f)
        val pop = now.startsWith("widget:"); val name = if (g == null) Store.GESTURES.first { it.first == k }.second else Store.ICON.first { it.first == g }.second + " on " + apps[key]?.label
        val does = Store.ACTIONS.map { (v, n) -> v to if (g != null && v == "none") "Nothing of its own" else if (v.length == 2 && v[0] == 'w') a.label(v) else n }
        return frameOf(name, searched("Search actions and apps") { q ->
            val top = if (g == null || !Commands.has(q, "Pop up a widget")) emptyList() else listOf(line(null, "Pop up a widget", if (pop) a.label(now) else "Shows any app's widget over the whole screen.") { a.panel("popup") }.apply { background = a.press(if (pop) C.select else C.container) })
            val acts = does.filter { Commands.has(q, it.second) }; val open = apps.all.filter { x -> apps.spoken(x).any { Commands.has(q, it) } }
            top + (if (acts.isEmpty()) emptyList() else listOf(title("Launcher actions"), chips(acts.map { (v, n) -> b(n, v) }, 2))) + if (open.isEmpty()) emptyList() else listOf(title("Open an app"), chips(open.map { b(it.label, "app:" + it.key, apps.glyph(it.key)) }, 2))
        }, true)
    }

    /** The app whose gestures are being set, and the panel to go back to. */
    private var gesApp: String? = null; private var gesFrom = "item"
    private fun gestures(app: String, from: String) { gesApp = app; gesFrom = from; a.panel("iconges") }
    private fun iconGestures(): View? {
        val key = gesApp?.takeIf { apps[it] != null } ?: return null
        val v = Store.ICON.map { (g, n) -> val does = store.iconDoes["$key|$g"]; line(null, n, null, a.text(does?.let(a::label) ?: "Not set", 12, if (does == null) C.muted else C.text).apply { background = a.box(C.select); pad(9, 7); maxWidth = a.dp(210) }.sized(WRAP_CONTENT, WRAP_CONTENT)) { pick = "icon:$g"; a.panel("pick") }.apply { setPadding(a.dp(4), 0, a.dp(4), 0) } }
        return frameOf("Gestures on " + apps[key]?.label, a.column(a.text("Works on this app's icon on a workspace, in a group and in the dock. A swipe that is not set does what it does on the desktop.", 12, C.muted, lines = 4).pad(4, 0, 4, 8), *v.toTypedArray()).pad(10, 0, 10, 12), false)
    }

    // ---- widgets ----
    private var inside = false; private var widgetList: WidgetList? = null
    /** What was typed in the widget list, kept while it is drawn again. */
    private var keepFind: String? = null
    private fun agenda() = Item("c" + System.nanoTime(), Kind.AGENDA, 0, 0, minOf(3, store.cols), minOf(5, store.rows))
    private fun addMonth() { val least = minOf(5, store.rows); for (h in store.rows downTo least) { val i = Item("c" + System.nanoTime(), Kind.MONTH, 0, 0, store.cols, h); if (h == least || Grid.fits(i, a.items[a.desk.current], store.cols, store.rows)) { a.add(i); return } } }
    /** The calendar tiles, offered in the widget list. */
    private fun own() = listOf(
        OwnWidget("Agenda", "The next days of your calendar", minOf(3, store.cols), minOf(5, store.rows), { AgendaTile(a, store).apply { load() } }) { a.add(agenda()) },
        OwnWidget("Month", "A month calendar with your events", store.cols, store.rows, { MonthTile(a, store).apply { load() } }) { addMonth() })
    private fun widgets(pop: Boolean = false): View {
        val into = if (pop) "$gesApp|${pick?.removePrefix("icon:")}" else if (inside) "icon" else "tile"
        val how = if (pop) emptyArray() else arrayOf<View>(chips(listOf(false to "On the workspace", true to "Inside an icon").map { (x, n) -> a.button(n, if (x == inside) C.select else C.container, if (x == inside) C.text else C.muted) { inside = x; keepFind = widgetList?.typed; a.panel("widgets", true) }.apply { isSelected = x == inside } }, 2),
            a.text(if (inside) "Takes one icon's space. A tap opens the widget over the whole screen." else "Shows on the workspace all the time.", 12, C.muted, lines = 2).pad(4, 0, 4, 2))
        return frameOf(if (pop) "Choose a widget to pop up" else "Add a widget", WidgetList(a, this, how.toList(), if (pop || inside) emptyList() else own(), keepFind.orEmpty().also { keepFind = null }) { a.addWidget(it, into) }.also { widgetList = it }.view, true)
    }

    // ---- calendars ----
    private fun calendars(): View {
        val s = Calendars.sources(a)
        val v = if (!Calendars.allowed(a)) listOf(a.text("Allow calendar access first.", 13, C.muted), a.button("Allow", C.accent, C.surface) { ask("calendar") }.top(10))
        else if (s.isEmpty()) listOf(a.text("No calendars found on this phone.", 13, C.muted))
        else return s.let { all ->
            fun row(c: Calendars.Source): View {
                val on = c.id !in store.hiddenCalendars; lateinit var v: View
                v = line(null, c.name, c.account, a.text(if (on) "shown" else "hidden", 12, if (on) C.nearest(c.color) else C.muted).pad(8, 0, 14, 0).sized(WRAP_CONTENT, WRAP_CONTENT)) { store.hiddenCalendars = if (on) store.hiddenCalendars + c.id else store.hiddenCalendars - c.id; a.reloadCalendars(); (v.parent as? ViewGroup)?.let { p -> val at = p.indexOfChild(v); p.removeViewAt(at); p.addView(row(c), at, lin(MATCH_PARENT, WRAP_CONTENT)) } }; return v
            }
            if (all.size > 8) frameOf("Calendars", searched("Search calendars") { q -> all.filter { Commands.has(q, it.name + " " + it.account) }.map(::row) }, true) else frameOf("Calendars", scroll(a.column(*all.map(::row).toTypedArray()).pad(10, 0, 10, 12)), false)
        }
        return frameOf("Calendars", scroll(a.column(*v.toTypedArray()).pad(10, 0, 10, 12)), false)
    }

    // ---- what the phone still has to allow ----
    private fun held(role: String) = a.getSystemService(RoleManager::class.java).isRoleHeld(role)
    private fun allowed(p: String) = a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun settings(vararg actions: String, uri: Uri? = null) { for (x in actions) if (runCatching { a.startActivity(Intent(x, uri)) }.isSuccess) return; a.say("Open this from the phone's Settings") }
    fun explain(p: String) { if (p.isNotEmpty() && !a.shouldShowRequestPermissionRationale(p)) { a.say("Android won't ask again. Turn it on under Permissions."); settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri = Uri.parse("package:" + a.packageName)) } }
    private fun setup(): View {
        fun step(n: String, why: String, done: Boolean, run: () -> Unit) = line(null, n, why, a.text(if (done) "on" else "turn on", 12, if (done) C.surface else C.text, true).apply { background = a.box(if (done) C.green else C.select); pad(10, 7) }.sized(WRAP_CONTENT, WRAP_CONTENT)) { run() }.apply { setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4)) }
        return frameOf("Phone access", scroll(a.column(
            step("Home app", "Opens this launcher when you go home.", held(RoleManager.ROLE_HOME)) { if (held(RoleManager.ROLE_HOME)) settings(Settings.ACTION_HOME_SETTINGS) else a.askHome() },
            step("Assistant", "Choose Hypr Launcher as the digital assistant app." + if (android.os.Build.MANUFACTURER.equals("samsung", true)) " Then set Settings > Advanced features > Side button > Long press to the digital assistant." else " Holding the power button then opens it, if your phone allows that.", held(RoleManager.ROLE_ASSISTANT)) { settings(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) },
            step("Microphone", "Lets the assistant hear you while it is open.", allowed(Manifest.permission.RECORD_AUDIO)) { if (!allowed(Manifest.permission.RECORD_AUDIO)) ask("mic") },
            step("Calendar", "Shows your events in the agenda and month, and finds them in search.", allowed(Manifest.permission.READ_CALENDAR)) { if (!allowed(Manifest.permission.READ_CALENDAR)) ask("calendar") },
            step("Contacts", "Finds people in app search, and lets the assistant call or message them.", allowed(Manifest.permission.READ_CONTACTS)) { if (!allowed(Manifest.permission.READ_CONTACTS)) ask("contacts") },
            step("Notification dots", "Shows which apps have something waiting. Only the app's name is kept, not what it says. If Android blocks it, open App info, tap the three dots and choose Allow restricted settings.", Dots.allowed(a)) { if (Dots.allowed(a)) dots() else ask("dots") },
            step("Usage access", "Lets search put your most used apps on top, and lets a gesture go back to your last app. If Android blocks it, open App info, tap the three dots and choose Allow restricted settings.", apps.canSeeUsage()) { if (apps.canSeeUsage()) usage() else ask("usage") },
            a.button("App info") { settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri = Uri.parse("package:" + a.packageName)) }.top(6),
            a.text("This launcher reads the list of your installed apps, because it has to show them. It has no internet access, so what it reads stays on your phone.", 12, C.muted, lines = 4).pad(4, 12, 4, 8), a.button("Privacy policy") { a.panel("privacy") }).pad(10, 0, 10, 12)), false)
    }

    // ---- what is read and why, said before Android asks ----
    /** The panel to go back to, or null for the home screen. */
    private var asker: String? = null
    /** What was typed in app search before a question about contacts took its place. */
    var searched: String? = null
    fun ask(what: String) { asker = a.panel; a.panel("why:$what") }
    private fun notNow() { val p = asker; asker = null; if (p == null) a.closePanel() else a.panel(p) }
    private fun why(what: String): View? {
        val (name, about) = WHY[what] ?: return null
        fun agree() { notNow(); when (what) { "contacts" -> a.askPermission(Manifest.permission.READ_CONTACTS); "calendar" -> a.askPermission(Manifest.permission.READ_CALENDAR); "mic" -> a.askPermission(Manifest.permission.RECORD_AUDIO); "dots" -> dots(); "usage" -> usage() } }
        return frameOf(name, a.column(a.text(about, 13.5f, lines = 14).pad(4, 0, 4, 12), a.row(a.button("Not now") { notNow() }, a.button("Agree", C.accent, C.surface) { agree() })).pad(10, 0, 10, 12), false)
    }
    /** The policy that is also on the store page. It is a file inside the app, so it opens without internet. */
    private fun privacy(): View {
        val bold = Regex("\\*\\*(.+?)\\*\\*")
        val lines = a.resources.openRawResource(R.raw.privacy).bufferedReader().readText().lines().filter { it.isNotBlank() && !it.startsWith("# ") }.map { l ->
            if (l.startsWith("## ")) a.text(l.drop(3), 15, C.text, true, 3).pad(4, 18, 4, 4)
            else {
                val s = android.text.SpannableStringBuilder(l.replace(Regex("^- "), "• ")); while (true) { val m = bold.find(s) ?: break; val inner = m.groupValues[1]; s.replace(m.range.first, m.range.last + 1, inner); s.setSpan(android.text.style.ForegroundColorSpan(C.accent), m.range.first, m.range.first + inner.length, 0) }
                a.text("", 13, lines = 60).apply { text = s; setLineSpacing(0f, 1.25f) }.pad(4, 5)
            }
        }
        return frameOf("Privacy policy", scroll(a.column(*lines.toTypedArray()).pad(12, 0, 12, 16)), true)
    }
    private fun usage() = settings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    private fun dots() {
        if (runCatching { a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Dots.service(a).flattenToString())) }.isFailure) settings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
}

/** Said in full before Android's own question, so that nobody agrees to something they were not told. */
val WHY = mapOf(
    "contacts" to ("Your contacts" to "Hypr Launcher reads the names and phone numbers in your contacts, so that app search can find people, and so that the assistant can call or message someone you name.\n\nThey are read only while search or the assistant is open. They are not stored by the launcher or sent anywhere."),
    "calendar" to ("Your calendar" to "Hypr Launcher reads your calendars and events, so that it can show them in the agenda, the month and the bar, find them in app search, and answer when you ask the assistant what is on a day.\n\nIt never changes them, and they are not sent anywhere."),
    "mic" to ("The microphone" to "Hypr Launcher listens through the microphone while its assistant is open on the screen, so that you can say what to open.\n\nThe sound goes to the speech service on your phone, usually Google's, which turns it into words. Its maker's own privacy terms apply. The launcher itself does not store the sound or send it anywhere else."),
    "dots" to ("Your notifications" to "Android will let Hypr Launcher read all your notifications. It uses only which app each one came from, so that it can put a dot on that app's icon.\n\nIt does not keep what they say, and nothing is sent anywhere."),
    "usage" to ("App usage" to "Hypr Launcher reads which apps you use and for how long, so that search can put your most used apps on top and a gesture can go back to your last app.\n\nThis stays on your phone and is not sent anywhere."),
)
