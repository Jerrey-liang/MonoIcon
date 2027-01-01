package com.jerrey.monoicon

import android.app.Application
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.hook.HyperOs4ThemeJob
import com.jerrey.monoicon.logging.LogStore
import com.jerrey.monoicon.logging.loge
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.ui.settings.LauncherIconPreference
import com.jerrey.monoicon.ui.settings.PredictiveBackPreference
import com.jerrey.monoicon.ui.settings.UiPreferences

/**
 * Process entry point for the MonoIcon settings UI.
 *
 * Exists so logging is running before any Activity, Service or Compose code
 * touches it. Without this the first entries a user would want — configuration
 * load, the Activity coming up — would be produced before there was anywhere
 * to put them.
 *
 * The launcher and SystemUI processes never see this class: LSPosed loads the
 * module APK into them directly, without going through [Application]. Those
 * processes keep a bounded diagnostic tail and report it through HookDiagnostics.
 */
class MonoIconApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Android loads both XML files asynchronously until the first value is read.
        // Overlap both reads with file logging.
        UiPreferences.localPreferences(this)
        ConfigManager.localPreferences(this)
        val fileLogReady = LogStore.install(this)
        logi(TAG, "MonoIcon v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) debug=${BuildConfig.DEBUG} " +
            "SDK=${android.os.Build.VERSION.SDK_INT} application created (pid ${android.os.Process.myPid()})")
        logi(TAG, "file log ${if (fileLogReady) "ready" else "unavailable — memory only"}")

        installCrashLogger()
        UiPreferences.init(this)
        // Predictive back is enabled in the manifest. Only an opt-out needs the runtime override.
        if (!UiPreferences.state.value.predictiveBack) PredictiveBackPreference.apply(this, false)

        // ConfigManager.init binds the SharedPreferences the launcher hook
        // process reads. Doing it here (idempotent — the settings activity still calls
        // it) means configuration problems are logged from the very start.
        runCatching { ConfigManager.init(this) }
            .onSuccess { logi(TAG, "config initialised") }
            .onFailure { loge(TAG, "config initialisation failed", it) }

        LauncherIconPreference.initialize(this)
        PixelMonetColorEngine.init(this)
        if (HyperOs4Environment.isVersion4()) HyperOs4ThemeJob.initialize(this)
    }

    /**
     * Records an uncaught exception before the process dies.
     *
     * The default handler runs afterwards, so the crash still behaves exactly
     * as it would without us — this only makes sure the reason is on disk and
     * waiting on the log page when the user comes back.
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                loge(TAG, "uncaught exception on '${thread.name}'", throwable)
                LogStore.flushNow()
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private companion object {
        const val TAG = "MonoIcon.App"
    }
}
