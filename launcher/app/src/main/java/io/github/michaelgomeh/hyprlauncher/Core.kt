package io.github.michaelgomeh.hyprlauncher

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Everything here is plain Kotlin, so it is tested without a phone. */

/** PEEK is a widget that sits inside one icon and opens over the whole screen. */
enum class Kind { APP, GROUP, WIDGET, AGENDA, MONTH, PEEK }

data class Item(
    val id: String, val kind: Kind, val x: Int, val y: Int, val w: Int = 1, val h: Int = 1,
    /** One component for an app, several for a group. */
    val apps: List<String> = emptyList(), val name: String = "", val widgetId: Int = 0,
)

object Grid {
    class Placed(val items: List<Item>, val hidden: Int)

    /** Keeps each item where it was put. Only what overlaps or no longer fits moves; [first] wins its cells. */
    fun place(items: List<Item>, cols: Int, rows: Int, first: String? = null): Placed {
        val used = Array(rows) { BooleanArray(cols) }
        val out = ArrayList<Item>()
        fun free(x: Int, y: Int, w: Int, h: Int): Boolean {
            if (x < 0 || y < 0 || x + w > cols || y + h > rows) return false
            for (j in y until y + h) for (i in x until x + w) if (used[j][i]) return false
            return true
        }
        fun take(it: Item, x: Int, y: Int, w: Int, h: Int) {
            for (j in y until y + h) for (i in x until x + w) used[j][i] = true
            out += it.copy(x = x, y = y, w = w, h = h)
        }
        val waiting = ArrayList<Item>()
        for (it in items.sortedBy { if (it.id == first) 0 else if (it.kind == Kind.APP) 2 else 1 }) {
            val w = min(it.w, cols); val h = min(it.h, rows)
            if (free(it.x, it.y, w, h)) take(it, it.x, it.y, w, h) else waiting += it.copy(w = w, h = h)
        }
        var hidden = 0
        next@ for (it in waiting) {
            for (y in 0 until rows) for (x in 0 until cols) if (free(x, y, it.w, it.h)) { take(it, x, y, it.w, it.h); continue@next }
            hidden++
        }
        return Placed(out, hidden)
    }

    fun fits(item: Item, into: List<Item>, cols: Int, rows: Int) =
        place(into + item, cols, rows).hidden <= place(into, cols, rows).hidden
}

/** One finger's path, in dp. */
class Track(val x0: Float, val y0: Float, var x: Float = x0, var y: Float = y0)

object Gestures {
    /** Names a finished gesture: 1u 1d 1l 1r 2u 2d 2l 2r pi po, or null when it was too short. */
    fun name(tracks: List<Track>, least: Int = 36): String? {
        if (tracks.isEmpty()) return null
        val dx = tracks.map { it.x - it.x0 }.average().toFloat()
        val dy = tracks.map { it.y - it.y0 }.average().toFloat()
        if (tracks.size == 2) {
            val (a, b) = tracks
            val spread = hypot(a.x - b.x, a.y - b.y) - hypot(a.x0 - b.x0, a.y0 - b.y0)
            if (abs(spread) > 50 && abs(spread) > hypot(dx, dy)) return if (spread < 0) "pi" else "po"
        }
        if (max(abs(dx), abs(dy)) < least) return null
        val n = if (tracks.size > 1) "2" else "1"
        return n + if (abs(dx) > abs(dy)) (if (dx < 0) "l" else "r") else (if (dy < 0) "u" else "d")
    }
}

/** Turns what was said into an action: "app:<component>" or one of the launcher's own. */
object Commands {
    class Name(val key: String, val names: List<String>)

