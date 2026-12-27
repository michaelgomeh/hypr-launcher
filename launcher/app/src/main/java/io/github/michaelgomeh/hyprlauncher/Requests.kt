package io.github.michaelgomeh.hyprlauncher

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Something the assistant can do beyond opening an app. */
sealed interface Ask {
    data class Timer(val seconds: Int) : Ask
    data class Alarm(val at: LocalTime) : Ask
    /** [who] is what was said: a name or a number. */
    data class Call(val who: String) : Ask
    /** [rest] starts with a name. What follows it is the message. */
    data class Message(val rest: String) : Ask
    data class Event(val title: String, val day: LocalDate, val at: LocalTime?) : Ask
    data class Route(val place: String) : Ask
    data class Web(val words: String) : Ask
    data class Play(val words: String) : Ask
    /** What the calendar holds on a day. */
    data class Day(val day: LocalDate) : Ask
    data class Answer(val sum: String, val value: String) : Ask
}

/** Understands requests in English and Hebrew. Plain Kotlin, so it is tested without a phone. */
object Requests {
    private const val W = "(?<![\\p{L}\\p{N}])"; private const val E = "(?![\\p{L}\\p{N}])"
    private val WORDS = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "forty five" to 45, "fifty" to 50, "sixty" to 60, "ninety" to 90,
        "אחת" to 1, "שתי" to 2, "שתיים" to 2, "שני" to 2, "שלוש" to 3, "שלושה" to 3, "ארבע" to 4, "ארבעה" to 4, "חמש" to 5, "חמישה" to 5, "שש" to 6, "שישה" to 6, "שבע" to 7, "שמונה" to 8, "תשע" to 9, "עשר" to 10, "עשרה" to 10, "עשרים" to 20, "שלושים" to 30, "ארבעים" to 40, "חמישים" to 50)
    private val NUMBER = "(\\d+|" + WORDS.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private fun num(s: String) = s.toIntOrNull() ?: WORDS[s]
    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // ---- how long ----
    private val LENGTH = rx("(?:$W|(?<=${W}ל)|(?<=${W}ל-))(?:$NUMBER|(half an?|half|חצי)|(quarter of an|רבע)|an?)? ?(hours?|hrs?|minutes?|mins?|seconds?|secs?|שעות|שעה|דקות|דקה|שניות|שנייה|שניה)( and a half| וחצי)?$E")
    fun seconds(s: String): Int? {
        var all = 0.0; var any = false
        if (rx("שעתיים").containsMatchIn(s)) { all += 7200; any = true }; if (rx("דקתיים").containsMatchIn(s)) { all += 120; any = true }
        for (m in LENGTH.findAll(s)) {
            val g = m.groupValues; val unit = when { g[4].startsWith("h", true) || g[4].startsWith("שע") -> 3600; g[4].startsWith("m", true) || g[4].startsWith("דק") -> 60; else -> 1 }
            val n = if (g[1].isNotEmpty()) num(g[1].lowercase())?.toDouble() ?: continue else if (g[2].isNotEmpty()) .5 else if (g[3].isNotEmpty()) .25 else 1.0
            all += (n + if (g[5].isNotEmpty()) .5 else 0.0) * unit; any = true
        }
        return if (any && all >= 1 && all < 86400) all.toInt() else null
    }

    // ---- when ----
    private class Found<T>(val value: T, val range: IntRange)
    private val PM = "(a\\.?m\\.?|p\\.?m\\.?|in the morning|in the afternoon|in the evening|at night|tonight|בבוקר|בצהריים|אחר הצהריים|בערב|בלילה)"
    private val TIMES = listOf(rx("$W(?:at |around |for )?(half past|quarter past|quarter to) $NUMBER(?: $PM)?$E"),
        rx("$W(?:at |around |for |בשעה |ב-|ב)?(\\d{1,2})(?:[:.](\\d{2})| (\\d{2})| ?(o'?clock)| (וחצי|ורבע))?(?: ?$PM)?$E"), rx("$W(?:at |around |for |בשעה |ב)$NUMBER(?: (וחצי|ורבע|thirty|fifteen))?(?: $PM)?$E"), rx("$W(?:at )?(noon|midday|midnight)$E"), rx("${W}ב?(צהריים|חצות)$E"))
    private val DATED = rx("^ ?(st|nd|rd|th|/|days?|weeks?|ימים|people|persons?)", )
    /** [day] is true for appointments, where a bare 3 means the afternoon. */
    private fun time(s: String, day: Boolean): Found<LocalTime>? {
        fun of(h0: Int, m: Int, part: String): LocalTime? {
            var h = h0; val p = part.lowercase().replace(".", "")
            val late = p.startsWith("p") || p.contains("afternoon") || p.contains("evening") || p.contains("night") || p.contains("צהריים") || p.contains("ערב") || p.contains("לילה"); val early = p.startsWith("a") || p.contains("morning") || p.contains("בוקר")
            if (late && h < 12 && !(h < 5 && (p.contains("night") || p.contains("לילה")))) h += 12 else if (early && h == 12) h = 0 else if (part.isEmpty() && day && h in 1..6) h += 12
            return if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
        }
        TIMES[0].find(s)?.let { m -> val h = num(m.groupValues[2].lowercase()) ?: return@let; val t = when (m.groupValues[1].lowercase()) { "half past" -> of(h, 30, m.groupValues[3]); "quarter past" -> of(h, 15, m.groupValues[3]); else -> of(h, 0, m.groupValues[3])?.minusMinutes(15) }; if (t != null) return Found(t, m.range) }
        for (m in TIMES[1].findAll(s)) {
            val g = m.groupValues; if (DATED.containsMatchIn(s.substring(m.range.last + 1)) || (m.range.first > 0 && s[m.range.first - 1] in "/-")) continue
            // A number on its own is a time only when something says so.
            if (g[2].isEmpty() && g[3].isEmpty() && g[4].isEmpty() && g[5].isEmpty() && g[6].isEmpty() && !rx("^(at|around|for|בשעה|ב)").containsMatchIn(m.value)) continue
            of(g[1].toInt(), if (g[2].isNotEmpty()) g[2].toInt() else if (g[3].isNotEmpty()) g[3].toInt() else if (g[5] == "וחצי") 30 else if (g[5] == "ורבע") 15 else 0, g[6])?.let { return Found(it, m.range) }
        }
        TIMES[2].find(s)?.let { m -> val g = m.groupValues; if (!DATED.containsMatchIn(s.substring(m.range.last + 1))) num(g[1].lowercase())?.let { h -> of(h, when (g[2].lowercase()) { "וחצי", "thirty" -> 30; "ורבע", "fifteen" -> 15; else -> 0 }, g[3]) }?.let { return Found(it, m.range) } }
        TIMES[3].find(s)?.let { return Found(if (it.groupValues[1].lowercase() == "midnight") LocalTime.MIDNIGHT else LocalTime.NOON, it.range) }
        TIMES[4].find(s)?.let { return Found(if (it.groupValues[1] == "חצות") LocalTime.MIDNIGHT else LocalTime.NOON, it.range) }
        return null
    }
    private val DAYS = listOf("monday|(?:יום |ביום )שני", "tuesday|(?:יום |ביום )שלישי", "wednesday|(?:יום |ביום )רביעי", "thursday|(?:יום |ביום )חמישי", "friday|(?:יום |ביום )שישי|(?:יום |ביום )ו", "saturday|(?:ב|יום |ביום )?שבת", "sunday|(?:יום |ביום )ראשון")
    private val MONTHS = listOf("january|jan|ינואר", "february|feb|פברואר", "march|mar|מרץ", "april|apr|אפריל", "may|מאי", "june|jun|יוני", "july|jul|יולי", "august|aug|אוגוסט", "september|sept|sep|ספטמבר", "october|oct|אוקטובר", "november|nov|נובמבר", "december|dec|דצמבר")
    private fun date(s: String, now: LocalDate): Found<LocalDate>? {
        rx("$W(?:in|בעוד) $NUMBER (days?|weeks?|ימים|שבועות)$E").find(s)?.let { m -> val n = num(m.groupValues[1].lowercase())!!.toLong(); return Found(if (m.groupValues[2].startsWith("w", true) || m.groupValues[2] == "שבועות") now.plusWeeks(n) else now.plusDays(n), m.range) }
        rx("$W(the day after tomorrow|מחרתיים)$E").find(s)?.let { return Found(now.plusDays(2), it.range) }
        rx("$W(tomorrow|מחר)$E").find(s)?.let { return Found(now.plusDays(1), it.range) }
        rx("$W(today|tonight|היום|הערב)$E").find(s)?.let { return Found(now, it.range) }
        MONTHS.forEachIndexed { i, names ->
            val m = rx("$W(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: of| ב| ל)? ?(?:$names)$E").find(s) ?: rx("$W(?:on )?(?:$names) (?:the )?(\\d{1,2})(?:st|nd|rd|th)?$E").find(s) ?: return@forEachIndexed
            val d = runCatching { LocalDate.of(now.year, i + 1, m.groupValues[1].toInt()) }.getOrNull() ?: return@forEachIndexed; return Found(if (d < now) d.plusYears(1) else d, m.range)
        }
        rx("$W(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)$E").find(s)?.let { m -> val n = m.groupValues[1].toInt(); val d = generateSequence(now) { it.plusDays(1) }.take(62).firstOrNull { it.dayOfMonth == n }; if (d != null) return Found(d, m.range) }
        DAYS.forEachIndexed { i, names -> rx("$W(?:on |this |next )?(?:$names)( הבא| הקרוב)?$E").find(s)?.let { m -> val add = Math.floorMod(DayOfWeek.of(i + 1).value - now.dayOfWeek.value, 7); return Found(now.plusDays(if (add == 0) 7L else add.toLong()), m.range) } }
        return null
    }

    // ---- the requests themselves ----
    private val POLITE = rx("^(?:(?:please|can you|could you|hey|ok|אפשר|בבקשה)[ ,]+)+|[ ,]*(?:please|בבקשה)$")
    private val CALL = rx("^(?:call|ring|dial|phone|give a call to|make a call to) (?:to )?(.+)$"); private val CALL_HE = Regex("^(?:תתקשרי?|התקשרי?|תחייגי?|חייגי?|להתקשר|צלצל|תצלצל)(?: אל | ל)(.+)$")
    private val SEND = rx("^(?:text|message|sms|write to|send (?:a |an )?(?:text |message |sms )?(?:message )?to) (.+)$"); private val SEND_HE = Regex("^(?:תשלחי?|שלחי?|תכתבי?|תכתוב|כתוב)(?: הודעה| סמס| הודעת טקסט)?(?: אל | ל)(.+)$")
    private val ROUTE = rx("^(?:navigate|directions|drive|route|how do i get|get directions)(?: me)? to (.+)$"); private val ROUTE_HE = Regex("^(?:נווטי?|תנווטי?|ניווט|סע|קחי? אותי|איך מגיעים)(?: אל | ל)(.+)$")
    private val WEB = rx("^(?:search the web for|search online for|search for|look up|google|חפשי? באינטרנט|חפשי? בגוגל|תחפשי? בגוגל|תחפשי? באינטרנט|תחפשי?|חפשי?) (.+)$")
    private val PLAY = rx("^(?:play|listen to|נגני?|תנגני?|תשמיעי?|השמיעי?)(?: לי| me| some| the song| את השיר| את)* (.+?)(?: (?:on|in|with) [\\p{L}\\p{N} ]+)?$")
    private val EVENT = rx("^(?:(?:add|create|schedule|new|make|set up|book|put|plan)(?: me)?(?: an?| the)?(?: new)? ?(?:calendar event|event|meeting|appointment|calendar entry)|schedule|add to (?:my |the )?calendar|add|remind me(?: to| about)?|(?:תוסי(?:ף|פי)|הוסי(?:ף|פי)|תקבעי?|קבעי?|תרש(?:ם|מי))(?: לי)?(?: ביומן)?|תזכירי?(?: לי)?)(?: called| named| for| about)?$E")
    private val ASKED = rx("(?:what'?s|what is|whats|what do i have|do i have|show me|מה יש לי|מה ב|מה הלו\"?ז|מה מתוכנן).*(?:calendar|schedule|agenda|planned|next|today|tomorrow|plans|meetings?|events?|יומן|לו\"?ז|היום|מחר|יום|שבת)|^(?:next|my next) (?:event|meeting|appointment)$|^מה יש לי$")
    private val SOME = Regex("^(?:music|some music|the music|it|this|a song|songs|something|מוזיקה|שיר|משהו)$")

    /** [name] says whether some words are an app's name, so that "play store" and "google maps" stay apps. */
    fun parse(said: String, now: LocalDate = LocalDate.now(), name: (String) -> Boolean = { false }): Ask? {
        val s = said.trim().trimEnd('.', '?', '!').replace('׳', '\'').replace('״', '"').replace(Regex("\\s+"), " ").replace(POLITE, "").trim(); if (s.isEmpty() || name(s)) return null
        if (rx("$W(timer|countdown|טיימר)$E").containsMatchIn(s)) return seconds(s)?.let(Ask::Timer)
        if (rx("$W(?:alarm|wake me|שעון מעורר|תעירי? אותי|להעיר אותי)").containsMatchIn(s)) {
            rx("$W(?:in|בעוד) ").find(s)?.let { m -> seconds(s.substring(m.range.last))?.let { n -> return Ask.Alarm(LocalTime.now().plusSeconds(n.toLong()).withSecond(0).withNano(0)) } }
            return time(s, false)?.let { Ask.Alarm(it.value) }
        }
        (CALL.find(s) ?: CALL_HE.find(s))?.let { m -> val w = m.groupValues[1]; if (!name(w)) return Ask.Call(w) }
        (SEND.find(s) ?: SEND_HE.find(s))?.let { m -> return Ask.Message(m.groupValues[1]) }
        (ROUTE.find(s) ?: ROUTE_HE.find(s))?.let { return Ask.Route(it.groupValues[1]) }
        EVENT.find(s)?.let { m ->
            var rest = " " + s.substring(m.range.last + 1) + " "
            val d = date(rest, now); if (d != null) rest = rest.removeRange(d.range.first, d.range.last + 1); val t = time(rest, true); if (t != null) rest = rest.removeRange(t.range.first, t.range.last + 1)
            // "Add" is said about much more than the calendar, so it needs a day, a time or a word like "event".
            if (d == null && t == null && (m.value.equals("add", true) || Regex("^(?:תוסי|הוסי|תרש)").containsMatchIn(s)) && !Regex("יומן|פגישה|אירוע|תור").containsMatchIn(s)) return@let
            val title = rest.replace(rx("$W(?:in|to|on) (?:my|the) calendar$E|${W}ביומן$E"), " ").replace(Regex("\\s+"), " ").trim().replace(rx("^(?:called|named|about|to|that|for|on|at|אירוע|ש|על)$E ?|[ ,]+(?:on|at|for|ב)$"), "").trim(' ', ',')
            return Ask.Event(title.replaceFirstChar(Char::uppercase), d?.value ?: now, t?.value)
        }
        if (ASKED.containsMatchIn(s)) return Ask.Day(date(s, now)?.value ?: now)
        sum(s)?.let { return it }
        WEB.find(s)?.let { m -> val w = m.groupValues[1]; if (!name(w)) return Ask.Web(w) }
        PLAY.find(s)?.let { m -> val w = m.groupValues[1]; if (!SOME.matches(w.lowercase()) && !name(w)) return Ask.Play(w) }
        return null
    }
    private fun sum(s: String): Ask.Answer? {
        val t = s.lowercase().replace(rx("^(?:what'?s|what is|how much is|calculate|כמה זה|כמה הם|תחשבי?|חשבי?) "), "")
            .replace(Regex("(\\d+(?:\\.\\d+)?) ?(?:percent|%|אחוז(?:ים)?) (?:of|מ)-? ?(\\d+(?:\\.\\d+)?)"), "$1%*$2").replace(Regex(" ?(?:multiplied by|times|כפול) ?"), "*").replace(Regex(" ?(?:divided by|over|חלקי|לחלק ל) ?-?"), "/").replace(Regex(" ?(?:plus|ועוד|פלוס) ?"), "+").replace(Regex(" ?(?:minus|less|פחות|מינוס) ?"), "-").replace("percent", "%")
        return Sums.solve(t)?.let { Ask.Answer(t.replace("*", " × ").replace("/", " ÷ ").replace("+", " + "), it) }
    }

    /** The person whose name [rest] starts with, and the words after it. The longest name wins, and a first name is enough. */
    fun <T> who(rest: String, people: List<T>, name: (T) -> String): Pair<List<T>, String> {
        val r = Commands.clean(rest).split(" ")
        for (n in minOf(r.size, 5) downTo 1) {
            val said = r.take(n).joinToString(" "); val exact = people.filter { Commands.clean(name(it)) == said }
            val hit = exact.ifEmpty { people.filter { (" " + Commands.clean(name(it)) + " ").contains(" $said ") } }
            if (hit.isNotEmpty()) return hit to rest.trim().split(Regex("\\s+")).drop(n).joinToString(" ").replace(rx("^(?:saying|that says|that|to say|:|ש|שאומרת)$E ?"), "").trim()
        }
        return emptyList<T>() to rest
    }
}
