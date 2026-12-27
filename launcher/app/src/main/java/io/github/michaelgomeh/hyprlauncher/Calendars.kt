package io.github.michaelgomeh.hyprlauncher

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.provider.CalendarContract
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val color: Int) {
    private val zone: ZoneId get() = if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()
    private fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    val from: LocalDate get() = day(begin)
    /** The last day it touches. An event that ends at midnight does not touch the next day. */
    val to: LocalDate get() = if (end > begin) day(end - 1) else from
    val starts: LocalTime get() = Instant.ofEpochMilli(begin).atZone(zone).toLocalTime()
    val ends: LocalTime get() = Instant.ofEpochMilli(end).atZone(zone).toLocalTime()

    /** The square beside an entry: when it starts that day, or how much of that day it fills. */
    fun chip(d: LocalDate): String = when {
        allDay || (d > from && d < to) -> "24H"
        d == from -> starts.format(CHIP)
        else -> if (ends == LocalTime.MIDNIGHT) "24H" else if (ends.minute == 0) "${ends.hour}H" else ends.format(HM)
    }
    fun over() = !allDay && end < System.currentTimeMillis()
    fun span(d: LocalDate): String = when {
        allDay -> "All-day"
        from == to -> "${starts.format(HM)} – ${ends.format(HM)}"
        d == from -> "${starts.format(HM)} – ${to.format(MD)}"
        else -> "${from.format(MD)} – " + if (d == to) ends.format(HM) else to.format(MD)
    }
    companion object {
        var HM: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH); private set
        /** Shorter, for the small square. */
        var CHIP: DateTimeFormatter = HM; private set
        fun clock(half: Boolean) { HM = DateTimeFormatter.ofPattern(if (half) "h:mm a" else "H:mm", Locale.ENGLISH); CHIP = if (half) DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH) else HM }
        val MD: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    }
}

/** Reads the phone's own calendars. It never changes them: adding and editing open the calendar app. */
object Calendars {
    class Source(val id: Long, val name: String, val account: String, val color: Int)
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun sources(c: Context): List<Source> = if (!allowed(c)) emptyList() else runCatching {
        c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id", "calendar_displayName", "account_name", "calendar_color"), "visible=1", null, "account_name, calendar_displayName")?.use { q ->
            buildList { while (q.moveToNext()) add(Source(q.getLong(0), q.getString(1) ?: "Calendar", q.getString(2) ?: "", q.getInt(3))) }
        }
    }.getOrNull() ?: emptyList()

    fun events(c: Context, from: LocalDate, to: LocalDate, hidden: Set<Long>): List<Event> = if (!allowed(c)) emptyList() else runCatching {
        // A day wider on each side: all-day events are stored in UTC.
        val z = ZoneId.systemDefault(); val u = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(u, from.minusDays(1).atStartOfDay(z).toInstant().toEpochMilli()); ContentUris.appendId(u, to.plusDays(2).atStartOfDay(z).toInstant().toEpochMilli())
        c.contentResolver.query(u.build(), arrayOf("event_id", "title", "begin", "end", "allDay", "displayColor", "calendar_id"), "visible=1 AND (selfAttendeeStatus IS NULL OR selfAttendeeStatus!=2)", null, "allDay DESC, begin ASC")?.use { q ->
            buildList { while (q.moveToNext()) if (q.getLong(6) !in hidden) add(Event(q.getLong(0), q.getString(1)?.ifBlank { null } ?: "(No title)", q.getLong(2), q.getLong(3), q.getInt(4) == 1, q.getInt(5))) }
        }
    }.getOrNull()?.filter { it.to >= from && it.from <= to }?.sortedWith(compareBy({ !it.allDay }, { it.begin })) ?: emptyList()

    fun on(d: LocalDate, all: List<Event>) = all.filter { d >= it.from && d <= it.to }

    private fun Context.go(i: Intent) = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    fun open(c: Context, e: Event) = c.go(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id)).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end))
    fun open(c: Context, d: LocalDate) = c.go(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").let { ContentUris.appendId(it, d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()).build() }))
    fun add(c: Context) = c.go(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI))
    private val TASKS = listOf("com.google.android.apps.tasks", "com.samsung.android.app.reminder", "com.todoist", "com.ticktick.task", "com.microsoft.todos")
    fun tasks(c: Context) = TASKS.firstNotNullOfOrNull { c.packageManager.getLaunchIntentForPackage(it) }?.let { c.go(it) } ?: false
}