    private val numbers = mapOf(
        "one" to 1, "two" to 2, "to" to 2, "three" to 3, "four" to 4, "for" to 4, "five" to 5,
        "אחד" to 1, "אחת" to 1, "שתיים" to 2, "שניים" to 2, "שלוש" to 3, "ארבע" to 4, "חמש" to 5,
    )
    private val verbs = Regex("^(please |can you |hey )*(open|launch|start|run|show|go to|take me to|switch to|תפתח(י)?( לי)?( את)?|פתח(י)?( לי)?( את)?|לפתוח( את)?|תעבור ל|עבור ל|תראה( לי)?( את)?)( up| me| my| the)* ")
    private val own = listOf(
        Regex("notification|התראות") to "notif", Regex("torch|flashlight|פנס") to "flash", Regex("^(change |set )?(the )?volume|עוצמה|ווליום") to "volume", Regex("quick settings") to "quick",
        Regex("gesture|מחוות") to "gest", Regex("^(the )?grid|רשת") to "grid", Regex("all apps|app list|כל האפליקציות") to "drawer",
        Regex("last app|previous app|אפליקציה קודמת") to "last", Regex("^(pause|play|resume)( the| some)?( music)?$|נגן|תעצור|השהה") to "music",
    )
    /** Everyday requests that name a job, not an app. The value is the kind of app that does it. */
    private val jobs = listOf(
        Regex("selfie|photo|picture|camera|תמונה|סלפי|צלם|מצלמה") to "camera", Regex("^call|dial|phone|תתקשר|התקשר|חייג|טלפון") to "phone", Regex("contacts|אנשי קשר") to "contacts",
        Regex("navigate|directions|drive to|נווט|ניווט|מפות") to "maps", Regex("timer|alarm|clock|טיימר|שעון") to "clock", Regex("messages|sms|הודעות") to "messages",
        Regex("song|listen|music|שיר|מוזיקה") to "music", Regex("e ?mail|מייל") to "email", Regex("calculat|חשב") to "calculator", Regex("calendar|יומן|לוח שנה") to "calendar",
        Regex("gallery|גלריה") to "gallery", Regex("settings|הגדרות") to "settings", Regex("browser|website|דפדפן") to "browser",
    )
    /** How people say or write the names of common apps in Hebrew, by the app's English label. */
    val SPOKEN = mapOf(
        "youtube" to "יוטיוב", "whatsapp" to "ווטסאפ|ואטסאפ|וואטסאפ", "telegram" to "טלגרם", "waze" to "ווייז|וייז", "gmail" to "ג'ימייל|ג׳ימייל", "chrome" to "כרום", "spotify" to "ספוטיפיי|ספוטיפי", "maps" to "מפות|גוגל מפות",
        "instagram" to "אינסטגרם", "facebook" to "פייסבוק", "tiktok" to "טיקטוק", "netflix" to "נטפליקס", "discord" to "דיסקורד", "slack" to "סלאק", "linkedin" to "לינקדאין", "github" to "גיטהאב", "play store" to "חנות|פליי",
        "translate" to "תרגום|גוגל תרגום", "gemini" to "ג'מיני|ג׳מיני", "claude" to "קלוד", "moovit" to "מוביט", "wolt" to "וולט", "bit" to "ביט", "zoom" to "זום", "uber" to "אובר",
    ).mapValues { it.value.split("|") }

    /** True when every word that was typed is somewhere in [text]. */
    fun has(typed: String, text: String) = clean(text).let { t -> clean(typed).split(" ").all { it in t } }
    fun clean(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex(" +"), " ").trim()

    fun match(said: String, apps: List<Name>, workspaces: Int = 5, called: List<String> = emptyList(), byRole: (String) -> String?): String? {
        val q = clean(said)
        if (q.isEmpty()) return null
        Regex("(?:workspace|desktop|מסך|שולחן|סביבה) ?(?:number |מספר )?(\\w+|[א-ת]+)", RegexOption.IGNORE_CASE).find(q)?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: numbers[m.groupValues[1]]
            if (n != null && n in 1..workspaces) return "w$n"
        }
        val ask = "$q ".replace(verbs, "").trim().ifEmpty { q }
        val all = apps.flatMap { a -> a.names.map { clean(it) to a.key } }.filter { it.first.isNotEmpty() }
        all.firstOrNull { it.first == ask }?.let { return "app:" + it.second }
        called.take(workspaces).indexOfFirst { n -> clean(n).let { it.isNotEmpty() && (it == ask || Regex("^(workspace|desktop|מסך|שולחן|סביבה) ${Regex.escape(it)}$|^${Regex.escape(it)} (workspace|desktop)$").containsMatchIn(ask)) } }.takeIf { it >= 0 }?.let { return "w${it + 1}" }
        own.firstOrNull { it.first.containsMatchIn(ask) }?.let { return it.second }
        val opened = ask != q
        all.filter { (n, _) -> " $ask ".contains(" $n ") && (n.length > 2 || opened) }.maxByOrNull { it.first.length }?.let { return "app:" + it.second }
        jobs.firstOrNull { it.first.containsMatchIn(ask) }?.second?.let(byRole)?.let { return "app:$it" }
        // Speech often comes back slightly off, or split: "you tube", "watsapp".
        val tight = ask.replace(" ", "")
        if (tight.length < 3) return null
        val near = all.map { (n, k) -> val t = n.replace(" ", ""); Triple(1f - distance(tight, t).toFloat() / max(tight.length, t.length), t.length, k) }.maxByOrNull { it.first }
        return near?.takeIf { it.first >= 0.72f }?.let { "app:" + it.third }
            ?: if (ask.length >= 3) all.filter { it.first.startsWith(ask) }.minByOrNull { it.first.length }?.let { "app:" + it.second } else null
    }

    fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1); row[0] = i
            for (j in 1..b.length) row[j] = min(min(row[j - 1], prev[j]) + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = row
        }
        return prev[b.length]
    }
}

