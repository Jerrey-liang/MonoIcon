package com.jerrey.monoicon.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import com.jerrey.monoicon.logging.logw

internal fun nightMode(uiMode: Int): Boolean? = when (uiMode and Configuration.UI_MODE_NIGHT_MASK) {
    Configuration.UI_MODE_NIGHT_YES -> true
    Configuration.UI_MODE_NIGHT_NO -> false
    else -> null
}

internal fun withNightMode(uiMode: Int, dark: Boolean?): Int {
    if (dark == null) return uiMode
    val mode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    return (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
}

/**
 * Process-lifetime fallback for ROMs that omit or deliver configuration events early.
 * Keep checking while the display is off and the CPU is awake. A Handler neither
 * schedules a wakeup nor holds a wake lock. Check immediately on wake and unlock.
 */
internal object NightModeWatch {
    const val INTERVAL_MS = 5_000L

    fun current(app: Context): Int {
        val system = Resources.getSystem().configuration.uiMode
        return if (nightMode(system) != null) system else app.resources.configuration.uiMode
    }

    fun start(app: Context, check: (Int) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val tick = poll(handler) { check(current(app)) }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_UNLOCKED)
        }, Context.RECEIVER_NOT_EXPORTED)
    }

    fun poll(handler: Handler, check: () -> Unit): Runnable {
        val tick = object : Runnable {
            override fun run() {
                try {
                    check()
                } catch (failure: Throwable) {
                    logw("MonoIcon.Mode", "Could not check display mode", failure)
                } finally {
                    handler.postDelayed(this, INTERVAL_MS)
                }
            }
        }
        handler.postDelayed(tick, INTERVAL_MS)
        return tick
    }
}
