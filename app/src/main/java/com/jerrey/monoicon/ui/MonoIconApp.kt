package com.jerrey.monoicon.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.ui.liquid.LiquidOverlayHost
import com.jerrey.monoicon.ui.liquid.ProvideLiquidEnvironment
import com.jerrey.monoicon.ui.screens.SettingsScreen
import com.jerrey.monoicon.ui.settings.AppUpdateChecker
import com.jerrey.monoicon.ui.settings.InstalledAppsPermission
import com.jerrey.monoicon.ui.settings.rememberUiSettings
import com.jerrey.monoicon.ui.theme.MonoIconTheme
import com.jerrey.monoicon.ui.theme.paletteStyleForVariant

/**
 * Root composable for the MonoIcon configuration UI.
 *
 * Keeps icon rendering preferences in ConfigManager and observes the manager's
 * separate theme, scale and update preferences.
 */
@Composable
fun MonoIconApp(
    canCustomizeAppIcons: Boolean = InstalledAppsPermission.isGranted(LocalContext.current),
    onRequestInstalledAppsPermission: (() -> Unit)? = null,
) {
    val settings = rememberUiSettings()
    val context = LocalContext.current
    LaunchedEffect(context) {
        withFrameNanos { }
        AppUpdateChecker.check(context)
    }
    val systemDensity = LocalDensity.current
    var variant by remember { mutableStateOf(ConfigManager.getVariantIdFromUi()) }
    val seedColor = if (settings.keyColor != 0) settings.keyColor else managerSeedColor()

    MonoIconTheme(
        seedColor = seedColor,
        paletteStyle = paletteStyleForVariant(variant),
        darkTheme = isSystemInDarkTheme(),
    ) {
        ProvideLiquidEnvironment {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    systemDensity.density * settings.pageScale,
                    systemDensity.fontScale,
                ),
            ) {
                LiquidOverlayHost {
                    SettingsScreen(
                        variant = variant,
                        onVariantChange = { variant = it },
                        canCustomizeAppIcons = canCustomizeAppIcons,
                        onRequestInstalledAppsPermission = onRequestInstalledAppsPermission,
                    )
                }
            }
        }
    }
}

/** Preview images, loading progress and individual icon adjustments don't recolour the app. */
@Composable
private fun managerSeedColor(): Int {
    val mode by ConfigManager.wallpaperColorMode.collectAsState()
    return if (mode == WallpaperColorMode.CUSTOM) {
        val colors = ConfigManager.customIconColors.collectAsState()
        remember(colors) { derivedStateOf { colors.value.seed } }.value
    } else {
        val wallpaper = WallpaperSourceRepository.state.collectAsState()
        remember(wallpaper, mode) { derivedStateOf { wallpaper.value.seedColor(mode) } }.value
    }
}
