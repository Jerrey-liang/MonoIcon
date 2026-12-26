package com.jerrey.monoicon.hook

import android.app.Application
import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.safety.LauncherSafety
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.nightMode
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicBoolean

/** SystemUI remains available after the module settings process exits. */
internal object HyperOs4SystemEvents {
    private val registered = AtomicBoolean()
    private const val MODULE = "com.jerrey.monoicon"

    fun install(api: XposedInterface) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        HookRegistry.intercept(api, attach) { chain ->
            val result = chain.proceed()
            val context = chain.getArg(0) as? Context
            if (context?.packageName == "com.android.systemui") {
                Handler(Looper.getMainLooper()).post {
                    runCatching { register(context) }.onFailure {
                        logw("MonoIcon.HyperOS4", "System event registration failed: ${it.message}")
                    }
                }
            }
            result
        }
    }

    fun wake(context: Context, reason: String, pkg: String? = null, validationResult: String? = null) {
        logd("MonoIcon.Events") { "Sending event=$reason package=$pkg validation=$validationResult" }
        context.sendBroadcast(Intent(reason)
            .setComponent(ComponentName(MODULE, HyperOs4RefreshReceiver::class.java.name))
            .putExtra("package", pkg)
            .putExtra(HyperOs4ThemeSync.VALIDATION_RESULT, validationResult)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
    }

    fun register(context: Context) {
        if (Application.getProcessName() != "com.android.systemui" || !registered.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        if (!HyperOs4Environment.isVersion4()) {
            LauncherSafety.launcherUid(app)?.let { LauncherSafetyMonitor.start(app, it) }
            return
        }
        if (!HyperOs4Environment.isSupported(app)) return

        val handler = Handler(Looper.getMainLooper())
        val onWallpaper = Runnable { wake(app, HyperOs4ThemeSync.WALLPAPER) }
        fun scheduleWallpaperRefresh() {
            handler.removeCallbacks(onWallpaper)
            handler.postDelayed(onWallpaper, 750)
        }
        observe("wallpaper") {
            WallpaperManager.getInstance(app).addOnColorsChangedListener({ _, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0) scheduleWallpaperRefresh()
            }, handler)
        }
        observe("wallpaper changes") {
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = scheduleWallpaperRefresh()
            }, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED), Context.RECEIVER_EXPORTED)
        }
        // Serialize both signal sources on the main looper. A broadcast may arrive
        // before Resources changes, or be triggered by applying our own archive.
        val changes = HyperOs4ConfigurationChanges(app.resources.configuration.uiMode)
        fun notifySync(reason: String) {
            runCatching { wake(app, reason) }.onFailure {
                logw("MonoIcon.Events", "Could not send display mode event", it)
            }
        }
        val verifyStyle = Runnable { notifySync(HyperOs4ThemeSync.STYLE) }
        fun checkMode(uiMode: Int) {
            if (changes.refreshReason(uiMode) != HyperOs4ThemeSync.REFRESH_ICONS) return
            handler.removeCallbacks(verifyStyle)
            notifySync(HyperOs4ThemeSync.REFRESH_ICONS)
            // The app process can still have the old configuration on first delivery.
            // Recheck the signature once, without forcing another PNG rebuild.
            handler.postDelayed(verifyStyle, 8_000L)
        }
        val configurationSettled = Runnable {
            checkMode(app.resources.configuration.uiMode)
            if (!handler.hasCallbacks(verifyStyle)) notifySync(HyperOs4ThemeSync.STYLE)
        }
        observe("night mode callbacks") {
            app.registerComponentCallbacks(object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = checkMode(newConfig.uiMode)
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onLowMemory() = Unit
            })
        }
        observe("night mode fallback") { NightModeWatch.start(app, ::checkMode) }
        observe("configuration") {
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    when (intent.action) {
                        Intent.ACTION_CONFIGURATION_CHANGED -> {
                            handler.removeCallbacks(configurationSettled)
                            handler.postDelayed(configurationSettled, 350L)
                        }
                        Intent.ACTION_USER_UNLOCKED -> notifySync(HyperOs4ThemeSync.SCAN)
                    }
                }
            }, IntentFilter().apply {
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction(Intent.ACTION_USER_UNLOCKED)
            }, Context.RECEIVER_NOT_EXPORTED)
        }
        observe("packages") {
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                    intent.data?.schemeSpecificPart?.let { wake(context, HyperOs4ThemeSync.PACKAGE, it) }
                }
            }, IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }, Context.RECEIVER_NOT_EXPORTED)
        }
        wake(app, HyperOs4ThemeSync.SCAN)
    }

    private inline fun observe(name: String, register: () -> Unit) {
        runCatching(register)
            .onSuccess { logd("MonoIcon.Events") { "Registered $name observer" } }
            .onFailure { logw("MonoIcon.Theme", "Could not observe $name", it) }
    }
}

/** Applying the icon theme can broadcast another configuration change with the same night mode. */
internal class HyperOs4ConfigurationChanges(initialUiMode: Int) {
    private var lastNightMode = nightMode(initialUiMode)

    fun refreshReason(uiMode: Int): String {
        val current = nightMode(uiMode) ?: return HyperOs4ThemeSync.STYLE
        val previous = lastNightMode
        lastNightMode = current
        return if (previous != null && previous != current) HyperOs4ThemeSync.REFRESH_ICONS else HyperOs4ThemeSync.STYLE
    }
}

/** The manifest restricts delivery to privileged system senders. */
class HyperOs4RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != LauncherSafetyMonitor.ACTION_RESTARTED) {
            val reason = intent.action ?: HyperOs4ThemeSync.SCAN
            logd("MonoIcon.Events") { "Received event=$reason package=${intent.getStringExtra("package")}" }
            if (reason in setOf(HyperOs4ThemeSync.SCAN, HyperOs4ThemeSync.STYLE, HyperOs4ThemeSync.WALLPAPER,
                    HyperOs4ThemeSync.CHECK, HyperOs4ThemeSync.VALIDATION, HyperOs4ThemeSync.PACKAGE,
                    HyperOs4ThemeSync.LARGE, HyperOs4ThemeSync.REFRESH_ICONS)) {
                HyperOs4ThemeSync.enqueue(context, reason, intent.getStringExtra("package"),
                    intent.getStringExtra(HyperOs4ThemeSync.VALIDATION_RESULT))
            }
            return
        }
        if (HyperOs4Environment.isVersion4()) return
        val extras = android.os.PersistableBundle().apply { putInt("launcher_pid", intent.getIntExtra("launcher_pid", 0)) }
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.schedule(JobInfo.Builder(0x4d494350, ComponentName(context, LauncherSafetyJob::class.java))
            .setExtras(extras).setOverrideDeadline(0).build())
    }
}

/** Reads the startup guard of the Java launcher after a restart. */
class LauncherSafetyJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (HyperOs4Environment.isVersion4()) return false
        Thread({
            try {
                LauncherSafety.synchronizeStartup(applicationContext, params.extras.getInt("launcher_pid"))
                jobFinished(params, false)
            } catch (e: Exception) {
                logw("MonoIcon.Launcher", "Startup check failed: ${e.message}")
                jobFinished(params, true)
            }
        }, "MonoIcon-LauncherStartup").start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
