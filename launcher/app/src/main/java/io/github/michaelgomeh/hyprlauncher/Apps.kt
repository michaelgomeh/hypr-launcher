package io.github.michaelgomeh.hyprlauncher

import android.app.ActivityOptions
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.view.View

private const val DAY = 86400_000L

class App(val key: String, val label: String, /** The name before the person changed it. */ val real: String = label, /** Set for a shortcut that another app put on the home screen. */ val shortcut: ShortcutInfo? = null) {
    val pkg: String get() = key.substringBefore('/')
    val component: ComponentName get() = ComponentName.unflattenFromString(key)!!
}

/** Installed apps, their icons, opening them, and which were used lately. */
class Apps(private val ctx: Context, private val store: Store) {
    private val launcher = ctx.getSystemService(LauncherApps::class.java)
    private val glyphs = HashMap<String, Glyph>()
    var all: List<App> = emptyList(); private set
    private var byKey = emptyMap<String, App>()

    fun reload() {
        forgetIcons(); val names = store.names; usePack()
        // Reading a name opens the app it belongs to, so names are kept until that app moves, which every update does.
        val stamp = android.os.Build.FINGERPRINT + " " + ctx.resources.configuration.locales.toLanguageTags(); val kept = Kept(ctx, "names"); val old = kept.read(stamp).orEmpty(); val now = HashMap<String, String>()
        all = launcher.getActivityList(null, Process.myUserHandle()).filter { it.componentName.packageName != ctx.packageName }.map {
            val k = it.componentName.flattenToShortString(); val at = k + " " + it.applicationInfo.sourceDir; val real = old[at] ?: it.label.toString(); now[at] = real; App(k, names[k] ?: real, real)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        byKey = (all + pinned(names)).associateBy { it.key }
        if (now != old) kept.write(stamp, now)
    }
    private var pack: IconPack? = null
    /** Packs that only some icons were chosen from. Reading one takes a moment. */
    private val others = HashMap<String, IconPack?>()
    fun usePack() { if (pack?.pkg.orEmpty() != store.pack) pack = store.pack.takeIf { it.isNotEmpty() }?.let { IconPack.load(ctx, it) } }
    /** Call when a pack may have been updated. */
    fun forgetPack() { pack = null; others.clear() }
    fun forgetIcons() { round++; glyphs.clear(); Glyph.forget() }
    /** Grows when icons change, so that loading for an older look stops. */
    @Volatile private var round = 0
    /** Loads every icon in the background, so that the first scroll through the apps does not wait for them. */
    fun warm(px: Float) {
        val now = round; val todo = shown().map { it.key }.filter { it !in glyphs }
        for (part in todo.chunked(8)) Work.idle({ if (now != round) emptyList() else part.map { k -> k to load(k).also { it.prepare(px) } } }) { l -> if (now == round) l.forEach { (k, g) -> glyphs.getOrPut(k) { g } } }
    }
    /** Everything except what the person hid. */
    fun shown(): List<App> { val h = store.hidden; return if (h.isEmpty()) all else all.filter { it.key !in h } }

    operator fun get(key: String): App? = byKey[key]
    /** The phone's own app for a job, such as "camera" or "browser". */
    fun byRole(id: String): App? {
        val i = when (id) {
            "camera" -> Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA); "phone" -> Intent(Intent.ACTION_DIAL); "settings" -> Intent(Settings.ACTION_SETTINGS); "clock" -> Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
            else -> Intent(Intent.ACTION_MAIN).addCategory(when (id) { "browser" -> Intent.CATEGORY_APP_BROWSER; "messages" -> Intent.CATEGORY_APP_MESSAGING; "email" -> Intent.CATEGORY_APP_EMAIL; "maps" -> Intent.CATEGORY_APP_MAPS; "music" -> Intent.CATEGORY_APP_MUSIC; "calculator" -> Intent.CATEGORY_APP_CALCULATOR
                "calendar" -> Intent.CATEGORY_APP_CALENDAR; "gallery" -> Intent.CATEGORY_APP_GALLERY; "contacts" -> Intent.CATEGORY_APP_CONTACTS; else -> return null })
        }
        val pm = ctx.packageManager
        // With no default chosen, Android answers with its own chooser. Then the first app that can do it will do.
        return (listOfNotNull(pm.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)) + pm.queryIntentActivities(i, 0)).firstNotNullOfOrNull { r -> all.firstOrNull { it.pkg == r.activityInfo.packageName } }
    }
    fun spoken(a: App) = listOf(a.label, a.real).distinct() + Commands.SPOKEN[Commands.clean(a.real)].orEmpty()
    fun names(): List<Commands.Name> = shown().map { Commands.Name(it.key, spoken(it)) }

    fun glyph(key: String): Glyph = glyphs.getOrPut(key) { load(key) }
    /** The picture for a widget that sits inside an icon. It is its app's, unless the widget was given its own. */
    fun glyph(widget: Int, app: String): Glyph = glyph(if ("widget:$widget" in store.icons) "widget:$widget#$app" else app)
    /** Someone else may get the number of a widget that is gone, so its picture goes too. */
    fun forgetWidget(id: Int) { if ("widget:$id" in store.icons) store.icons = store.icons - "widget:$id" }
    @Synchronized private fun load(of: String): Glyph {
        val key = of.substringAfter('#'); val app = byKey[key]; val mine = store.icons[of.substringBefore('#')]?.split("|")?.takeIf { it.size == 2 }?.let { (p, n) -> (if (p == pack?.pkg) pack else others.getOrPut(p) { IconPack.load(ctx, p) })?.named(n) } ?: if (app?.shortcut != null) null else pack?.forApp(key)
        val short = app?.shortcut
        val own = mine ?: runCatching { if (short != null) launcher.getShortcutIconDrawable(short, ctx.resources.displayMetrics.densityDpi) else if (app != null) ctx.packageManager.getActivityIcon(app.component) else ctx.packageManager.getApplicationIcon(key.substringBefore('/')) }.getOrNull()
        return Icons.make(own, key, store.pick("iconStyle"), store.pick("iconShape"), mine != null)
    }
    fun forgetIcon(key: String) { glyphs.keys.removeAll { it.substringBefore('#') == key || it.substringAfter('#') == key } }

    /** Shortcuts such as a web page from the browser. They are on the home screen but not in app search. */
    private fun pinned(names: Map<String, String>): List<App> {
        if (!canSeeShortcuts()) return emptyList()
        val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        return runCatching { launcher.getShortcuts(q, Process.myUserHandle()) }.getOrNull().orEmpty().map { s ->
            val k = shortcutKey(s); val real = (s.shortLabel ?: s.longLabel ?: "Shortcut").toString(); App(k, names[k] ?: real, real, s)
        }
    }
    fun open(key: String, from: View? = null): Boolean {
        val app = byKey[key] ?: return false
        app.shortcut?.let { return start(it) }
        val o = from?.let { ActivityOptions.makeClipRevealAnimation(it, 0, 0, it.width, it.height).toBundle() }
        val ok = runCatching { launcher.startMainActivity(app.component, Process.myUserHandle(), null, o) }.isSuccess
        if (ok) { store.opened = store.opened + (app.pkg to System.currentTimeMillis()); store.times = store.times + (app.pkg to (store.times[app.pkg] ?: 0) + 1) }
        return ok
    }
    fun info(key: String) { byKey[key]?.let { launcher.startAppDetailsActivity(it.component, Process.myUserHandle(), null, null) } }
    fun uninstall(key: String) { byKey[key]?.let { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + it.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    fun canSeeUsage(): Boolean =
        ctx.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED

    private var usage = emptyMap<String, Long>(); private var usageAt = 0L
    private var screen = emptyMap<String, Long>()
    /** Call when coming back to the home screen. Reading usage takes a moment, so it happens in the background, before anyone asks. */
    fun stale() { usageAt = 0; if (canSeeUsage()) Work.idle({ val now = System.currentTimeMillis(); Triple(now, day(now), weeks(now)) }) { (t, u, s) -> usage = u; usageAt = t; screen = s } }
    private fun weeks(now: Long): Map<String, Long> = runCatching { ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 14 * DAY, now).mapValues { it.value.totalTimeInForeground } }.getOrDefault(emptyMap())
    private fun used(now: Long): Map<String, Long> {
        if (now - usageAt < 60_000 || !canSeeUsage()) return usage
        usageAt = now; usage = day(now); return usage
    }
    private fun day(now: Long): Map<String, Long> {
        val m = HashMap<String, Long>()
        runCatching {
            val ev = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(now - DAY, now); val e = UsageEvents.Event()
            while (ev.getNextEvent(e)) if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) m[e.packageName] = e.timeStamp
        }
        return m
    }

    /** Apps by when they were last on screen, newest first. Android does not say which are still running. */
    fun recent(now: Long = System.currentTimeMillis()): List<App> {
        val last = HashMap(store.opened); used(now).forEach { (p, t) -> last[p] = maxOf(last[p] ?: 0, t) }
        return last.entries.filter { it.value > now - DAY }.sortedByDescending { it.value }
            .mapNotNull { (p, _) -> all.firstOrNull { it.pkg == p } }
    }
    /** Time on screen over the last two weeks, or how often each was opened from here until that can be read. */
    fun most(n: Int): List<App> {
        val score = HashMap(screen)
        if (score.isEmpty()) store.times.forEach { (p, t) -> score[p] = t.toLong() }
        return shown().distinctBy { it.pkg }.filter { (score[it.pkg] ?: 0) > 0 }.sortedByDescending { score[it.pkg] }.take(n)
    }
    private val sorts = HashMap<String, String>()
    fun kind(a: App): String = store.kinds[a.key]?.takeIf { it in Sorts.KINDS } ?: sorts.getOrPut(a.key) { Sorts.kind(a.pkg, a.real, runCatching { ctx.packageManager.getApplicationInfo(a.pkg, 0).category }.getOrDefault(-1)) }

    // ---- the shortcuts that apps offer, such as "New message" ----
    /** Android shows these only to the phone's home app. */
    fun canSeeShortcuts() = runCatching { launcher.hasShortcutHostPermission() }.getOrDefault(false)
    fun shortcuts(key: String? = null): List<ShortcutInfo> {
        if (!canSeeShortcuts()) return emptyList(); val app = key?.let { byKey[it]?.takeIf { a -> a.shortcut == null } ?: return emptyList() }
        // Asked for one kind at a time, so that a phone that refuses one still answers for the other.
        val all = listOf(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST, LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC).flatMap { kind ->
            runCatching { launcher.getShortcuts(LauncherApps.ShortcutQuery().setQueryFlags(kind).apply { app?.let { setPackage(it.pkg) } }, Process.myUserHandle()) }.getOrNull().orEmpty()
        }.distinctBy { it.`package` to it.id }.filter { it.isEnabled && !it.shortLabel.isNullOrBlank() }
        return all.filter { app == null || it.activity == null || it.activity == app.component }.sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
    }
    fun glyph(s: ShortcutInfo) = Glyph(runCatching { launcher.getShortcutIconDrawable(s, ctx.resources.displayMetrics.densityDpi) }.getOrNull(), C.muted)
    fun start(s: ShortcutInfo) = runCatching { launcher.startShortcut(s, null, null) }.isSuccess

}

