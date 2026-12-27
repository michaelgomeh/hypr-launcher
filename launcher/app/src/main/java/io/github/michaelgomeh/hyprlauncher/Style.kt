package io.github.michaelgomeh.hyprlauncher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Surface, container, text, muted, accent, then green, blue, yellow, orange, magenta, purple, cyan, sky, red. The rest is mixed from these. */
class Theme(val id: String, val name: String, colors: String) { val c = colors.split(" ").map { Color.parseColor("#$it") } }

val THEMES = listOf(
    Theme("shizuku", "Shizuku", "181616 282727 c5c9c5 a6a69c e46876 8a9a7b 8ba4b0 c4b28a b6927b a292a3 938aa9 8ea4a2 7fb4ca e08b85"),
    Theme("phone", "Phone's colours", "181616 282727 c5c9c5 a6a69c e46876 8a9a7b 8ba4b0 c4b28a b6927b a292a3 938aa9 8ea4a2 7fb4ca e08b85"),
    Theme("mocha", "Catppuccin", "1e1e2e 313244 cdd6f4 a6adc8 cba6f7 a6e3a1 89b4fa f9e2af fab387 f5c2e7 b4befe 94e2d5 89dceb f38ba8"),
    Theme("tokyo", "Tokyo Night", "1a1b26 292e42 c0caf5 9aa5ce 7aa2f7 9ece6a 7aa2f7 e0af68 ff9e64 bb9af7 9d7cd8 73daca 7dcfff f7768e"),
    Theme("gruvbox", "Gruvbox", "282828 3c3836 ebdbb2 bdae93 fe8019 b8bb26 83a598 fabd2f fe8019 d3869b d3869b 8ec07c 83a598 fb4934"),
    Theme("nord", "Nord", "2e3440 3b4252 eceff4 c0c8d8 88c0d0 a3be8c 81a1c1 ebcb8b d08770 b48ead b48ead 8fbcbb 88c0d0 e08a93"),
    Theme("rose", "Rosé Pine", "191724 26233a e0def4 a8a4c4 ebbcba 9ccfd8 7fb3c8 f6c177 ebbcba c4a7e7 c4a7e7 9ccfd8 9ccfd8 eb6f92"),
    Theme("forest", "Everforest", "2d353b 3d484d d3c6aa a9b2a2 a7c080 a7c080 7fbbb3 dbbc7f e69875 d699b6 d699b6 83c092 7fbbb3 e67e80"),
    Theme("black", "Black", "000000 1a1a1a e8e8e8 a8a8a8 e8e8e8 9ccc9c 9cc3e8 e8d49c e8b48c d8a8d8 b8a8e8 9cd8d0 9cd8f0 f09090"),
    Theme("latte", "Light", "eff1f5 dce0e8 3c3f58 5c5f77 8839ef 2f7d1f 1e5fd8 9a5c00 b8480a b83e94 5a5ee0 126f78 0474a8 c4103a"))

object C {
    var surface = 0; var container = 0; var deep = 0; var line = 0; var outline = 0; var select = 0; var text = 0; var muted = 0; var accent = 0
    var green = 0; var blue = 0; var yellow = 0; var orange = 0; var magenta = 0; var purple = 0; var cyan = 0; var sky = 0; var red = 0
    var accents = IntArray(0); var light = false
    var tile = .9f; var bar = .92f; var radius = 6; var border = 1; var scale = 1f

    fun load(ctx: Context, s: Store) {
        val want = s.themeNow ?: s.pick("theme"); val c = (THEMES.firstOrNull { it.id == want } ?: THEMES[0]).c.toMutableList()
        if (want == "phone") listOf(android.R.color.system_neutral1_900, android.R.color.system_neutral1_800, android.R.color.system_neutral1_100, android.R.color.system_neutral2_300, android.R.color.system_accent1_200).forEachIndexed { i, r -> c[i] = ctx.getColor(r) }
        surface = c[0]; container = c[1]; text = c[2]; muted = c[3]; accent = c[4]; green = c[5]; blue = c[6]; yellow = c[7]; orange = c[8]; magenta = c[9]; purple = c[10]; cyan = c[11]; sky = c[12]; red = c[13]
        accent = when (s.pick("accent")) { "red" -> red; "orange" -> orange; "yellow" -> yellow; "green" -> green; "cyan" -> cyan; "blue" -> blue; "purple" -> purple; "magenta" -> magenta; else -> accent }
        light = Color.luminance(surface) > .5f; deep = mix(surface, if (light) Color.WHITE else Color.BLACK, .4f); line = mix(container, text, .1f); outline = mix(surface, text, .42f); select = mix(surface, accent, .22f)
        accents = intArrayOf(green, blue, yellow, orange, magenta, purple, cyan, sky)
        tile = s.num("tileAlpha") / 100f; bar = s.num("barAlpha") / 100f; radius = s.num("radius"); border = s.num("border"); scale = s.num("textScale") / 100f
        Fonts.choose(s.pick("font")); Motion.speed = when (s.pick("motion")) { "off" -> 0f; "fast" -> .5f; "slow" -> 1.8f; else -> 1f }
        Event.clock(s.pick("clock") == "12")
    }
    fun mix(a: Int, b: Int, k: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt())
    fun alpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    /** The palette colour closest in hue, so a calendar keeps its identity in this theme. */
    fun nearest(c: Int): Int {
        val h = FloatArray(3); Color.colorToHSV(c, h)
        if (h[1] < 0.15f) return muted
        fun hue(p: Int): Float { val q = FloatArray(3); Color.colorToHSV(p, q); val d = kotlin.math.abs(q[0] - h[0]); return minOf(d, 360 - d) }
        return listOf(green, blue, yellow, orange, magenta, purple, cyan, red).minBy { hue(it) }
    }
}

