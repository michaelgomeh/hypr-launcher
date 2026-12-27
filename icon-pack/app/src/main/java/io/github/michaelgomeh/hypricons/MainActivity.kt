package io.github.michaelgomeh.hypricons

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** One drawn icon: its resource name, the app's name and the packages it is for. */
class Icon(val drawable: String, val title: String, val packages: List<String>, val installed: Boolean)

class MainActivity : Activity() {
    private val surface = Color.parseColor("#181616"); private val container = Color.parseColor("#282727")
    private val line = Color.parseColor("#625e5a"); private val ink = Color.parseColor("#c5c9c5")
    private val muted = Color.parseColor("#a6a69c"); private val accent = Color.parseColor("#e46876")
    private lateinit var regular: Typeface; private lateinit var bold: Typeface
    private var icons = listOf<Icon>(); private var missing = listOf<String>()
    private var shown = listOf<Icon>(); private var query = ""; private var mine = false
    private val adapter = Icons()
    private fun dp(v: Number) = (v.toFloat() * resources.displayMetrics.density + .5f).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        regular = resources.getFont(R.font.jbmono); bold = resources.getFont(R.font.jbmono_bold)
        load()
        val picking = intent?.action == "org.adw.launcher.icons.ACTION_PICK_ICON"
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(surface) }
        root.setOnApplyWindowInsetsListener { v, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(b.left + dp(12), b.top + dp(12), b.right + dp(12), b.bottom); WindowInsets.CONSUMED
        }
        root.addView(label("Hypr Icons", 20, ink, bold))
        root.addView(label(if (picking) "Tap the icon you want to use" else summary(), 12, muted, regular).apply { setPadding(0, dp(4), 0, dp(12)) })
        if (!picking) {
            val bar = LinearLayout(this)
            bar.addView(button("Use this pack", true) { howTo() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(8) })
            bar.addView(button("Credits", false) { credits() }, LinearLayout.LayoutParams(0, dp(48), 1f))
            root.addView(bar)
        }
        root.addView(EditText(this).apply {
            hint = "Search ${icons.size} icons"; setSingleLine(); typeface = regular; textSize = 14f
            setTextColor(ink); setHintTextColor(muted); background = box(container, 0); setPadding(dp(12), 0, dp(12), 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) { query = e.toString(); filter() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        val tabs = LinearLayout(this)
        fun fillTabs() {
            tabs.removeAllViews()
            listOf("All icons" to false, "On this phone" to true).forEachIndexed { n, (name, v) ->
                tabs.addView(button(name, false) { mine = v; filter(); fillTabs() }.apply {
                    if (mine == v) { background = box(Color.parseColor("#43242b"), accent); setTextColor(ink) }
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { if (n == 0) rightMargin = dp(8) })
            }
        }
        fillTabs(); root.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(GridView(this).apply {
            numColumns = GridView.AUTO_FIT; columnWidth = dp(80); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(12); clipToPadding = false; setPadding(0, dp(12), 0, dp(12)); adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> if (picking) pick(shown[i]) else Toast.makeText(context, shown[i].title, Toast.LENGTH_SHORT).show() }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root); filter()
    }

    private fun load() {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(main, 0).filter { it.activityInfo.packageName != packageName }
        val have = apps.map { it.activityInfo.packageName }.toSet()
        icons = assets.open("icons.tsv").bufferedReader().readLines().filter { it.isNotBlank() }.map {
            val (d, t, p) = it.split("\t"); val ps = p.split(" "); Icon(d, t, ps, ps.any(have::contains))
        }
        val covered = icons.flatMap { it.packages }.toSet()
        missing = apps.distinctBy { it.activityInfo.packageName }.filter { it.activityInfo.packageName !in covered }.map { it.loadLabel(packageManager).toString() }.sorted()
        total = have.size
    }
    private var total = 0
    private fun summary() = "${icons.size} icons. ${total - missing.size} of your $total apps have one."

    private fun filter() {
        shown = icons.filter { (!mine || it.installed) && (query.isBlank() || it.title.contains(query.trim(), true) || it.packages.any { p -> p.contains(query.trim(), true) }) }
        adapter.notifyDataSetChanged()
    }

    private fun howTo() {
        val hypr = packageManager.getLaunchIntentForPackage("io.github.michaelgomeh.hyprlauncher")
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage("io.github.michaelgomeh.hyprlauncher").takeIf { packageManager.resolveActivity(it, 0) != null }
        val rest = if (missing.isEmpty()) "" else "\n\nNo icon yet for: " + missing.joinToString(", ") + "."
        dialog("Use this pack", "Open your launcher's settings, find the icon pack setting and choose Hypr Icons. It works with Hypr Launcher 0.3 and later, Nova, Lawnchair and other launchers that take icon packs. Samsung's own home screen does not.$rest") {
            if (hypr != null) setPositiveButton("Open Hypr Launcher") { _, _ -> startActivity(hypr.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun credits() = dialog("Credits", assets.open("credits.txt").bufferedReader().readText()) {}

    private fun dialog(title: String, body: String, more: AlertDialog.Builder.() -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(body).setNegativeButton("Close", null).apply(more).show()
    }

    /** Answers a launcher that asked for one icon, as a bitmap. */
    private fun pick(i: Icon) {
        val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        getDrawable(id(i))!!.apply { setBounds(0, 0, 192, 192); draw(Canvas(b)) }
        setResult(RESULT_OK, Intent().putExtra("icon", b)); finish()
    }

    private fun id(i: Icon) = resources.getIdentifier(i.drawable, "drawable", packageName)
    private fun box(fill: Int, stroke: Int) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(6).toFloat(); if (stroke != 0) setStroke(dp(1), stroke) }
    private fun label(s: String, size: Int, color: Int, face: Typeface) = TextView(this).apply { text = s; textSize = size.toFloat(); setTextColor(color); typeface = face }
    private fun button(s: String, main: Boolean, go: () -> Unit) = label(s, 13, if (main) surface else ink, if (main) bold else regular).apply {
        gravity = Gravity.CENTER; background = box(if (main) accent else container, if (main) 0 else line); isClickable = true; isFocusable = true; setOnClickListener { go() }
    }

    private inner class Icons : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(p: Int) = shown[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, old: View?, parent: ViewGroup): View {
            val v = old as? LinearLayout ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context).apply { background = box(container, 0); setPadding(dp(9), dp(9), dp(9), dp(9)) }, LinearLayout.LayoutParams(dp(56), dp(56)))
                addView(label("", 10, muted, regular).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(2), dp(4), dp(2), 0) })
            }
            val i = shown[p]
            (v.getChildAt(0) as ImageView).setImageResource(id(i)); (v.getChildAt(1) as TextView).text = i.title; v.contentDescription = i.title
            return v
        }
    }
}