/** What both calendar tiles share: the frame, the header buttons and the ask for access. */
abstract class CalendarTile(ctx: Context, protected val store: Store) : LinearLayout(ctx) {
    var onSettings: () -> Unit = {}; var onAllow: () -> Unit = {}; var onNote: (String) -> Unit = {}
    protected val head = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; pad(10, 2, 2, 0) }
    protected var today: LocalDate = LocalDate.now()
    init { orientation = VERTICAL; background = context.box(C.alpha(C.surface, C.tile), C.outline); clipToOutline = true; pad(1) }
    protected fun tools(refresh: Boolean) {
        head.addView(context.icon(R.drawable.u_plus, "New event") { if (!Calendars.add(context)) onNote("No calendar app can add an event") }.small())
        head.addView(context.icon(R.drawable.u_check, "Tasks") { if (!Calendars.tasks(context)) onNote("No tasks app found") }.small())
        if (refresh) head.addView(context.icon(R.drawable.u_refresh, "Refresh") { load() }.small())
        head.addView(context.icon(R.drawable.u_settings, "Calendar settings") { onSettings() }.small())
    }
    protected open val toolDp = 38
    private fun View.small() = apply { layoutParams = lin(dp(toolDp), dp(44)); val p = dp((toolDp - 20) / 2); setPadding(p, dp(12), p, dp(12)); minimumWidth = 0 }
    protected fun ask() = context.column(context.text("Allow calendar access to see your events here.", 13, C.text, lines = 4).apply { gravity = Gravity.CENTER }, context.button("Allow", C.accent, C.surface) { onAllow() }.top(10)).apply { pad(12); gravity = Gravity.CENTER }
    open fun load() {
        today = LocalDate.now(); val hidden = store.hiddenCalendars; val (a, b) = range()
        Work.run({ Calendars.events(context, a, b, hidden) }) { val now = listOf(today, a, it, Calendars.allowed(context), it.count { e -> e.over() }); if (now != drawn) { drawn = now; render(it) } }
    }
    /** What is on the tile now. Coming home reads the calendars again, and most of the time nothing has changed. */
    private var drawn: Any? = null
    abstract fun range(): Pair<LocalDate, LocalDate>
    abstract fun render(events: List<Event>)
}

object Work {
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** For work that nobody is waiting for. It gives way to everything else. */
    private val low = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }.apply { isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    /** Tests set this so that work finishes before the next line. */
    var inline = false
    fun <T> idle(job: () -> T, done: (T) -> Unit) { if (inline) done(job()) else low.execute { val r = job(); main.post { done(r) } } }
    fun <T> run(job: () -> T, done: (T) -> Unit) { if (inline) done(job()) else pool.execute { val r = job(); main.post { done(r) } } }
}