/** One app as a tile, as a member of a group, or as a small picture in the bar. */
class AppView(ctx: Context, private val glyph: Glyph, label: String, private val boxDp: Int, private val tile: Boolean, private val showLabel: Boolean, private val plate: Boolean = false, labelSize: Int = 11, onPanel: Boolean = false,
    /** The package whose waiting notifications put a dot here, or null for no dot. */ private val dotFor: String? = null, /** Marks an icon that holds a widget. */ private val peek: Boolean = false, /** Marks an app in search that is already on a workspace. */ private val added: Boolean = false) : View(ctx) {
    private val name = label
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.outline; style = Paint.Style.STROKE; strokeWidth = dp(C.border).toFloat() }
    // Names sit on the wallpaper, so they stay light with a shadow in every theme.
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0F1EF.toInt(); textSize = dp(labelSize * C.scale).toFloat(); typeface = Fonts.regular(ctx); textAlign = Paint.Align.CENTER; if (onPanel) color = C.text else setShadowLayer(dp(2).toFloat(), 0f, 0f, 0xFF000000.toInt()) }
    private val r = RectF()
    init { contentDescription = if (added) "$label, already added" else label; isFocusable = true; if (!tile) background = context.press(0) }
    override fun onDraw(c: Canvas) {
        val lab = if (showLabel && tile) (txt.textSize * 1.5f).toInt() else 0
        val s = minOf(dp(boxDp), width - dp(2), height - lab).toFloat(); val cx = width / 2f; val cy = (height - lab) / 2f; val rad = dp(C.radius).toFloat()
        if (tile && (plate || isPressed)) {
            r.set(cx - s / 2 + 1, cy - s / 2 + 1, cx + s / 2 - 1, cy + s / 2 - 1)
            fill.color = if (isPressed) C.alpha(C.select, .9f) else C.alpha(C.surface, C.tile)
            c.drawRoundRect(r, rad, rad, fill); if (plate && C.border > 0) c.drawRoundRect(r, rad, rad, edge)
        }
        val g = if (tile && plate) s * .64f else if (tile) s * .96f else s; glyph.draw(c, cx, cy, g)
        if (peek) {
            // Two small corners, the usual sign for "opens bigger".
            val k = s * .36f; val x = cx + s / 2 - k; val y = cy + s / 2 - k; fill.color = C.surface; r.set(x, y, x + k, y + k); c.drawRoundRect(r, k * .3f, k * .3f, fill)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.accent; style = Paint.Style.STROKE; strokeWidth = k * .12f; strokeCap = Paint.Cap.ROUND }; val a = k * .26f; val b = k * .74f; val q = k * .2f
            c.drawLine(x + b - q, y + a, x + b, y + a, p); c.drawLine(x + b, y + a, x + b, y + a + q, p); c.drawLine(x + b, y + a, x + k * .55f, y + k * .45f, p); c.drawLine(x + a, y + b, x + a + q, y + b, p); c.drawLine(x + a, y + b, x + a, y + b - q, p); c.drawLine(x + a, y + b, x + k * .45f, y + k * .55f, p)
        }
        if (added) {
            val k = s * .34f; val x = cx + s / 2 - k / 2; val y = cy + s / 2 - k / 2; fill.color = C.surface; c.drawCircle(x, y, k * .62f, fill); fill.color = C.accent; c.drawCircle(x, y, k * .5f, fill)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.surface; style = Paint.Style.STROKE; strokeWidth = k * .13f; strokeCap = Paint.Cap.ROUND }; c.drawLine(x - k * .22f, y + k * .02f, x - k * .05f, y + k * .19f, p); c.drawLine(x - k * .05f, y + k * .19f, x + k * .24f, y - k * .16f, p)
        }
        if (dotFor != null && dotFor in Dots.waiting) { val d = maxOf(g * .12f, dp(2.5f).toFloat()); val x = cx + g / 2 - d; val y = cy - g / 2 + d; fill.color = C.surface; c.drawCircle(x, y, d * 1.35f, fill); fill.color = C.accent; c.drawCircle(x, y, d, fill) }
        if (lab > 0) c.drawText(android.text.TextUtils.ellipsize(name, android.text.TextPaint(txt), width.toFloat(), android.text.TextUtils.TruncateAt.END).toString(), cx, cy + s / 2 + txt.textSize * 1.15f, txt)
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (dotFor != null) Dots.views += this }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Dots.views -= this }
    override fun drawableStateChanged() { super.drawableStateChanged(); if (tile) invalidate() }
}

/** Shaped like a component name, so that the package is still the part before the slash. The id is escaped because "#" and "|" separate things in stored keys. */
fun shortcutKey(s: ShortcutInfo) = "${s.`package`}/!${Uri.encode(s.id)}"