object Motion {
    /** How long an animation takes against the normal length. 0 is none. */
    var speed = 1f
    val quick = PathInterpolator(.15f, 0f, .1f, 1f)
    val pop = PathInterpolator(.2f, .9f, .2f, 1.05f)
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density + .5f).toInt()
fun View.dp(v: Number): Int = context.dp(v)

object Fonts {
    private var kind = "mono"; private var r: Typeface? = null; private var b: Typeface? = null
    fun choose(k: String) { if (k != kind) { kind = k; r = null; b = null } }
    private fun family() = when (kind) { "condensed" -> "sans-serif-condensed"; "serif" -> "serif"; else -> "sans-serif" }
    fun regular(c: Context) = r ?: (if (kind == "mono") c.resources.getFont(R.font.jbmono) else Typeface.create(family(), Typeface.NORMAL)).also { r = it }
    fun bold(c: Context) = b ?: (if (kind == "mono") c.resources.getFont(R.font.jbmono_bold) else Typeface.create(family(), Typeface.BOLD)).also { b = it }
}

fun Context.box(fill: Int, stroke: Int = 0, radius: Number = C.radius): GradientDrawable = GradientDrawable().apply {
    setColor(fill); cornerRadius = dp(radius).toFloat(); if (stroke != 0 && C.border > 0) setStroke(dp(C.border), stroke)
}

fun Context.press(fill: Int, stroke: Int = 0, radius: Number = C.radius): Drawable =
    RippleDrawable(ColorStateList.valueOf(C.alpha(C.text, .18f)), box(fill, stroke, radius), box(Color.WHITE, 0, radius))

fun Context.text(s: CharSequence, size: Number = 13, color: Int = C.text, bold: Boolean = false, lines: Int = 1): TextView = TextView(this).apply {
    text = s; textSize = size.toFloat() * C.scale; setTextColor(color); typeface = if (bold) Fonts.bold(context) else Fonts.regular(context)
    includeFontPadding = false; if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
    textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
}

fun Context.button(s: CharSequence, fill: Int = C.container, color: Int = C.text, run: () -> Unit): TextView = text(s, 13, color, lines = 2).apply {
    background = press(fill, if (fill == C.container) C.line else 0); gravity = Gravity.CENTER; minHeight = dp(46); setPadding(dp(12), dp(6), dp(12), dp(6)); setOnClickListener { run() }
}

fun Context.icon(res: Int, label: String, size: Number = 20, color: Int = C.text, run: () -> Unit): ImageView = ImageView(this).apply {
    setImageDrawable(context.getDrawable(res)!!.mutate().apply { setTint(color) }); contentDescription = label; scaleType = ImageView.ScaleType.CENTER_INSIDE
    val pad = (dp(44) - dp(size)) / 2; setPadding(pad, pad, pad, pad); minimumWidth = dp(44); minimumHeight = dp(44)
    background = press(Color.TRANSPARENT); setOnClickListener { run() }
}

fun Context.row(vararg v: View, gap: Number = 6): LinearLayout = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL; v.forEachIndexed { i, x -> addView(x, (x.layoutParams as? LinearLayout.LayoutParams ?: lin(0, WRAP_CONTENT, 1f)).apply { if (i > 0) leftMargin = dp(gap) }) }
}

fun Context.column(vararg v: View): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it, it.layoutParams ?: lin(MATCH_PARENT, WRAP_CONTENT)) } }

fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
fun frame(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
fun <T : View> T.sized(w: Int, h: Int, weight: Float = 0f): T = apply { layoutParams = lin(w, h, weight) }
fun <T : View> T.pad(l: Number, t: Number = l, r: Number = l, b: Number = t): T = apply { setPadding(dp(l), dp(t), dp(r), dp(b)) }
fun <T : View> T.top(v: Number): T = apply { layoutParams = ((layoutParams as? LinearLayout.LayoutParams) ?: lin(MATCH_PARENT, WRAP_CONTENT)).apply { topMargin = dp(v) } }
fun ViewGroup.views(): List<View> = (0 until childCount).map { getChildAt(it) }

/** On or off at a glance: the knob sits on the right and the track takes the accent when on. */
class SwitchView(ctx: Context, private val on: Boolean) : View(ctx) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: android.graphics.Canvas) {
        val h = dp(24).toFloat(); val w = dp(42).toFloat(); val x = (width - w) / 2; val y = (height - h) / 2; val r = minOf(dp(C.radius).toFloat() + dp(3), h / 2); val k = dp(4).toFloat()
        p.style = android.graphics.Paint.Style.FILL; p.color = if (on) C.accent else C.container; c.drawRoundRect(x, y, x + w, y + h, r, r, p)
        if (!on) { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = dp(1).toFloat(); p.color = C.outline; c.drawRoundRect(x, y, x + w, y + h, r, r, p); p.style = android.graphics.Paint.Style.FILL }
        val s = h - 2 * k; val kx = if (on) x + w - k - s else x + k; val q = maxOf(0f, r - k); p.color = if (on) C.surface else C.muted; c.drawRoundRect(kx, y + k, kx + s, y + k + s, q, q, p)
    }
}

/** Holds the open panel. While one is on its way out it lets touches through, so a second tap can't press its buttons. */
class Over(ctx: Context) : FrameLayout(ctx) { var leaving = false; override fun dispatchTouchEvent(e: android.view.MotionEvent) = !leaving && super.dispatchTouchEvent(e) }

/** Enter on a keyboard with keys reports both the press and the release, so only one of them counts. */
fun android.widget.TextView.onEnter(run: () -> Unit) = setOnEditorActionListener { _, _, e -> if (e == null || e.action == android.view.KeyEvent.ACTION_DOWN) run(); true }
