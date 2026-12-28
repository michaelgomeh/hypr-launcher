package io.github.michaelgomeh.hyprlauncher

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RemoteViews

/** Shows a view at the size it was made for, made smaller to fit, and keeps touches from it. */
private class Fit(ctx: Context, private val child: View, private val w: Int, private val h: Int) : ViewGroup(ctx) {
    init { addView(child) }
    override fun onMeasure(ws: Int, hs: Int) { setMeasuredDimension(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs)); child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)) }
    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val k = minOf(1f, width / w.toFloat(), height / h.toFloat()); child.layout(0, 0, w, h); child.pivotX = 0f; child.pivotY = 0f; child.scaleX = k; child.scaleY = k; child.translationX = (width - w * k) / 2; child.translationY = (height - h * k) / 2
    }
    override fun onInterceptTouchEvent(e: MotionEvent) = true
}

/** One of the launcher's own tiles, listed with the widgets. [picture] draws a small copy of it. */
class OwnWidget(val name: String, val about: String, val w: Int, val h: Int, val picture: () -> View, val add: () -> Unit)

/** The launcher's own tiles and the widgets that the phone's apps offer, each with its picture. Rows are made as they scroll into view. */
class WidgetList(private val a: HomeActivity, s: Sheets, private val top: List<View>, private val own: List<OwnWidget>, start: String, private val pick: (AppWidgetProviderInfo) -> Unit) {
    private val pm = a.packageManager; private val made = HashMap<Any, View>(); private val held = HashMap<Any, View>()
    var typed = start; private set
    private val all: Map<String, List<AppWidgetProviderInfo>> = a.widgets.installedProviders.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
        .groupBy { p -> a.apps.all.firstOrNull { it.pkg == p.provider.packageName }?.label ?: runCatching { pm.getApplicationInfo(p.provider.packageName, 0).loadLabel(pm).toString() }.getOrDefault(p.provider.packageName) }
        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
    private var rows: List<Any> = emptyList()
    /** Finds a widget by its app, its own name or what its app says about it. */
    private fun fill() {
        held.clear()
        fun under(title: String, l: List<Any>) = if (l.isEmpty()) emptyList() else listOf<Any>(title) + l.chunked(2)
        val app = "Hypr Launcher"
        val found = under(app, own.filter { Commands.has(typed, app + " " + it.name + " " + it.about) }) +
            all.flatMap { (n, l) -> under(n, l.filter { p -> Commands.has(typed, n + " " + p.loadLabel(pm) + " " + about(p).orEmpty()) }) }
        rows = top + found.ifEmpty { listOf(a.text(if (all.isEmpty()) "No app on this phone offers a widget." else "No widget matches that.", 13, C.muted, lines = 2).pad(4, 12)) }
    }
    private fun about(p: AppWidgetProviderInfo) = runCatching { p.loadDescription(a)?.toString() }.getOrNull()
    private val list = ListView(a).apply {
        divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false; pad(10, 0, 10, 12); clipToPadding = false
        adapter = object : BaseAdapter() {
            override fun getCount() = rows.size; override fun getItem(i: Int) = rows[i]; override fun getItemId(i: Int) = i.toLong(); override fun areAllItemsEnabled() = false; override fun isEnabled(i: Int) = false
            // Each row is kept as it is, so scrolling back does not load its pictures again.
            override fun getItemViewType(i: Int) = IGNORE_ITEM_VIEW_TYPE
            override fun getView(i: Int, old: View?, p: ViewGroup): View = held.getOrPut(rows[i]) { when (val r = rows[i]) {
                is View -> r
                is String -> a.text(r, 12, C.muted).pad(4, 14, 4, 6)
                else -> LinearLayout(a).apply { pad(0, 0, 0, 6); (r as List<*>).let { l -> repeat(2) { n -> addView(l.getOrNull(n)?.let { w -> made.getOrPut(w) { if (w is OwnWidget) card(w) else card(w as AppWidgetProviderInfo) }.also { (it.parent as? ViewGroup)?.removeView(it) } } ?: View(a), lin(0, WRAP_CONTENT, 1f).apply { if (n > 0) leftMargin = a.dp(6) }) } } }
            } }
        }
    }
    val view: View = run { fill(); s.under(s.finder("Search widgets", start) { typed = it; fill(); (list.adapter as BaseAdapter).notifyDataSetChanged(); list.setSelection(0) }, list) }
    private fun card(p: AppWidgetProviderInfo): View { val (w, h) = a.spans(p); return card(p.loadLabel(pm), about(p), w, h, picture(p)) { pick(p) } }
    private fun card(o: OwnWidget) = card(o.name, o.about, o.w, o.h, Fit(a, o.picture(), a.dp(300), a.dp(360)), o.add)
    private fun card(name: String, about: String?, w: Int, h: Int, picture: View, tap: () -> Unit): View {
        val box = FrameLayout(a).apply { pad(6); addView(picture, frame(MATCH_PARENT, MATCH_PARENT)) }
        return a.column(box.sized(MATCH_PARENT, a.dp(128)), a.text(name, 13, lines = 2).apply { gravity = Gravity.CENTER }.pad(8, 4, 8, 0), a.text("$w × $h", 11.5f, C.muted).apply { gravity = Gravity.CENTER }.pad(8, 3, 8, 10)).apply {
            background = a.press(C.container, C.line); contentDescription = listOfNotNull(name, about).joinToString(". "); setOnClickListener { tap() }
        }
    }
    /** Best first: a preview the app drew just now, a real layout with sample content, a still picture, and last the app's icon. */
    private fun picture(p: AppWidgetProviderInfo): View {
        val live = if (Build.VERSION.SDK_INT >= 35 && p.generatedPreviewCategories and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0) runCatching { a.widgets.getWidgetPreview(p.provider, null, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) }.getOrNull() else null
        val drawn = live ?: if (p.previewLayout != 0) RemoteViews(p.provider.packageName, p.previewLayout) else null
        return drawn?.let { r -> runCatching {
            val v = object : AppWidgetHostView(a.applicationContext) { override fun getErrorView(): View = still(p) }
            v.setAppWidget(0, p); v.setPadding(0, 0, 0, 0); v.updateAppWidget(r); Fit(a, v, p.minWidth.coerceIn(a.dp(60), a.dp(400)), p.minHeight.coerceIn(a.dp(50), a.dp(500)))
        }.getOrNull() } ?: still(p)
    }
    private fun still(p: AppWidgetProviderInfo) = ImageView(a).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE; val w = a.dp(180); val h = a.dp(116); val dpi = a.resources.displayMetrics.densityDpi
        // Some pictures are far larger than the card, so only a small copy is kept.
        Work.run({ runCatching {
            val real = p.loadPreviewImage(a, dpi); val d = real ?: p.loadIcon(a, dpi) ?: pm.getApplicationIcon(p.provider.packageName); val dw = d.intrinsicWidth.coerceAtLeast(1); val dh = d.intrinsicHeight.coerceAtLeast(1)
            val k = if (real == null) a.dp(56) / dw.toFloat() else minOf(1f, w / dw.toFloat(), h / dh.toFloat())
            Bitmap.createBitmap((dw * k).toInt().coerceAtLeast(1), (dh * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, b.width, b.height); d.draw(Canvas(b)) }
        }.getOrNull() }) { it?.let(::setImageBitmap) }
    }
}
