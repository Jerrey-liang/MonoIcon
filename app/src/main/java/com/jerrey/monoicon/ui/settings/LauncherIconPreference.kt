package com.jerrey.monoicon.ui.settings

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.jerrey.monoicon.logging.logw

/** PackageManager persists the launcher alias state for the current Android user. */
internal object LauncherIconPreference {
    private const val LAUNCHER_ALIAS = "com.jerrey.monoicon.MainActivity"

    fun initialize(context: Context) {
        runCatching {
            if (state(context) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                setHidden(context, hidden = false)
            }
        }.onFailure { logw("MonoIcon.Settings", "Launcher icon initialization failed: ${it.message}") }
    }

    fun isHidden(context: Context): Boolean = state(context) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setHidden(context: Context, hidden: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, LAUNCHER_ALIAS),
            if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    private fun state(context: Context): Int =
        context.packageManager.getComponentEnabledSetting(ComponentName(context, LAUNCHER_ALIAS))
}

/** Initializes the launcher alias after upgrading from a version without this setting. */
class LauncherIconUpgradeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LauncherIconPreference.initialize(context)
    }
}
