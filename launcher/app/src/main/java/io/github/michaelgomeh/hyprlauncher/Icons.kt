package io.github.michaelgomeh.hyprlauncher

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** An app's icon as the person wants to see it. [mono] ones take a colour. */
class Glyph(private val drawable: Drawable?, val color: Int, private val mono: Boolean = false, private val zoom: Float = 1f) {
    /** Cutting and colouring an icon is slow, so it is done once for each size and the picture is kept. */
    @Synchronized private fun picture(px: Int): android.graphics.Bitmap? = made.get(this to px) ?: runCatching {
        val d = drawable!!; if (mono) d.setTint(color)
        android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, px, px); d.draw(Canvas(b)); made.put(this to px, b) }
    }.getOrNull()
    private fun px(size: Float) = (size * zoom).toInt()
    fun prepare(size: Float) { if (drawable != null && px(size) > 0) picture(px(size)) }
    fun draw(c: Canvas, cx: Float, cy: Float, size: Float) {
        if (drawable == null) return; val n = px(size); if (n < 1) return
        picture(n)?.let { c.drawBitmap(it, Math.round(cx - n / 2f).toFloat(), Math.round(cy - n / 2f).toFloat(), null) }
    }
    companion object {
        /** At most 12 MB of finished icons. */
        private val made = object : android.util.LruCache<Pair<Glyph, Int>, android.graphics.Bitmap>(12 shl 20) { override fun sizeOf(k: Pair<Glyph, Int>, v: android.graphics.Bitmap) = v.allocationByteCount }
        fun forget() = made.evictAll()
    }
}

