package io.github.michaelgomeh.hyprlauncher
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private fun app(id: String, x: Int, y: Int) = Item(id, Kind.APP, x, y, apps = listOf("$id/.M"))
    private val names = listOf("Waze" to listOf("Waze"), "YT" to listOf("YouTube", "יוטיוב"), "Play" to listOf("Play Store"), "WA" to listOf("WhatsApp"), "Cam" to listOf("Camera", "מצלמה"), "X" to listOf("X")).map { Commands.Name(it.first, it.second) }
    private fun say(s: String) = Commands.match(s, names) { if (it == "camera") "Cam" else null }

    @Test fun keepsPlacesAndDisplacesOnlyWhatOverlaps() {
        val l = listOf(app("a", 0, 0), app("b", 1, 0), Item("w", Kind.WIDGET, 0, 1, 2, 2)); assertEquals(l.toSet(), Grid.place(l, 4, 4).items.toSet())
        val m = Grid.place(l.map { if (it.id == "a") it.copy(x = 1) else it }, 4, 4, "a").items.associateBy { it.id }
        assertEquals(1, m["a"]!!.x); assertEquals(0 to 0, m["b"]!!.let { it.x to it.y }); assertEquals(0 to 1, m["w"]!!.let { it.x to it.y })
    }
    @Test fun shrinksToASmallGridAndCountsWhatIsHidden() {
        val r = Grid.place(listOf(Item("m", Kind.MONTH, 0, 0, 6, 11), app("a", 0, 0)), 3, 4); assertEquals(3 to 4, r.items[0].let { it.w to it.h }); assertEquals(1, r.hidden)
        assertFalse(Grid.fits(app("b", 0, 0), listOf(Item("m", Kind.MONTH, 0, 0, 3, 4)), 3, 4))
    }
    @Test fun namesEveryGesture() {
        fun t(x0: Int, y0: Int, x: Int, y: Int) = Track(x0.toFloat(), y0.toFloat(), x.toFloat(), y.toFloat())
        assertEquals("1u", Gestures.name(listOf(t(0, 200, 5, 50)))); assertEquals("1l", Gestures.name(listOf(t(200, 0, 50, 10)))); assertNull(Gestures.name(listOf(t(0, 0, 10, 10))))
        assertEquals("2r", Gestures.name(listOf(t(0, 0, 150, 0), t(80, 0, 230, 0)))); assertEquals("2d", Gestures.name(listOf(t(0, 0, 0, 150), t(80, 0, 80, 150))))
        assertEquals("pi", Gestures.name(listOf(t(0, 0, 80, 0), t(300, 0, 200, 0)))); assertEquals("po", Gestures.name(listOf(t(100, 0, 0, 0), t(200, 0, 300, 0))))
    }
    @Test fun understandsRequests() {
        for ((s, a) in listOf("Open Waze" to "app:Waze", "open you tube" to "app:YT", "פתח את יוטיוב" to "app:YT", "תפתח לי מצלמה" to "app:Cam", "watsapp" to "app:WA", "take a selfie" to "app:Cam", "go to workspace three" to "w3", "מסך 2" to "w2",
            "play some music" to "music", "show my notifications" to "notif", "open x" to "app:X", "play store" to "app:Play")) assertEquals(s, a, say(s))
        assertNull(say("what is the capital of France")); assertNull(say(""))
    }
    @Test fun doesSums() {
        for ((s, a) in listOf("2+2" to "4", "2 + 3 * 4" to "14", "(2+3)*4" to "20", "10/4" to "2.5", "0.1+0.2" to "0.3", "7×8" to "56", "200+10%" to "220", "200-10%" to "180", "50*20%" to "10", "2^10" to "1024", "-3+5" to "2", "1,200*3" to "3600", "3-5=" to "-2", "2(3+4)" to "14", "1/3" to "0.333333333333", "-2^2" to "-4", "100000*100000" to "10000000000"))
            assertEquals(s, a, Sums.solve(s))
        for (s in listOf("", "12", "waze", "2+", "1/0", "(2", "a+b", "2+2)", "-5", "1..2+1", "+", "+972501234567")) assertNull(s, Sums.solve(s))
    }
    @Test fun sortsApps() {
        for ((p, l, c, k) in listOf(listOf("com.whatsapp", "WhatsApp", 4, "chat"), listOf("com.waze", "Waze", 6, "travel"), listOf("com.instagram.android", "Instagram", 4, "social"), listOf("com.x.bankheist", "Bank Heist", 0, "game"), listOf("com.a.b", "Something", 2, "media"), listOf("com.a.b", "Something", -1, "other"), listOf("com.google.android.gm", "Gmail", 7, "work"), listOf("com.sec.android.app.camera", "Camera", -1, "photo")))
            assertEquals(l as String, k, Sorts.kind(p as String, l, c as Int))
        assertTrue(Sorts.KINDS.keys.contains("other")); assertEquals('W', Sorts.letter("waze")); assertEquals('#', Sorts.letter("1Password")); assertEquals('ב', Sorts.letter("ביט"))
    }
    @Test fun workspacesAreFoundByName() {
        val called = listOf("Work", "", "בית", "Waze"); fun go(s: String) = Commands.match(s, names, 4, called) { null }
        assertEquals("w1", go("go to work")); assertEquals("w3", go("בית")); assertEquals("w1", go("workspace work")); assertEquals("app:Waze", go("open waze")); assertEquals("w2", go("workspace two")); assertNull(Commands.match("work", names, 0, called) { null })
    }
}
