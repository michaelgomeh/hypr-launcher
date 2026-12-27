package io.github.michaelgomeh.hypricons

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PackTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    /** Reads the pack the way a launcher does and draws every icon it names. */
    @Test fun everyMappedIconDraws() {
        val x = app.resources.getXml(app.resources.getIdentifier("appfilter", "xml", app.packageName))
        val seen = mutableSetOf<String>(); val packages = mutableSetOf<String>(); val bad = mutableListOf<String>()
        while (x.next() != XmlPullParser.END_DOCUMENT) {
            if (x.eventType != XmlPullParser.START_TAG || x.name != "item") continue
            val c = x.getAttributeValue(null, "component"); assertTrue(c, Regex("ComponentInfo\\{[^/{}]+/[^/{}]+\\}").matches(c))
            packages += c.substringAfter("{").substringBefore("/")
            val name = x.getAttributeValue(null, "drawable"); if (!seen.add(name)) continue
            val id = app.resources.getIdentifier(name, "drawable", app.packageName); if (id == 0) { bad += "$name missing"; continue }
            val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888); app.getDrawable(id)!!.apply { setBounds(0, 0, 96, 96); draw(Canvas(b)) }
            val px = IntArray(96 * 96); b.getPixels(px, 0, 96, 0, 0, 96, 96)
            val part = px.count { it ushr 24 > 128 } / 9216f
            if (part < .03f || part > .6f) bad += "$name covers $part"
        }
        println("icons ${seen.size}, packages ${packages.size}")
        assertEquals(emptyList<String>(), bad)
        val top = app.assets.open("apps.csv").bufferedReader().readLines().drop(1).map { it.split(",")[1] }
        assertEquals(top.size, top.toSet().size); assertTrue("${top.size}", top.size >= 2000); assertEquals(emptyList<String>(), top.filter { it !in packages })
    }

    @Test fun launchersFindThePack() {
        for (a in listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.gau.go.launcherex.theme"))
            assertEquals(a, 1, app.packageManager.queryIntentActivities(Intent(a), 0).size)
    }

    private fun all(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } } ?: emptyList())

    @Test fun screenShowsAndSearches() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); val root = c.get().window.decorView
        val grid = all(root).filterIsInstance<GridView>().single(); val n = grid.adapter.count; assertTrue("$n", n >= 1800)
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888); root.draw(Canvas(b))
        File("build/screen.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        all(root).filterIsInstance<EditText>().single().setText("whatsapp"); assertTrue(grid.adapter.count in 1..5)
    }

    @Test fun pickingReturnsABitmap() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent("org.adw.launcher.icons.ACTION_PICK_ICON")).setup()
        val grid = all(c.get().window.decorView).filterIsInstance<GridView>().single()
        grid.performItemClick(null, 0, 0); assertTrue(c.get().isFinishing)
        assertNotNull(org.robolectric.Shadows.shadowOf(c.get()).resultIntent.getParcelableExtra("icon", Bitmap::class.java))
    }
}
