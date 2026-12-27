package io.github.michaelgomeh.hyprlauncher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** One workspace: tiles on a grid whose columns, rows and gap are the person's own. */
class Page(ctx: Context, private val store: Store) : ViewGroup(ctx) {
    val tiles = LinkedHashMap<String, Pair<Item, View>>()
    var grid = false; set(v) { field = v; invalidate() }
    var target: Rect? = null; set(v) { field = v; hint.alpha = if (v == null) 1f else 0f; invalidate() }
    val hint: TextView = context.text("", 13, C.text, lines = 4).apply { background = context.box(C.alpha(C.surface, maxOf(C.tile, .8f))); gravity = android.view.Gravity.CENTER; pad(16, 14) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1).toFloat() }
    private val r = RectF()
    init { setWillNotDraw(false); addView(hint) }

    private val px get() = dp(store.num("margin")); private val py get() = dp(4); private val g get() = dp(store.gap)
    private val cw get() = (width - 2 * px + g).toFloat() / store.cols; private val ch get() = (height - 2 * py + g).toFloat() / store.rows
    fun bounds(x: Int, y: Int, w: Int, h: Int, out: Rect = Rect()): Rect = out.apply { set((px + x * cw).roundToInt(), (py + y * ch).roundToInt(), (px + (x + w) * cw - g).roundToInt(), (py + (y + h) * ch - g).roundToInt()) }
    /** Where a point falls, in cells, with the fraction kept. */
    fun cellX(x: Float) = (x - px) / cw
    fun cellY(y: Float) = (y - py) / ch

    fun show(items: List<Pair<Item, View>>, empty: String) {
        val keep = items.map { it.second }.toSet()
        views().forEach { if (it !== hint && it !in keep) removeView(it) }
        tiles.clear()
        items.forEach { (i, v) -> if (v.parent !== this) { (v.parent as? ViewGroup)?.removeView(v); addView(v) }; tiles[i.id] = i to v }
        hint.text = empty; hint.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        requestLayout(); invalidate()
    }
    override fun onMeasure(ws: Int, hs: Int) {
        setMeasuredDimension(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs))
        val w = measuredWidth; val h = measuredHeight
        val cw = (w - 2 * px + g).toFloat() / store.cols; val ch = (h - 2 * py + g).toFloat() / store.rows
        tiles.values.forEach { (i, v) -> v.measure(MeasureSpec.makeMeasureSpec((i.w * cw - g).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((i.h * ch - g).toInt().coerceAtLeast(0), MeasureSpec.EXACTLY)) }
        hint.measure(MeasureSpec.makeMeasureSpec(w - dp(64), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val q = Rect()
        tiles.values.forEach { (i, v) -> bounds(i.x, i.y, i.w, i.h, q); v.layout(q.left, q.top, q.left + v.measuredWidth, q.top + v.measuredHeight) }
        val x = (width - hint.measuredWidth) / 2; val y = height * 2 / 5; hint.layout(x, y, x + hint.measuredWidth, y + hint.measuredHeight)
    }
    override fun onDraw(c: Canvas) {
        if (!grid && target == null) return
        val q = Rect(); line.pathEffect = DashPathEffect(floatArrayOf(dp(4).toFloat(), dp(4).toFloat()), 0f); line.color = C.alpha(C.text, .4f)
        for (y in 0 until store.rows) for (x in 0 until store.cols) { r.set(bounds(x, y, 1, 1, q)); c.drawRoundRect(r, dp(C.radius).toFloat(), dp(C.radius).toFloat(), line) }
        target?.let { t ->
            r.set(bounds(t.left, t.top, t.width(), t.height(), q)); line.pathEffect = null; line.color = C.accent
            c.drawRoundRect(r, dp(C.radius).toFloat(), dp(C.radius).toFloat(), Paint().apply { color = C.alpha(C.accent, .25f) }); c.drawRoundRect(r, dp(C.radius).toFloat(), dp(C.radius).toFloat(), line)
        }
    }
    fun at(x: Float, y: Float): Item? = tiles.values.firstOrNull { (_, v) -> x >= v.left && x < v.right && y >= v.top && y < v.bottom }?.first
}

/** The workspaces side by side. */
class Desk(ctx: Context, store: Store, at: Int = store.start) : FrameLayout(ctx) {
    val pages = List(store.count) { Page(ctx, store).also { addView(it) } }
    var current = at.coerceIn(0, store.count - 1); private set
    private var pos = current.toFloat(); private var anim: ValueAnimator? = null
    private fun lay() = pages.forEachIndexed { i, p -> p.translationX = (i - pos) * width; p.visibility = if (kotlin.math.abs(i - pos) < 1f) View.VISIBLE else View.INVISIBLE }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(c, l, t, r, b); lay() }
    fun follow(dx: Float) { anim?.cancel(); pos = current - dx / width.coerceAtLeast(1); lay() }
    fun go(to: Int) {
        current = to.coerceIn(0, pages.size - 1); anim?.cancel()
        if (!animations(context) || width == 0) { pos = current.toFloat(); lay(); return }
        anim = ValueAnimator.ofFloat(pos, current.toFloat()).apply { duration = (420 * Motion.speed).toLong(); interpolator = Motion.quick; addUpdateListener { pos = it.animatedValue as Float; lay() }; start() }
    }
}

