package com.jerrey.monoicon

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.jerrey.monoicon.hook.HyperOs4ThemeSync
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.ui.MonoIconApp
import com.jerrey.monoicon.ui.screens.LocalWallpaperPreview
import com.jerrey.monoicon.ui.settings.InstalledAppsPermission
import com.jerrey.monoicon.ui.wrapLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Single-activity entry point for the MonoIcon configuration UI.
 *
 * This activity opens from the launcher alias and from LSPosed. The actual icon processing
 * runs in the HyperOS Launcher / SystemUI processes via LSPosed hooks
 * ([com.jerrey.monoicon.hook.IconThemeHook]).
 *
 * When the module APK is loaded by LSPosed, the hook class
 * is instantiated in those processes independently of this activity.
 */
class ModuleSettingsActivity : ComponentActivity() {
    private val wallpaperPreviewOwner = Any()
    private var firstResume = true
    private var installedAppsGranted by mutableStateOf(false)
    private val installedAppsRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        installedAppsGranted = InstalledAppsPermission.isGranted(this)
    }

    /**
     * Applies the UI language before the activity is created, so both our own
     * string tables and framework-provided strings (toasts, dialogs) match the
     * selection made in 模块设置 → 语言.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapLocale(newBase, ConfigManager.languageFromPrefs(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logi(TAG, "ModuleSettingsActivity onCreate (recreated=${savedInstanceState != null})")
        // Bind the module-process SharedPreferences so the UI
        // switch writes the same file the launcher hook process reads.
        ConfigManager.init(applicationContext)
        // The settings theme derives its seed from this engine, and the engine
        // returns its hard-coded fallback until it has a Context. It is initialised
        // by the launcher-side hooks, which never run in this process, so without
        // this call the UI palette is always the fallback blue and never the
        // wallpaper's colour.
        PixelMonetColorEngine.init(applicationContext)
        // Request the wallpaper surface behind the settings window so live wallpapers stay capturable.
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        enableEdgeToEdge()
        // The first composition may restore a permission-protected app detail page.
        installedAppsGranted = InstalledAppsPermission.isGranted(this)
        val preview: (Boolean) -> Unit = { active ->
            WallpaperSourceRepository.setPreviewActive(wallpaperPreviewOwner, active)
        }
        setContent {
            CompositionLocalProvider(LocalWallpaperPreview provides preview) {
                MonoIconApp(
                    canCustomizeAppIcons = installedAppsGranted,
                    onRequestInstalledAppsPermission = ::requestInstalledAppsPermission,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = applicationContext
        val returning = !firstResume
        firstResume = false
        if (returning) installedAppsGranted = InstalledAppsPermission.isGranted(this)
        lifecycleScope.launch(Dispatchers.IO) {
            // Reuse the application's initial color request. Recheck on return from system settings.
            WallpaperSourceRepository.refreshColorsOnResume(force = returning)
            com.jerrey.monoicon.safety.LauncherSafety.refresh(app)
            if (HyperOs4Environment.isSupported(app) &&
                (ConfigManager.xposedService() != null || !ConfigManager.isEnabledFromUi())) {
                HyperOs4ThemeSync.enqueue(app, if (HyperOs4ThemeSync.needsReconcile(app))
                    HyperOs4ThemeSync.SCAN else HyperOs4ThemeSync.LARGE)
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        val preferences = getSharedPreferences(PERMISSION_PREFS, MODE_PRIVATE)
        if (preferences.getBoolean(INSTALLED_APPS_REQUEST_HANDLED, false) ||
            !InstalledAppsPermission.requiresRuntimeGrant(this)) return
        preferences.edit { putBoolean(INSTALLED_APPS_REQUEST_HANDLED, true) }
        if (!installedAppsGranted) installedAppsRequest.launch(InstalledAppsPermission.NAME)
    }

    private fun requestInstalledAppsPermission() {
        if (shouldShowRequestPermissionRationale(InstalledAppsPermission.NAME)) {
            installedAppsRequest.launch(InstalledAppsPermission.NAME)
        } else {
            InstalledAppsPermission.openSettings(this)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WallpaperSourceRepository.onPreviewFocus()
    }

    override fun onDestroy() {
        logi(TAG, "ModuleSettingsActivity onDestroy (finishing=$isFinishing)")
        super.onDestroy()
    }

    private companion object {
        const val TAG = "MonoIcon.App"
        const val PERMISSION_PREFS = "permission_requests"
        const val INSTALLED_APPS_REQUEST_HANDLED = "installedAppsRequestHandled"
    }
}
