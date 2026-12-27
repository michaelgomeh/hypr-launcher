package io.github.michaelgomeh.hyprlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import java.time.DayOfWeek
import java.time.LocalDateTime
import org.json.JSONArray
import org.json.JSONObject

/** "When this is so, do that", in the spirit of Hyprland's window rules. */
data class Rule(val id: String, val on: String, val does: String, val from: Int = 22, val to: Int = 7, /** "all", "work" (Monday to Friday, or Sunday to Thursday) or "free". */ val days: String = "all", val paused: Boolean = false) {
    /** [does] is "w3", "app:key", "theme:nord" or "dock:key|key". */
    val kind get() = if (does.length == 2 && does[0] == 'w') "ws" else does.substringBefore(':', "")
    val what get() = if (kind == "ws") does else does.substringAfter(':', "")
    val ready get() = if (kind == "ws") true else what.isNotEmpty()

    companion object {
        val WHEN = linkedMapOf("audio" to "Headphones or speaker connected", "power" to "Charging", "low" to "Battery under 20%", "time" to "Certain hours")
        fun read(s: String): List<Rule> = runCatching { JSONArray(s).let { a -> (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { o -> Rule(o.getString("id"), o.getString("on").also { require(it in WHEN) }, o.getString("does"), o.optInt("from", 22).coerceIn(0, 23), o.optInt("to", 7).coerceIn(0, 23), o.optString("days", "all"), o.optBoolean("paused")) } }.getOrNull() } } }.getOrDefault(emptyList())
        fun write(l: List<Rule>): String = JSONArray(l.map { JSONObject().put("id", it.id).put("on", it.on).put("does", it.does).put("from", it.from).put("to", it.to).put("days", it.days).put("paused", it.paused) }).toString()
    }
}

/** What the phone is doing now, as far as rules care. */
data class Now(val audio: Boolean = false, val power: Boolean = false, val low: Boolean = false, val at: LocalDateTime = LocalDateTime.now(), /** Where the week starts on Sunday, the days off are Friday and Saturday. */ val sunday: Boolean = false) {
    fun meets(r: Rule): Boolean = !r.paused && r.ready && when (r.on) { "audio" -> audio; "power" -> power; "low" -> low; "time" -> hours(r); else -> false }
    private fun hours(r: Rule): Boolean {
        val h = at.hour; val over = r.from >= r.to; if (!(if (over) h >= r.from || h < r.to else h in r.from until r.to)) return false
        // After midnight, "22 to 7" still belongs to the day it began on.
        val day = (if (over && h < r.to) at.minusDays(1) else at).dayOfWeek; val off = if (sunday) setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY) else setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        return when (r.days) { "work" -> day !in off; "free" -> day in off; else -> true }
    }
}

/** Watches the phone only while the home screen shows, so rules cost no battery. What changed meanwhile takes effect on the way home. */
class Watch(private val c: Context, private val changed: () -> Unit) {
    private val ui = Handler(Looper.getMainLooper()); private var on = false
    private val sound = object : AudioDeviceCallback() { override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>?) = soon(); override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>?) = soon() }
    private val news = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = soon() }
    private val tell = Runnable { if (on) changed() }
    private fun soon() { ui.removeCallbacks(tell); ui.postDelayed(tell, 300) }
    fun start() {
        if (on) return; on = true; c.getSystemService(AudioManager::class.java).registerAudioDeviceCallback(sound, ui)
        c.registerReceiver(news, IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED); addAction(Intent.ACTION_BATTERY_LOW); addAction(Intent.ACTION_BATTERY_OKAY); addAction(Intent.ACTION_TIME_TICK) }, Context.RECEIVER_EXPORTED)
    }
    fun stop() { if (!on) return; on = false; ui.removeCallbacks(tell); runCatching { c.getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(sound) }; runCatching { c.unregisterReceiver(news) } }
    fun now(sunday: Boolean): Now {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); val level = (b?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100) * 100 / (b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1); val plug = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val heard = c.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in LISTEN }
        return Now(heard, plug, level < 20 && !plug, LocalDateTime.now(), sunday)
    }
    private companion object { val LISTEN = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID) }
}
