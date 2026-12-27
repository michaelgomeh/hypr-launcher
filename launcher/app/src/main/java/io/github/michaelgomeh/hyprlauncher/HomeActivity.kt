package io.github.michaelgomeh.hyprlauncher

import android.app.Activity
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.database.ContentObserver
import android.graphics.Rect
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.CalendarContract
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import kotlin.math.roundToInt

private const val GOOGLE = "com.google.android.googlequicksearchbox"
private const val HOST = 1024
private const val REQ_BIND = 1
private const val REQ_CONFIG = 2
private const val REQ_CAL = 3
private const val REQ_ANY = 4
private const val REQ_SAVE = 5
private const val REQ_LOAD = 6

/** Shows nothing of the widget host's own: the tile frame is ours. */
class HomeActivity : Activity(), GestureRoot.Host {
    lateinit var store: Store; lateinit var apps: Apps
    lateinit var root: GestureRoot; lateinit var desk: Desk; lateinit var over: Over
    private lateinit var bar: LinearLayout; private lateinit var scrim: View; private lateinit var ghost: TextView; private lateinit var toast: TextView
    lateinit var widgets: AppWidgetManager; private lateinit var host: AppWidgetHost
    lateinit var sheets: Sheets
    private val ui = Handler(Looper.getMainLooper())
    var items: List<List<Item>> = emptyList(); private set
    var focus: String? = null
    /** The open panel: "drawer", "menu" and so on, or null on the home screen. */
    var panel: String? = null; private set
    private val views = HashMap<String, View>()
    private var next: Event? = null
    private var pending: Int = 0
    /** Where the widget being added goes: "tile", "icon", or "component|gesture" for one that pops up. */
    private var into: String = "tile"
    var insetTop = 0; var insetBottom = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this); apps = Apps(this, store); apps.reload()
        widgets = AppWidgetManager.getInstance(this); host = AppWidgetHost(this, HOST)
        if (!store.seeded) Seed.run(store, apps)
        items = store.items; pending = b?.getInt("pending") ?: 0; into = b?.getString("into") ?: "tile"
        window.setDecorFitsSystemWindows(false)

        sheets = Sheets(this); build(store.start)
        if (b == null) handle(intent)
        runCatching { getSystemService(android.hardware.camera2.CameraManager::class.java).registerTorchCallback(torches, ui) }
        getSystemService(LauncherApps::class.java).registerCallback(packages, ui)
        registerReceiver(clock, IntentFilter().apply { addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_TIME_CHANGED) }, RECEIVER_EXPORTED)
        if (b == null && store.firstTime()) panel("setup")
    }
    /** Makes every view from the current settings. It runs again when a setting changes the look. */
    private fun build(at: Int) {
        C.load(this, store); views.clear()
        root = GestureRoot(this); desk = Desk(this, store, at); over = Over(this); bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = box(C.alpha(C.surface, C.bar), C.accent); clipToOutline = true; pad(1) }
        scrim = View(this).apply { setBackgroundColor(C.alpha(C.surface, store.num("statusAlpha") / 100f)); if (store.on("noStatus")) visibility = View.GONE }
        ghost = text("", 13).apply { background = box(C.container, C.accent); pad(16, 12); elevation = dp(8).toFloat(); visibility = View.GONE }
        toast = text("", 13, lines = 3).apply { background = box(C.surface, C.accent); pad(14, 10); visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        root.addView(desk, frame(MATCH_PARENT, MATCH_PARENT)); root.addView(bar, frame(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)); root.addView(scrim, frame(MATCH_PARENT, 0, Gravity.TOP))
        root.addView(over, frame(MATCH_PARENT, MATCH_PARENT)); root.addView(ghost, frame(WRAP_CONTENT, WRAP_CONTENT)); root.addView(toast, frame(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        root.host = this; root.holdMs = store.num("hold").toLong(); root.least = store.num("swipe"); root.haptics = store.on("haptics")
        root.setOnApplyWindowInsetsListener { _, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); val ime = i.getInsets(WindowInsets.Type.ime()).bottom
            insetTop = s.top; insetBottom = s.bottom; fit(maxOf(0, ime - s.bottom)); WindowInsets.CONSUMED
        }
        setContentView(root); fit(0); refresh(false)
        // The other workspaces follow once this one is on the screen.
        root.postOnAnimation { ui.post { if (!isDestroyed) refresh() } }
        window.insetsController?.apply {
            // A light theme tints the status bar light, so its icons turn dark.
            val m = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS; setSystemBarsAppearance(if (C.light && store.num("statusAlpha") >= 50) m else 0, m)
            systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; if (store.on("noStatus")) hide(WindowInsets.Type.statusBars()) else show(WindowInsets.Type.statusBars())
        }
    }
    /** Shows a changed setting at once and keeps the open panel where it was. */
    fun restyle() { val open = panel; val y = sheets.scroll; build(desk.current); reloadCalendars(); if (open != null) { panel = null; panel(open, true); sheets.scrollTo(y) } }

    private fun fit(ime: Int) {
        (scrim.layoutParams as FrameLayout.LayoutParams).height = insetTop
        val up = store.pick("barSide") == "top"
        (bar.layoutParams as FrameLayout.LayoutParams).apply { gravity = if (up) Gravity.TOP else Gravity.BOTTOM; setMargins(dp(4), if (up) insetTop + dp(4) else 0, dp(4), if (up) 0 else insetBottom + dp(6)) }
        over.setPadding(0, insetTop, 0, insetBottom + ime); (toast.layoutParams as FrameLayout.LayoutParams).setMargins(dp(24), insetTop + dp(8), dp(8), 0)
        bar.measure(View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
        val room = if (bar.childCount == 0) 0 else dp(10) + bar.measuredHeight; bar.visibility = if (bar.childCount == 0) View.GONE else View.VISIBLE
        (desk.layoutParams as FrameLayout.LayoutParams).setMargins(0, insetTop + if (up) room else 0, 0, insetBottom + if (up) 0 else room)
        root.requestLayout()
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("pending", pending); o.putString("into", into) }
    override fun onStart() { super.onStart(); watch.start(); runCatching { host.startListening() } }
    override fun onStop() { super.onStop(); watch.stop(); runCatching { host.stopListening() } }
    override fun onResume() { super.onResume(); apps.stale(); warm(); Speech.remember(this, store); follow(); watchCalendars(); reloadCalendars(); drawBar(); if (panel == "setup") panel("setup") }
    override fun onDestroy() {
        super.onDestroy(); runCatching { getSystemService(LauncherApps::class.java).unregisterCallback(packages) }; runCatching { unregisterReceiver(clock) }; runCatching { getSystemService(android.hardware.camera2.CameraManager::class.java).unregisterTorchCallback(torches) }; contentResolver.unregisterContentObserver(calendars)
    }
    /** The phone's own colours follow its wallpaper and its dark mode. */
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); if ((store.themeNow ?: store.pick("theme")) == "phone") restyle() else fit(0) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handle(i) }
    private fun handle(i: Intent) {
        val pin = i.getStringExtra("pin")
        if (pin != null) { i.removeExtra("pin"); closePanel(); return pinned(pin) }
        val act = i.getStringExtra("run")
        if (act != null) { i.removeExtra("run"); closePanel(); run(act) }
        else if (i.hasCategory(Intent.CATEGORY_HOME)) { if (panel != null) closePanel() else if (hasWindowFocus()) go(store.start) }
    }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (!sheets.back()) closePanel() }

    // ---- rules ----
    private val watch = Watch(this) { follow() }
    /** The rules that hold now. */
    var holding: Set<String> = emptySet(); private set
    /** Puts what the rules ask for in place, and takes it away again once they no longer hold. */
    fun follow(now: Now? = null) {
        val all = store.rules; if (all.isEmpty() && holding.isEmpty()) return
        if (dockHeld != null || held != null) return
        val on = (now ?: watch.now(java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek == java.time.DayOfWeek.SUNDAY)).let { n -> all.filter(n::meets) }
        val fresh = on.filter { it.id !in holding }; holding = on.map { it.id }.toSet()
        val dock = on.lastOrNull { it.kind == "dock" }?.what?.split("|")?.filter { apps[it] != null }?.takeIf { it.isNotEmpty() }; val theme = on.lastOrNull { it.kind == "theme" }?.what?.takeIf { t -> THEMES.any { it.id == t } }
        val redo = theme != store.themeNow; val bar = dock != store.dockNow; store.themeNow = theme; store.dockNow = dock
        if (redo) restyle() else if (bar) { drawBar(); fit(0) }
        // Nothing jumps away from a panel that is being used.
        if (panel == null) { fresh.lastOrNull { it.kind == "ws" }?.let { run(it.does) }; fresh.lastOrNull { it.kind == "app" }?.let { run(it.does) } }
    }

    private val packages = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) {
            // A second copy of an app, in a work profile or Dual Messenger, is not the one shown here.
            if (u != android.os.Process.myUserHandle()) return
            apps.reload(); items.flatten().filter { i -> i.kind == Kind.GROUP && i.apps.any { it.substringBefore('/') == p } }.forEach { views.remove(it.id) }
            change(items.map { l -> l.mapNotNull { i -> if (i.kind != Kind.APP && i.kind != Kind.GROUP) i else i.copy(apps = i.apps.filter { it.substringBefore('/') != p }).takeIf { it.apps.isNotEmpty() } } })
            store.dock = store.dock.filter { it.substringBefore('/') != p }; drawBar()
        }
        override fun onPackageAdded(p: String, u: UserHandle) = reloadApps()
        override fun onPackageChanged(p: String, u: UserHandle) = reloadApps()
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = reloadApps()
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) {}
    }
    private val clock = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { views.values.forEach { (it as? MonthTile)?.reset() }; reloadCalendars() } }
    private val calendars = object : ContentObserver(ui) { override fun onChange(self: Boolean) { ui.removeCallbacks(late); ui.postDelayed(late, 600) } }
    private var watching = false
    private fun watchCalendars() { if (!watching && Calendars.allowed(this)) watching = runCatching { contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, calendars) }.isSuccess }
    private val late = Runnable { reloadCalendars() }
    private fun reloadApps() { apps.forgetPack(); apps.reload(); dropAppViews(); refresh(); warm() }
    /** Icons and labels are drawn once, so a change to them needs new views. */
    fun dropAppViews() { items.flatten().filter { it.kind == Kind.APP || it.kind == Kind.GROUP || it.kind == Kind.PEEK }.forEach { views.remove(it.id) } }

    fun reloadCalendars() {
        views.values.forEach { (it as? CalendarTile)?.load() }
        val hidden = store.hiddenCalendars; val now = System.currentTimeMillis()
        Work.run({ Calendars.events(this, LocalDate.now(), LocalDate.now().plusDays(1), hidden).filter { !it.allDay && it.begin > now }.minByOrNull { it.begin } }) { next = it; drawBar() }
    }

    // ---- tiles ----
    fun change(to: List<List<Item>>) { items = to; store.items = to; refresh() }
    fun edit(id: String, f: (Item) -> Item?) { views.remove(id); change(items.map { l -> l.mapNotNull { if (it.id == id) f(it) else it } }) }
    private fun warm() = apps.warm(dp(48).toFloat() * .96f)
    /** The workspaces an app is on, alone or in a group. */
    fun homesOf(key: String): List<Int> = (0 until store.count).filter { n -> items[n].any { (it.kind == Kind.APP || it.kind == Kind.GROUP) && key in it.apps } }
    /** The same in words, or null when it is nowhere. */
    fun whereIs(key: String): String? = listOfNotNull(homesOf(key).takeIf { it.isNotEmpty() }?.joinToString(", ", "On ") { store.wsName(it) }, "in the dock".takeIf { key in store.dock }).takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar(Char::uppercase)
    /** The workspace with one tile at a new place and size and the others moved out of its way, or null when they don't all fit. */
    fun resized(id: String, to: Rect): List<Item>? {
        val all = items[desk.current]; val now = Grid.place(all, store.cols, store.rows); val shown = now.items.associateBy { it.id }
        val next = all.map { (shown[it.id] ?: it).let { i -> if (i.id == id) i.copy(x = to.left, y = to.top, w = to.width(), h = to.height()) else i } }
        val r = Grid.place(next, store.cols, store.rows, id); if (r.hidden > now.hidden) return null
        val put = r.items.associateBy { it.id }; return next.map { put[it.id] ?: it }
    }
    fun resize(id: String, to: Rect): Boolean {
        val l = resized(id, to) ?: return false
        // A widget keeps its view and is told its new size. The other tiles are drawn for one size, so they are made again.
        if (find(id)?.kind != Kind.WIDGET) views.remove(id)
        change(items.mapIndexed { n, o -> if (n == desk.current) l else o }); return true
    }
    fun find(id: String?) = items.flatten().firstOrNull { it.id == id }
    fun nameOf(i: Item) = when (i.kind) {
        Kind.APP -> apps[i.apps.first()]?.label ?: "App"; Kind.GROUP -> i.name.ifEmpty { "Group" }; Kind.AGENDA -> "Agenda"; Kind.MONTH -> "Month"
        Kind.WIDGET, Kind.PEEK -> i.name.ifEmpty { widgetName(i.widgetId) }
    }
    private fun widgetName(id: Int) = widgets.getAppWidgetInfo(id)?.loadLabel(packageManager) ?: "Widget"
    fun refresh(all: Boolean = true) {
        desk.pages.forEachIndexed { n, p ->
            if (!all && n != desk.current) return@forEachIndexed
            val r = Grid.place(items[n], store.cols, store.rows); p.show(r.items.map { it to viewOf(it) }, emptyText(n)); p.grid = (panel == "grid" || panel == "resize") && n == desk.current
        }
        val alive = items.flatten().map { it.id }.toSet(); views.keys.retainAll(alive); mark(); drawBar(); fit(0)
    }
    fun hiddenHere() = Grid.place(items[desk.current], store.cols, store.rows).hidden

    private fun viewOf(i: Item): View = views.getOrPut(i.id) {
        when (i.kind) {
            Kind.APP -> AppView(this, apps.glyph(i.apps.first()), nameOf(i), store.icon, true, store.on("labels"), store.on("plate"), store.num("labelSize"), false, dot(i.apps.first())).apply { setOnClickListener { open(i.apps.first(), it) } }
            Kind.PEEK -> AppView(this, apps.glyph(i.widgetId, i.apps.firstOrNull() ?: "?"), nameOf(i), store.icon, true, store.on("labels"), store.on("plate"), store.num("labelSize"), false, null, true).apply { setOnClickListener { peek(i.widgetId) } }
            Kind.GROUP -> GroupView(this, i)
            Kind.AGENDA -> AgendaTile(this, store).wire(); Kind.MONTH -> MonthTile(this, store).wire()
            Kind.WIDGET -> widgetView(i.widgetId)
        }
    }
    /** The package to show a dot for, or null while dots are off. */
    fun dot(key: String) = if (store.on("dots")) key.substringBefore('/') else null
    private fun CalendarTile.wire() = apply { onSettings = { panel("calendars") }; onAllow = { sheets.ask("calendar") }; onNote = { say(it) }; load() }
    fun widgetView(id: Int): View {
        val info = widgets.getAppWidgetInfo(id) ?: return text("This widget is no longer available.", 12, C.muted, lines = 4).apply { background = box(C.alpha(C.surface, .86f), C.outline); gravity = Gravity.CENTER; pad(8) }
        val v = host.createView(applicationContext, id, info)
        return object : FrameLayout(this) {
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                super.onSizeChanged(w, h, ow, oh); val d = resources.displayMetrics.density; if (w == 0 || h == 0) return
                v.updateAppWidgetSize(Bundle(), listOf(android.util.SizeF(w / d, h / d)))
            }
        }.apply { v.setPadding(0, 0, 0, 0); addView(v, frame(MATCH_PARENT, MATCH_PARENT)); foreground = box(0, C.outline); background = box(C.alpha(C.surface, .5f)); clipToOutline = true }
    }
    /** Up to four apps that open with one tap; more than that shows a grid that opens the group. */
    inner class GroupView(ctx: Context, val i: Item) : ViewGroup(ctx) {
        private val small = i.w * i.h == 1
        /** The app whose icon is at a point. The space around the icons, the "+N" and a one-cell group belong to the group itself. */
        fun appAt(x: Float, y: Float): String? {
            if (small) return null; val r = dp(if (i.apps.size > 4) 28 else 38) / 2f + dp(8)
            // Even crowded icons leave a little room between them to the group.
            val n = views().indexOfFirst { it is AppView && kotlin.math.abs(x - (it.left + it.right) / 2f) <= minOf(r, it.width / 2f - dp(3)) && kotlin.math.abs(y - (it.top + it.bottom) / 2f) <= minOf(r, it.height / 2f - dp(3)) }; return i.apps.getOrNull(n)
        }
        init {
            background = context.box(C.alpha(C.surface, C.tile), C.outline); contentDescription = nameOf(i)
            val more = if (small || i.apps.size <= 9) 0 else i.apps.size - 8
            i.apps.take(if (small) 4 else if (more > 0) 8 else 9).forEach { k -> addView(AppView(ctx, apps.glyph(k), apps[k]?.label ?: "App", if (small) 15 else if (i.apps.size > 4) 28 else 38, false, false, dotFor = dot(k)).apply { if (small) { isClickable = false; background = null } else setOnClickListener { open(k, it) } }) }
            if (more > 0) addView(context.text("+$more", 14, C.muted, true).apply { gravity = Gravity.CENTER; contentDescription = "$more more in ${nameOf(i)}"; background = context.press(0); setOnClickListener { focus = i.id; panel("group") } })
            if (small) setOnClickListener { focus = i.id; panel("group") }
        }
        override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)); views().forEach { val (cw, ch) = cell(); it.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY)) } }
        private fun per() = if (childCount > 4) 3 else 2
        private fun cell(): Pair<Int, Int> { val p = dp(4); val n = per(); return (measuredWidth - 2 * p) / n to (measuredHeight - 2 * p) / n }
        override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val (cw, ch) = cell(); val n = per(); val lines = (childCount + n - 1) / n; val y0 = (height - lines * ch) / 2
            views().forEachIndexed { k, v -> val line = k / n; val inLine = if (line == lines - 1) childCount - line * n else n; val x0 = (width - inLine * cw) / 2; val x = x0 + (k % n) * cw; v.layout(x, y0 + line * ch, x + cw, y0 + (line + 1) * ch) }
        }
    }
    private fun mark() { desk.pages.forEach { p -> p.tiles.values.forEach { (i, v) -> if (i.kind != Kind.APP && i.kind != Kind.PEEK) { val c = if (i.id == focus) C.accent else C.outline; if (i.kind == Kind.WIDGET) v.foreground = box(0, c) else v.background = box(C.alpha(C.surface, C.tile), c) } } } }

    fun open(key: String, from: View? = null) { if (!apps.open(key, from)) say("That app can't be opened") }

    // ---- bar ----
    fun drawBar() {
        // New views would drop the icon that is being dragged. The drop draws the bar again.
        if (dockHeld != null) return
        bar.removeAllViews()
        if (store.on("info")) bar.addView(row(text(find(focus)?.takeIf { it in items[desk.current] }?.let(::nameOf) ?: store.wsName(desk.current), 11.5f).sized(0, WRAP_CONTENT, 1f),
            text(infoRight(), 11.5f, C.muted).apply { gravity = Gravity.END }.sized(0, WRAP_CONTENT, 1.4f)).pad(12, 5), lin(MATCH_PARENT, dp(25 * maxOf(1f, C.scale))))
        val size = store.num("dockIcon")
        if (store.on("dockOn")) bar.addView(LinearLayout(this).apply {
            pad(4, 2, 4, 0)
            (store.dockNow ?: store.dock).take(store.num("dockMax")).forEach { k -> addView(AppView(context, apps.glyph(k), apps[k]?.label ?: "App", size, false, false, dotFor = dot(k)).apply { tag = "dock:$k"; setOnClickListener { open(k, it) } }, lin(0, MATCH_PARENT, 1f)) }
            if ((store.dockNow ?: store.dock).isEmpty()) addView(context.text("Hold here to choose your dock apps", 12, C.muted).apply { gravity = Gravity.CENTER; tag = "dock:" }, lin(MATCH_PARENT, MATCH_PARENT))
        }, lin(MATCH_PARENT, dp(size + 20)))
        val pills = store.on("pills"); val find = store.on("btnApps"); val mic = store.on("btnMic")
        if (!pills && !find && !mic) return
        val tight = store.count > 6
        bar.addView(LinearLayout(this).apply {
            pad(4, 3); gravity = Gravity.CENTER
            if (find) addView(icon(R.drawable.u_grid, "All apps", 22, C.accent) { run("drawer") }, lin(dp(if (tight) 36 else 42), MATCH_PARENT))
            if (pills) for (n in 0 until store.count) { val on = n == desk.current; addView(Pill(context, n, on), lin(0, MATCH_PARENT, 1f + (store.wsNames[n].length - 1).coerceIn(0, 6) * .16f).apply { val m = dp(if (tight) 1 else 2); setMargins(m, 0, m, 0) }) }
            if (mic) addView(icon(R.drawable.u_mic, "Assistant") { run("assist") }, lin(dp(if (tight) 34 else 40), MATCH_PARENT))
        }, lin(MATCH_PARENT, dp(50)))
    }
    private fun infoRight(): String {
        val date = LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMM", java.util.Locale.ENGLISH))
        return when (store.pick("infoRight")) {
            "none" -> ""; "date" -> date
            "battery" -> registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { b -> val n = b.getIntExtra("level", 0) * 100 / b.getIntExtra("scale", 100).coerceAtLeast(1); "Battery $n%" + if (b.getIntExtra("plugged", 0) != 0) ", charging" else "" } ?: ""
            else -> next?.let { it.starts.format(Event.HM) + " " + it.title } ?: date
        }
    }
    inner class Pill(ctx: Context, val n: Int, val on: Boolean) : View(ctx) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(13 * C.scale).toFloat(); typeface = Fonts.bold(ctx); color = if (on) C.surface else C.text }
        init { tag = "ws:$n"; contentDescription = store.wsName(n); isSelected = on; background = context.press(if (on) C.accent else C.container); setOnClickListener { this@HomeActivity.go(n) } }
        override fun onDraw(c: android.graphics.Canvas) {
            val t = android.text.TextUtils.ellipsize(store.wsShort(n), android.text.TextPaint(p), width - dp(6f).toFloat(), android.text.TextUtils.TruncateAt.END).toString()
            c.drawText(t, (width - p.measureText(t)) / 2, height / 2f - (p.ascent() + p.descent()) / 2, p)
        }
    }
    private fun barView(x: Float, y: Float, prefix: String): View? {
        fun look(v: View, vx: Float, vy: Float): View? { if (vx < 0 || vy < 0 || vx >= v.width || vy >= v.height) return null; if ((v.tag as? String)?.startsWith(prefix) == true) return v; return (v as? ViewGroup)?.views()?.firstNotNullOfOrNull { look(it, vx - it.left, vy - it.top) } }
        return look(bar, x - bar.left, y - bar.top)
    }

    // ---- actions ----
    fun go(n: Int) { desk.go(n); refreshPages() }
    private fun refreshPages() { desk.pages.forEachIndexed { n, p -> p.grid = (panel == "grid" || panel == "resize") && n == desk.current; p.hint.text = emptyText(n) }; drawBar() }
    private fun emptyText(n: Int) = "${store.wsName(n)} is empty.\nHold anywhere to add apps or widgets."
    fun say(s: String) { toast.text = s; toast.visibility = View.VISIBLE; ui.removeCallbacks(hush); ui.postDelayed(hush, 2200) }
    private val hush = Runnable { toast.visibility = View.GONE }

    /** "role:camera" is how a default names an app before it is known which one the phone has. */
    fun resolve(a: String): String = if (a !in Store.ACTIONS && ':' !in a) "none" else if (a.startsWith("role:") || a.startsWith("icon:")) apps.byRole(a.drop(5))?.let { "app:" + it.key } ?: "none" else a
    fun label(a: String): String = resolve(a).let { if (it.startsWith("app:")) "Open " + (apps[it.drop(4)]?.label ?: "a removed app") else if (it.startsWith("widget:")) "Widget: " + widgetName(it.drop(7).toIntOrNull() ?: 0) else if (it.length == 2 && it[0] == 'w') "Go to " + store.wsName(it[1] - '1') else Store.ACTIONS[it] ?: "Nothing" }
    fun run(action: String) {
        val a = resolve(action)
        if (a.startsWith("app:")) return open(a.drop(4))
        if (a.startsWith("widget:")) return peek(a.drop(7).toIntOrNull() ?: 0)
        if (a.length == 2 && a[0] == 'w') return (a[1] - '1').let { if (it < store.count) go(it) else say("You have ${store.count} workspaces") }
        when (a) {
            "next" -> step(1); "prev" -> step(-1); "mvnext" -> shift(1); "mvprev" -> shift(-1)
            "last" -> apps.recent().firstOrNull()?.let { open(it.key) } ?: say("No recent app yet")
            "notif" -> shade("expandNotificationsPanel"); "quick" -> shade("expandSettingsPanel")
            "music" -> getSystemService(AudioManager::class.java).let { m -> for (k in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) m.dispatchMediaKeyEvent(KeyEvent(k, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) }
            "assist" -> startActivity(Intent(this, AssistActivity::class.java)); "none" -> {}
            "feed" -> if (!feed()) say("The Google app isn't installed")
            "flash" -> flash(); "volume" -> getSystemService(AudioManager::class.java).adjustVolume(AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            else -> panel(a)
        }
    }
    /** Android has no public call for this. Launchers use this one, and the permission for it is a normal one. */
    @Suppress("WrongConstant") private fun shade(m: String) { runCatching { Class.forName("android.app.StatusBarManager").getMethod(m).invoke(getSystemService("statusbar")) }.onFailure { say("Swipe down from the very top instead") } }

    /** Google lets only its own app show Discover, so this opens that app, where Discover is the first page. */
    private fun feed(): Boolean = apps.all.firstOrNull { it.pkg == GOOGLE }?.let { apps.open(it.key) } ?: false
    private fun step(d: Int) {
        if (desk.current + d < 0 && !store.on("loop") && store.on("feedEdge") && feed()) return
        val n = desk.current + d; go(if (store.on("loop")) Math.floorMod(n, store.count) else n)
    }
    /** Followed, because the torch can also be switched from the shade or by another app. */
    private var torch = false
    private val torches = object : android.hardware.camera2.CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, on: Boolean) { torch = on } }
    private fun flash() {
        val m = getSystemService(android.hardware.camera2.CameraManager::class.java)
        runCatching { val id = m.cameraIdList.first { m.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }; m.setTorchMode(id, !torch) }.onFailure { say("The torch isn't available right now") }
    }
    private fun shift(dir: Int) {
        if (store.on("locked")) return say("The layout is locked")
        val it = items[desk.current].firstOrNull { i -> i.id == focus } ?: return say("Tap a tile first, then move it")
        var n = desk.current + dir
        while (n in 0 until store.count) { if (Grid.fits(it, items[n], store.cols, store.rows)) return moveTo(it, n); n += dir }
        say("No room on that side")
    }
    fun moveTo(it: Item, n: Int): Unit {
        val from = items.indexOfFirst { l -> l.any { i -> i.id == it.id } }; if (from == n) return
        if (!Grid.fits(it, items[n], store.cols, store.rows)) return say("${store.wsName(n)} is full")
        change(items.mapIndexed { k, l -> if (k == from) l.filter { i -> i.id != it.id } else if (k == n) l + it else l }); go(n); say(nameOf(it) + " moved to " + store.wsName(n))
    }
    /** Puts a shortcut that another app asked for on this workspace, or on the first one with room. */
    private fun pinned(key: String) {
        apps.reload(); if (apps[key] == null) return say("That shortcut couldn't be added")
        val i = Item("a" + System.nanoTime(), Kind.APP, 0, 0, apps = listOf(key))
        val n = (listOf(desk.current) + (0 until store.count)).firstOrNull { Grid.fits(i, items[it], store.cols, store.rows) } ?: return say("No room. Free a space and add it again.")
        go(n); add(i)
    }
    fun add(i: Item): Boolean {
        val l = items[desk.current]
        if (!Grid.fits(i, l, store.cols, store.rows)) { say("No room here. Try another workspace or a bigger grid."); return false }
        focus = i.id; change(items.mapIndexed { n, q -> if (n == desk.current) q + i else q }); closePanel(); say(nameOf(i) + " added"); return true
    }
    fun remove(i: Item) { if (i.kind == Kind.WIDGET || i.kind == Kind.PEEK) { host.deleteAppWidgetId(i.widgetId); apps.forgetWidget(i.widgetId) }; val n = nameOf(i); change(items.map { l -> l.filter { it.id != i.id } }); closePanel(); say("$n removed") }

    // ---- panels ----
    fun panel(name: String, quiet: Boolean = false) {
        panel = name; over.leaving = false; over.removeAllViews(); val v = sheets.build(name) ?: return closePanel(); over.addView(v)
        over.setOnClickListener { closePanel() }; over.isClickable = name != "grid"
        if (!quiet && name != "resize" && animations(this)) { v.translationY = dp(80).toFloat(); v.alpha = 0f; v.animate().translationY(0f).alpha(1f).setDuration((240 * Motion.speed).toLong()).setInterpolator(Motion.pop).start() }
        refreshPages()
    }
    fun closePanel() {
        if (panel == null) return; val quiet = panel == "resize"; panel = null; sheets.closed()
        val v = over.getChildAt(0)
        if (v == null || quiet || !animations(this)) over.removeAllViews()
        else { over.leaving = true; v.animate().translationY(dp(70).toFloat()).alpha(0f).setDuration((150 * Motion.speed).toLong()).setInterpolator(Motion.quick).withEndAction { if (over.leaving) { over.leaving = false; over.removeAllViews() } }.start() }
        // Setting a listener, even null, makes a view clickable again, so this order matters.
        over.setOnClickListener(null); over.isClickable = false
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0); refreshPages()
    }

    // ---- GestureRoot.Host ----
    private fun toPage(x: Float, y: Float) = x - desk.left to y - desk.top
    override fun active() = panel == null || panel == "grid"
    override fun itemAt(x: Float, y: Float): Item? { if (onBar(x, y) || onSheet(x, y)) return null; val (a, b) = toPage(x, y); return if (a < 0 || b < 0 || b >= desk.height) null else desk.pages[desk.current].at(a, b) }
    override fun onBar(x: Float, y: Float) = bar.visibility == View.VISIBLE && (if (store.pick("barSide") == "top") y < bar.bottom else y >= bar.top) || onSheet(x, y)
    private fun onSheet(x: Float, y: Float) = panel == "grid" && over.childCount > 0 && over.getChildAt(0).let { y >= it.top + it.translationY }
    override fun scrolls(x: Float, y: Float, up: Boolean): Boolean { if (onSheet(x, y)) return true; val (a, b) = toPage(x, y); return !onBar(x, y) && scrollableAt(desk.pages[desk.current], a, b, if (up) 1 else -1) }
    override fun gesture(name: String) { if (panel == "grid") closePanel(); run(store.gestures[name] ?: "none") }
    override fun follow(dx: Float) {
        val a = store.gestures[if (dx < 0) "1l" else "1r"]; val ok = (a == "next" && desk.current < store.count - 1) || (a == "prev" && desk.current > 0)
        if (dx == 0f) desk.go(desk.current) else desk.follow(if (ok) dx else if (a == "next" || a == "prev") dx * .15f else 0f)
    }
    override fun tapped(item: Item) { if (focus != item.id) { focus = item.id; mark(); drawBar() } }
    override fun holdBar(x: Float, y: Float): Boolean {
        (barView(x, y, "ws:")?.tag as? String)?.let { sheets.ws = it.drop(3).toInt(); panel("wsname"); return false }
        val v = barView(x, y, "dock:") ?: return false; val k = (v.tag as String).drop(5)
        if (k.isEmpty()) { panel("dock"); return false }
        if (store.on("locked") || store.dockNow != null) { dockSheet(k); return false }
        dockHeld = v; dockTo = (v.parent as ViewGroup).indexOfChild(v); v.animate().scaleX(1.2f).scaleY(1.2f).setDuration(120).start(); return true
    }
    private fun dockSheet(k: String) { if (apps[k] == null) panel("dock") else { sheets.about = k; panel("app") } }
    /** The dock icon under the finger, and the place it would take now. */
    private var dockHeld: View? = null; private var dockTo = 0
    /** The held icon follows the finger and the others make room for it. */
    private fun dragDock(v: View, x: Float) {
        val d = v.parent as ViewGroup; val cell = v.width.coerceAtLeast(1); val left = bar.left + d.left + d.getChildAt(0).left; val from = d.indexOfChild(v)
        v.translationX = (x - left - from * cell - cell / 2f).coerceIn(-from * cell.toFloat(), (d.childCount - 1 - from) * cell.toFloat())
        val to = ((x - left) / cell).toInt().coerceIn(0, d.childCount - 1); if (to == dockTo) return; dockTo = to
        d.views().forEachIndexed { i, o -> if (o !== v) { val by = if (i in (from + 1)..to) -cell else if (i in to until from) cell else 0; if (animations(this)) o.animate().translationX(by.toFloat()).setDuration((140 * Motion.speed).toLong()).start() else o.translationX = by.toFloat() } }
    }
    private fun dropDock(v: View, moved: Boolean) {
        val from = (v.parent as ViewGroup).indexOfChild(v); val to = dockTo; dockHeld = null
        if (moved && to != from) store.dock = store.dock.toMutableList().apply { add(to, removeAt(from)) }
        drawBar(); if (!moved) dockSheet((v.tag as String).drop(5))
    }
    /** Runs what one icon was given for a gesture. Without its own action the gesture works as it does anywhere else. */
    override fun spot(x: Float, y: Float): Spot? {
        if (panel != null) return null
        if (onBar(x, y)) { val v = barView(x, y, "dock:") ?: return null; val k = (v.tag as String).drop(5); return if (k.isEmpty()) null else Spot("dock:$k", k) { v.performClick() } }
        val i = itemAt(x, y) ?: return null; val v = views[i.id] ?: return null
        if (i.kind == Kind.APP) return Spot(i.id, i.apps.first()) { v.performClick() }
        val g = v as? GroupView ?: return null; val at = toPage(x, y); val k = g.appAt(at.first - g.left, at.second - g.top) ?: return null
        return Spot(i.id + ":" + k, k) { g.views().getOrNull(i.apps.indexOf(k))?.performClick() }
    }
    override fun does(app: String, name: String) = panel == null && "$app|$name" in store.iconDoes
    override fun icon(app: String, name: String) { store.iconDoes["$app|$name"]?.let(::run) }
    /** Sets or, with null, clears it. A widget that nothing shows any more is given back to Android. */
    fun setIcon(key: String, name: String, action: String?) {
        val k = "$key|$name"; store.iconDoes[k]?.takeIf { it != action && it.startsWith("widget:") }?.let { it.drop(7).toIntOrNull()?.let(host::deleteAppWidgetId) }
        store.iconDoes = if (action == null) store.iconDoes - k else store.iconDoes + (k to action)
    }
    /** Opens a widget over the whole screen. */
    fun peek(id: Int) = panel("peek:$id")

    private var held: Item? = null; private var grabX = 0f; private var grabY = 0f; private var overWs: Int? = null
    /** A tile held while the layout is locked. It opens its options but does not move. */
    private var still = false
    private var lastX = 0f; private var lastY = 0f; private var side = 0
    /** Holding a tile at the edge of the screen goes to the next workspace, with the tile still in hand. */
    private val flip = object : Runnable { override fun run() { val to = desk.current + side; if (held == null || side == 0 || to !in 0 until store.count) return; go(to); drag(lastX, lastY); ui.postDelayed(this, 1000) } }
    private fun edge(x: Float) { val s = if (x < dp(16)) -1 else if (x > root.width - dp(16)) 1 else 0; if (s != side) { side = s; ui.removeCallbacks(flip); if (s != 0) ui.postDelayed(flip, 550) } }
    private fun overDock(x: Float, y: Float) = barView(x, y, "dock:")
    /** The app in a group that the finger went down on. */
    private var member: String? = null
    private fun options(i: Item) { val k = member; if (k != null && apps[k] != null) sheets.member(i.id, k) else panel("item") }
    /** An icon held inside a group: where the finger took it, and the place it would take now. */
    private class Member(val group: GroupView, val icon: View, val icons: List<View>, val from: Int, val x: Float, val y: Float) { var to = from }
    private var inner: Member? = null
    /** An icon with others beside it is picked up alone. The space around the icons picks up the whole group. */
    private fun liftMember(i: Item, x: Float, y: Float): Boolean {
        val k = member ?: return false; val g = desk.pages[desk.current].tiles[i.id]?.second as? GroupView ?: return false
        val icons = g.views().filterIsInstance<AppView>(); val from = g.i.apps.indexOf(k); if (icons.size < 2 || from !in icons.indices) return false
        val v = icons[from]; inner = Member(g, v, icons, from, x, y); focus = i.id; mark()
        v.translationZ = dp(8).toFloat(); v.animate().scaleX(1.2f).scaleY(1.2f).setDuration(120).start(); return true
    }
    /** The held icon follows the finger inside its group and the others make room for it. */
    private fun dragMember(m: Member, x: Float, y: Float) {
        val v = m.icon; val g = m.group
        v.translationX = (x - m.x).coerceIn(-v.left.toFloat(), maxOf(0, g.width - v.right) + 0f); v.translationY = (y - m.y).coerceIn(-v.top.toFloat(), maxOf(0, g.height - v.bottom) + 0f)
        val cx = v.left + v.translationX; val cy = v.top + v.translationY
        val to = m.icons.indices.minBy { val o = m.icons[it]; (o.left - cx) * (o.left - cx) + (o.top - cy) * (o.top - cy) }; if (to == m.to) return; m.to = to
        val order = m.icons.toMutableList().apply { add(to, removeAt(m.from)) }
        order.forEachIndexed { n, o -> if (o !== v) { val bx = (m.icons[n].left - o.left).toFloat(); val by = (m.icons[n].top - o.top).toFloat(); if (animations(this)) o.animate().translationX(bx).translationY(by).setDuration((140 * Motion.speed).toLong()).start() else { o.translationX = bx; o.translationY = by } } }
    }
    private fun dropMember(m: Member, moved: Boolean) {
        val g = m.group.i; val to = m.to; settleMember()
        if (!moved) return options(g)
        if (to == m.from) return
        views.remove(g.id); change(items.map { l -> l.map { o -> if (o.id != g.id) o else o.copy(apps = o.apps.toMutableList().apply { add(to, removeAt(m.from)) }) } })
    }
    private fun settleMember() {
        val m = inner ?: return; inner = null
        m.icons.forEach { it.animate().cancel(); it.translationX = 0f; it.translationY = 0f; it.translationZ = 0f; it.scaleX = 1f; it.scaleY = 1f }
    }
    override fun lift(item: Item, x: Float, y: Float) {
        val spot = toPage(x, y); member = (desk.pages[desk.current].tiles[item.id]?.second as? GroupView)?.let { it.appAt(spot.first - it.left, spot.second - it.top) }
        if (store.on("locked")) { focus = item.id; mark(); still = true; return }
        if (liftMember(item, x, y)) return
        val p = desk.pages[desk.current]; val now = p.tiles[item.id]?.first ?: item; held = now; focus = item.id; mark()
        val (a, b) = toPage(x, y); grabX = p.cellX(a) - now.x; grabY = p.cellY(b) - now.y; p.tiles[item.id]?.second?.alpha = .3f
        ghost.text = nameOf(item); ghost.visibility = View.VISIBLE; p.grid = true; drag(x, y)
    }
    override fun drag(x: Float, y: Float) {
        dockHeld?.let { return dragDock(it, x) }
        inner?.let { return dragMember(it, x, y) }
        val i = held ?: return; lastX = x; lastY = y; val p = desk.pages[desk.current]; p.grid = true; ghost.translationX = (x - ghost.width / 2).coerceIn(0f, maxOf(0f, root.width - ghost.width.toFloat())); ghost.translationY = y - ghost.height - dp(20)
        overWs = (barView(x, y, "ws:")?.tag as? String)?.drop(3)?.toInt(); val dock = if (i.kind == Kind.APP) overDock(x, y) else null; if (!onBar(x, y)) edge(x) else edge(root.width / 2f)
        ghost.text = overWs?.takeIf { it != desk.current }?.let { "Move to " + store.wsName(it) } ?: if (dock != null) "Put in the dock" else nameOf(i)
        val (a, b) = toPage(x, y); val cx = (p.cellX(a) - grabX).roundToInt().coerceIn(0, store.cols - i.w); val cy = (p.cellY(b) - grabY).roundToInt().coerceIn(0, store.rows - i.h)
        p.target = if (overWs == null && dock == null) Rect(cx, cy, cx + i.w, cy + i.h) else null
    }
    override fun drop(x: Float, y: Float, moved: Boolean) {
        dockHeld?.let { return dropDock(it, moved) }
        inner?.let { return dropMember(it, moved) }
        if (still) { still = false; if (!moved) find(focus)?.let(::options); return }
        val i = held ?: return; val t = desk.pages[desk.current].target; val ws = overWs; val dock = if (i.kind == Kind.APP) overDock(x, y) else null; cancelDrag()
        if (!moved) return if (i.kind == Kind.WIDGET || i.kind == Kind.AGENDA || i.kind == Kind.MONTH) panel("resize") else options(i)
        if (ws != null) { if (ws != desk.current) moveTo(i, ws); return }
        if (dock != null) return toDock(i, dock)
        if (t == null) return
        // An app dropped on an app or a group joins it.
        val (a, b) = toPage(x, y); val on = desk.pages[desk.current].at(a, b)?.takeIf { it.id != i.id }
        if (i.kind == Kind.APP && on != null && (on.kind == Kind.GROUP || on.kind == Kind.APP)) return join(i, on)
        if (items[desk.current].none { it.id == i.id }) return bring(i, t)
        val l = resized(i.id, t) ?: return say("No room there")
        change(items.mapIndexed { n, o -> if (n == desk.current) l else o })
    }
    /** A tile carried over the edge lands where it is let go. */
    private fun bring(i: Item, t: Rect) {
        val all = items[desk.current]; val now = Grid.place(all, store.cols, store.rows); val shown = now.items.associateBy { it.id }
        val r = Grid.place(all.map { shown[it.id] ?: it } + i.copy(x = t.left, y = t.top), store.cols, store.rows, i.id); if (r.hidden > now.hidden) return say("${store.wsName(desk.current)} is full")
        val put = r.items.associateBy { it.id }; change(items.mapIndexed { n, l -> if (n == desk.current) (l + i).map { put[it.id] ?: it } else l.filter { it.id != i.id } })
    }
    private fun toDock(i: Item, at: View) {
        if (store.dockNow != null) return say("A rule is showing its own dock now")
        val k = i.apps.first(); val d = store.dock; if (k in d) return say("${nameOf(i)} is already in the dock")
        if (d.size >= store.num("dockMax")) return say("The dock is full. Take one out, or make it bigger under Settings, Bar and dock.")
        val n = d.indexOf((at.tag as String).drop(5)).let { if (it < 0) 0 else it }; val name = nameOf(i); store.dock = d.toMutableList().apply { add(n, k) }
        change(items.map { l -> l.filter { it.id != i.id } }); say("$name moved to the dock")
    }
    fun join(i: Item, on: Item) {
        val g = if (on.kind == Kind.GROUP) on.copy(apps = (on.apps + i.apps).distinct()) else {
            val big = Item("g" + System.nanoTime(), Kind.GROUP, on.x.coerceIn(0, maxOf(0, store.cols - 2)), on.y.coerceIn(0, maxOf(0, store.rows - 2)), 2, 2, on.apps + i.apps, "Group"); val rest = items[desk.current].filter { it.id != i.id && it.id != on.id }
            if (Grid.fits(big, rest, store.cols, store.rows)) big else big.copy(x = on.x, y = on.y, w = 1, h = 1)
        }
        views.remove(on.id); focus = g.id; change(items.mapIndexed { n, l -> if (n == desk.current) l.filter { it.id != i.id && it.id != on.id } + g else l.filter { it.id != i.id } })
    }
    override fun cancelDrag() { settleMember(); if (dockHeld != null) { dockHeld = null; drawBar() }; held?.let { h -> desk.pages.forEach { it.tiles[h.id]?.second?.alpha = 1f } }; held = null; still = false; side = 0; ui.removeCallbacks(flip); overWs = null; ghost.visibility = View.GONE; desk.pages.forEach { it.target = null; it.grid = false } }

    // ---- widgets ----
    fun addWidget(p: AppWidgetProviderInfo, to: String = "tile") {
        // Said before Android asks whether to allow the widget, not after.
        if ('|' !in to && !Grid.fits(Item("x", Kind.PEEK, 0, 0), items[desk.current], store.cols, store.rows)) return say("No room here. Try another workspace or a bigger grid.")
        dropPending(); into = to; pending = host.allocateAppWidgetId()
        if (widgets.bindAppWidgetIdIfAllowed(pending, p.provider)) configure()
        else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider), REQ_BIND)
    }
    private fun configure() {
        val info = widgets.getAppWidgetInfo(pending) ?: return dropPending()
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        if (info.configure != null && !optional) runCatching { host.startAppWidgetConfigureActivityForResult(this, pending, 0, REQ_CONFIG, null) }.onFailure { placeWidget() } else placeWidget()
    }
    private fun placeWidget() {
        val info = widgets.getAppWidgetInfo(pending) ?: return dropPending(); val id = pending
        if ('|' in into) { pending = 0; setIcon(into.substringBefore('|'), into.substringAfter('|'), "widget:$id"); return panel("iconges") }
        if (into == "icon") { if (add(peekItem(id, info))) pending = 0 else dropPending(); return }
        val (w, h) = cells(info, items[desk.current])
        if (add(Item("w$id", Kind.WIDGET, 0, 0, w, h, widgetId = id))) pending = 0 else dropPending()
    }
    private fun peekItem(id: Int, info: AppWidgetProviderInfo, x: Int = 0, y: Int = 0) = info.provider.packageName.let { p -> Item("k$id", Kind.PEEK, x, y, apps = listOf(apps.all.firstOrNull { it.pkg == p }?.key ?: "$p/"), widgetId = id) }
    /** Turns a widget into an icon that opens it, or back. */
    fun fold(i: Item) {
        val info = widgets.getAppWidgetInfo(i.widgetId) ?: return say("This widget is no longer available"); val n = items.indexOfFirst { l -> l.any { it.id == i.id } }; val rest = items[n].filter { it.id != i.id }
        val to = if (i.kind == Kind.WIDGET) peekItem(i.widgetId, info, i.x, i.y).copy(name = i.name) else cells(info, rest).let { (w, h) -> Item("w${i.widgetId}", Kind.WIDGET, i.x, i.y, w, h, name = i.name, widgetId = i.widgetId) }
        views.remove(i.id); focus = to.id; change(items.mapIndexed { k, l -> if (k == n) rest + to else l }); closePanel()
    }
    /** How many columns and rows a widget asks for. */
    fun spans(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val one = desk.pages[desk.current].bounds(0, 0, 1, 1); val g = dp(store.gap)
        fun cells(px: Int, size: Int) = ((px + g + size + g - 1) / (size + g)).coerceAtLeast(1)
        return cells(info.minWidth, one.width().coerceAtLeast(1)).coerceAtMost(store.cols) to cells(info.minHeight, one.height().coerceAtLeast(1)).coerceAtMost(store.rows)
    }
    /** The same, made smaller until it fits what is free. */
    private fun cells(info: AppWidgetProviderInfo, others: List<Item>): Pair<Int, Int> {
        var (w, h) = spans(info)
        // Shrink until it fits what is free, so that a busy workspace still takes it.
        while (!Grid.fits(Item("x", Kind.WIDGET, 0, 0, w, h), others, store.cols, store.rows) && (w > 1 || h > 1)) if (h >= w) h-- else w--
        return w to h
    }
    private fun dropPending() { if (pending != 0) host.deleteAppWidgetId(pending); pending = 0 }
    fun reconfigure(i: Item) { runCatching { host.startAppWidgetConfigureActivityForResult(this, i.widgetId, 0, REQ_ANY, null) }.onFailure { say("This widget has no settings") } }

    @Deprecated("Deprecated in Java") override fun onActivityResult(q: Int, r: Int, d: Intent?) {
        super.onActivityResult(q, r, d)
        when (q) { REQ_BIND -> if (r == RESULT_OK) configure() else dropPending(); REQ_CONFIG -> if (r == RESULT_OK) placeWidget() else dropPending(); REQ_ANY -> if (panel == "setup") panel("setup")
            REQ_SAVE -> d?.data?.takeIf { r == RESULT_OK }?.let { u -> Work.run({ runCatching { contentResolver.openOutputStream(u, "wt")!!.use { it.write(store.backup().toByteArray()) } }.isSuccess }) { ok -> say(if (ok) "Backup saved" else "The backup could not be saved") } }
            REQ_LOAD -> d?.data?.takeIf { r == RESULT_OK }?.let { u -> Work.run({ runCatching { contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() } }.getOrNull() }) { t -> restore(t.orEmpty()) } } }
    }
    override fun onRequestPermissionsResult(q: Int, p: Array<out String>, g: IntArray) {
        if (g.any { it != android.content.pm.PackageManager.PERMISSION_GRANTED }) sheets.explain(p.firstOrNull() ?: "")
        reloadCalendars(); if (panel == "setup") panel("setup") else if (panel == "drawer") sheets.asked()
    }
    fun saveBackup() { runCatching { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "hypr-launcher-${LocalDate.now()}.json"), REQ_SAVE) }.onFailure { say("This phone has no file picker") } }
    fun loadBackup() { runCatching { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_LOAD) }.onFailure { say("This phone has no file picker") } }
    fun restore(text: String) {
        val old = items; val pops = store.iconDoes; if (!store.restore(text)) return say("That file is not a Hypr Launcher backup")
        freeWidgets(old); freePops(pops); reread(); closePanel(); say("Backup restored. Widgets from other apps need adding again.")
    }
    fun resetSettings() { store.resetSettings(); apps.forgetPack(); reread(); say("Settings are back to the defaults") }
    /** Takes every tile off and puts the first-start layout back. */
    fun startOver() { freeWidgets(items); Seed.run(store, apps); reread(); closePanel(); go(store.start); say("Home screen reset") }
    private fun freeWidgets(l: List<List<Item>>) = l.flatten().filter { it.kind == Kind.WIDGET || it.kind == Kind.PEEK }.forEach { host.deleteAppWidgetId(it.widgetId); apps.forgetWidget(it.widgetId) }
    private fun freePops(m: Map<String, String>) = m.values.filter { it.startsWith("widget:") }.forEach { it.drop(7).toIntOrNull()?.let(host::deleteAppWidgetId) }
    private fun reread() { focus = null; holding = emptySet(); store.themeNow = null; store.dockNow = null; apps.reload(); items = store.items; restyle(); follow() }
    fun askHome() { val m = getSystemService(RoleManager::class.java); runCatching { @Suppress("DEPRECATION") startActivityForResult(m.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ANY) } }
    fun askPermission(p: String) = requestPermissions(arrayOf(p), REQ_CAL)
}
