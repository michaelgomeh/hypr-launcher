package io.github.michaelgomeh.hyprlauncher

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle

/** Accepts a shortcut that an app asked to put on the home screen, and hands it to the home screen. */
class PinActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val asked = runCatching { getSystemService(LauncherApps::class.java).getPinItemRequest(intent) }.getOrNull()
        val s = asked?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo
        if (s != null && runCatching { asked.accept() }.getOrDefault(false))
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("pin", shortcutKey(s)))
        finish()
    }
}
