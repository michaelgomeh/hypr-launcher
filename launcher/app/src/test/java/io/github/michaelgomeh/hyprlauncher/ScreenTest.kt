package io.github.michaelgomeh.hyprlauncher
import android.Manifest
import android.app.Application
import android.content.*
import android.content.pm.*
import android.database.*
import android.graphics.*
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.*
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper
import java.time.*

/** Made-up people. */
class FakeContacts : ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor = MatrixCursor(p).apply { addRow(arrayOf("Dana Example", "050-0000001", 1L, "a")); addRow(arrayOf("Dana Example", "050-0000002", 1L, "a")); addRow(arrayOf("Wally Test", "050-0000003", 2L, "b")); addRow(arrayOf("נועה", "050-0000004", 3L, "c")) }
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
/** Made-up events, so nothing private is in the tests. */
class FakeCalendar : ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val c = MatrixCursor(p); val z = ZoneId.systemDefault(); val t = LocalDate.now()
        if (u.path!!.startsWith("/calendars")) { c.addRow(arrayOf(1L, "Personal", "me@example.com", 0xFF4285F4.toInt())); c.addRow(arrayOf(2L, "Holidays", "me@example.com", 0xFF0B8043.toInt())); return c }
        fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(z).toInstant().toEpochMilli()
        fun day(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        fun row(id: Int, n: String, b: Long, e: Long, all: Int, col: Long, cal: Long = 1) = c.addRow(arrayOf(id.toLong(), n, b, e, all, col.toInt(), cal))
        row(1, "Dentist", at(t, 23, 30), at(t, 23, 45), 0, 0xFF4285F4); row(2, "ארוחת ערב עם חברים", at(t.plusDays(1), 19), at(t.plusDays(1), 21, 30), 0, 0xFFD50000)
        row(3, "Holiday", day(t.plusDays(2)), day(t.plusDays(3)), 1, 0xFF0B8043, 2); row(4, "Night train", at(t.plusDays(3), 22), at(t.plusDays(4), 7), 0, 0xFF8E24AA)
        for (k in 0..5) row(10 + k, "Class $k", at(t.withDayOfMonth(10), 9 + k), at(t.withDayOfMonth(10), 10 + k), 0, 0xFFF4511E); row(20, "טיול", day(t.withDayOfMonth(15)), day(t.withDayOfMonth(18)), 1, 0xFFF6BF26)
        return c
    }
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

private val APPS = listOf("Waze", "GitHub", "Gmail", "Chrome", "Camera", "WhatsApp", "Phone", "Maps", "Spotify", "Notes", "YouTube", "Something Else")

@RunWith(RobolectricTestRunner::class)
class ScreenTest {
    private lateinit var c: ActivityController<HomeActivity>; private lateinit var a: HomeActivity; private val app get() = RuntimeEnvironment.getApplication() as Application
    private val opened get() = generateSequence { shadowOf(app).nextStartedActivity }.toList()

