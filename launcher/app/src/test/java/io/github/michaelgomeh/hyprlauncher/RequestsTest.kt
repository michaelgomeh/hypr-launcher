package io.github.michaelgomeh.hyprlauncher
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RequestsTest {
    /** A Saturday. */
    private val now = LocalDate.of(2026, 12, 26)
    private fun p(s: String) = Requests.parse(s, now) { it.lowercase() in listOf("play store", "google maps", "phone", "maps", "waze") }
    private fun all(vararg c: Pair<String, Ask?>) { val bad = c.mapNotNull { (s, a) -> val g = p(s); if (g == a) null else "\"$s\"\n   wanted $a\n   got    $g" }; assertTrue(bad.joinToString("\n", "\n"), bad.isEmpty()) }
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    @Test fun timers() = all("set a timer for 10 minutes" to Ask.Timer(600), "Timer 5 minutes" to Ask.Timer(300), "ten minute timer" to Ask.Timer(600), "start a timer for an hour and a half" to Ask.Timer(5400), "set a timer for 1 hour and 20 minutes" to Ask.Timer(4800), "timer for half an hour" to Ask.Timer(1800), "timer 90 seconds" to Ask.Timer(90),
        "תפעיל טיימר ל-10 דקות" to Ask.Timer(600), "טיימר לחצי שעה" to Ask.Timer(1800), "טיימר שעה וחצי" to Ask.Timer(5400), "טיימר לשעתיים" to Ask.Timer(7200), "timer" to null, "can you set a timer for forty five seconds please" to Ask.Timer(45))
    @Test fun alarms() = all("set an alarm for 7" to Ask.Alarm(t(7)), "wake me up at 6:30" to Ask.Alarm(t(6, 30)), "alarm at 7 30 pm" to Ask.Alarm(t(19, 30)), "wake me at half past six" to Ask.Alarm(t(6, 30)), "set an alarm for quarter to 8" to Ask.Alarm(t(7, 45)), "set an alarm for noon" to Ask.Alarm(t(12)), "alarm for seven thirty" to Ask.Alarm(t(7, 30)),
        "תעיר אותי בשעה 7" to Ask.Alarm(t(7)), "שעון מעורר ב-6:45" to Ask.Alarm(t(6, 45)), "תעיר אותי ב 7 וחצי בבוקר" to Ask.Alarm(t(7, 30)), "alarm" to null)
    @Test fun people() = all("call Dana" to Ask.Call("Dana"), "Please call Dana Example" to Ask.Call("Dana Example"), "dial 050 1234567" to Ask.Call("050 1234567"), "תתקשר לדנה" to Ask.Call("דנה"), "התקשר אל אמא" to Ask.Call("אמא"), "text Dana I'm on my way" to Ask.Message("Dana I'm on my way"), "send a message to Dana saying hello" to Ask.Message("Dana saying hello"), "תשלח הודעה לדנה אני בדרך" to Ask.Message("דנה אני בדרך"), "phone" to null, "messages" to null)
    @Test fun calendar() = all("add milk" to null, "add dentist tomorrow at 3" to Ask.Event("Dentist", now.plusDays(1), t(15)), "תוסיף חלב" to null, "add an event dentist tomorrow at 3" to Ask.Event("Dentist", now.plusDays(1), t(15)), "schedule a meeting with Dana on Monday at 10:30" to Ask.Event("With Dana", now.plusDays(2), t(10, 30)), "remind me to buy milk tomorrow" to Ask.Event("Buy milk", now.plusDays(1), null), "create an appointment on the 5th at 9 am" to Ask.Event("", LocalDate.of(2027, 1, 5), t(9)),
        "schedule lunch January 3 at noon" to Ask.Event("Lunch", LocalDate.of(2027, 1, 3), t(12)), "תקבע פגישה עם דנה מחר בשעה 10" to Ask.Event("פגישה עם דנה", now.plusDays(1), t(10)), "תזכיר לי לקנות חלב מחר" to Ask.Event("לקנות חלב", now.plusDays(1), null), "תוסיף ביומן רופא שיניים ביום שלישי ב-16:00" to Ask.Event("רופא שיניים", now.plusDays(3), t(16)), "remind me to call Dana in 3 days at 5 pm" to Ask.Event("Call Dana", now.plusDays(3), t(17)),
        "what's on my calendar today" to Ask.Day(now), "what do I have tomorrow" to Ask.Day(now.plusDays(1)), "מה יש לי מחר" to Ask.Day(now.plusDays(1)), "what's my next meeting" to Ask.Day(now))
    @Test fun placesWebAndMusic() = all("navigate to the beach" to Ask.Route("the beach"), "directions to Main Street 5" to Ask.Route("Main Street 5"), "נווט לתל אביב" to Ask.Route("תל אביב"), "search for pancake recipe" to Ask.Web("pancake recipe"), "google weather tomorrow" to Ask.Web("weather tomorrow"), "google maps" to null, "play store" to null, "play Moon River" to Ask.Play("Moon River"), "play Moon River on Spotify" to Ask.Play("Moon River"), "play music" to null, "play some music" to null, "תנגן מוזיקה" to null, "open waze" to null, "workspace 3" to null)
    @Test fun sums() = all("what is 12 times 8" to Ask.Answer("12 × 8", "96"), "how much is 15 percent of 200" to Ask.Answer("15% × 200", "30"), "כמה זה 7 ועוד 5" to Ask.Answer("7 + 5", "12"), "100 divided by 4" to Ask.Answer("100 ÷ 4", "25"))
    @Test fun findsWhoWasMeant() {
        val l = listOf("Dana Example", "Dana Other", "Wally Test", "אמא"); fun w(s: String) = Requests.who(s, l) { it }
        assertEquals(listOf("Dana Example") to "I'm late", w("dana example I'm late")); assertEquals(listOf("Dana Example", "Dana Other") to "hello", w("Dana saying hello")); assertEquals(listOf("אמא") to "אני בדרך", w("אמא אני בדרך")); assertEquals(emptyList<String>() to "Nobody here", w("Nobody here"))
    }
}