/** Works out what is typed in search: + - * / % ^ and brackets. */
object Sums {
    fun solve(typed: String): String? {
        val s = typed.replace(" ", "").replace(",", "").replace('×', '*').replace('x', '*').replace('X', '*').replace('÷', '/').replace('−', '-').removeSuffix("=")
        // A lone number, or a word, is not a sum, and neither is a phone number.
        if (Regex("0\\d+(-\\d+)+").matches(s)) return null
        if (s.length > 60 || s.none { it.isDigit() } || !s.drop(1).any { it in "+-*/^%" } || s.any { !it.isDigit() && it !in "+-*/^%()." }) return null
        val v = runCatching { Read(s).all() }.getOrNull() ?: return null
        if (v.isNaN() || v.isInfinite() || abs(v) >= 1e15) return null
        return java.math.BigDecimal(v).round(java.math.MathContext(12)).stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }
    }
    private class Read(val s: String) {
        var i = 0
        fun all(): Double = sum().also { require(i == s.length) }
        private fun eat(c: Char) = (i < s.length && s[i] == c).also { if (it) i++ }
        private fun sum(): Double { var v = times(); while (true) v = if (eat('+')) added(v, 1) else if (eat('-')) added(v, -1) else return v }
        /** "200 + 10%" means 10% of the 200, as on a pocket calculator. */
        private fun added(v: Double, sign: Int): Double { val from = i; val b = times(); return v + sign * if (Regex("[0-9.]+%").matches(s.substring(from, i))) v * b else b }
        private fun times(): Double { var v = power(); while (true) v = if (eat('*')) v * power() else if (eat('/')) v / power() else if (i < s.length && s[i] == '(') v * power() else return v }
        private fun power(): Double { if (eat('-')) return -power(); if (eat('+')) return power(); var v = one(); while (eat('%')) v /= 100; return if (eat('^')) Math.pow(v, power()) else v }
        private fun one(): Double {
            if (eat('(')) return sum().also { require(eat(')')) }
            val from = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++; return s.substring(from, i).toDouble()
        }
    }
}

/** Sorts apps into kinds. Many apps never say what they are, so well-known names come first and the app's own word second. */
object Sorts {
    val KINDS = linkedMapOf("chat" to "Chat", "social" to "Social", "media" to "Music and video", "photo" to "Photos", "game" to "Games", "work" to "Work", "money" to "Money", "travel" to "Travel", "shop" to "Shopping", "read" to "Reading", "health" to "Health", "tools" to "Tools", "other" to "Other")
    private val words = linkedMapOf(
        "chat" to "whatsapp telegram messenger orca discord signal securesms viber slack messaging messages mms dialer phone contacts skype teams meet zoom duo wechat line",
        "social" to "instagram facebook katana tiktok musically twitter reddit linkedin pinterest snapchat threads barcelona tumblr bluesky mastodon",
        "media" to "youtube spotify netflix music video podcast podcasts disney radio vlc deezer soundcloud shazam twitch plex tidal hbo max tv recorder",
        "photo" to "camera gallery photos photo snapseed lightroom vsco picsart photoeditor canva",
        "money" to "bank banking pay wallet walletnfcrel paypal bit finance crypto leumi hapoalim discount mizrahi revolut coinbase binance investing trading trading212 stocks walletfragment cal max isracard paybox",
        "travel" to "maps waze moovit uber lyft gett yango booking airbnb transit flights flight hotels tripadvisor earth rail taxi",
        "shop" to "amazon ebay aliexpress shop shopping wolt temu shein doordash ubereats ikea zara asos next vending",
        "read" to "news newsstand magazines book books kindle ynet audible medium feedly pocket haaretz bbc cnn goodreads wikipedia",
        "health" to "health shealth fitness fitbit strava medical clalit maccabi headspace calm workout wear",
        "work" to "gmail gm email outlook docs sheets slides drive calendar notes note office word excel powerpoint onedrive github notion trello keep claude chatgpt openai gemini bard todoist asana jira adobe reader linear figma dropbox evernote editors",
        "tools" to "settings calculator clock clockpackage files myfiles chrome browser sbrowser firefox edge brave translate weather vending store safetycenter flashlight compass scanner vpn authenticator bitwarden keyboard quicksearchbox lens lool find forest soundpicker",
    ).mapValues { it.value.split(" ").toSet() }
    private val skip = setOf("com", "org", "net", "android", "google", "app", "apps", "samsung", "sec", "co", "il", "io", "mobile", "client", "main")

    /** [category] is Android's own number for it, or -1. */
    fun kind(pkg: String, label: String, category: Int): String {
        if (category == 0) return "game"
        val said = Commands.clean(label).split(" ").toSet(); val made = pkg.lowercase().split('.', '_').filter { it !in skip }.toSet()
        words.entries.firstOrNull { (_, w) -> said.any { it in w } }?.let { return it.key }
        words.entries.firstOrNull { (_, w) -> made.any { it in w } }?.let { return it.key }
        return when (category) { 1, 2 -> "media"; 3 -> "photo"; 4 -> "social"; 5 -> "read"; 6 -> "travel"; 7 -> "work"; 8 -> "tools"; else -> "other" }
    }
    /** The letter an app is filed under. */
    fun letter(label: String): Char = label.trim().firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'
}