/** Cuts an icon to a shape. An adaptive icon has two layers that reach past its edge, so nothing is lost. */
private class Shaped(private val d: Drawable, private val shape: String) : Drawable() {
    private val clip = Path()
    override fun draw(c: Canvas) {
        val b = RectF(bounds); val w = b.width(); clip.reset()
        when (shape) { "circle" -> clip.addOval(b, Path.Direction.CW); "squircle" -> clip.addRoundRect(b, w * .36f, w * .36f, Path.Direction.CW); "rounded" -> clip.addRoundRect(b, w * .2f, w * .2f, Path.Direction.CW); else -> clip.addRoundRect(b, w * .04f, w * .04f, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        if (d is AdaptiveIconDrawable) { val e = (w / 4).toInt(); listOf(d.background, d.foreground).forEach { l -> l?.setBounds(bounds.left - e, bounds.top - e, bounds.right + e, bounds.bottom + e); l?.draw(c) } } else { d.bounds = bounds; d.draw(c) }
        c.restore()
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) { if (d is AdaptiveIconDrawable) { d.background?.colorFilter = f; d.foreground?.colorFilter = f } else d.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

object Icons {
    fun make(own: Drawable?, key: String, style: String, shape: String, themed: Boolean): Glyph {
        if (own == null) return Glyph(null, C.muted)
        val color = if (style == "accent") C.accent else C.accents[Math.floorMod(key.substringBefore('/').hashCode(), C.accents.size)]
        // An icon from a pack is already a finished picture.
        val d = own.mutate(); val shaped = if (shape == "system" || themed) d else Shaped(d, shape)
        if (style == "themed" || style == "accent") {
            val mono = if (Build.VERSION.SDK_INT >= 33) (d as? AdaptiveIconDrawable)?.monochrome else null
            if (mono != null) return Glyph(mono.mutate(), color, true, 1.7f)
            val r = android.graphics.Color.red(color) / 255f; val g = android.graphics.Color.green(color) / 255f; val b = android.graphics.Color.blue(color) / 255f
            // Without a one-colour version, the icon's own greys carry the colour.
            shaped.colorFilter = ColorMatrixColorFilter(floatArrayOf(.3f * r, .59f * r, .11f * r, 0f, 40f * r, .3f * g, .59f * g, .11f * g, 0f, 40f * g, .3f * b, .59f * b, .11f * b, 0f, 40f * b, 0f, 0f, 0f, 1f, 0f))
        } else if (style == "muted") shaped.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(.45f) })
        return Glyph(shaped, color)
    }
}

/** An installed icon pack in the format that most launchers share. */
class IconPack private constructor(val pkg: String, private val res: Resources, private val byApp: Map<String, String>) {
    /** Every picture to choose from: the ones given to apps, and the ones in the pack's own catalogue, which some packs have instead. */
    val names: List<String> by lazy { (byApp.values + catalogue()).distinct().filter { has(it) }.sorted() }
    @Suppress("DiscouragedApi") private fun has(n: String) = res.getIdentifier(n, "drawable", pkg) != 0
    private fun catalogue() = lines(res, pkg, "drawable") { x, out: MutableList<String> -> x.getAttributeValue(null, "drawable")?.let(out::add) }
    fun forApp(key: String): Drawable? = android.content.ComponentName.unflattenFromString(key)?.let { (byApp[it.flattenToString()] ?: byPackage[it.packageName]) }?.let(::named)
    /** Packs often name an activity that the app has since renamed. */
    private val byPackage by lazy { byApp.entries.sortedBy { it.key }.associate { it.key.substringBefore('/') to it.value } }
    @Suppress("DiscouragedApi") fun named(n: String): Drawable? = runCatching { res.getIdentifier(n, "drawable", pkg).takeIf { it != 0 }?.let { res.getDrawable(it, null) } }.getOrNull()

    companion object {
        private val MARKS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme")
        fun installed(c: Context): List<Pair<String, String>> = MARKS.flatMap { c.packageManager.queryIntentActivities(Intent(it), 0) }.map { it.activityInfo.packageName }.distinct()
            .map { p -> p to runCatching { c.packageManager.getApplicationInfo(p, 0).loadLabel(c.packageManager).toString() }.getOrDefault(p) }.sortedBy { it.second.lowercase() }

        @Suppress("DiscouragedApi") fun load(c: Context, pkg: String): IconPack? = runCatching {
            val res = c.packageManager.getResourcesForApplication(pkg); val stamp = c.packageManager.getPackageInfo(pkg, 0).lastUpdateTime.toString(); val kept = Kept(c, "pack-$pkg")
            IconPack(pkg, res, kept.read(stamp) ?: read(res, pkg).also { kept.write(stamp, it) })
        }.getOrNull()

        /** A pack keeps each list compiled or as a plain file. A missing one is empty. */
        @Suppress("DiscouragedApi") private fun open(res: Resources, pkg: String, name: String): XmlPullParser? = runCatching {
            val id = res.getIdentifier(name, "xml", pkg)
            if (id != 0) res.getXml(id) else XmlPullParserFactory.newInstance().newPullParser().apply { setInput(res.assets.open("$name.xml"), null) }
        }.getOrNull()
        private fun lines(res: Resources, pkg: String, name: String, each: (XmlPullParser, MutableList<String>) -> Unit): List<String> {
            val out = ArrayList<String>(); val x = open(res, pkg, name) ?: return out
            // Hand written lists often have a mistake somewhere. What comes before it still counts.
            runCatching { while (x.next() != XmlPullParser.END_DOCUMENT) if (x.eventType == XmlPullParser.START_TAG && x.name == "item") each(x, out) }
            return out
        }
        private fun read(res: Resources, pkg: String): Map<String, String> = open(res, pkg, "appfilter")?.let(::parse).orEmpty()
        /** Lines read: `<item component="ComponentInfo{package/class}" drawable="name"/>`. */
        fun parse(x: XmlPullParser): Map<String, String> {
            val m = HashMap<String, String>()
            runCatching { while (x.next() != XmlPullParser.END_DOCUMENT) if (x.eventType == XmlPullParser.START_TAG && x.name == "item") {
                val comp = x.getAttributeValue(null, "component")?.substringAfter('{', "")?.substringBefore('}').orEmpty(); val d = x.getAttributeValue(null, "drawable")
                val full = if ('/' in comp) comp.substringAfter('/').let { cl -> comp.substringBefore('/') + "/" + if (cl.startsWith(".")) comp.substringBefore('/') + cl else cl } else ""
                if (full.isNotEmpty() && !d.isNullOrEmpty()) m.putIfAbsent(full, d)
            } }
            return m
        }
    }
}

/** Names that take long to collect, kept in the cache for the next start. They count only while [stamp] is the same. */
class Kept(c: Context, name: String) {
    private val file = java.io.File(c.cacheDir, name)
    fun read(stamp: String): Map<String, String>? = runCatching {
        file.bufferedReader().use { r ->
            if (r.readLine() != stamp) return null
            val m = HashMap<String, String>(4096); while (true) { val k = r.readLine() ?: break; m[k] = r.readLine() ?: return null }; m
        }
    }.getOrNull()
    fun write(stamp: String, m: Map<String, String>) = Work.idle({ runCatching {
        if (m.any { (k, v) -> '\n' in k || '\n' in v || '\r' in v }) { file.delete(); return@runCatching }
        val t = java.io.File(file.path + ".new"); t.bufferedWriter().use { w -> w.write(stamp); w.newLine(); m.forEach { (k, v) -> w.write(k); w.newLine(); w.write(v); w.newLine() } }; t.renameTo(file)
    } }) {}
}
