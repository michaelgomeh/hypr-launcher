package io.github.michaelgomeh.hyprlauncher

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView

/** A person with a phone number. */
class Person(val name: String, val number: String, val card: Uri)

object People {
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    fun load(c: Context): List<Person> {
        if (!allowed(c)) return emptyList(); val t = ContactsContract.CommonDataKinds.Phone.CONTENT_URI; val seen = HashSet<Long>(); val out = ArrayList<Person>()
        runCatching {
            c.contentResolver.query(t, arrayOf("display_name", "data1", "contact_id", "lookup"), null, null, "is_super_primary DESC, display_name COLLATE LOCALIZED ASC")?.use { q ->
                while (q.moveToNext()) { val id = q.getLong(2); val n = q.getString(0); val p = q.getString(1); if (!n.isNullOrBlank() && !p.isNullOrBlank() && seen.add(id)) out += Person(n, p, ContactsContract.Contacts.getLookupUri(id, q.getString(3))) }
            }
        }
        return out
    }
}

/** Screens of the phone's own settings, with other words people look for them by. */
private val PHONE = listOf(
    Triple("Wi-Fi", "wifi internet network", Settings.ACTION_WIFI_SETTINGS), Triple("Bluetooth", "headphones pair devices", Settings.ACTION_BLUETOOTH_SETTINGS), Triple("Mobile data and SIM", "cellular network roaming 5g lte", Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
    Triple("Data usage", "internet", Settings.ACTION_DATA_USAGE_SETTINGS), Triple("Airplane mode", "flight", Settings.ACTION_AIRPLANE_MODE_SETTINGS), Triple("Connections", "hotspot tethering network", Settings.ACTION_WIRELESS_SETTINGS), Triple("NFC", "contactless pay", Settings.ACTION_NFC_SETTINGS), Triple("VPN", "", Settings.ACTION_VPN_SETTINGS), Triple("Cast", "screen mirror tv smart view", Settings.ACTION_CAST_SETTINGS),
    Triple("Display", "brightness dark mode screen refresh", Settings.ACTION_DISPLAY_SETTINGS), Triple("Night light", "eye comfort blue", Settings.ACTION_NIGHT_DISPLAY_SETTINGS), Triple("Sound and vibration", "volume ringtone audio", Settings.ACTION_SOUND_SETTINGS), Triple("Do not disturb", "silent focus", "android.settings.ZEN_MODE_SETTINGS"),
    Triple("Notifications", "alerts", "android.settings.NOTIFICATION_SETTINGS"), Triple("Battery", "power charge", Intent.ACTION_POWER_USAGE_SUMMARY), Triple("Battery saver", "power", Settings.ACTION_BATTERY_SAVER_SETTINGS), Triple("Storage", "space memory files", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
    Triple("Location", "gps", Settings.ACTION_LOCATION_SOURCE_SETTINGS), Triple("Security", "lock fingerprint face password", Settings.ACTION_SECURITY_SETTINGS), Triple("Privacy", "permissions", Settings.ACTION_PRIVACY_SETTINGS), Triple("Accounts", "sync google", Settings.ACTION_SYNC_SETTINGS),
    Triple("Apps", "applications uninstall", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS), Triple("Default apps", "browser home assistant", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), Triple("Date and time", "clock timezone", Settings.ACTION_DATE_SETTINGS), Triple("Language", "region locale", Settings.ACTION_LOCALE_SETTINGS),
    Triple("Keyboard", "input typing", Settings.ACTION_INPUT_METHOD_SETTINGS), Triple("Accessibility", "talkback magnify", Settings.ACTION_ACCESSIBILITY_SETTINGS), Triple("Printing", "printer", Settings.ACTION_PRINT_SETTINGS), Triple("Developer options", "usb debugging adb", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    Triple("About phone", "version model update", Settings.ACTION_DEVICE_INFO_SETTINGS), Triple("Phone settings", "", Settings.ACTION_SETTINGS))

/** Search over apps, their shortcuts, contacts, phone settings and sums. With nothing typed it is the list of apps. */
class Drawer(private val a: HomeActivity, private val s: Sheets) {
    private sealed class Entry
    private class Head(val name: String) : Entry()
    private class Tiles(val apps: List<App>) : Entry()
    private class One(val app: App) : Entry()
    private class Hit(val glyph: Glyph?, val name: String, val sub: String?, val end: (() -> View)? = null, val run: () -> Unit) : Entry()

    private val store = a.store; private val apps = a.apps; private val tiles = store.pick("drawer") == "grid"; private val per = if (tiles) store.num("drawerCols") else 5
    private val all: List<App> = apps.shown().let { l -> if (store.pick("sort") == "name") l else { val r = apps.recent(); r.filter { it in l } + l.filter { it !in r } } }
    private var typed = ""; private var tab = "all"; private var rows: List<Entry> = emptyList(); private var hits: List<App> = emptyList()
    private var widgets: List<Triple<String, String, android.appwidget.AppWidgetProviderInfo>> = emptyList(); private var events: List<Event> = emptyList()
    private var people: List<Person> = emptyList(); private var shorts: List<ShortcutInfo> = emptyList()
    private val q: EditText = s.field(if (store.on("inContacts") || store.on("inPhone") || store.on("inShortcuts")) "Search apps and more" else "Type an app name")
    private val none = a.text("Nothing matches that.", 13, C.muted).pad(14)
    private val list = ListView(a).apply { divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; pad(6, 4); clipToPadding = false }
    private val tabs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; pad(10, 0, 10, 4) }
    private val bubble = a.text("", 30, C.surface, true).apply { gravity = Gravity.CENTER; background = a.box(C.accent); visibility = View.GONE }
    private val letters = Letters(a) { c, on -> bubble.visibility = if (on) View.VISIBLE else View.GONE; bubble.text = c.toString(); if (on) rows.indexOfFirst { r -> (r as? One)?.app?.let { Sorts.letter(it.label) == c } ?: (r as? Tiles)?.takeIf { it !== most }?.apps?.any { Sorts.letter(it.label) == c } ?: false }.takeIf { it >= 0 }?.let(list::setSelection) }
    private var most: Tiles? = null
    /** How many of the rows are real finds. Offers, settings and actions don't stop the only app from opening by itself. */
    private var firm = 0
    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size; override fun getItem(i: Int) = rows[i]; override fun getItemId(i: Int) = i.toLong(); override fun areAllItemsEnabled() = false; override fun isEnabled(i: Int) = false
        override fun getView(i: Int, old: View?, p: ViewGroup): View = when (val r = rows[i]) {
            is Head -> a.text(r.name, 12, C.muted).pad(8, 14, 4, 6)
            is Tiles -> LinearLayout(a).apply { r.apps.forEach { x -> addView(AppView(a, apps.glyph(x.key), x.label, 48, true, true, false, store.num("labelSize"), true, a.dot(x.key), added = a.homesOf(x.key).isNotEmpty()).apply { setOnClickListener { open(x) }; setOnLongClickListener { hold(x) } }, lin(0, a.dp(84), 1f)) }; repeat(per - r.apps.size) { addView(View(a), lin(0, 1, 1f)) } }
            is One -> r.app.let { x -> val on = a.homesOf(x.key).isNotEmpty(); val at = a.whereIs(x.key)
                s.line(apps.glyph(x.key), x.label, at, if (on) a.icon(R.drawable.u_tick, "${x.label} is already added", 18, C.green) { a.say("${x.label} is already on your home screen. Hold it to add another.") } else a.icon(R.drawable.u_plus, "Add ${x.label} to this workspace", 18, C.muted) { a.add(s.appItem(x)) }.apply { layoutParams = lin(a.dp(48), a.dp(50)) }) { open(x) }.apply { setOnLongClickListener { hold(x) } } }
            is Hit -> s.line(r.glyph, r.name, r.sub, r.end?.invoke()) { r.run() }
        }
    }
    private fun open(x: App) { a.closePanel(); a.open(x.key) }
    private fun hold(x: App): Boolean { s.about = x.key; a.panel("app"); return true }
    private fun go(i: Intent, sorry: String) { a.closePanel(); if (runCatching { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) a.say(sorry) }

    val view: View = run {
        list.adapter = adapter; none.visibility = View.GONE
        s.searched?.let { typed = it; q.setText(it); q.setSelection(it.length); s.searched = null }
        with(s) { q.changed { t -> typed = t; fill(); list.setSelection(0); if (hits.size == 1 && firm == 1 && Commands.clean(t).length > 1 && store.on("autoOpen")) open(hits[0]) } }
        q.onEnter { when (val r = rows.firstOrNull { it !is Head }) { is One -> open(r.app); is Tiles -> open(r.apps[0]); is Hit -> r.run(); else -> {} } }
        if (store.on("autoKeys")) q.post { if (q.requestFocus()) a.getSystemService(InputMethodManager::class.java).showSoftInput(q, 0) }
        val body = FrameLayout(a).apply { addView(list, frame(MATCH_PARENT, MATCH_PARENT)); addView(letters, frame(a.dp(30), MATCH_PARENT, Gravity.END)); addView(bubble, frame(a.dp(68), a.dp(68), Gravity.CENTER)) }
        load(); fill()
        a.column(FrameLayout(a).apply { pad(10, 0, 10, 6); addView(q, frame(MATCH_PARENT, a.dp(46))) }, tabs, none).apply { addView(body, lin(MATCH_PARENT, 0, 1f)) }
    }
    /** Reads contacts and shortcuts away from the screen's own thread, because both can be long. */
    fun load() {
        if (store.on("inContacts") && People.allowed(a)) Work.run({ People.load(a) }) { people = it; if (typed.isNotEmpty()) fill() }
        if (store.on("inShortcuts")) Work.run({ apps.shortcuts() }) { shorts = it; if (typed.isNotEmpty()) fill() }
        if (store.on("inEvents") && Calendars.allowed(a)) Work.run({ val d = java.time.LocalDate.now(); Calendars.events(a, d, d.plusDays(60), store.hiddenCalendars).filter { !it.over() }.distinctBy { it.id } }) { events = it; if (typed.isNotEmpty()) fill() }
        if (store.on("inWidgets")) Work.run({ val pm = a.packageManager; runCatching { a.widgets.installedProviders.filter { it.widgetCategory and android.appwidget.AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.map { w -> Triple(w.loadLabel(pm), apps.all.firstOrNull { it.pkg == w.provider.packageName }?.label.orEmpty(), w) } }.getOrDefault(emptyList()) }) { widgets = it; if (typed.isNotEmpty()) fill() }
        if (typed.isNotEmpty()) fill()
    }
    private fun ask(): Ask? = if (!store.on("inAsks")) null else Requests.parse(typed) { w -> all.any { x -> Commands.clean(w) in apps.spoken(x).map(Commands::clean) } }?.takeIf { Doing.intent(it) != null && it !is Ask.Web }
    private fun listed(l: List<App>): List<Entry> = if (tiles) l.chunked(per).map(::Tiles) else l.map(::One)
    private fun fill() {
        val k = Commands.clean(typed); val out = ArrayList<Entry>(); most = null; val how = store.pick("groups")
        fun names(x: App) = apps.spoken(x).map(Commands::clean)
        if (typed.isBlank()) {
            hits = if (tab == "all") all else all.filter { apps.kind(it) == tab }
            if (tab == "all" && store.on("most")) apps.most(per).takeIf { it.isNotEmpty() }?.let { m -> out += Head("Most used"); out += Tiles(m).also { most = it }; if (how != "heads") out += Head("All apps") }
            if (how == "heads") { val by = all.groupBy(apps::kind); Sorts.KINDS.forEach { (id, n) -> by[id]?.let { out += Head(n); out += listed(it) } } } else out += listed(hits)
        } else {
            if (store.on("inSums")) Sums.solve(typed)?.let { v -> out += Hit(null, "= $v", "Tap to copy", null) { a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sum", v)); a.say("$v copied") } }
            hits = if (k.isEmpty()) emptyList() else all.filter { x -> names(x).any { it.contains(k) } }.sortedBy { x -> if (names(x).any { it.startsWith(k) }) 0 else if (names(x).any { " $k" in it }) 1 else 2 }
            out += listed(hits)
            ask()?.let { r -> out.add(0, Hit(s.sign(R.drawable.u_bolt, C.accent), Doing.label(r), null) { a.closePanel(); if (!Doing.start(a, r)) a.say(Doing.sorry(r)) }) }
            // One letter would match nearly everything.
            if (k.length > 1) {
                fun <T> best(l: List<T>, name: (T) -> String) = l.map { it to " " + Commands.clean(name(it)) }.filter { k in it.second }.sortedBy { if (it.second.startsWith(" $k")) 0 else if (" $k" in it.second) 1 else 2 }.take(5).map { it.first }
                if (store.on("inShortcuts")) best(shorts) { it.shortLabel.toString() }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("App shortcuts"); l.forEach { x -> out += Hit(apps.glyph(x), x.shortLabel.toString(), apps.all.firstOrNull { it.pkg == x.`package` }?.label) { a.closePanel(); if (!apps.start(x)) a.say("That shortcut can't be opened") } } }
                if (store.on("inContacts")) best(people) { it.name }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Contacts"); l.forEach { x ->
                    out += Hit(null, x.name, x.number, { a.row(a.icon(R.drawable.u_chat, "Message ${x.name}", 20, C.blue) { go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", x.number, null)), "No app can send that") }.sized(a.dp(48), a.dp(50)), a.icon(R.drawable.u_phone, "Call ${x.name}", 20, C.green) { go(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", x.number, null)), "No app can call") }.sized(a.dp(48), a.dp(50)), gap = 0).sized(WRAP_CONTENT, WRAP_CONTENT) }) { go(Intent(Intent.ACTION_VIEW, x.card), "No app can show that contact") } } }
                if (store.on("inPhone")) best(PHONE) { it.first + " " + it.second }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Phone settings"); l.forEach { x -> out += Hit(null, x.first, null) { go(Intent(x.third), "This phone has no such screen") } } }
            }
            firm = out.size
            if (k.length > 1) {
                fun <T> more(l: List<T>, n: Int, text: (T) -> String) = l.filter { Commands.has(k, text(it)) }.sortedBy { if (Commands.clean(text(it)).startsWith(k)) 0 else 1 }.take(n)
                more(events, 4) { it.title }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Calendar"); l.forEach { e -> out += Hit(s.sign(R.drawable.u_cal, C.nearest(e.color)), e.title, Doing.day(e.from).replaceFirstChar(Char::uppercase) + (if (e.allDay) "" else ", " + e.span(e.from))) { a.closePanel(); if (!Calendars.open(a, e)) a.say("No calendar app found") } } }
                more(widgets, 4) { it.first + " " + it.second }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Widgets"); l.forEach { (n, from, w) -> out += Hit(s.sign(R.drawable.u_widget), n, "Add to ${store.wsName(a.desk.current)}" + if (from.isEmpty() || from == n) "" else ", from $from") { a.addWidget(w) } } }
                if (store.on("inLauncher")) {
                    more(Store.ACTIONS.keys.filter { it != "none" && (it.length != 2 || it[0] != 'w' || it[1] - '1' < store.count) }, 4) { a.label(it) }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Launcher actions"); l.forEach { x -> out += Hit(s.sign(R.drawable.u_bolt), a.label(x), null) { a.closePanel(); a.run(x) } } }
                    more(SECTIONS.flatMap { c -> c.items.map { c to it } }, 5) { (c, i) -> i.name + " " + i.hint.orEmpty() + " " + c.name }.takeIf { it.isNotEmpty() }?.let { l -> out += Head("Launcher settings"); l.forEach { (c, i) -> out += Hit(s.sign(c.icon), i.name, c.name) { if (i is Link) a.panel(i.panel) else s.open(c) } } }
                }
                if (store.on("inWeb") && ask() == null) { val w = typed.trim(); out += Head("Look elsewhere"); out += Hit(s.sign(R.drawable.u_find), "Search the web for “$w”", null) { go(Doing.intent(Ask.Web(w))!!, "No app can search the web") }; out += Hit(s.sign(R.drawable.u_box), "Search the Play Store for “$w”", null) { go(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(w))), "The Play Store isn't here") } }
            }
            if (ask() == null && rows0(out) && store.on("inContacts") && !People.allowed(a)) out += Hit(null, "Search your contacts too", "Tap to allow it. Turn this off under Settings, App search.") { s.searched = typed; s.ask("contacts") }
        }
        rows = out; none.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE; adapter.notifyDataSetChanged(); drawTabs()
        letters.set(if (typed.isBlank() && store.on("strip") && how != "heads" && store.pick("sort") == "name" && hits.size >= 10) hits.map { Sorts.letter(it.label) }.distinct() else emptyList())
        list.setPadding(a.dp(6), a.dp(4), if (letters.visibility == View.VISIBLE) a.dp(30) else a.dp(6), a.dp(4))
    }
    /** The offer to look through contacts shows only while the apps don't already answer. */
    private fun rows0(out: List<Entry>) = hits.size != 1 || firm > 1
    private fun drawTabs() {
        val on = typed.isBlank() && store.pick("groups") == "tabs"; tabs.visibility = if (on) View.VISIBLE else View.GONE; if (!on || (tabs.childCount > 0 && tabs.tag == tab)) return
        val have = all.map(apps::kind).toSet(); val x = tabs.scrollX; tabs.removeAllViews(); tabs.tag = tab
        tabs.addView(LinearLayout(a).apply { (listOf("all" to "All") + Sorts.KINDS.filterKeys { it in have }.toList()).forEach { (id, n) -> addView(a.button(n, if (id == tab) C.select else C.container, if (id == tab) C.text else C.muted) { tab = id; fill(); list.setSelection(0) }.apply { minHeight = a.dp(40); isSelected = id == tab }, lin(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = a.dp(6) }) } })
        tabs.post { tabs.scrollX = x }
    }
}

