package io.github.michaelgomeh.hyprlauncher

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View

/** Which apps have a notification waiting. Only their package names are kept, never what a notification says. */
object Dots {
    var waiting: Set<String> = emptySet()
        set(v) { if (v != field) { field = v; views.forEach { it.invalidate() } } }
    /** The icons on screen. Touched only on the main thread. */
    val views = HashSet<View>()
    fun allowed(c: Context) = c.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(service(c))
    fun service(c: Context) = ComponentName(c, DotService::class.java)
}

/** Android calls this when a notification comes or goes, once the person allows it. It runs on the main thread. */
class DotService : NotificationListenerService() {
    override fun onListenerConnected() = count()
    override fun onListenerDisconnected() { Dots.waiting = emptySet() }
    override fun onNotificationPosted(n: StatusBarNotification?) = count()
    override fun onNotificationRemoved(n: StatusBarNotification?) = count()
    override fun onNotificationRankingUpdate(m: RankingMap?) = count()
    /** Leaves out what can't be cleared, such as music that is playing, and apps whose dots the person turned off in Android. */
    private fun count() {
        val rank = Ranking(); val map = runCatching { currentRanking }.getOrNull()
        Dots.waiting = runCatching { activeNotifications }.getOrNull().orEmpty().filter { it.isClearable && (map == null || !map.getRanking(it.key, rank) || rank.canShowBadge()) }.map { it.packageName }.toSet()
    }
}