    @Before fun phone() {
        Work.inline = true; shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
        val la = shadowOf(app.getSystemService(LauncherApps::class.java)); val pm = shadowOf(app.packageManager)
        val roles = mapOf("camera" to Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "phone" to Intent(Intent.ACTION_DIAL), "chrome" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER), "maps" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS))
        val used = APPS.map { "com.example." + it.lowercase().replace(" ", "") to it }
        used.forEach { (p, n) ->
            val i = ActivityInfo().apply { packageName = p; name = "$p.Main"; nonLocalizedLabel = n; exported = true; applicationInfo = ApplicationInfo().apply { packageName = p; nonLocalizedLabel = n; flags = ApplicationInfo.FLAG_INSTALLED } }
            pm.installPackage(PackageInfo().apply { packageName = p; applicationInfo = i.applicationInfo; activities = arrayOf(i) })
            pm.addOrUpdateActivity(i); val face = ComponentName(p, "$p.Main"); val tint = Color.HSVToColor(floatArrayOf((n.hashCode() and 0xff) * 1.4f, .6f, .9f))
            pm.addActivityIcon(face, android.graphics.drawable.AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(tint), app.getDrawable(R.drawable.u_mic)))
            roles[p.substringAfterLast('.')]?.let { r -> @Suppress("DEPRECATION") pm.addResolveInfoForIntent(r, ResolveInfo().apply { activityInfo = i }) }
            la.addActivity(android.os.Process.myUserHandle(), info(i))
        }
        app.getSharedPreferences("launcher", 0).edit().putBoolean("welcomed", true).commit()
        c = Robolectric.buildActivity(HomeActivity::class.java).setup(); a = c.get(); settle()
    }
    /** Android keeps these constructors to itself, so a fake installed app needs reflection. */
    private fun info(i: ActivityInfo): LauncherActivityInfo {
        val states = Class.forName("android.content.pm.IncrementalStatesInfo").getConstructor(Boolean::class.java, Float::class.java, Long::class.java).newInstance(false, 1f, 0L)
        val inner = Class.forName("android.content.pm.LauncherActivityInfoInternal").declaredConstructors.first { it.parameterCount == 4 }.apply { isAccessible = true }.newInstance(i, states, android.os.Process.myUserHandle(), false)
        return LauncherActivityInfo::class.java.declaredConstructors.first { it.parameterCount == 2 }.apply { isAccessible = true }.newInstance(app, inner) as LauncherActivityInfo
    }
    private fun settle() { ShadowLooper.idleMainLooper(700, java.util.concurrent.TimeUnit.MILLISECONDS) }
    private fun shot(n: String, v: View = a.window.decorView) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val k = Canvas(b); val w = BitmapFactory.decodeResource(app.resources, R.drawable.moon); k.drawBitmap(w, null, Rect(0, 0, b.width, b.height), null); v.draw(k)
        java.io.File("build/shots").apply { mkdirs() }.resolve("$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val dp get() = a.resources.displayMetrics.density
    /** Moves one or two fingers, in dp, as a real touch would arrive. */
    private fun swipe(vararg f: FloatArray, hold: Boolean = false, steps: Int = 10) {
        val t = SystemClock.uptimeMillis()
        fun ev(act: Int, n: Int, k: Float) { val pr = Array(n) { MotionEvent.PointerProperties().apply { id = it } }; val pc = Array(n) { i -> MotionEvent.PointerCoords().apply { x = (f[i][0] + (f[i][2] - f[i][0]) * k) * dp; y = (f[i][1] + (f[i][3] - f[i][1]) * k) * dp; pressure = 1f } }
            MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, n, pr, pc, 0, 0, 1f, 1f, 0, 0, 0, 0).let { a.window.decorView.dispatchTouchEvent(it) } }
        ev(0, 1, 0f); if (hold) ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (f.size > 1) ev(5 or (1 shl 8), 2, 0f); for (i in 1..steps) { ev(2, f.size, i / 10f); ShadowLooper.idleMainLooper(8, java.util.concurrent.TimeUnit.MILLISECONDS) }
        if (f.size > 1) ev(6 or (1 shl 8), 2, 1f); ev(1, 1, 1f); settle()
    }
    private fun f(x0: Int, y0: Int, x: Int, y: Int) = floatArrayOf(x0.toFloat(), y0.toFloat(), x.toFloat(), y.toFloat())
    private fun app(n: String) = a.apps.all.firstOrNull { it.label.equals(n, true) }
    private fun find(v: View, p: (View) -> Boolean): View? = if (p(v)) v else (v as? ViewGroup)?.views()?.firstNotNullOfOrNull { find(it, p) }
    private fun byText(s: String) = find(a.over) { it is TextView && it !is EditText && it.text.toString() == s } ?: throw AssertionError("no text: $s")
    private fun byDesc(s: String) = find(a.window.decorView) { it.contentDescription == s } ?: throw AssertionError("no control: $s")
    private fun click(v: View) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x!!.performClick(); settle() }
    private fun center(id: String): IntArray { val v = a.desk.pages[a.desk.current].tiles[id]!!.second; val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt()) }

    /** Groups on the home workspace, for the tests that move and open them. */
    private fun groups() {
        val k = a.apps.all.map { it.key }; a.change(a.items.mapIndexed { n, l -> if (n == 0) listOf(Item("agenda", Kind.AGENDA, 0, 0, 3, 5), Item("g1", Kind.GROUP, 0, 5, 2, 2, k.take(4), "One"), Item("g2", Kind.GROUP, 2, 5, 2, 2, k.drop(4).take(6), "Two"), Item("i1", Kind.APP, 4, 0, apps = listOf(k[1])), Item("i2", Kind.APP, 5, 0, apps = listOf(k[2]))) else l }); settle()
    }
    @Test fun firstStart() {
        assertEquals(0, a.desk.current); assertEquals(listOf(Kind.AGENDA), a.items[0].map { it.kind }); assertEquals(listOf(Kind.MONTH), a.items[1].map { it.kind }); assertEquals(0, a.hiddenHere())
        assertEquals(listOf("Phone", "Chrome", "Camera"), a.store.dock.map { a.apps[it]!!.label }); shot("home"); a.go(1); settle(); shot("month"); a.go(3); settle(); shot("empty")
        groups(); a.go(0); settle(); shot("groups"); a.store.set("labels", true); a.restyle(); settle(); shot("labels")
    }
    /** The old version kept its home workspace second and named the camera by a drawn icon. */
    @Test fun anOlderLayoutIsKept() {
        app.getSharedPreferences("launcher", 0).edit().clear().putBoolean("seeded", true).putBoolean("welcomed", true).putString("items", "[[],[{\"id\":\"g\",\"kind\":\"GROUP\",\"x\":0,\"y\":0,\"w\":2,\"h\":2,\"apps\":[\"com.example.waze/.Main\"],\"name\":\"Go\",\"widget\":0}]]").putString("gestures", "{\"dt\":\"icon:camera\"}").commit()
        val b = Robolectric.buildActivity(HomeActivity::class.java).setup().get(); assertEquals(1, b.desk.current); assertEquals("Go", b.items[1].single().name); assertEquals("Open Camera", b.label(b.store.gestures["dt"]!!))
    }
    @Test fun everySettingWorksFromItsScreen() {
        groups(); val w = a.window.decorView.width; val h = a.window.decorView.height
        fun sound(what: String) {
            settle(); val bar = (a.root.getChildAt(1) as ViewGroup); assertTrue("$what: the bar is on screen", bar.visibility == View.GONE || (bar.left >= 0 && bar.right <= w && bar.top >= 0 && bar.bottom <= h && bar.height < h / 3))
            assertTrue("$what: the desk has room", a.desk.height > h / 3); a.window.decorView.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        }
        SECTIONS.forEach { sec -> sec.items.filter { it.key.isNotEmpty() }.forEach { x ->
            a.panel("set:" + sec.name); settle()
            when (x) {
                is Toggle -> { click(find(a.over) { it.contentDescription?.startsWith(x.name + ", o") == true }!!); assertEquals(x.key, !x.default, a.store.on(x.key)); sound(x.key) }
                is Range -> for (v in listOf(x.max, x.min)) { (byDesc(x.name) as SeekBar).progress = (v - x.min) / x.step; assertEquals(x.key, v, a.store.num(x.key)); sound("${x.key} $v"); assertEquals("set:" + sec.name, a.panel) }
                is Choice -> x.options.drop(1).forEach { (v, n) -> click(byText(n)); assertEquals(x.key, v, a.store.pick(x.key)); sound("${x.key} $v"); if (x.key == "theme") { a.closePanel(); settle(); shot("t_$v"); a.panel("set:" + sec.name); settle() } }
                else -> {}
            }
            a.closePanel(); a.resetSettings(); settle(); assertFalse(app.getSharedPreferences("launcher", 0).contains(x.key))
        } }
    }
    @Test fun backupBringsEverythingBack() {
        groups(); a.store.set("theme", "nord"); a.store.set("cols", 5); a.store.names = mapOf("k" to "Mine"); a.change(a.items.mapIndexed { n, l -> if (n == 2) listOf(Item("w9", Kind.WIDGET, 0, 0, 2, 2, widgetId = 9)) else l })
        a.apps.open(app("waze")!!.key); val file = a.store.backup(); assertFalse("usage stays private", "opened" in file); val kept = a.items[0]
        a.startOver(); a.resetSettings(); settle(); assertEquals("shizuku", a.store.pick("theme")); a.restore("{}"); assertEquals(6, a.store.cols)
        a.restore(file); settle(); assertEquals("nord", a.store.pick("theme")); assertEquals(5, a.store.cols); assertEquals("Mine", a.store.names["k"]); assertEquals(kept, a.items[0]); assertTrue(a.items[2].isEmpty())
        a.restore(file.replace("\"cols\": 5", "\"cols\": 5000").replace("nord", "no-such")); assertEquals(8, a.store.cols); assertEquals("shizuku", a.store.pick("theme"))
    }
    @Test fun oneAppCanBeRenamedHiddenAndDocked() {
        val k = app("waze")!!.key; a.sheets.about = k; a.panel("app"); settle(); shot("app"); click(byText("Rename")); (find(a.over) { it is EditText } as EditText).setText("Drive"); click(byText("Save")); assertEquals("Drive", a.apps[k]!!.label); assertEquals("app", a.panel)
        click(byText("Add to dock")); assertTrue(k in a.store.dock); click(byText("Hide from search")); assertTrue(k in a.store.hidden); a.panel("drawer"); settle(); assertNull(find(a.over) { it is TextView && it.text.toString() == "Drive" })
        assertNull(Commands.match("open drive", a.apps.names()) { null }); a.panel("hidden"); settle(); click(byText("Drive")); assertTrue(a.store.hidden.isEmpty()); assertEquals("app:$k", Commands.match("open waze", a.apps.names()) { null })
    }
    @Test fun readsAnIconPack() {
        val x = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser().apply { setInput(java.io.StringReader("<resources><scale factor='1'/><item component='ComponentInfo{com.a/com.a.Main}' drawable='one'/><item component='ComponentInfo{com.b/.Main}' drawable='two'/><item component=':BROWSER' drawable='x'/><item component='ComponentInfo{com.c/com.c.M}'/></resources>")) }
        assertEquals(mapOf("com.a/com.a.Main" to "one", "com.b/com.b.Main" to "two"), IconPack.parse(x))
    }
    @Test fun aPackWithAMistakeKeepsWhatCameBeforeIt() {
        val x = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser().apply { setInput(java.io.StringReader("<resources><item component='ComponentInfo{com.a/com.a.Main}' drawable='one'/><item component='Tom & Jerry' drawable='x'/></resources>")) }
        assertEquals(mapOf("com.a/com.a.Main" to "one"), IconPack.parse(x))
    }
    @Test fun settingsCanBeSearched() { a.panel("settings"); settle(); shot("settings"); (find(a.over) { it is EditText } as EditText).setText("dock size"); settle(); click(byText("Dock size")); assertEquals("set:Bar and dock", a.panel); settle(); shot("set_bar"); a.onBackPressed(); assertEquals("settings", a.panel); a.onBackPressed(); assertNull(a.panel)
        a.panel("set:Look"); settle(); shot("set_look"); a.panel("set:Icons"); click(byText("Icon pack")); assertEquals("packs", a.panel); a.panel("backup"); settle(); shot("backup"); a.closePanel(); a.store.set("drawer", "grid"); a.store.set("barSide", "top"); a.store.set("iconShape", "circle"); a.apps.forgetIcons(); a.restyle(); groups(); settle(); shot("top"); a.panel("drawer"); settle(); shot("drawer_grid") }
    @Test fun lockedLayoutStaysPut() { groups(); a.store.set("locked", true); a.restyle(); settle(); val b = a.items; val p = center("g1"); swipe(f(p[0], p[1], p[0] + 130, p[1] + 100), hold = true); assertEquals(b, a.items); assertNull(a.panel) }
    @Test fun loopAndWorkspaceCount() { a.store.set("workspaces", 3); a.store.set("loop", true); a.restyle(); settle(); assertEquals(3, a.desk.pages.size); swipe(f(100, 500, 300, 500)); assertEquals(2, a.desk.current); swipe(f(300, 500, 100, 500)); assertEquals(0, a.desk.current); a.store.set("workspaces", 9); a.restyle(); settle(); shot("bar9") }
    @Test fun gesturesDoWhatTheSettingsSay() {
        groups(); a.go(4); settle()
        swipe(f(300, 300, 100, 300)); assertEquals(4, a.desk.current); swipe(f(100, 300, 300, 310)); assertEquals(3, a.desk.current)
        swipe(f(200, 500, 200, 200)); assertEquals("drawer", a.panel); a.closePanel()
        swipe(f(100, 300, 300, 310), steps = 0); assertEquals(2, a.desk.current); swipe(f(200, 500, 200, 200), steps = 0); assertEquals("drawer", a.panel); a.closePanel(); a.go(3); settle()
        swipe(f(150, 500, 150, 200), f(250, 500, 250, 200)); assertNull(a.panel); a.store.gestures = a.store.gestures + ("2u" to "settings"); swipe(f(150, 500, 150, 200), f(250, 500, 250, 200)); assertEquals("settings", a.panel); a.closePanel()
        swipe(f(60, 400, 180, 400), f(340, 400, 220, 400)); assertEquals("grid", a.panel); shot("grid"); a.closePanel()
        swipe(f(180, 400, 60, 400), f(220, 400, 340, 400)); assertEquals("gest", a.panel); shot("gestures")
        click(byText("One finger up")); assertEquals("pick", a.panel); shot("picker"); opened; click(byText("Waze")); assertEquals("gest", a.panel); a.closePanel()
        swipe(f(200, 500, 200, 200)); assertNull(a.panel); assertTrue(a.store.opened.containsKey("com.example.waze"))
        a.go(0); swipe(f(300, 300, 300, 300), hold = true); assertEquals("menu", a.panel); shot("menu")
    }
    @Test fun dragMovesSwapsAndJoins() {
        a.go(4); settle(); val keys = a.apps.all.take(3).map { it.key }
        a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("p", Kind.APP, 0, 0, apps = listOf(keys[0])), Item("q", Kind.APP, 3, 3, apps = listOf(keys[1])), Item("ag", Kind.AGENDA, 0, 5, 3, 4)) else l }); settle()
        val p = center("p"); val q = center("q"); swipe(f(p[0], p[1], p[0] + 65, p[1]), hold = true); assertEquals(1 to 0, a.find("p")!!.let { it.x to it.y })
        val g = center("ag"); swipe(f(g[0], g[1], g[0] + 130, g[1] - 65), hold = true); val ag = a.find("ag")!!; assertEquals(2, ag.x); assertEquals(4, ag.y)
        val p2 = center("p"); val q2 = center("q"); swipe(f(p2[0], p2[1], q2[0], q2[1]), hold = true); val grp = a.items[4].first { it.kind == Kind.GROUP }; assertEquals(setOf(keys[0], keys[1]), grp.apps.toSet())
        swipe(center(grp.id).let { f(it[0], it[1], it[0], it[1]) }, hold = true); assertEquals("item", a.panel); shot("item"); click(byText("Remove from home")); assertNull(a.find(grp.id)); assertTrue(q.isNotEmpty())
        val z = center("ag"); val pill = a.window.decorView.let { find(it) { v -> v.tag == "ws:3" }!! }; val at = IntArray(2); pill.getLocationInWindow(at)
        swipe(f(z[0], z[1], ((at[0] + pill.width / 2) / dp).toInt(), ((at[1] + pill.height / 2) / dp).toInt()), hold = true); assertTrue(a.items[3].any { it.id == "ag" }); assertEquals(3, a.desk.current)
    }
    @Test fun iconsMoveWithinTheirGroup() {
        groups(); val k = a.apps.all.map { it.key }
        fun apps() = a.find("g2")!!.apps
        fun at(n: Int): IntArray { val v = (a.desk.pages[0].tiles["g2"]!!.second as ViewGroup).getChildAt(n); val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt()) }
        fun drag(from: Int, to: Int) { val p = at(from); val q = at(to); swipe(f(p[0], p[1], q[0], q[1]), hold = true) }
        val six = k.drop(4).take(6); val place = a.find("g2")!!.let { it.x to it.y }
        drag(0, 4); assertEquals(listOf(six[1], six[2], six[3], six[4], six[0], six[5]), apps()); assertNull(a.panel); assertEquals("the group stays", place, a.find("g2")!!.let { it.x to it.y }); shot("group_moved")
        drag(4, 0); assertEquals(six, apps())
        drag(1, 1); assertEquals("a hold without moving shows its menu", "app", a.panel); assertEquals(six[1], a.sheets.about); a.closePanel(); settle()
        a.store.set("locked", true); drag(0, 2); assertEquals(six, apps()); a.closePanel(); a.store.set("locked", false); settle()
        // A calendar update in the middle of a drag must not drop the icon.
        val p = at(0); val q = at(1); val t = SystemClock.uptimeMillis()
        fun ev(act: Int, x: IntArray) = MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, x[0] * dp, x[1] * dp, 0).let { a.window.decorView.dispatchTouchEvent(it) }
        ev(0, p); settle(); ev(2, q); a.reloadCalendars(); settle(); shot("group_drag"); ev(1, q); settle(); assertEquals(listOf(six[1], six[0]) + six.drop(2), apps())
    }
    @Test fun aHoldBesideAnIconStillTakesTheIcon() {
        val k = a.apps.all.map { it.key }; val start = Item("g1", Kind.GROUP, 2, 4, 2, 2, k.take(4), "One")
        a.change(a.items.mapIndexed { n, _ -> if (n == 0) listOf(start) else emptyList() }); settle()
        fun centre(n: Int): IntArray { val v = (a.desk.pages[0].tiles["g1"]!!.second as ViewGroup).getChildAt(n); val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt()) }
        val p = centre(0); val q = centre(1); swipe(f(p[0] - 24, p[1] + 24, q[0] - 24, q[1] + 24), hold = true)
        assertEquals("the group stays", 2 to 4, a.find("g1")!!.let { it.x to it.y }); assertEquals(listOf(k[1], k[0], k[2], k[3]), a.find("g1")!!.apps)
        // The middle, between all four icons, still takes the whole group.
        val m = centre(0).let { x -> centre(3).let { y -> (x[0] + y[0]) / 2 to (x[1] + y[1]) / 2 } }; swipe(f(m.first, m.second, m.first, m.second - 150), hold = true)
        assertTrue("the group moves", a.find("g1")!!.y < 4)
    }
    @Test fun twoFingersMoveTheFocusedTile() {
        groups(); val it = a.items[0].first { i -> i.kind == Kind.GROUP }; a.tapped(it); swipe(f(250, 200, 80, 200), f(330, 200, 160, 200)); assertTrue(a.items[2].any { i -> i.id == it.id }); assertEquals(2, a.desk.current)
    }
    private fun tap(v: View) { val p = IntArray(2); v.getLocationInWindow(p); val x = ((p[0] + v.width / 2) / dp).toInt(); val y = ((p[1] + v.height / 2) / dp).toInt(); swipe(f(x, y, x, y)) }
    private fun tapEverything() {
        fun opens(what: String, v: View) { a.store.opened = emptyMap(); tap(v); assertEquals("tap on $what", 1, a.store.opened.size) }
        a.go(0); settle(); val group = a.desk.pages[0].tiles.values.first { it.first.kind == Kind.GROUP }.second as ViewGroup; opens("an app in a group", group.getChildAt(0))
        opens("a dock app", find(a.window.decorView) { (it.tag as? String)?.startsWith("dock:") == true }!!)
        a.go(4); settle(); opens("an app icon", a.desk.pages[4].tiles["solo"]!!.second)
        tap(find(a.window.decorView) { it.tag == "ws:0" }!!); assertEquals("tap on a workspace", 0, a.desk.current)
        shadowOf(app).clearNextStartedActivities(); tap(byDesc("New event")); assertEquals("tap in the agenda", Intent.ACTION_INSERT, shadowOf(app).nextStartedActivity?.action)
        tap(byDesc("All apps")); assertEquals("drawer", a.panel); tap(byDesc("Close")); assertNull("tap on a panel's close button", a.panel)
    }
    /** Real touches, because a click called from code passes even when something invisible lies on top. */
    @Test fun tapsReachEverythingBeforeAndAfterAPanel() {
        groups(); a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("solo", Kind.APP, 2, 2, apps = listOf(a.apps.all[0].key))) else l }); settle()
        tapEverything(); a.panel("setup"); settle(); a.closePanel(); settle(); tapEverything(); a.panel("grid"); settle(); a.onBackPressed(); settle(); tapEverything()
    }
    @Test fun drawerFindsAndOpens() {
        a.panel("drawer"); settle(); shot("drawer"); val q = find(a.over) { it is EditText } as EditText; q.setText("waz"); settle(); assertNull("the only match opens by itself", a.panel); assertTrue(a.store.opened.containsKey("com.example.waze"))
        a.store.set("autoOpen", false); type("waz"); (find(a.over) { it is EditText } as EditText).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO); settle(); assertNull(a.panel)
        a.go(4); a.panel("drawer"); settle(); (find(a.over) { it is EditText } as EditText).setText("waze"); settle(); click(byDesc("Add Waze to this workspace")); assertEquals(1, a.items[4].size)
    }
    /** Someone may still have the removed window switcher on a gesture or an icon. */
    @Test fun theOldSwitcherIsGone() {
        solo(); a.store.gestures = a.store.gestures + ("2u" to "switcher"); a.setIcon(app("waze")!!.key, "1u", "switcher"); assertEquals("Nothing", a.label("switcher")); a.run("switcher"); assertNull(a.panel)
        swipe(f(150, 500, 150, 200), f(250, 500, 250, 200)); assertNull(a.panel); assertNull(find(a.root) { it.contentDescription == "Window switcher" }); a.apps.open(app("waze")!!.key); a.drawBar(); settle(); shot("bar"); a.run("last"); assertNull(a.panel)
    }
    @Test fun gridChangesLive() { a.panel("grid"); settle(); val b = byDesc("Columns") as SeekBar; b.progress = 4; settle(); assertEquals(4, a.store.cols); click(byText("Dock")); assertFalse(a.store.on("dockOn")); shot("grid4") }
    @Test fun everyPanelOpens() { groups(); a.tapped(a.items[0].first { it.kind == Kind.GROUP }); for (n in listOf("menu", "setup", "dock", "widgets", "calendars", "item")) { a.panel(n); settle(); assertEquals(n, a.panel); shot("p_$n") }; a.onBackPressed(); assertNull(a.panel)
        a.sheets.about = a.apps.all[0].key; a.panel("icons"); settle(); shot("p_icons") }
    @Test fun layoutSurvivesARestart() { val before = a.items; c.pause().stop().destroy(); val b = Robolectric.buildActivity(HomeActivity::class.java).setup().get(); assertEquals(before, b.items) }
    @Test fun uninstallTakesTheAppOff() { groups(); val k = app("waze")!!; shadowOf(app.getSystemService(LauncherApps::class.java)).notifyPackageRemoved(k.pkg); settle(); assertTrue(a.items.flatten().none { k.key in it.apps }) }
    @Test fun assistantOpensAnApp() {
        val s = Robolectric.buildActivity(AssistActivity::class.java).setup().get(); settle(); shot("assist", s.window.decorView); s.act(listOf("open ways", "open Waze")); settle(); assertTrue(Store(app).opened.containsKey("com.example.waze"))
        opened; val t = Robolectric.buildActivity(AssistActivity::class.java).setup().get(); t.act(listOf("workspace four")); settle(); assertEquals("w4", opened.last { it.component?.className?.endsWith("HomeActivity") == true }.getStringExtra("run"))
    }
    private fun type(q: String) { a.panel("drawer"); settle(); (find(a.over) { it is EditText } as EditText).setText(q); settle() }
    private fun has(s: String) = find(a.over) { it is TextView && it !is EditText && it.text.toString() == s } != null
    private fun solo(app: String = "waze") { a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("solo", Kind.APP, 2, 2, apps = listOf(app(app)!!.key)), Item("other", Kind.APP, 4, 2, apps = listOf(app("notes")!!.key)), Item("grp", Kind.GROUP, 0, 6, 1, 1, a.apps.all.take(3).map { it.key }, "G")) else l }); a.go(4); settle() }
    private fun quick(x: Int, y: Int) { val t = SystemClock.uptimeMillis(); for (act in 0..1) MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, x * dp, y * dp, 0).let { a.window.decorView.dispatchTouchEvent(it) } }

    @Test fun oneIconHasItsOwnGestures() {
        solo(); val p = center("solo"); val o = center("other"); val k = app("waze")!!.key
        swipe(f(p[0], p[1], p[0], p[1]), hold = true); assertEquals("item", a.panel); shot("item_app"); click(byText("Gestures on this icon")); shot("iconges"); click(byText("Swipe up")); shot("icon_pick"); click(byText("Gmail")); assertEquals("iconges", a.panel)
        click(byText("Double tap")); click(byText("Launcher settings")); click(byText("Swipe down")); click(byText("Torch")); assertTrue(has("Open Gmail")); assertEquals(3, a.store.iconDoes.size); a.onBackPressed(); assertEquals("item", a.panel); a.closePanel(); settle()
        a.store.opened = emptyMap(); swipe(f(p[0], p[1], p[0], p[1] - 150)); assertEquals(setOf("com.example.gmail"), a.store.opened.keys); assertNull(a.panel)
        a.store.opened = emptyMap(); swipe(f(o[0], o[1], o[0], o[1] - 150)); assertEquals("another icon does what the desktop does", "drawer", a.panel); a.closePanel(); settle()
        val g = center("grp"); swipe(f(g[0], g[1], g[0], g[1] - 150)); assertEquals("drawer", a.panel); a.closePanel(); settle()
        quick(p[0], p[1]); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); quick(p[0], p[1]); settle(); assertEquals("settings", a.panel); assertTrue("a double tap does not also open the app", a.store.opened.isEmpty()); a.closePanel(); settle()
        quick(p[0], p[1]); assertTrue(a.store.opened.isEmpty()); settle(); assertEquals("one tap still opens it", setOf("com.example.waze"), a.store.opened.keys); assertNull(a.panel)
        quick(o[0], o[1]); ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); assertTrue("an icon without one opens at once", "com.example.notes" in a.store.opened)
        a.setIcon(k, "dt", null); a.store.opened = emptyMap(); quick(p[0], p[1]); ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); assertTrue("com.example.waze" in a.store.opened)
    }
    private fun widget(): android.appwidget.AppWidgetProviderInfo {
        val i = android.appwidget.AppWidgetProviderInfo().apply { provider = ComponentName("com.example.notes", "com.example.notes.W"); label = "Notes list"; minWidth = 300; minHeight = 300; initialLayout = android.R.layout.simple_list_item_1; widgetCategory = 1
            android.appwidget.AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, ActivityInfo().apply { packageName = "com.example.notes"; name = "com.example.notes.W"; nonLocalizedLabel = "Notes list"; applicationInfo = ApplicationInfo().apply { packageName = "com.example.notes" } }) }
        shadowOf(a.widgets).apply { setAllowedToBindAppWidgets(true); addInstalledProvider(i) }; return i
    }
    @Test fun aWidgetFitsInsideAnIcon() {
        widget(); a.go(1); a.panel("widgets"); settle(); click(byText("Notes list")); assertEquals("the month leaves no room", 1, a.items[1].size); a.go(4); a.panel("widgets"); settle(); click(byText("Inside an icon")); shot("p_widgets2"); click(byText("Notes list")); val i = a.items[4].single(); assertEquals(Kind.PEEK, i.kind); assertEquals(1 to 1, i.w to i.h); shot("peek_icon")
        val p = center(i.id); swipe(f(p[0], p[1], p[0], p[1])); assertEquals("peek:${i.widgetId}", a.panel); shot("peek"); val top = a.over.getChildAt(0); assertTrue("it fills the screen", top.height > a.root.height * .9); a.onBackPressed(); assertNull(a.panel)
        assertEquals(a.items, a.store.items); swipe(f(p[0], p[1], p[0], p[1]), hold = true); shot("item_peek"); click(byText("Show it as a widget")); val w = a.items[4].single(); assertEquals(Kind.WIDGET, w.kind); assertEquals(i.widgetId, w.widgetId); assertTrue(w.w > 1)
        val q = center(w.id); swipe(f(q[0], q[1], q[0], q[1]), hold = true); assertEquals("resize", a.panel); click(byText("Options")); click(byText("Put it inside an icon")); assertEquals(Kind.PEEK, a.items[4].single().kind); val file = a.store.backup(); a.restore(file); assertTrue("a widget can't come back from a file", a.items[4].isEmpty())
    }
    /** The picture belongs to that one widget. The app that it comes from keeps its own. */
    @Test fun aWidgetInAnIconHasItsOwnPicture() {
        widget(); a.go(4); a.panel("widgets"); settle(); click(byText("Inside an icon")); click(byText("Notes list")); val i = a.items[4].single(); val app = i.apps[0]; val c = center(i.id); val id = "widget:${i.widgetId}"
        swipe(f(c[0], c[1], c[0], c[1]), hold = true); shot("item_peek"); click(byText("Change icon")); assertEquals("icons", a.panel); assertTrue(has("Icon for Notes list")); a.onBackPressed(); assertEquals("item", a.panel)
        assertSame(a.apps.glyph(app), a.apps.glyph(i.widgetId, app)); a.store.icons = mapOf(id to "some.pack|star", app to "some.pack|sun"); assertNotSame(a.apps.glyph(app), a.apps.glyph(i.widgetId, app))
        click(byText("Change icon")); click(byText("Use the normal icon")); assertEquals("item", a.panel); assertEquals(setOf(app), a.store.icons.keys)
        a.store.icons = a.store.icons + (id to "some.pack|star"); a.fold(i); a.fold(a.items[4].single()); assertTrue("it stays while the widget is opened up", id in a.store.icons)
        val file = a.store.backup(); a.sheets.about = app; a.panel("app"); settle(); click(byText("Change icon")); assertTrue(has("Icon for Notes")); a.onBackPressed(); assertEquals("app", a.panel); a.closePanel()
        a.remove(a.items[4].single()); assertEquals(setOf(app), a.store.icons.keys); a.restore(file); assertEquals("its number means nothing on another phone", setOf(app), a.store.icons.keys)
    }
    @Test fun gesturesWorkInGroupsAndInTheDock() {
        groups(); a.go(0); val k = app("waze")!!.key; a.edit("g1") { it.copy(apps = listOf(a.apps.all[0].key, k)) }; a.store.dock = listOf(k); a.drawBar(); settle()
        a.setIcon(k, "1u", "settings"); a.setIcon(k, "dt", "drawer")
        fun at(v: View): IntArray { val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt()) }
        val spots = listOf({ (a.desk.pages[0].tiles["g1"]!!.second as ViewGroup).getChildAt(1) }, { find(a.root) { it.tag == "dock:$k" }!! })
        for (spot in spots) {
            val p = at(spot()); swipe(f(p[0], p[1], p[0], p[1] - 150)); assertEquals("settings", a.panel); a.closePanel(); settle()
            a.store.opened = emptyMap(); quick(p[0], p[1]); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); quick(p[0], p[1]); settle(); assertEquals("drawer", a.panel); assertTrue(a.store.opened.isEmpty()); a.closePanel(); settle()
            quick(p[0], p[1]); settle(); assertEquals("one tap still opens it", setOf("com.example.waze"), a.store.opened.keys)
        }
        a.sheets.about = k; a.panel("app"); settle(); click(byText("Gestures on this icon")); assertEquals("iconges", a.panel); a.onBackPressed(); assertEquals("app", a.panel)
    }
    @Test fun anIconPopsUpAWidget() {
        widget(); solo(); val p = center("solo"); swipe(f(p[0], p[1], p[0], p[1]), hold = true); click(byText("Gestures on this icon")); click(byText("Swipe down")); click(byText("Pop up a widget")); click(byText("Notes list")); assertEquals("iconges", a.panel); assertTrue(has("Widget: Notes list")); a.closePanel(); settle()
        swipe(f(p[0], p[1], p[0], p[1] + 150)); assertTrue(a.panel!!.startsWith("peek:")); a.closePanel(); settle(); a.restore(a.store.backup()); assertTrue(a.store.iconDoes.isEmpty())
    }
    @Test fun searchFindsMoreThanApps() {
        Robolectric.setupContentProvider(FakeContacts::class.java, "com.android.contacts"); type("wall"); assertTrue(has("Search your contacts too")); assertFalse(has("Wally Test"))
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        a.closePanel(); type("wall"); assertTrue(has("Wally Test")); assertFalse(has("Search your contacts too")); shot("search_contacts"); shadowOf(app).clearNextStartedActivities(); click(byDesc("Call Wally Test")); shadowOf(app).nextStartedActivity.let { assertEquals(Intent.ACTION_DIAL, it.action); assertEquals("050-0000003", it.data!!.schemeSpecificPart) }
        type("dana"); assertEquals("one line for each person", 1, generateSequence(a.over as View) { null }.sumOf { v -> count(v, "Dana Example") }); type("נועה"); assertTrue(has("050-0000004"))
        type("12*3+4"); assertTrue(has("= 40")); shot("search_sum"); click(byText("= 40")); assertEquals("40", app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
        type("bright"); click(byText("Display")); assertEquals(android.provider.Settings.ACTION_DISPLAY_SETTINGS, shadowOf(app).nextStartedActivity?.action); type("zzzz"); assertTrue(has("Nothing matches that."))
    }
    private fun count(v: View, s: String): Int = (if (v is TextView && v.text.toString() == s) 1 else 0) + ((v as? ViewGroup)?.views()?.sumOf { count(it, s) } ?: 0)
    @Test fun appsAreGroupedAndMostUsedComeFirst() {
        repeat(3) { a.apps.open(app("spotify")!!.key) }; a.apps.open(app("waze")!!.key); assertEquals(listOf("Spotify", "Waze"), a.apps.most(5).map { it.label }); a.panel("drawer"); settle(); assertTrue(has("Most used")); shot("drawer_new")
        click(byText("Chat")); assertTrue(has("WhatsApp")); assertFalse(has("Waze")); assertFalse(has("Most used")); shot("drawer_chat"); a.sheets.about = app("waze")!!.key; a.panel("app"); settle(); click(byText("Group: Travel")); shot("kind"); click(byText("Chat")); assertEquals("chat", a.apps.kind(app("waze")!!))
        a.panel("drawer"); settle(); val s = find(a.over) { it is Letters }!!; assertEquals(View.VISIBLE, s.visibility); val at = IntArray(2); s.getLocationInWindow(at); val x = ((at[0] + s.width / 2) / dp).toInt(); val y = ((at[1] + s.height / 2) / dp).toInt()
        val t = SystemClock.uptimeMillis()
        fun ev(act: Int, dy: Int) = MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, x * dp, (y + dy) * dp, 0).let { a.window.decorView.dispatchTouchEvent(it) }
        ev(0, 0); ev(2, 90); settle(); shot("strip")
        fun big() = find(a.over) { it is TextView && it.isShown && it.text.length == 1 }
        assertNotNull("the letter shows large", big()); ev(1, 90); settle(); assertNull(big())
        a.store.set("groups", "heads"); a.panel("drawer"); settle(); assertTrue(has("Chat")); shot("drawer_heads")
    }
    @Test fun workspacesHaveNames() {
        solo(); val pill = find(a.window.decorView) { it.tag == "ws:1" }!!; val at = IntArray(2); pill.getLocationInWindow(at); val x = ((at[0] + pill.width / 2) / dp).toInt(); val y = ((at[1] + pill.height / 2) / dp).toInt(); swipe(f(x, y, x, y), hold = true); assertEquals("wsname", a.panel); assertEquals("holding a button does not go there", 4, a.desk.current)
        (byDesc("Name of workspace 2") as EditText).setText("Work"); (byDesc("Name of workspace 1") as EditText).setText("Home"); (byDesc("Name of workspace 4") as EditText).setText("בית וכל מה שבו"); settle(); shot("wsnames"); a.closePanel(); settle(); assertEquals("Work", a.store.wsName(1)); assertEquals("Workspace 3", a.store.wsName(2)); byDesc("Work"); a.go(1); settle(); shot("named")
        assertEquals("Go to Work", a.label("w2")); a.go(4); a.focus = "solo"; a.panel("item"); settle(); shot("item_named"); click(byText("Work")); assertEquals("the month fills it", 1, a.items[1].size); a.focus = "solo"; a.panel("item"); settle(); click(byText("Home")); assertTrue(a.items[0].any { it.id == "solo" })
    }
    @Test fun dotsShowOnIcons() {
        solo(); a.store.dock = listOf(app("gmail")!!.key, app("phone")!!.key); a.drawBar(); settle(); val v = a.desk.pages[4].tiles["solo"]!!.second
        fun ink() = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }.let { b -> (0 until b.width).sumOf { x -> (0 until b.height).count { y -> b.getPixel(x, y) == C.accent } } }
        assertEquals(0, ink()); Dots.waiting = setOf("com.example.waze", "com.example.gmail", a.apps.all[0].pkg); assertTrue(ink() > 10); shot("dots"); a.store.set("dots", false); a.restyle(); settle(); assertNull(a.dot("x/y")); Dots.waiting = emptySet()
    }
    @Test fun theFeedOpensInTheGoogleApp() {
        a.go(0); swipe(f(100, 700, 300, 700)); assertEquals(0, a.desk.current); assertTrue(a.store.opened.isEmpty()); a.run("feed"); assertTrue("says so without the Google app", find(a.root) { it is TextView && it.text.toString() == "The Google app isn't installed" } != null)
        val p = "com.google.android.googlequicksearchbox"; val i = ActivityInfo().apply { packageName = p; name = "$p.Main"; nonLocalizedLabel = "Google"; exported = true; applicationInfo = ApplicationInfo().apply { packageName = p; nonLocalizedLabel = "Google"; flags = ApplicationInfo.FLAG_INSTALLED } }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = p; applicationInfo = i.applicationInfo; activities = arrayOf(i) }); shadowOf(app.getSystemService(LauncherApps::class.java)).addActivity(android.os.Process.myUserHandle(), info(i)); a.apps.reload()
        swipe(f(100, 700, 300, 700)); assertEquals(setOf(p), a.store.opened.keys); a.store.opened = emptyMap(); a.go(1); swipe(f(100, 700, 300, 700)); assertEquals(0, a.desk.current); assertTrue(a.store.opened.isEmpty())
        a.store.set("feedEdge", false); swipe(f(100, 700, 300, 700)); assertTrue(a.store.opened.isEmpty())
    }
    @Test fun dockIconsMoveWhereTheyAreDragged() {
        val k = listOf("waze", "gmail", "maps", "notes").map { app(it)!!.key }; a.store.dock = k; a.drawBar(); settle()
        fun at(i: Int): IntArray { val v = find(a.root) { it.tag == "dock:${a.store.dock[i]}" }!!; val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt()) }
        fun drag(from: Int, to: Int, up: Int = 0) { val p = at(from); val q = at(to); swipe(f(p[0], p[1], q[0], q[1] - up), hold = true) }
        drag(0, 2); assertEquals(listOf(k[1], k[2], k[0], k[3]), a.store.dock); assertNull(a.panel); drag(3, 0); assertEquals(listOf(k[3], k[1], k[2], k[0]), a.store.dock)
        drag(0, 3, up = 200); assertEquals("only sideways counts", listOf(k[1], k[2], k[0], k[3]), a.store.dock); drag(1, 1, up = 60); assertEquals(listOf(k[1], k[2], k[0], k[3]), a.store.dock); assertNull(a.panel)
        a.store.opened = emptyMap(); tap(find(a.root) { it.tag == "dock:${k[2]}" }!!); assertEquals("a tap still opens it", setOf("com.example.maps"), a.store.opened.keys)
        drag(1, 1); assertEquals("a hold without moving shows its menu", "app", a.panel); assertEquals(k[2], a.sheets.about); a.closePanel(); settle()
        val before = a.store.dock; a.store.set("locked", true); drag(0, 2); assertEquals(before, a.store.dock); assertEquals("app", a.panel); a.closePanel(); a.store.set("locked", false); settle()
        // A calendar update in the middle of a drag must not drop the icon.
        val p = at(0); val q = at(1); val t = SystemClock.uptimeMillis()
        fun ev(act: Int, x: Int) = MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, x * dp, p[1] * dp, 0).let { a.window.decorView.dispatchTouchEvent(it) }
        ev(0, p[0]); settle(); ev(2, q[0]); a.reloadCalendars(); settle(); shot("dock_drag"); ev(1, q[0]); settle(); assertEquals(listOf(before[1], before[0]) + before.drop(2), a.store.dock)
        val more = a.apps.all.map { it.key }.take(9); a.store.dock = more; a.drawBar(); settle(); drag(0, 6); assertEquals("icons past the dock size stay", more.drop(1).take(6) + more[0] + more.drop(7), a.store.dock)
    }
    @Test fun theDrawerShowsWhatIsAlreadyOnHome() {
        groups(); val k = a.apps.all; a.store.dock = listOf(app("notes")!!.key); a.store.wsNames = a.store.wsNames.mapIndexed { n, o -> if (n == 0) "Main" else o }; a.panel("drawer"); settle(); shot("drawer_marks")
        val inGroup = k[0].label; byDesc("$inGroup is already added"); assertEquals("On Main", a.whereIs(k[0].key)); assertEquals("On Main, in the dock", a.whereIs(app("notes")!!.key))
        val free = k.first { a.homesOf(it.key).isEmpty() }; byDesc("Add ${free.label} to this workspace"); val before = a.items; click(byDesc("$inGroup is already added")); assertEquals("a tap on the mark adds nothing", before, a.items); assertEquals("drawer", a.panel)
        a.go(3); a.panel("drawer"); settle(); click(byDesc("Add ${free.label} to this workspace")); a.panel("drawer"); settle(); byDesc("${free.label} is already added")
        a.store.set("drawer", "grid"); a.panel("drawer"); settle(); shot("drawer_marks_grid"); byDesc("$inGroup, already added")
    }
    @Test fun widgetsResizeByDragging() {
        widget(); val id = 77; shadowOf(a.widgets).addBoundWidget(id, a.widgets.installedProviders.first()); val k = a.apps.all.map { it.key }
        // Stored where they were added, at the top left, so that the place on screen differs from the stored one.
        a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("w77", Kind.WIDGET, 0, 0, 2, 2, widgetId = id), Item("i1", Kind.APP, 0, 0, apps = listOf(k[0])), Item("i2", Kind.APP, 2, 1, apps = listOf(k[1])), Item("ag", Kind.AGENDA, 0, 0, 3, 3)) else l }); a.go(4); settle()
        fun now(i: String) = a.desk.pages[4].tiles[i]!!.first
        fun box(i: String): FloatArray { val v = a.desk.pages[4].tiles[i]!!.second; val p = IntArray(2); v.getLocationInWindow(p); return floatArrayOf(p[0] / dp, p[1] / dp, (p[0] + v.width) / dp, (p[1] + v.height) / dp) }
        fun drag(x0: Float, y0: Float, x: Float, y: Float) = swipe(floatArrayOf(x0, y0, x, y))
        val c = center("w77"); swipe(f(c[0], c[1], c[0], c[1]), hold = true); assertEquals("resize", a.panel); shot("resize"); val cw = (box("w77")[2] - box("w77")[0]) / 2 + 3; val was = a.desk.pages[4].tiles["w77"]!!.second
        var b = box("w77"); drag(b[2] - 4, c[1].toFloat(), b[2] + cw, c[1].toFloat()); assertEquals("right edge", 3 to 2, now("w77").let { it.w to it.h }); assertEquals(0 to 0, now("w77").let { it.x to it.y }); assertSame("the widget keeps its view", was, a.desk.pages[4].tiles["w77"]!!.second)
        assertEquals("nothing is lost", 4, a.desk.pages[4].tiles.size); assertEquals(0, a.hiddenHere()); assertEquals("resize", a.panel)
        b = box("w77"); drag(b[2] - 4, b[3] - 4, b[2] + 2 * cw, b[3] + 2 * cw); assertTrue("a corner moves both", now("w77").w == 5 && now("w77").h > 2)
        b = box("w77"); drag(b[0] + 4, (b[1] + b[3]) / 2, b[0] + 2 * cw, (b[1] + b[3]) / 2); assertEquals("left edge", 2 to 3, now("w77").let { it.x to it.w }); shot("resized")
        b = box("w77"); drag((b[0] + b[2]) / 2, b[1] + 4, (b[0] + b[2]) / 2, b[3] + 300); assertEquals("never less than one row", 1, now("w77").h)
        b = box("w77"); drag(b[0] + 4, b[1] + 4, 0f, 0f); drag(box("w77")[2] - 4, box("w77")[3] - 4, 411f, 700f); assertTrue("what would push tiles out is refused", a.hiddenHere() == 0 && a.desk.pages[4].tiles.size == 4)
        click(byText("Options")); val w = now("w77").w; click(byText("−")); assertEquals(w - 1, now("w77").w); shot("item_widget"); a.closePanel(); settle(); assertEquals(a.items, a.store.items)
        swipe(center("ag").let { f(it[0], it[1], it[0], it[1]) }, hold = true); assertEquals("resize", a.panel); val g = box("ag"); drag((g[0] + g[2]) / 2, g[3] - 4, (g[0] + g[2]) / 2, g[3] - cw); assertEquals(2, now("ag").h); click(byText("Done")); assertNull(a.panel)
    }
    @Test fun theResizeSheetStaysOffTheTile() {
        a.store.set("dockOn", false); a.store.set("info", false); a.store.set("pills", false); a.store.set("btnApps", false); a.store.set("btnMic", false); a.restyle(); a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("ag", Kind.AGENDA, 0, 7, 4, 4)) else l }); a.go(4); settle()
        fun top() = (find(a.over) { it is TextView && it.text.toString() == "Done" }!!).let { val p = IntArray(2); it.getLocationInWindow(p); p[1] }
        val c = center("ag"); swipe(f(c[0], c[1], c[0], c[1]), hold = true); assertEquals("resize", a.panel); assertTrue(top() < a.root.height / 3); a.closePanel(); a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("ag", Kind.AGENDA, 0, 0, 4, 4)) else l }); a.panel("resize"); settle(); assertTrue(top() > a.root.height / 2)
    }
    private fun search(q: String) { (find(a.over) { it is EditText } as EditText).setText(q); settle() }
    @Test fun longListsCanBeSearched() {
        widget(); a.go(4); a.panel("widgets"); settle(); shot("find_widget"); search("weather"); assertTrue(has("No widget matches that.")); assertFalse(has("Notes list")); search("LIST not"); assertTrue("any order, any case", has("Notes list")); click(byText("Inside an icon")); assertEquals("the words stay", "LIST not", (find(a.over) { it is EditText } as EditText).text.toString()); assertTrue(has("Notes list")); search("notes"); click(byText("Notes list")); assertEquals(Kind.PEEK, a.items[4].single().kind)
        a.panel("widgets"); settle(); assertEquals("a new visit starts empty", "", (find(a.over) { it is EditText } as EditText).text.toString())
        a.panel("gest"); settle(); search("pinch"); assertTrue(has("Pinch in")); assertFalse(has("Double tap")); search("app search"); assertTrue("by what it does", has("One finger up")); shot("find_gesture"); click(byText("One finger up")); search("torch"); assertTrue(has("Torch")); assertFalse(has("Open an app")); search("waz"); assertFalse(has("Torch")); shot("find_action"); click(byText("Waze")); assertEquals("app:" + app("waze")!!.key, a.store.gestures["1u"])
        a.panel("dock"); settle(); search("spot"); click(byText("Spotify")); assertTrue(app("spotify")!!.key in a.store.dock); assertTrue("shows at once", has("in dock")); assertEquals("spot", (find(a.over) { it is EditText } as EditText).text.toString())
        a.panel("hidden"); settle(); search("gma"); click(byText("Gmail")); assertTrue(has("hidden")); assertEquals("hidden", a.panel); a.panel("calendars"); settle(); click(byText("Holidays")); assertTrue(has("hidden")); assertEquals(setOf(2L), a.store.hiddenCalendars)
        click(byText("Holidays")); assertTrue(a.store.hiddenCalendars.isEmpty())
    }
    @Test fun aTileMovesEvenWhenOthersAreHidden() {
        val k = a.apps.all.map { it.key }; a.store.set("cols", 3); a.store.set("rows", 4)
        a.change(a.items.mapIndexed { n, l -> if (n == 4) listOf(Item("ag", Kind.AGENDA, 0, 0, 3, 3), Item("i1", Kind.APP, 0, 3, apps = listOf(k[0])), Item("mo", Kind.MONTH, 0, 4, 3, 3)) else l }); a.go(4); settle(); assertEquals(1, a.hiddenHere())
        val c = center("i1"); val w = a.desk.pages[4].bounds(0, 0, 1, 1).width() / dp; swipe(f(c[0], c[1], (c[0] + 2 * w + 8).toInt(), c[1]), hold = true)
        assertEquals("the app moved", 2, a.desk.pages[4].tiles["i1"]!!.first.x); assertEquals("the hidden tile is kept", setOf("ag", "i1", "mo"), a.items[4].map { it.id }.toSet()); a.store.set("rows", 9); a.refresh(); settle(); assertEquals(0, a.hiddenHere())
    }
    @Test fun monthFitsAShortGrid() { a.store.set("rows", 4); a.go(3); a.panel("widgets"); settle(); click(byText("Month")); assertEquals(listOf(Kind.MONTH), a.items[3].map { it.kind }); assertEquals(0, a.hiddenHere()) }
    @Test fun theCalendarsAreLauncherWidgets() {
        a.go(3); a.panel("menu"); settle(); assertFalse(has("Agenda")); assertFalse(has("Month"))
        a.panel("widgets"); settle(); assertTrue(has("Hypr Launcher")); assertTrue(has("Month")); shot("widgets_own"); click(byText("Agenda")); assertEquals(listOf(Kind.AGENDA), a.items[3].map { it.kind })
        a.panel("widgets"); settle(); search("month"); assertTrue(has("Month")); assertFalse(has("Agenda")); search("calendar"); assertTrue(has("Agenda")); assertTrue(has("Month"))
        click(byText("Inside an icon")); assertFalse("a calendar cannot go inside an icon", has("Agenda"))
        click(byText("On the workspace")); assertTrue(has("Agenda"))
    }
    @Test fun anUninstalledAppLeavesItsGroup() {
        groups(); val g = a.find("g1")!!; val gone = g.apps[0]; val name = a.apps[gone]!!.label; val v = a.desk.pages[0].tiles["g1"]!!.second; assertNotNull(find(v) { it.contentDescription == name })
        val la = shadowOf(app.getSystemService(LauncherApps::class.java)); la.notifyPackageRemoved(gone.substringBefore('/')); settle()
        assertFalse(gone in a.find("g1")!!.apps); assertNull("its icon goes too", find(a.desk.pages[0].tiles["g1"]!!.second) { it.contentDescription == name })
    }
    @Test fun aGroupOfOneBecomesAnApp() {
        groups(); val k = a.apps.all.map { it.key }; a.edit("g1") { it.copy(apps = k.take(2)) }; a.focus = "g1"; a.panel("item"); settle(); click(byDesc("Take ${a.apps[k[0]]!!.label} out of the group"))
        val i = a.find("g1")!!; assertEquals(Kind.APP, i.kind); assertEquals(listOf(k[1]), i.apps); assertEquals(1 to 1, i.w to i.h); assertNotNull(a.desk.pages[0].tiles["g1"])
    }
    @Test fun aDamagedBackupCannotStopTheLauncher() {
        val bad = """{"app":"hypr-launcher","settings":{"items":"[[{\"id\":\"x\",\"kind\":\"APP\",\"x\":-3,\"y\":0,\"w\":0,\"h\":-1,\"apps\":[]},{\"id\":\"y\",\"kind\":\"AGENDA\",\"x\":-3,\"y\":99,\"w\":0,\"h\":-1,\"apps\":[]}]]","hiddenCals":"[\"no\",\"2\"]","gestures":"{\"1u\":\"widget:no\",\"1d\":\"w9\"}","dock":"not a list"}}"""
        a.restore(bad); settle(); assertEquals(listOf("y"), a.items[0].map { it.id }); assertEquals(setOf(2L), a.store.hiddenCalendars); a.panel("gest"); settle(); a.closePanel(); a.go(0); settle(); a.gesture("1d"); settle(); assertEquals("there is no ninth workspace", 0, a.desk.current); a.gesture("1u"); settle(); shot("damaged")
        a.closePanel(); c.recreate(); settle()
    }
    @Test fun eachPermissionIsExplainedFirst() {
        shadowOf(app.getSystemService(android.app.AppOpsManager::class.java)).setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_IGNORED)
        a.panel("setup"); settle(); shot("setup9"); val asked = { shadowOf(a).lastRequestedPermission }
        click(byText("Contacts")); assertEquals("why:contacts", a.panel); shot("why"); assertNull("nothing is asked yet", asked()); a.onBackPressed(); settle(); assertEquals("back is not a yes", "setup", a.panel); assertNull(asked())
        click(byText("Contacts")); click(byText("Not now")); assertEquals("setup", a.panel); assertNull(asked()); click(byText("Contacts")); click(byText("Agree")); assertEquals(listOf(Manifest.permission.READ_CONTACTS), asked()!!.requestedPermissions.toList()); opened
        click(byText("Usage access")); assertEquals("why:usage", a.panel); assertTrue(opened.isEmpty()); click(byText("Agree")); assertEquals(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS, opened.single().action)
        click(byText("Notification dots")); click(byText("Not now")); assertTrue(opened.isEmpty())
        val s = Robolectric.buildActivity(AssistActivity::class.java).setup().get(); settle(); shot("assist_why", s.window.decorView); assertNull("the assistant explains first too", shadowOf(s).lastRequestedPermission)
        click(find(s.window.decorView) { it is TextView && it.text.toString() == "Agree" }!!); assertNotNull(shadowOf(s).lastRequestedPermission)
    }
    @Test fun thePolicyOpensInTheApp() { a.panel("settings"); settle(); click(byText("Privacy policy")); assertEquals("privacy", a.panel); shot("privacy"); assertTrue(has("Sharing")); assertNull(find(a.over) { it is TextView && "**" in it.text }); a.onBackPressed(); settle(); assertEquals("settings", a.panel) }
    @Test fun whatWasOpenedStaysOutOfTheMainFile() {
        a.apps.open(app("waze")!!.key); assertFalse(app.getSharedPreferences("launcher", 0).contains("opened")); assertTrue(app.getSharedPreferences("local", 0).contains("opened"))
        app.getSharedPreferences("launcher", 0).edit().putString("times", """{"x":3}""").commit(); assertEquals("an older version's record moves over", 3, Store(app).times["x"]); assertFalse(app.getSharedPreferences("launcher", 0).contains("times"))
    }
    /** Picks a tile up, passes the points and lets go at the last one. */
    private fun carry(from: IntArray, vararg to: Pair<IntArray, Long>, n: String? = null) {
        val t = SystemClock.uptimeMillis(); fun ev(act: Int, p: IntArray) = MotionEvent.obtain(t, SystemClock.uptimeMillis(), act, p[0] * dp, p[1] * dp, 0).let { a.window.decorView.dispatchTouchEvent(it) }
        ev(0, from); settle(); to.forEach { (p, ms) -> ev(2, p); ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS) }; n?.let(::shot); ev(1, to.last().first); settle()
    }
    /** On an icon a hold is about that app. Between the icons, on "+N" and on a one-cell group it is about the group. */
    @Test fun holdingInAGroupKnowsTheApp() {
        groups(); a.go(0); settle(); val k = a.apps.all.map { it.key }; fun g() = a.desk.pages[0].tiles["g1"]!!.second as ViewGroup
        fun hold(x: Float, y: Float) { val p = IntArray(2); g().getLocationInWindow(p); val q = f(((p[0] + x) / dp).toInt(), ((p[1] + y) / dp).toInt(), ((p[0] + x) / dp).toInt(), ((p[1] + y) / dp).toInt()); swipe(q, hold = true); settle() }
        fun on(v: View) = hold((v.left + v.right) / 2f, (v.top + v.bottom) / 2f)
        for (locked in listOf(false, true)) {
            a.store.set("locked", locked); val second = a.apps[a.find("g1")!!.apps[1]]!!
            on(g().getChildAt(1)); assertEquals("app", a.panel); assertEquals(second.key, a.sheets.about); assertTrue(has("App info")); shot("group_app"); click(byText("Group settings")); assertEquals("item", a.panel); assertEquals("g1", a.focus); a.closePanel(); settle()
            hold(g().width / 2f, g().height / 2f); assertEquals("item", a.panel); assertTrue(has("One")); shot("group_gap"); a.closePanel(); settle()
        }
        a.store.set("locked", false); a.sheets.about = k[0]; a.panel("app"); settle(); assertFalse("only when held in the group", has("Group settings")); a.closePanel(); settle()
        a.edit("g1") { it.copy(apps = k) }; settle(); on(g().getChildAt(8)); assertEquals("item", a.panel); a.closePanel(); settle(); on(g().getChildAt(7)); assertEquals(k[7], a.sheets.about); assertEquals("app", a.panel); a.closePanel(); settle()
        a.edit("g1") { it.copy(w = 1, h = 1) }; settle(); hold(g().width / 2f, g().height / 2f); assertEquals("item", a.panel); a.closePanel(); settle()
        val c = center("g1"); swipe(f(c[0], c[1], c[0], c[1])); find(a.over) { it.contentDescription == a.apps[k[0]]!!.label }!!.performLongClick(); settle(); assertEquals("app", a.panel); byText("Group settings")
    }
    @Test fun aSmallGroupOpensItsApps() {
        groups(); val k = a.apps.all.map { it.key }; a.edit("g2") { it.copy(w = 1, h = 1, name = "Work") }; settle(); val c = center("g2"); swipe(f(c[0], c[1], c[0], c[1])); assertEquals("group", a.panel); shot("group"); a.store.opened = emptyMap()
        val first = a.apps[a.find("g2")!!.apps[0]]!!.label; click(find(a.over) { it.contentDescription == first }!!); assertNull(a.panel); assertEquals(1, a.store.opened.size)
        a.edit("g2") { it.copy(w = 3, h = 3, apps = k) }; settle(); click(byDesc("${k.size - 8} more in Work")); assertEquals("group", a.panel); click(byText("Edit group")); assertEquals("item", a.panel)
    }
    @Test fun anIconMovesToTheDock() {
        groups(); a.store.dock = a.store.dock.take(2); a.drawBar(); settle(); val i = a.find("i1")!!; val before = a.store.dock
        val v = byDesc(a.apps[before[1]]!!.label).let { x -> find(a.window.decorView) { it.tag == "dock:" + before[1] }!! }; val p = IntArray(2); v.getLocationInWindow(p); val to = intArrayOf(((p[0] + v.width / 2) / dp).toInt(), ((p[1] + v.height / 2) / dp).toInt())
        if (i.apps[0] in before) { a.store.dock = before - i.apps[0] }; carry(center("i1"), to to 100L, n = "to_dock"); assertTrue(i.apps[0] in a.store.dock); assertNull(a.find("i1"))
    }
    @Test fun aTileCarriedOverTheEdgeChangesWorkspace() {
        groups(); a.go(0); settle(); a.change(a.items.mapIndexed { n, l -> if (n == 1) emptyList() else l }); settle(); val i = a.find("i1")!!; val c = center("i1"); val side = (a.root.width / dp).toInt() - 4
        carry(c, intArrayOf(side, 300) to 800L, intArrayOf(200, 300) to 100L, n = "over_edge"); assertEquals(1, a.desk.current); assertEquals(listOf(i.id), a.items[1].map { it.id }); assertTrue(a.items[0].none { it.id == i.id }); assertTrue("where it was let go", a.items[1][0].let { it.x > 0 && it.y > 0 })
        assertEquals(1f, a.desk.pages[1].tiles["i1"]!!.second.alpha)
    }
    @Test fun aLockedLayoutStillOpensOptions() {
        groups(); a.store.set("locked", true); val c = center("i1"); val was = a.items; swipe(f(c[0], c[1], c[0], c[1]), hold = true); assertEquals("item", a.panel); a.closePanel(); settle(); carry(c, intArrayOf(c[0], c[1] + 200) to 50L); assertEquals(was, a.items); assertNull(a.panel)
    }
    /** A keyboard with keys reports the press and the release. That once started two timers. */
    @Test fun enterCountsOnce() {
        var n = 0; val f = EditText(a).apply { onEnter { n++ } }
        for (k in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) f.dispatchKeyEvent(android.view.KeyEvent(k, android.view.KeyEvent.KEYCODE_ENTER))
        assertEquals(1, n); f.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE); assertEquals(2, n)
    }
    @Test fun theQuestionAboutContactsKeepsTheSearch() {
        a.panel("drawer"); settle(); search("zzz"); click(byText("Search your contacts too")); assertEquals("why:contacts", a.panel); click(byText("Not now")); assertEquals("drawer", a.panel); assertTrue(has("Search the web for “zzz”"))
    }
    @Test fun namesAreKeptUntilSomethingChanges() {
        val k = Kept(a, "try"); val m = mapOf("a/b" to "One", "c/d" to "שתיים"); k.write("1", m); assertEquals(m, k.read("1")); assertNull(k.read("2"))
        k.write("1", mapOf("a" to "two\nlines")); assertNull(k.read("1")); a.apps.reload(); assertTrue(a.apps.all.any { it.label == "Waze" })
    }
    @Test fun searchFindsEverything() {
        widget(); a.go(4); a.panel("drawer"); settle(); search("notes list"); assertTrue(has("Widgets")); assertTrue(has("Notes list")); shot("all_widget")
        search("dentist"); assertTrue(has("Calendar")); assertTrue(has("Dentist")); shot("all_event"); search("torch"); assertTrue(has("Launcher actions")); assertTrue(has("Search the web for “torch”")); shot("all_torch"); click(byText("Torch")); assertNull(a.panel)
        a.panel("drawer"); settle(); search("dock size"); click(byText("Dock size")); assertEquals("set:Bar and dock", a.panel); a.closePanel(); a.panel("drawer"); settle(); search("timer 10 minutes"); assertTrue(has("Start a timer for 10 minutes")); shot("all_timer"); opened; click(byText("Start a timer for 10 minutes")); assertEquals(600, opened.single().getIntExtra(android.provider.AlarmClock.EXTRA_LENGTH, 0))
        a.panel("drawer"); settle(); a.store.opened = emptyMap(); search("waz"); assertNull("the only app still opens by itself", a.panel); assertEquals(1, a.store.opened.size)
    }
    private fun assist(): AssistActivity { shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS); Robolectric.setupContentProvider(FakeContacts::class.java, "com.android.contacts"); return Robolectric.buildActivity(AssistActivity::class.java).setup().get().also { settle(); opened } }
    private fun AssistActivity.sees(s: String) = find(window.decorView) { it is TextView && s in it.text } != null
    @Test fun theAssistantDoesMore() {
        fun said(vararg g: String): Pair<AssistActivity, List<Intent>> { val s = assist(); s.act(g.toList()); settle(); return s to generateSequence { shadowOf(s).nextStartedActivity }.toList() + opened }
        said("set a timer for 10 minutes").second.first().let { assertEquals(android.provider.AlarmClock.ACTION_SET_TIMER, it.action) }
        said("wake me at 6:30").second.first().let { assertEquals(6, it.getIntExtra(android.provider.AlarmClock.EXTRA_HOUR, -1)); assertEquals(30, it.getIntExtra(android.provider.AlarmClock.EXTRA_MINUTES, -1)) }
        said("call Wally").second.first().let { assertEquals(Intent.ACTION_DIAL, it.action); assertEquals("tel:050-0000003", Uri.decode(it.dataString)) }
        said("text Wally I'm late").second.first().let { assertEquals(Intent.ACTION_SENDTO, it.action); assertEquals("I'm late", it.getStringExtra("sms_body")) }
        said("add dentist tomorrow at 3").second.first().let { assertEquals("Dentist", it.getStringExtra("title")) }
        said("what is 12 times 8").first.let { assertTrue(it.sees("96")); shot("assist_sum", it.window.decorView) }; said("what's on my calendar today").first.let { assertTrue(it.sees("Dentist")); shot("assist_day", it.window.decorView) }
        said("call Nobody Here").let { (s, l) -> assertTrue(l.isEmpty()); assertTrue(s.sees("No contact or app matches that.")) }; assertEquals("still opens apps", 1, Store(app).apply { opened = emptyMap() }.let { said("open Waze"); Store(app).opened.size })
    }
    @Test fun theAssistantAsksBeforeReadingContacts() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_CONTACTS); val s = Robolectric.buildActivity(AssistActivity::class.java).setup().get(); settle(); s.act(listOf("call Wally")); settle(); assertTrue(s.sees("May it read your contacts?")); assertNull(shadowOf(s).lastRequestedPermission); shot("assist_contacts", s.window.decorView)
        click(find(s.window.decorView) { it is TextView && it.text.toString() == "Agree" }!!); assertEquals(Manifest.permission.READ_CONTACTS, shadowOf(s).lastRequestedPermission.requestedPermissions[0])
    }
    @Test fun rulesDoAndUndo() {
        val day = LocalDateTime.of(2026, 12, 23, 12, 0); val own = a.store.dock; val k = app("notes")!!.key
        a.store.rules = listOf(Rule("a", "audio", "w3"), Rule("b", "power", "dock:$k"), Rule("c", "time", "theme:nord", 22, 7)); a.follow(Now(at = day)); settle(); assertEquals(0, a.desk.current); assertEquals(own, a.store.dock)
        a.follow(Now(audio = true, at = day)); settle(); assertEquals(2, a.desk.current); a.go(0); a.follow(Now(audio = true, at = day)); settle(); assertEquals("only once each time", 0, a.desk.current)
        a.follow(Now(power = true, at = day)); settle(); byDesc("Notes"); assertEquals("the own dock is kept", own, a.store.dock); shot("rule_dock"); a.follow(Now(at = day)); settle(); assertNull(a.store.dockNow)
        val was = C.surface; a.follow(Now(at = day.withHour(23))); settle(); assertNotEquals(was, C.surface); a.follow(Now(at = day.withHour(8))); settle(); assertEquals(was, C.surface); assertEquals("shizuku", a.store.pick("theme"))
        a.store.rules = a.store.rules.map { it.copy(paused = true) }; a.follow(Now(audio = true, power = true, at = day)); assertTrue(a.holding.isEmpty())
        val f = Rule("d", "time", "w1", 22, 7, "work"); val fri = LocalDateTime.of(2026, 12, 25, 23, 0); assertTrue(Now(at = fri).meets(f)); assertFalse(Now(at = fri, sunday = true).meets(f)); assertTrue("Friday's night runs into Saturday", Now(at = fri.plusHours(3)).meets(f)); assertFalse(Now(at = fri.plusDays(1)).meets(f)); assertEquals(a.store.rules, Rule.read(Rule.write(a.store.rules))); assertTrue(Rule.read("broken").isEmpty())
    }
    @Test fun aRuleIsMadeOnTheScreen() {
        a.panel("settings"); settle(); click(byText("Rules")); assertEquals("rules", a.panel); shot("rules_empty"); click(byText("New rule")); shot("rule"); click(byText("Charging")); click(byText("Show another dock")); assertEquals("ruledock", a.panel); search("spot"); click(byText("Spotify")); click(byText("Done")); assertEquals("rule", a.panel); assertTrue(has("Dock: Spotify")); click(byText("Save"))
        assertEquals("rules", a.panel); val r = a.store.rules.single(); assertEquals("power", r.on); assertEquals("dock", r.kind); click(byText("New rule")); click(byText("Certain hours")); click(byDesc("From an hour later")); click(byText("Change the theme")); click(byText("Nord")); shot("rule_time"); click(byText("Save")); assertEquals(23, a.store.rules[1].from); shot("rules")
        click(byText("While charging")); click(byText("Delete")); assertEquals(1, a.store.rules.size); a.onBackPressed(); settle(); assertEquals("settings", a.panel); val file = a.store.backup(); a.store.rules = emptyList(); a.restore(file); assertEquals(1, a.store.rules.size)
    }
}
