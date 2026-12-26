package com.jerrey.monoicon.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import com.jerrey.monoicon.logging.logw

internal fun nightMode(uiMode: Int): Boolean? = when (uiMode and Configuration.UI_MODE_NIGHT_MASK) {
    Configuration.UI_MODE_NIGHT_YES -> true
    Configuration.UI_MODE_NIGHT_NO -> false
    else -> null
}

/**
 * Process-lifetime fallback for ROMs that omit or deliver configuration events early.
 * One local resource read per tick, no alarm or wake lock. Regular configuration
 * callbacks still work with the screen off.
 */
internal object NightModeWatch {
    const val INTERVAL_MS = 15_000L

    fun start(app: Context, check: (Int) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                try {
                    check(app.resources.configuration.uiMode)
                } catch (failure: Throwable) {
                    logw("MonoIcon.Mode", "Could not check display mode", failure)
                } finally {
                    handler.postDelayed(this, INTERVAL_MS)
                }
            }
        }
        handler.postDelayed(tick, INTERVAL_MS)
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handler.removeCallbacks(tick)
                if (intent.action == Intent.ACTION_SCREEN_ON) handler.post(tick)
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }, Context.RECEIVER_NOT_EXPORTED)
    }
}
