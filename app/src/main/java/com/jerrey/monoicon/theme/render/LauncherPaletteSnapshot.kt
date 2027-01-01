package com.jerrey.monoicon.theme.render

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.jerrey.monoicon.cache.MonochromeCache
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.nightMode
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.mask.PerfectIcons
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** A first fallback palette is drawable, but the pending seed read can still clear the cache. */
internal class LauncherPrewarmStart {
    private val ready = CompletableFuture<Unit>()

    fun afterReady(start: () -> Unit) { ready.thenRun(start) }

    fun palettePublished(pendingColors: CompletionStage<*>?) {
        if (pendingColors == null) ready.complete(Unit)
        else pendingColors.thenRun { ready.complete(Unit) }
    }
}

/** Launcher-only draw-time snapshot. The original engine still computes every color. */
object LauncherPaletteSnapshot {
    private const val TAG = "MonoIcon.Palette"
    private const val OVERLAY_CHANGED = "android.intent.action.OVERLAY_CHANGED"
    private val lock = Any()
    private val drawables = WeakHashMap<Drawable, Unit>()
    private val invalidationPosted = AtomicBoolean(false)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val executor by lazy {
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "MonoIcon-Palette").apply {
                isDaemon = true
            }
        }
    }

    @Volatile private var applicationContext: Context? = null
    @Volatile private var palette: IconThemeColors? = null
    @Volatile private var publishedDark: Boolean? = null
    private var requestedPrefs: SharedPreferences? = null
    private var scheduled = false
    private var dirty = false
    // The following fields are owned by the single worker.
    private var engineInitialized = false
    private var systemListenersRegistered = false
    private var observedPrefs: SharedPreferences? = null
    internal val prewarmStart = if (ConfigManager.launcherExperiments.prewarm) LauncherPrewarmStart() else null

    /** Null until this process explicitly initializes the Launcher bridge. */
    fun currentOrNull(): IconThemeColors? = palette

    /**
     * Never wait here: the provider can hold the same initialization lock needed
     * by the first workspace bind. Drawables use the engine until the worker
     * publishes its first snapshot and invalidates observed views.
     */
    fun initialize(context: Context, prefs: SharedPreferences?) {
        val app = context.applicationContext ?: return
        synchronized(lock) {
            val firstInitialization = applicationContext == null
            if (firstInitialization) applicationContext = app
            val changedPrefs = prefs != null && requestedPrefs !== prefs
            if (changedPrefs) requestedPrefs = prefs
            if (firstInitialization || changedPrefs || palette == null) scheduleLocked()
        }
    }

    /** Coalesces event bursts into one queued worker and, at most, one pending reread. */
    fun refresh() {
        synchronized(lock) {
            if (applicationContext != null) scheduleLocked()
        }
    }

    /** Only weak references are retained; callbacks and their Views remain drawable-owned. */
    internal fun observe(drawable: Drawable): Boolean {
        if (applicationContext == null) return false
        synchronized(drawables) { drawables[drawable] = Unit }
        return true
    }

    private fun scheduleLocked() {
        dirty = true
        if (scheduled) return
        scheduled = true
        executor.execute(::drainRefreshes)
    }

    private fun drainRefreshes() {
        while (true) {
            val (context, prefs) = synchronized(lock) {
                if (!dirty) {
                    scheduled = false
                    return
                }
                dirty = false
                applicationContext!! to requestedPrefs
            }
            try {
                registerSystemListeners(context)
                observePreferences(prefs)
                if (!engineInitialized) {
                    PixelMonetColorEngine.init(context)
                    engineInitialized = true
                }
                // Recolor the bound drawables immediately, including when the module
                // process is gone or a Root wallpaper read is still pending. The
                // repository listener below publishes any newer seed when it arrives.
                val dark = nightMode(NightModeWatch.current(context))
                if (publishedDark == null || dark == publishedDark) WallpaperSourceRepository.refresh()
                val resolved = PixelMonetColorEngine.getResolvedIconColors(
                    dark = dark, awaitWallpaper = false,
                )
                val updated = resolved.colors
                val previous = palette
                palette = updated
                publishedDark = resolved.request.dark
                if (previous == null || previous.foreground != updated.foreground || previous.background != updated.background) {
                    invalidateObservedDrawables()
                }
                if (previous == null) prewarmStart?.palettePublished(WallpaperSourceRepository.pendingColorRead())
            } catch (failure: Throwable) {
                // A transient read failure keeps the previous result, or the original
                // drawable fallback if no read has succeeded yet.
                logw(TAG, "palette refresh failed", failure)
            }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private val configurationListener = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = refresh()
        override fun onLowMemory() = releaseRenderCaches()
        override fun onTrimMemory(level: Int) {
            // UI_HIDDEN is normal on every app launch. Keep the warm desktop there.
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) releaseRenderCaches()
        }

        private fun releaseRenderCaches() {
            // Drop references only. Active views may still draw these bitmaps.
            runCatching {
                LauncherIconRenderer.clear()
                MonochromeCache.shared.clear()
                PerfectIcons.clearDecoded()
            }
        }
    }
    private val overlayReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            PixelMonetColorEngine.invalidate()
            refresh()
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in setOf("variant_id", ConfigManager.KEY_COLOR_ENGINE_ID, ConfigManager.KEY_WALLPAPER_COLOR_MODE,
                ConfigManager.KEY_CUSTOM_ICON_COLORS, "lawnicons_enabled",
                "lawnicons_disabled_packages", "circle_icons", "icon_roundness_percent", "icon_size_percent",
                "generated_icon_border_percent", "generated_artwork_roundness_percent",
                "generated_artwork_follow_icon_roundness", "default_icon_source_style",
                ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN, ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN,
                ConfigManager.KEY_GAME_ICON_SOURCE_CHAIN,
                ConfigManager.KEY_ARTWORK_CUTOUT, ConfigManager.KEY_ARTWORK_CUTOUT_TARGET,
                ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY, "app_icon_overrides")) {
            ConfigManager.invalidateHookIconPreferences()
            invalidateObservedDrawables()
            refresh()
        }
    }
    private val activityListener = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) = refresh()
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private fun registerSystemListeners(context: Context) {
        if (systemListenersRegistered) return
        systemListenersRegistered = true
        WallpaperSourceRepository.addListener {
            LauncherIconRenderer.clear()
            refresh()
        }
        registerSafely("night mode fallback") {
            NightModeWatch.start(context) { uiMode ->
                // Compare with the published colors, not just the last event.
                // A failed or early refresh is retried on the next check.
                val dark = nightMode(uiMode)
                if (dark != null && dark != publishedDark) refresh()
            }
        }
        registerSafely("configuration") { context.registerComponentCallbacks(configurationListener) }
        if (context is Application) {
            registerSafely("activity resume") { context.registerActivityLifecycleCallbacks(activityListener) }
        }
        registerSafely("overlay broadcast") {
            context.registerReceiver(
                overlayReceiver,
                IntentFilter(OVERLAY_CHANGED).apply { addDataScheme("package") },
                Context.RECEIVER_EXPORTED,
            )
        }
    }

    private fun observePreferences(prefs: SharedPreferences?) {
        if (prefs == null || observedPrefs === prefs) return
        observedPrefs?.let { previous ->
            runCatching { previous.unregisterOnSharedPreferenceChangeListener(prefsListener) }
        }
        observedPrefs = null
        registerSafely("preferences") {
            prefs.registerOnSharedPreferenceChangeListener(prefsListener)
            observedPrefs = prefs
        }
    }

    private inline fun registerSafely(source: String, register: () -> Unit) {
        try {
            register()
        } catch (failure: Throwable) {
            logw(TAG, "$source listener unavailable", failure)
        }
    }

    private fun invalidateObservedDrawables() {
        if (!invalidationPosted.compareAndSet(false, true)) return
        mainHandler.post {
            invalidationPosted.set(false)
            val live = synchronized(drawables) { drawables.keys.toList() }
            live.forEach { drawable -> runCatching { drawable.invalidateSelf() } }
        }
    }
}