class AgendaTile(ctx: Context, store: Store) : CalendarTile(ctx, store) {
    /** An agenda is often half a screen wide, so its buttons sit closer together. */
    override val toolDp get() = 32
    private val days get() = store.num("agendaDays").toLong()
    private val list = LinearLayout(ctx).apply { orientation = VERTICAL; pad(8, 0, 8, 10) }
    private val num = context.text("", 28, C.text, true); private val wk = context.text("", 11.5f, C.muted); private val mon = context.text("", 14, C.text, true)
    init {
        head.addView(num.sized(WRAP_CONTENT, WRAP_CONTENT)); head.addView(context.column(wk, mon).apply { pad(6, 0, 0, 0) }.sized(0, WRAP_CONTENT, 1f)); tools(false)
        addView(head, lin(MATCH_PARENT, WRAP_CONTENT)); addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, lin(MATCH_PARENT, 0, 1f)); render(emptyList())
    }
    override fun range() = today to today.plusDays(days)
    override fun render(events: List<Event>) {
        num.text = today.dayOfMonth.toString(); wk.text = today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH); mon.text = today.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        list.removeAllViews()
        if (!Calendars.allowed(context)) { list.addView(ask()); return }
        var any = false
        for (n in 0..days) {
            val d = today.plusDays(n); val ev = Calendars.on(d, events); if (ev.isEmpty()) continue
            val name = when (n) { 0L -> "Today"; 1L -> "Tomorrow"; else -> d.format(Event.MD) + "  " + d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
            list.addView(context.text(name, 13, C.muted), lin(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (any) 12 else 4); bottomMargin = dp(4) }); any = true
            ev.forEach { list.addView(entry(it, d)) }
        }
        if (!any) list.addView(context.text(if (days == 1L) "Nothing today or tomorrow." else "Nothing in the next $days days.", 13, C.muted, lines = 3).top(8))
    }
    private fun entry(e: Event, d: LocalDate): View {
        val col = C.nearest(e.color)
        val chip = context.text(e.chip(d), 11, if (e.allDay) C.surface else col, true).apply { gravity = Gravity.CENTER; background = if (e.allDay) context.box(col, 0, 4) else context.box(C.container, 0, 4) }.sized(dp(40), dp(32))
        // Hebrew titles sit against the right edge, as they do in the calendar app.
        val words = context.column(context.text(e.title, 13, C.text, lines = 2).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG; textAlignment = View.TEXT_ALIGNMENT_TEXT_START }.sized(MATCH_PARENT, WRAP_CONTENT), context.text(e.span(d), 11, C.muted)).apply { pad(8, 0, 0, 0) }.sized(0, WRAP_CONTENT, 1f)
        return LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, dp(3)); minimumHeight = dp(40); addView(chip); addView(words); if (e.over()) alpha = .5f; background = context.press(0); contentDescription = "${e.title}, ${e.span(d)}"; setOnClickListener { Calendars.open(context, e) } }
    }
}

class MonthTile(ctx: Context, store: Store) : CalendarTile(ctx, store) {
    private var month: YearMonth = YearMonth.now()
    private val name = context.text("", 19, C.text, true)
    private val body = MonthGrid(ctx).apply { onDay = { d -> if (!Calendars.open(context, d)) onNote("No calendar app found") }; onStep = { s -> month = month.plusMonths(s); load() } }
    private val need = ask()
    init {
        head.addView(name.sized(0, WRAP_CONTENT, 1f)); tools(true)
        addView(head, lin(MATCH_PARENT, WRAP_CONTENT)); addView(need, lin(MATCH_PARENT, WRAP_CONTENT)); addView(body, lin(MATCH_PARENT, 0, 1f)); render(emptyList())
    }
    fun reset() { month = YearMonth.now(); load() }
    private fun first(): LocalDate { val f = month.atDay(1); val s = store.pick("week").toIntOrNull()?.let(DayOfWeek::of) ?: java.time.temporal.WeekFields.of(Locale.getDefault()).firstDayOfWeek; return f.minusDays(Math.floorMod(f.dayOfWeek.value - s.value, 7).toLong()) }
    override fun range() = first() to first().plusDays(41)
    override fun render(events: List<Event>) {
        name.text = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.year
        need.visibility = if (Calendars.allowed(context)) View.GONE else View.VISIBLE
        body.set(month, first(), today, events)
    }
}