/** The strip of letters at the edge of the app list. */
class Letters(ctx: Context, private val at: (Char, Boolean) -> Unit) : View(ctx) {
    private var all: List<Char> = emptyList(); private var now = -1
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bold(ctx) }
    init { contentDescription = "Letters. Slide to jump." }
    fun set(l: List<Char>) { all = l; now = -1; visibility = if (l.size > 1) VISIBLE else GONE; invalidate() }
    private fun cell() = minOf(height.toFloat() / all.size.coerceAtLeast(1), dp(30).toFloat())
    private fun top() = (height - cell() * all.size) / 2
    override fun onDraw(c: Canvas) {
        val h = cell(); p.textSize = minOf(h * .82f, dp(12).toFloat())
        all.forEachIndexed { i, x -> p.color = if (i == now) C.accent else C.muted; c.drawText(x.toString(), width / 2f, top() + h * (i + .5f) - (p.ascent() + p.descent()) / 2, p) }
    }
    @Suppress("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean {
        if (all.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { parent.requestDisallowInterceptTouchEvent(true); val i = ((e.y - top()) / cell()).toInt().coerceIn(0, all.size - 1); if (i != now) { now = i; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); at(all[i], true); invalidate() } }
            else -> { if (now >= 0) at(all[now], false); now = -1; invalidate() }
        }
        return true
    }
}
