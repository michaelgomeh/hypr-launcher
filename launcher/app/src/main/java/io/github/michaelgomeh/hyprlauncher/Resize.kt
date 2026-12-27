package io.github.michaelgomeh.hyprlauncher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/** Lies over the workspace with a handle on each side of one tile. A side or a corner that is dragged snaps to the grid. */
class ResizeFrame(private val a: HomeActivity, private val id: String) : View(a) {
    private val page get() = a.desk.pages[a.desk.current]
    private var cells = here(); private var grab = BooleanArray(4); private var held = false; private var outside = false; private var ok = true
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(15 * C.scale).toFloat(); typeface = Fonts.bold(context); color = C.surface }
    init { contentDescription = "Drag an edge to resize" }

    /** The tile's own place in columns and rows, as it is shown now. */
    private fun here() = page.tiles[id]?.first?.let { Rect(it.x, it.y, it.x + it.w, it.y + it.h) } ?: Rect(0, 0, 1, 1)
    private fun shift(): Pair<Int, Int> { val p = IntArray(2); val m = IntArray(2); page.getLocationInWindow(p); getLocationInWindow(m); return p[0] - m[0] to p[1] - m[1] }
    private fun box(): Rect = page.bounds(cells.left, cells.top, cells.width(), cells.height()).apply { shift().let { (x, y) -> offset(x, y) } }

    override fun onDraw(c: Canvas) {
        val b = RectF(box()); val color = if (ok) C.accent else C.red; val r = dp(C.radius).toFloat(); fill.color = C.alpha(color, .16f); line.color = color
        c.drawRoundRect(b, r, r, fill); c.drawRoundRect(b, r, r, line); fill.color = color
        val long = dp(17).toFloat(); val thin = dp(4).toFloat()
        for ((x, y, across) in listOf(Triple(b.left, b.centerY(), false), Triple(b.right, b.centerY(), false), Triple(b.centerX(), b.top, true), Triple(b.centerX(), b.bottom, true))) {
            val w = if (across) minOf(long, b.width() / 3) else thin; val h = if (across) thin else minOf(long, b.height() / 3); c.drawRoundRect(x - w, y - h, x + w, y + h, thin, thin, fill)
        }
        if (held) { val s = "${cells.width()} × ${cells.height()}"; val w = txt.measureText(s) / 2 + dp(10); c.drawRoundRect(b.centerX() - w, b.centerY() - dp(16), b.centerX() + w, b.centerY() + dp(16), r, r, fill); c.drawText(s, b.centerX(), b.centerY() - (txt.ascent() + txt.descent()) / 2, txt) }
    }
    @Suppress("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cells = here(); val b = box(); val near = dp(30); val x = e.x; val y = e.y; val inX = x > b.left - near && x < b.right + near; val inY = y > b.top - near && y < b.bottom + near
                // On a small tile both sides are near, so the closer one counts. The middle third grabs neither.
                fun side(p: Float, lo: Int, hi: Int): Int { val reach = minOf(near, (hi - lo) / 3); return if (p < lo + reach) -1 else if (p > hi - reach) 1 else 0 }
                val sx = if (inX && inY) side(x, b.left, b.right) else 0; val sy = if (inX && inY) side(y, b.top, b.bottom) else 0
                grab = booleanArrayOf(sx < 0, sy < 0, sx > 0, sy > 0); held = grab.any { it }; outside = !(inX && inY); ok = true
                if (held && a.store.on("haptics")) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            MotionEvent.ACTION_MOVE -> if (held) {
                val (ox, oy) = shift(); val s = a.store; val half = dp(s.gap) / 2f; val x = page.cellX(e.x - ox + half).roundToInt(); val y = page.cellY(e.y - oy + half).roundToInt(); val was = Rect(cells)
                if (grab[0]) cells.left = x.coerceIn(0, cells.right - 1); if (grab[2]) cells.right = x.coerceIn(cells.left + 1, s.cols)
                if (grab[1]) cells.top = y.coerceIn(0, cells.bottom - 1); if (grab[3]) cells.bottom = y.coerceIn(cells.top + 1, s.rows)
                if (was != cells) { ok = a.resized(id, cells) != null; if (s.on("haptics")) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
            }
            MotionEvent.ACTION_UP -> if (held) { held = false; if (cells != here() && !a.resize(id, cells)) a.say(NO_ROOM); cells = here(); ok = true } else if (outside) a.closePanel()
            MotionEvent.ACTION_CANCEL -> { held = false; cells = here(); ok = true }
        }
        invalidate(); return true
    }
}

const val NO_ROOM = "Not enough free space for that size. Take something off this workspace, or use a bigger grid."