/** Six weeks of days with their events, drawn directly so that it stays quick. */
class MonthGrid(ctx: Context) : View(ctx) {
    var onDay: (LocalDate) -> Unit = {}; var onStep: (Long) -> Unit = {}
    private var month = YearMonth.now(); private var first = LocalDate.now(); private var today = LocalDate.now(); private var events = emptyList<Event>()
    private val num = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(12.5f * C.scale).toFloat() }
    private val ev = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(10.5f * C.scale).toFloat(); typeface = Fonts.regular(ctx) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1).toFloat() }; private val r = RectF()
    private var tx = 0f; private var ty = 0f
    private val top get() = dp(20).toFloat()

    fun set(m: YearMonth, f: LocalDate, t: LocalDate, e: List<Event>) { month = m; first = f; today = t; events = e; contentDescription = "Calendar for ${m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}, ${e.size} events"; invalidate() }

    override fun onDraw(c: Canvas) {
        val cw = width / 7f; val ch = (height - top) / 6; val line = dp(15 * C.scale).toFloat(); val k = dp(1.5f).toFloat(); val rad = dp(4).toFloat()
        ev.textAlign = Paint.Align.CENTER; ev.color = C.muted
        for (i in 0..6) c.drawText(first.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), cw * i + cw / 2, dp(14).toFloat(), ev)
        for (i in 0..41) {
            val d = first.plusDays(i.toLong()); val inn = YearMonth.from(d) == month; val x = cw * (i % 7); val y = top + ch * (i / 7)
            r.set(x + k, y + k, x + cw - k, y + ch - k)
            fill.color = if (d == today) C.select else if (inn) C.container else C.alpha(C.container, .35f); c.drawRoundRect(r, rad, rad, fill)
            if (d == today) { edge.color = C.accent; c.drawRoundRect(r, rad, rad, edge) }
            num.color = if (inn) C.text else C.muted; num.typeface = if (d == today) Fonts.bold(context) else Fonts.regular(context)
            c.drawText(d.dayOfMonth.toString(), x + dp(5), y + dp(15), num)
            val list = Calendars.on(d, events); val fit = ((ch - dp(22)) / line).toInt().coerceAtLeast(0)
            val show = if (list.size > fit) (fit - 1).coerceAtLeast(0) else list.size
            c.save(); c.clipRect(r)
            for (n in 0 until show) event(c, list[n], x + dp(3), y + dp(20) + n * line, cw - dp(6), line - dp(2), inn)
            if (list.size > show && fit > 0) { ev.textAlign = Paint.Align.LEFT; ev.color = C.muted; c.drawText("+" + (list.size - show), x + dp(5), y + dp(20) + show * line + dp(10), ev) }
            c.restore()
        }
        arrow(c, cw / 2, top + ch * .62f, -1); arrow(c, width - cw / 2, top + ch * 5.62f, 1)
    }
    private fun event(c: Canvas, e: Event, x: Float, y: Float, w: Float, h: Float, inn: Boolean) {
        val col = C.nearest(e.color).let { if (inn) it else C.alpha(it, .6f) }
        if (e.allDay) { fill.color = col; r.set(x, y, x + w, y + h); c.drawRoundRect(r, dp(2).toFloat(), dp(2).toFloat(), fill) }
        ev.color = if (e.allDay) C.surface else col
        val rtl = android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(e.title, 0, e.title.length); val room = w - dp(4)
        // Cut, not shortened with dots: a day is narrow and every letter helps.
        val n = ev.breakText(e.title, true, room, null); ev.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        c.drawText(e.title, 0, n, if (rtl) x + w - dp(2) else x + dp(2), y + h - dp(3), ev)
    }
    private fun arrow(c: Canvas, x: Float, y: Float, s: Int) { edge.color = C.text; edge.strokeWidth = dp(2).toFloat(); val a = dp(5) * s; c.drawLine(x - a / 2, y - dp(7), x + a / 2, y, edge); c.drawLine(x + a / 2, y, x - a / 2, y + dp(7), edge); edge.strokeWidth = dp(1).toFloat() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tx = e.x; ty = e.y; return true }
            MotionEvent.ACTION_UP -> { performClick(); return true }
        }
        return super.onTouchEvent(e)
    }
    override fun performClick(): Boolean {
        super.performClick()
        val ch = (height - top) / 6; if (ty < top) return true
        val col = (tx / (width / 7f)).toInt().coerceIn(0, 6); val row = ((ty - top) / ch).toInt().coerceIn(0, 5); val low = (ty - top - row * ch) > ch * .3f
        when { row == 0 && col == 0 && low -> onStep(-1); row == 5 && col == 6 && low -> onStep(1); else -> onDay(first.plusDays((row * 7 + col).toLong())) }
        return true
    }
}
