package io.github.michaelgomeh.hyprlauncher

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Hands a request to the app that does it. Calls and messages are filled in but never sent from here. */
object Doing {
    fun length(s: Int): String {
        fun n(v: Int, u: String) = if (v == 0) null else "$v $u" + if (v == 1) "" else "s"
        return listOfNotNull(n(s / 3600, "hour"), n(s % 3600 / 60, "minute"), n(s % 60, "second")).joinToString(" and ")
    }
    fun day(d: LocalDate, now: LocalDate = LocalDate.now()) = when (d) { now -> "today"; now.plusDays(1) -> "tomorrow"; else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)) }
    fun label(q: Ask): String = when (q) {
        is Ask.Timer -> "Start a timer for " + length(q.seconds)
        is Ask.Alarm -> "Set an alarm for " + q.at.format(Event.HM)
        is Ask.Event -> "Add “" + q.title.ifEmpty { "New event" } + "” " + day(q.day) + (q.at?.let { " at " + it.format(Event.HM) } ?: "")
        is Ask.Route -> "Find the way to " + q.place; is Ask.Web -> "Search the web for “${q.words}”"; is Ask.Play -> "Play “${q.words}”"
        is Ask.Call -> "Call " + q.who; is Ask.Message -> "Message " + q.rest; is Ask.Day -> "See " + day(q.day); is Ask.Answer -> "= " + q.value
    }
    /** What opens when no app on the phone can do it. */
    fun sorry(q: Ask) = when (q) { is Ask.Timer, is Ask.Alarm -> "No clock app here can do that"; is Ask.Event -> "No calendar app can add an event"; is Ask.Route -> "No maps app found"; is Ask.Play -> "No music app can search for that"; else -> "No app can do that" }

    fun intent(q: Ask): Intent? = when (q) {
        is Ask.Timer -> Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, q.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        is Ask.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, q.at.hour).putExtra(AlarmClock.EXTRA_MINUTES, q.at.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        is Ask.Event -> Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, q.title).apply {
            val z = ZoneId.systemDefault(); val from = q.day.atTime(q.at ?: LocalTime.of(9, 0)).atZone(z).toInstant().toEpochMilli(); putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, from); putExtra(CalendarContract.EXTRA_EVENT_END_TIME, from + 3600_000)
            if (q.at == null) putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        }
        is Ask.Route -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q.place)))
        is Ask.Web -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q.words)
        is Ask.Play -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra(SearchManager.QUERY, q.words)
        else -> null
    }
    fun start(a: Activity, q: Ask): Boolean = intent(q)?.let { go(a, it) } ?: false
    fun go(a: Activity, i: Intent) = runCatching { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    fun dial(number: String) = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    fun write(number: String, words: String) = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", words)
}
