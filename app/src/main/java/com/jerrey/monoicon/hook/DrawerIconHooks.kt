package com.jerrey.monoicon.hook

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.render.LauncherIconRenderer
import com.jerrey.monoicon.theme.render.LauncherIconRequest
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot
import java.util.concurrent.atomic.AtomicBoolean

/** Adapted from fitudao3788's MonoIcon PR #3 (prewarming). */
internal object DrawerIconHooks {
    private const val TAG = "MonoIcon.Drawer"
    private val pending = AtomicBoolean(ConfigManager.launcherExperiments.prewarm)

    fun prewarmPending(): Boolean = pending.get()

    fun startPrewarm(viewContext: Context) {
        if (!pending.compareAndSet(true, false)) return
        runCatching {
            // The view has the correct cache key. Keep only the application context on the worker.
            val app = viewContext.applicationContext
            val density = viewContext.resources.displayMetrics.densityDpi
            val config = viewContext.resources.configuration.hashCode()
            // Never join wallpaper IO through a shared icon cache entry. The first
            // seed notification clears that cache before releasing this callback.
            LauncherPaletteSnapshot.prewarmStart?.afterReady { launchPrewarm(app, density, config) }
        }.onFailure { logd(TAG) { "Cannot schedule prewarm: ${it.message}" } }
    }

    private fun launchPrewarm(app: Context, density: Int, config: Int) {
        runCatching {
            Thread({
                runCatching {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    prewarm(app, density, config)
                }.onFailure { logd(TAG) { "Prewarm stopped: ${it.message}" } }
            }, "MonoIcon-Prewarm").apply { isDaemon = true }.start()
        }.onFailure { logd(TAG) { "Cannot start prewarm: ${it.message}" } }
    }

    private fun prewarm(context: Context, density: Int, config: Int) {
        val launcher = context.getSystemService(LauncherApps::class.java) ?: return
        for (user in launcher.profiles) {
            val apps = runCatching { launcher.getActivityList(null, user) }.getOrNull() ?: continue
            for (info in apps) {
                if (!ConfigManager.isEnabled()) return
                try {
                    ConfigManager.refreshIconPreferences()
                    val request = LauncherIconRequest(info.componentName.flattenToString(), user, density, config)
                    val raw = LauncherLargeIconSource.capture(
                        context, request, providerInfo = info, publishToComponentCache = false,
                    ) ?: continue
                    // Rendering changes bounds temporarily. Leave the shared capture untouched.
                    val isolated = raw.constantState?.newDrawable()?.mutate() ?: continue
                    isolated.bounds = raw.bounds
                    LauncherIconRenderer.capturedRecipe(request, isolated)
                } catch (e: Exception) {
                    logd(TAG) { "Skipping unavailable activity: ${e.message}" }
                }
            }
        }
    }
}