fun animations(c: Context) = Motion.speed > 0f && Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

/** Reads every touch on the home screen before the tiles do, and takes over once it is clearly a gesture. */
class GestureRoot(ctx: Context) : FrameLayout(ctx) {
    interface Host {
        fun active(): Boolean
        fun itemAt(x: Float, y: Float): Item?
        fun onBar(x: Float, y: Float): Boolean
        /** True where one finger up or down should scroll what is under it. */
        fun scrolls(x: Float, y: Float, up: Boolean): Boolean
        fun gesture(name: String)
        fun follow(dx: Float)
        fun tapped(item: Item)
        /** The one app icon under a point: alone, in a group or in the dock. */
        fun spot(x: Float, y: Float): Spot?
        /** True where that app has its own action for "dt", "1u" or "1d". */
        fun does(app: String, name: String): Boolean
        fun icon(app: String, name: String)
        /** Returns true when something in the bar was picked up and now follows the finger. */
        fun holdBar(x: Float, y: Float): Boolean
        fun lift(item: Item, x: Float, y: Float)
        fun drag(x: Float, y: Float)
        fun drop(x: Float, y: Float, moved: Boolean)
        fun cancelDrag()
    }
    var host: Host? = null
    var holdMs = 420L; var least = 36; var haptics = true
    private enum class S { IDLE, WAIT, CHILD, TAKEN, DRAG, DONE }
    private var state = S.IDLE
    private val live = HashMap<Int, Track>(); private val seen = ArrayList<Track>()
    private var lastTap = 0L; private var holdItem: Item? = null
    private var waits: Spot? = null; private var second = false; private var spot: Spot? = null
    private val single = Runnable { waits?.let { waits = null; it.press() } }
    private val d get() = resources.displayMetrics.density
    private val hold = Runnable {
        val h = host ?: return@Runnable; val t = live.values.firstOrNull() ?: return@Runnable
        if (state != S.WAIT) return@Runnable
        cancelChildren(); if (haptics) performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val x = t.x * d; val y = t.y * d; val it = holdItem
        when {
            it != null -> { state = S.DRAG; h.lift(it, x, y) }
            h.onBar(x, y) -> state = if (h.holdBar(x, y)) S.DRAG else S.DONE
            else -> { state = S.DONE; h.gesture("hd") }
        }
    }
    private fun cancelChildren() { val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0); super.dispatchTouchEvent(e); e.recycle() }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val h = host ?: return super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { removeCallbacks(hold); live.clear(); seen.clear(); state = if (h.active()) S.WAIT else S.IDLE }
        if (state == S.IDLE) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex; Track(e.getX(i) / d, e.getY(i) / d).let { live[e.getPointerId(i)] = it; seen += it }
                if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                    holdItem = h.itemAt(e.x, e.y); spot = h.spot(e.x, e.y); postDelayed(hold, holdMs)
                    second = waits != null && waits?.id == spot?.id; if (waits != null) { removeCallbacks(single); if (second) waits = null else single.run() }
                }
                else if (state == S.WAIT || state == S.CHILD) take()
            }
            MotionEvent.ACTION_MOVE -> {
                read(e, h); val t = seen.first(); val dx = t.x - t.x0; val dy = t.y - t.y0
                if (state == S.TAKEN && seen.size == 1 && kotlin.math.abs(dx) > kotlin.math.abs(dy)) h.follow(dx * d)
                if (state == S.DRAG) h.drag(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_UP -> { read(e, h); live.remove(e.getPointerId(e.actionIndex)) }
            MotionEvent.ACTION_UP -> {
                // A quick flick can arrive with no movement before the finger lifts.
                read(e, h); removeCallbacks(hold); val was = state; state = S.IDLE; val t = seen.first()
                when (was) {
                    S.TAKEN -> { val g = Gestures.name(seen, least); h.follow(0f); val k = spot?.app; if (g != null) if (k != null && g in listOf("1u", "1d") && h.does(k, g)) h.icon(k, g) else h.gesture(g) }
                    S.DRAG -> h.drop(e.x, e.y, kotlin.math.hypot(t.x - t.x0, t.y - t.y0) > 10)
                    S.WAIT -> {
                        val it = holdItem
                        val k = spot; if (k != null && h.does(k.app, "dt")) { cancelChildren(); it?.let(h::tapped); if (second) h.icon(k.app, "dt") else { waits = k; postDelayed(single, 280) }; return true }
                        super.dispatchTouchEvent(e)
                        if (it != null) h.tapped(it)
                        else if (!h.onBar(e.x, e.y)) { if (e.eventTime - lastTap < 340) { lastTap = 0; h.gesture("dt") } else lastTap = e.eventTime }
                    }
                    S.CHILD -> super.dispatchTouchEvent(e)
                    else -> {}
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); if (state == S.DRAG) h.cancelDrag(); if (state == S.TAKEN) h.follow(0f); if (state == S.WAIT || state == S.CHILD) super.dispatchTouchEvent(e); state = S.IDLE; return true }
        }
        if (state == S.WAIT || state == S.CHILD) super.dispatchTouchEvent(e)
        return true
    }
    private fun read(e: MotionEvent, h: Host) {
        for (i in 0 until e.pointerCount) live[e.getPointerId(i)]?.let { it.x = e.getX(i) / d; it.y = e.getY(i) / d }
        val t = seen.first(); val dx = t.x - t.x0; val dy = t.y - t.y0
        if (state != S.WAIT || kotlin.math.hypot(dx, dy) <= 10) return
        removeCallbacks(hold)
        if (kotlin.math.abs(dy) > kotlin.math.abs(dx) && h.scrolls(t.x0 * d, t.y0 * d, dy < 0)) state = S.CHILD else take()
    }
    private fun take() { removeCallbacks(hold); cancelChildren(); state = S.TAKEN }
}

/** Finds a view under a point that can still scroll that way. */
fun scrollableAt(v: View, x: Float, y: Float, dir: Int): Boolean {
    if (v.visibility != View.VISIBLE || x < 0 || y < 0 || x >= v.width || y >= v.height) return false
    if (v.canScrollVertically(dir)) return true
    return v is ViewGroup && v.views().any { scrollableAt(it, x - it.left - it.translationX + v.scrollX, y - it.top - it.translationY + v.scrollY, dir) }
}

/** An app icon that a finger is on. [id] tells two icons of the same app apart, and [press] is what one tap does. */
class Spot(val id: String, val app: String, val press: () -> Unit)
