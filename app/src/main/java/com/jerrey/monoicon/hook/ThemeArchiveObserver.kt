package com.jerrey.monoicon.hook

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.HandlerThread
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import io.github.libxposed.api.XposedInterface
import android.os.SystemClock
import java.io.File

/** system_server can see theme replacements, including removal during rights validation. */
internal object ThemeArchiveObserver {
    private val directory = File("/data/system/theme")
    private var subscription: ThemeDirectorySubscription? = null

    private val icons = File(directory, "icons")
    private data class Rejection(val directoryInode: Long, val elapsedMillis: Long, val result: String)
    @Volatile private var lastRejection: Rejection? = null

    fun start(api: XposedInterface, classLoader: ClassLoader) {
        if (!HyperOs4Environment.isVersion4()) return
        val thread = HandlerThread("MonoIcon-ThemeEvents", android.os.Process.THREAD_PRIORITY_BACKGROUND)
        thread.start()
        val handler = Handler(thread.looper)
        fun systemContext(): Context {
            val activityThread = Class.forName("android.app.ActivityThread")
            val instance = activityThread.getMethod("currentActivityThread").invoke(null)
            return activityThread.getMethod("getSystemContext").invoke(instance) as Context
        }
        val shortcutSupport = HookRegistry.install("HyperOs4PinnedShortcuts", required = false) {
            HyperOs4ShortcutIcons.install(api, classLoader, ::systemContext)
        }
        fun wake(reason: String, validationResult: String? = null) {
            runCatching {
                HyperOs4SystemEvents.wake(systemContext(), reason, validationResult = validationResult)
            }.onFailure { logw("MonoIcon.Theme", "Theme observer delivery failed: ${it.message}") }
        }
        // SystemUI may restart during a configuration change. Sample the global
        // configuration on our existing worker, independent of either app process.
        val modes = HyperOs4ConfigurationChanges(Resources.getSystem().configuration.uiMode)
        NightModeWatch.poll(handler) {
            val uiMode = Resources.getSystem().configuration.uiMode
            if (modes.refreshReason(uiMode) == HyperOs4ThemeSync.REFRESH_ICONS) {
                HyperOs4ModeBridge.broadcast(systemContext(), uiMode)
            }
        }
        val checkArchive = Runnable {
            val rejection = lastRejection?.takeIf {
                SystemClock.elapsedRealtime() - it.elapsedMillis < 10_000 &&
                    runCatching { android.system.Os.stat(directory.path).st_ino }.getOrNull() == it.directoryInode
            }
            wake(if (rejection != null) HyperOs4ThemeSync.VALIDATION else HyperOs4ThemeSync.CHECK, rejection?.result)
        }
        val checkLarge = Runnable { wake(HyperOs4ThemeSync.LARGE) }
        val retryShortcuts = Runnable { HyperOs4ShortcutIcons.cache.reload(icons, retryOnFailure = false) }
        val readShortcuts = Runnable {
            handler.removeCallbacks(retryShortcuts)
            if (!HyperOs4ShortcutIcons.cache.reload(icons, retryOnFailure = true)) {
                handler.postDelayed(retryShortcuts, 300)
            }
        }
        fun largeChanged() {
            handler.removeCallbacks(checkLarge)
            handler.postDelayed(checkLarge, 900)
        }
        fun changed() {
            if (shortcutSupport) {
                // A single replacement can emit create, move and close events in succession.
                handler.removeCallbacks(retryShortcuts)
                handler.removeCallbacks(readShortcuts)
                handler.postDelayed(readShortcuts, 100)
            }
            handler.removeCallbacks(checkArchive)
            handler.postDelayed(checkArchive, 1200)
        }
        // Record a vendor rejection only for the exact, self-identified archive. The stock
        // result and any exception always propagate to ThemeReceiver. Some ROMs lack this API.
        runCatching {
            val manager = classLoader.loadClass("miui.drm.DrmManager")
            for (method in manager.declaredMethods.filter {
                it.name == "isLegal" && it.parameterTypes.getOrNull(1) == File::class.java &&
                    it.returnType.name == "miui.drm.DrmManager\$DrmResult"
            }) {
                HookRegistry.intercept(api, method) { call ->
                    val result = call.proceed()
                    runCatching {
                        if (call.getArg(1) == icons && result is Enum<*> && result.name != "DRM_SUCCESS" &&
                            icons.length() in 1..ThemeIconZip.MAX_ARCHIVE && ThemeIconZip.isManaged(icons)) {
                            lastRejection = Rejection(android.system.Os.stat(directory.path).st_ino,
                                SystemClock.elapsedRealtime(), result.name)
                            changed()
                        }
                    }
                    result
                }
            }
        }.onFailure { logw("MonoIcon.Theme", "Vendor validation reporting unavailable: ${it.message}") }
        handler.post {
            runCatching {
                if (subscription != null) return@runCatching
                subscription = ThemeDirectorySubscription(directory, handler, ::changed, ::largeChanged)
                    .also(ThemeDirectorySubscription::start)
                if (shortcutSupport) readShortcuts.run()
            }.onFailure { logw("MonoIcon.Theme", "Theme observer unavailable: ${it.message}") }
        }
    }
}
