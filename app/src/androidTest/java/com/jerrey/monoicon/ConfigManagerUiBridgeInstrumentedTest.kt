package com.jerrey.monoicon

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.cache.CacheManager
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.DrawerExperiments
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.AppIconOverridesCodec
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.HyperOsPreinstalledApps
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.config.IconSourceGroup
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.config.legacyIconSourceChain
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.theme.render.IconShape
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.color.dynamic.CustomIconColors
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The theme renderer uses the same getters as in-process icon rendering. */
@RunWith(AndroidJUnit4::class)
class ConfigManagerUiBridgeInstrumentedTest {
    private lateinit var local: SharedPreferences
    private lateinit var remote: SharedPreferences
    private val saved = mutableMapOf<String, Any?>()
    private val listeners = mutableListOf<(String?) -> Unit>()
    private var savedListeners = emptySet<(String?) -> Unit>()

    @Before
    fun isolateConfiguration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        local = context.getSharedPreferences("config_bridge_local_test", Context.MODE_PRIVATE)
        remote = context.getSharedPreferences("config_bridge_remote_test", Context.MODE_PRIVATE)
        local.edit().clear().commit()
        remote.edit().clear().commit()
        // Application registers theme synchronization in production. Preference
        // assertions must never publish the test values to the user's launcher.
        savedListeners = configListeners().toSet()
        configListeners().clear()
        for (name in listOf("fallbackPrefs", "uiRemotePrefs", "remotePrefsProvider")) {
            saved[name] = field(name).get(null)
            field(name).set(null, if (name == "fallbackPrefs") local else null)
        }
        saved["service"] = serviceState().value
        serviceState().value = null
        refreshWallpaperColorSettings()
    }

    @After
    fun restoreConfiguration() {
        listeners.forEach(ConfigManager::removeOnConfigChangedListener)
        saved.forEach { (name, value) ->
            if (name == "service") serviceState().value = value else field(name).set(null, value)
        }
        refreshWallpaperColorSettings()
        configListeners().addAll(savedListeners)
        local.edit().clear().commit()
        remote.edit().clear().commit()
    }

    @Test
    fun drawerExperimentsReconcileIndependentlyWithoutTriggeringThemeSync() {
        val changes = mutableListOf<String?>()
        listen { changes += it }
        assertEquals(DrawerExperiments(), ConfigManager.drawerExperimentsFromUi())
        ConfigManager.setDrawerPrewarm(true)
        remote.edit().putBoolean(DrawerExperiments.SUGGESTIONS, true).commit()
        bindRemote()
        assertEquals(DrawerExperiments(true, true), ConfigManager.drawerExperimentsFromUi())
        assertTrue(remote.getBoolean(DrawerExperiments.PREWARM, false))
        assertTrue(local.getBoolean(DrawerExperiments.SUGGESTIONS, false))
        ConfigManager.setDrawerSuggestions(false)
        assertEquals(DrawerExperiments(prewarm = true), ConfigManager.drawerExperimentsFromUi())
        assertFalse(remote.getBoolean(DrawerExperiments.SUGGESTIONS, true))
        assertTrue(changes.isEmpty())
    }

    @Test
    fun verboseSwitchSurvivesBindingWithoutNotifyingIconConsumers() {
        val previous = LogcatLogger.isDebugEnabled
        val changes = mutableListOf<String?>()
        listen { changes += it }
        try {
            ConfigManager.setVerboseLogging(false)
            assertFalse(LogcatLogger.isDebugEnabled)
            assertFalse(local.getBoolean("verbose_logging", true))
            bindRemote()
            assertFalse(remote.getBoolean("verbose_logging", true))
            ConfigManager.setVerboseLogging(true)
            assertTrue(LogcatLogger.isDebugEnabled)
            assertTrue(remote.getBoolean("verbose_logging", false))
            assertTrue(local.getBoolean("verbose_logging", false))
            assertTrue(changes.isEmpty())
        } finally {
            LogcatLogger.setDebugEnabled(previous)
        }
    }

    @Test
    fun sharedRendererReadsUiSettingsBeforeHookInitialization() {
        local.edit()
            .putBoolean("enabled", false)
            .putBoolean("lawnicons_enabled", false)
            .putBoolean("circle_icons", true)
            .putBoolean("notification_icons", false)
            .putString("variant_id", "expressive")
            .putString("theme_id", "test_theme")
            .commit()

        assertFalse(ConfigManager.isEnabled())
        assertFalse(IconSource.LAWNICONS in ConfigManager.getEffectiveIconStyle(null).sourceChain.enabled)
        assertTrue("legacy notification opt-out no longer disables app icons", ConfigManager.isNotificationIconsEnabled())
        assertTrue(ConfigManager.isNotificationIconsEnabledFromUi())
        assertEquals(IconShape.CIRCLE, ConfigManager.iconShape())
        assertEquals("expressive", ConfigManager.getVariantId())
        assertEquals("test_theme", ConfigManager.getThemeId())

        // Hook processes always use their own remote source, even if UI state exists.
        remote.edit().putString("variant_id", "vibrant").commit()
        val hookProvider: () -> SharedPreferences? = { remote }
        field("remotePrefsProvider").set(null, hookProvider)
        assertEquals("vibrant", ConfigManager.getVariantId())
        assertEquals("expressive", ConfigManager.getVariantIdFromUi())
    }

    @Test
    fun ordinaryMasterSwitchCannotClearPersistentSafetyLatch() {
        field("uiRemotePrefs").set(null, remote)
        ConfigManager.setSafetyBlocked(true)
        assertTrue(local.getBoolean("safety_blocked", false))
        assertTrue(remote.getBoolean("safety_blocked", false))
        ConfigManager.setEnabled(true)
        assertFalse(ConfigManager.isEnabledFromUi())
        ConfigManager.setSafetyBlocked(false)
        assertTrue(ConfigManager.isEnabledFromUi())
    }

    @Test
    fun geometrySlidersMigrateLegacyAndReplayOfflineIntegerPreferences() {
        local.edit().putBoolean("circle_icons", true).commit()
        assertEquals(100, ConfigManager.getIconRoundnessPercentFromUi())
        assertEquals(0, ConfigManager.getIconSizePercentFromUi())
        ConfigManager.setIconRoundnessPercent(37)
        ConfigManager.setIconSizePercent(64)
        val reconcile = ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }
        remote.edit().putBoolean("circle_icons", false).commit()
        reconcile.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        assertEquals(37, remote.getInt("icon_roundness_percent", -1))
        assertEquals(64, remote.getInt("icon_size_percent", -1))
        assertEquals(37, ConfigManager.getIconRoundnessPercent())
        ConfigManager.setIconRoundnessPercent(-10)
        ConfigManager.setIconSizePercent(200)
        assertEquals(0, ConfigManager.getIconRoundnessPercentFromUi())
        assertEquals(100, ConfigManager.getIconSizePercentFromUi())
    }

    @Test
    fun everyOnlineSetterMirrorsLocallyBeforeNotifyingExporters() {
        field("uiRemotePrefs").set(null, remote)
        val observed = mutableListOf<String>()
        listen { key ->
            if (key != null) {
                assertEquals("local and remote must agree before export", remote.all[key], local.all[key])
                assertFalse(local.getStringSet("pending_remote_keys", emptySet())!!.contains(key))
                observed += key
            }
        }

        ConfigManager.setEnabled(false)
        ConfigManager.setThemeId("test_theme")
        ConfigManager.setVariantId("  EXPRESSIVE  ")
        val chain = IconSourceChain.DEFAULT.move(IconSource.PERFECT_ICONS, -1)
        ConfigManager.setDefaultIconSourceChain(chain)
        ConfigManager.setAppIconOverrides("app.disabled", AppIconOverrides(chain.withEnabled(IconSource.PERFECT_ICONS, false)))
        ConfigManager.setColorEngineId(" MATERIAL_3 ")
        ConfigManager.setCircleIconsEnabled(true)
        ConfigManager.setGeneratedArtworkRoundnessPercent(42)
        ConfigManager.setGeneratedArtworkFollowIconRoundness(true)
        ConfigManager.setNotificationIconsEnabled(false)
        ConfigManager.setLanguage("zh")

        assertEquals(
            listOf("enabled", "theme_id", "variant_id", "default_icon_source_chain", "app_icon_overrides", "color_engine_id", "circle_icons", "generated_artwork_roundness_percent", "generated_artwork_follow_icon_roundness", "notification_icons", "ui_language"),
            observed,
        )
        assertEquals("expressive", local.getString("variant_id", null))
        assertFalse(local.getBoolean("enabled", true))
        assertTrue(local.getBoolean("circle_icons", false))
        assertEquals(chain.encode(), local.getString(ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN, null))
        assertEquals(chain.withEnabled(IconSource.PERFECT_ICONS, false),
            ConfigManager.getAppIconOverridesFromUi("app.disabled").sourceChain)
        assertEquals("material_3", ConfigManager.getColorEngineId())
        assertTrue("legacy setter migrates notification icons to enabled", local.getBoolean("notification_icons", false))
        assertEquals("test_theme", local.getString("theme_id", null))
        assertEquals("zh", local.getString("ui_language", null))
    }

    @Test
    fun generatedArtworkAppearanceClampsPersistsAndResolvesPerAppOverrides() {
        assertFalse(ConfigManager.getArtworkCutoutFromUi())
        ConfigManager.setArtworkCutout(true)
        assertTrue(ConfigManager.getEffectiveIconStyleFromUi(null).artworkCutout)
        assertEquals(0, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi())
        assertFalse(ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi())
        ConfigManager.setIconRoundnessPercent(40)
        ConfigManager.setGeneratedArtworkRoundnessPercent(130)
        ConfigManager.setGeneratedArtworkFollowIconRoundness(true)
        assertEquals(100, ConfigManager.getGeneratedArtworkRoundnessPercentFromUi())
        assertTrue(ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi())
        assertEquals(0.35f, ConfigManager.getEffectiveIconStyleFromUi(null).generatedArtworkRadiusFraction, 0.0001f)

        val pkg = "com.example.artwork"
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(
            roundnessPercent = 80,
            generatedArtworkRoundnessPercent = -20,
            generatedArtworkFollowIconRoundness = false,
            artworkCutout = false,
        ))
        val effective = ConfigManager.getEffectiveIconStyleFromUi(pkg)
        assertEquals(0, effective.generatedArtworkRoundnessPercent)
        assertFalse(effective.generatedArtworkFollowIconRoundness)
        assertFalse(effective.artworkCutout)
        assertEquals(0f, effective.generatedArtworkRadiusFraction, 0f)
        assertTrue(ConfigManager.getAppIconOverridesFromUi(pkg).hasOverrides)

        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        assertEquals(local.all["generated_artwork_roundness_percent"],
            remote.all["generated_artwork_roundness_percent"])
        assertEquals(local.all["generated_artwork_follow_icon_roundness"],
            remote.all["generated_artwork_follow_icon_roundness"])
        assertTrue(remote.getBoolean(ConfigManager.KEY_ARTWORK_CUTOUT, false))
        assertFalse(ConfigManager.getEffectiveIconStyleFromUi(pkg).artworkCutout)
    }

    @Test
    fun firstCutoutEnableStoresSolidFillBeforeSyncAndRestoresItAfterToggling() {
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        val key = ConfigManager.KEY_ARTWORK_CUTOUT_TARGET
        assertFalse(ConfigManager.getArtworkCutoutFromUi())
        assertEquals(solid, ConfigManager.getArtworkCutoutTargetFromUi())
        assertFalse(local.contains(key))
        ConfigManager.setArtworkCutout(true)
        assertEquals(solid.id, local.getString(key, null))
        bindRemote()
        assertEquals(solid.id, remote.getString(key, null))
        ConfigManager.setArtworkCutout(false)
        assertEquals(null, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        ConfigManager.setArtworkCutout(true)
        assertEquals(solid, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
    }

    @Test
    fun enablingOfflineDoesNotReplaceAnExistingRemoteEffectWithTheDefault() {
        val target = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
        val key = ConfigManager.KEY_ARTWORK_CUTOUT_TARGET
        remote.edit().putString(key, target.id).putInt(ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY, 32).commit()
        val observed = mutableListOf<String?>()
        listen { observed += it }
        ConfigManager.setArtworkCutout(true)
        assertEquals(listOf(ConfigManager.KEY_ARTWORK_CUTOUT), observed)
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        bindRemote()
        assertEquals(target, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        assertEquals(32, ConfigManager.getArtworkCutoutTransparencyFromUi())
        assertEquals(target.id, local.getString(key, null))
        assertEquals(target.id, remote.getString(key, null))
    }

    @Test
    fun offlineAppSwitchRespectsAnOlderWallpaperOnlyStoreOnFirstBind() {
        remote.edit().putBoolean(ConfigManager.KEY_ARTWORK_CUTOUT, true).commit()
        val pkg = "app.offline"
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(artworkCutout = true))
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        bindRemote()
        assertEquals(ArtworkCutoutTarget.WALLPAPER, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        assertEquals(ArtworkCutoutTarget.WALLPAPER.id, remote.getString(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET, null))
    }

    @Test
    fun legacyCutoutWithoutATargetKeepsWallpaperUntilAnotherEffectIsSelected() {
        val wallpaper = ArtworkCutoutTarget.WALLPAPER
        val pkg = "app.legacy"
        val custom = AppIconOverrides(artworkCutout = true)
        local.edit().putString("app_icon_overrides", AppIconOverridesCodec.encode(mapOf(pkg to custom))).commit()
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        assertFalse(local.contains(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET))
        local.edit().putBoolean(ConfigManager.KEY_ARTWORK_CUTOUT, true).commit()
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides())
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        ConfigManager.setArtworkCutout(false)
        ConfigManager.setArtworkCutout(true)
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        ConfigManager.setAppIconOverrides(pkg, custom)
        ConfigManager.setArtworkCutoutTarget(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
    }

    @Test
    fun offlineCutoutTargetSurvivesBindingAndKeepsExplicitWallpaperChoice() {
        val pkg = "app.custom"
        val key = ConfigManager.KEY_ARTWORK_CUTOUT_TARGET
        val wallpaper = ArtworkCutoutTarget.WALLPAPER
        val background = ArtworkCutoutTarget.ICON_BACKGROUND
        remote.edit().putString(key, wallpaper.id).putBoolean(ConfigManager.KEY_ARTWORK_CUTOUT, true).commit()
        // The remote store is still disconnected and this device has no local choice.
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, ConfigManager.getArtworkCutoutTargetFromUi())
        val observed = mutableListOf<String?>()
        listen { observed += it }
        ConfigManager.setArtworkCutoutTarget(background)
        assertEquals(listOf(key), observed)
        assertFalse(ConfigManager.getArtworkCutoutFromUi())
        val custom = AppIconOverrides(artworkCutoutTarget = wallpaper)
        ConfigManager.setAppIconOverrides(pkg, custom)
        bindRemote()
        assertEquals(background.id, remote.getString(key, null))
        assertEquals(background, ConfigManager.getEffectiveIconStyleFromUi(null).activeCutout)
        assertEquals(custom, ConfigManager.getAppIconOverridesFromUi(pkg))
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides())
        assertEquals(background, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        ConfigManager.setArtworkCutoutTarget(wallpaper)
        assertEquals(wallpaper.id, remote.getString(key, null))
        assertEquals(wallpaper.id, local.getString(key, null))
    }

    @Test
    fun cutoutTransparencyClampsAndSyncsOfflineEditsWithoutLosingIndependentInheritance() {
        val pkg = "app.custom"
        val key = ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY
        val target = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
        assertEquals(50, ConfigManager.getArtworkCutoutTransparencyFromUi())
        local.edit().putString(key, "bad").commit()
        assertEquals(50, ConfigManager.getEffectiveIconStyleFromUi(null).artworkCutoutTransparency)
        remote.edit().putInt(key, 31).putBoolean(ConfigManager.KEY_ARTWORK_CUTOUT, true)
            .putString(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET, target.id).commit()
        val observed = mutableListOf<String?>()
        listen { observed += it }
        ConfigManager.setArtworkCutoutTransparency(-5)
        assertEquals(listOf(key), observed)
        assertEquals(0, local.getInt(key, -1))
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(artworkCutoutTransparency = 125))
        bindRemote()
        assertEquals(0, remote.getInt(key, -1))
        assertEquals(target, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        assertEquals(100, ConfigManager.getEffectiveIconStyleFromUi(pkg).artworkCutoutTransparency)
        ConfigManager.setArtworkCutoutTransparency(64)
        assertEquals(64, local.getInt(key, -1))
        assertEquals(64, remote.getInt(key, -1))
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        ConfigManager.setArtworkCutoutTarget(solid)
        assertEquals(solid.id, local.getString(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET, null))
        assertEquals(solid.id, remote.getString(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET, null))
        assertEquals(solid, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        assertEquals(100, ConfigManager.getEffectiveIconStyleFromUi(pkg).artworkCutoutTransparency)
        ConfigManager.setArtworkCutoutTarget(target)
        assertEquals(target, ConfigManager.getEffectiveIconStyleFromUi(pkg).activeCutout)
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides())
        assertEquals(64, ConfigManager.getEffectiveIconStyleFromUi(pkg).artworkCutoutTransparency)
    }

    @Test
    fun delayedServiceBindPreservesOfflineEditsAndMirrorsExistingRemoteValues() {
        local.edit().putBoolean("circle_icons", true).putString("theme_id", "local_theme").commit()
        remote.edit().putBoolean("circle_icons", false).putString("variant_id", "tonal_spot").commit()
        ConfigManager.setVariantId("expressive")
        assertTrue(local.getStringSet("pending_remote_keys", emptySet())!!.contains("variant_id"))

        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }
            .invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)

        assertEquals("expressive", ConfigManager.getVariantId())
        assertEquals("expressive", remote.getString("variant_id", null))
        assertFalse("existing framework values take precedence over an old local mirror", local.getBoolean("circle_icons", true))
        assertEquals("local_theme", remote.getString("theme_id", null))
        assertTrue(local.getStringSet("pending_remote_keys", emptySet())!!.isEmpty())
        assertTrue(local.getBoolean("notification_icons", false))
        assertTrue(remote.getBoolean("notification_icons", false))
    }

    @Test
    fun customPaletteSwitchIsAtomicAndOfflineRolesSurviveRebinding() {
        val mode = ConfigManager.KEY_WALLPAPER_COLOR_MODE
        val palette = ConfigManager.KEY_CUSTOM_ICON_COLORS
        val observed = mutableListOf<String?>()
        listen { observed += it }
        val custom = CustomIconColors(0xffbb6699.toInt(), darkForeground = 0xff111111.toInt())
        remote.edit().putString(mode, "root_only").putString(palette, CustomIconColors().encode()).commit()
        ConfigManager.setCustomIconColors(custom)
        assertEquals(listOf(palette), observed)
        assertEquals(WallpaperColorMode.CUSTOM, ConfigManager.wallpaperColorMode.value)
        assertEquals(custom, ConfigManager.customIconColors.value)
        assertTrue(local.getStringSet("pending_remote_keys", emptySet()).orEmpty().containsAll(setOf(mode, palette)))
        bindRemote()
        refreshWallpaperColorSettings()
        assertEquals("custom", remote.getString(mode, null))
        assertEquals(custom.encode(), remote.getString(palette, null))
        ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_ONLY)
        assertEquals(custom, ConfigManager.customIconColors.value)
        val updated = custom.copy(lightBackground = 0xffeeeeee.toInt())
        ConfigManager.setCustomIconColors(updated)
        assertEquals(updated, ConfigManager.getWallpaperColorSettings().customColors)
        assertEquals(updated.encode(), remote.getString(palette, null))
        assertEquals("custom", remote.getString(mode, null))
        assertTrue(local.getStringSet("pending_remote_keys", emptySet()).orEmpty().isEmpty())
    }

    @Test
    fun wallpaperColorModeSurvivesOfflineWritesAndDelayedServiceBind() {
        val key = ConfigManager.KEY_WALLPAPER_COLOR_MODE
        val observed = mutableListOf<String?>()
        listen { observed += it }
        assertEquals(WallpaperColorMode.SYSTEM_ONLY, ConfigManager.getWallpaperColorMode())

        remote.edit().putString(key, WallpaperColorMode.ROOT_ONLY.id).commit()
        ConfigManager.setWallpaperColorMode(WallpaperColorMode.SYSTEM_FIRST)
        assertEquals(listOf(key), observed)
        assertEquals(WallpaperColorMode.SYSTEM_FIRST, ConfigManager.wallpaperColorMode.value)
        assertEquals(WallpaperColorMode.SYSTEM_FIRST.id, local.getString(key, null))
        assertTrue(key in local.getStringSet("pending_remote_keys", emptySet()).orEmpty())

        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        refreshWallpaperColorSettings()
        assertEquals(WallpaperColorMode.SYSTEM_FIRST.id, remote.getString(key, null))
        assertEquals(WallpaperColorMode.SYSTEM_FIRST, ConfigManager.wallpaperColorMode.value)
        assertFalse(key in local.getStringSet("pending_remote_keys", emptySet()).orEmpty())

        ConfigManager.setColorEngineId("android_wallpaper")
        assertEquals("android_wallpaper", local.getString(ConfigManager.KEY_COLOR_ENGINE_ID, null))
        assertEquals("android_wallpaper", remote.getString(ConfigManager.KEY_COLOR_ENGINE_ID, null))
        assertEquals("android_wallpaper", ConfigManager.getWallpaperColorSettings().engine.id)
    }

    @Test
    fun listenerFailuresAreIsolatedAndUnregistrationStopsCallbacks() {
        val observed = mutableListOf<String?>()
        listen { error("one failing consumer") }
        val listener: (String?) -> Unit = { observed += it }
        listen(listener)
        ConfigManager.setEnabled(false)
        ConfigManager.removeOnConfigChangedListener(listener)
        ConfigManager.setEnabled(true)
        assertEquals(listOf("enabled"), observed)
    }

    @Test
    fun offlinePackageEditsMergeWithLegacyRemoteExclusionsAndExplicitResets() {
        val global = IconSourceChain.DEFAULT.withEnabled(IconSource.LAWNICONS, false)
        val onlyPack = IconSourceChain(listOf(IconSource.LAWNICONS))
        ConfigManager.setDefaultIconSourceChain(global)
        ConfigManager.setAppIconOverrides("app.offline/.Main", AppIconOverrides(onlyPack))
        ConfigManager.setAppIconOverrides("app.reset", AppIconOverrides())
        ConfigManager.setColorEngineId("material_3")
        remote.edit().putStringSet("lawnicons_disabled_packages", setOf("app.remote", "app.reset")).commit()
        bindRemote()

        assertEquals(onlyPack, ConfigManager.getEffectiveIconStyle("app.offline").sourceChain)
        assertEquals(legacyIconSourceChain("native_generated"), ConfigManager.getAppIconOverridesFromUi("app.remote").sourceChain)
        assertFalse(ConfigManager.getAppIconOverridesFromUi("app.reset").hasOverrides)
        assertEquals(global, ConfigManager.getEffectiveIconStyle("app.reset").sourceChain)
        assertEquals(setOf("app.remote", "app.offline"),
            AppIconOverridesCodec.decode(remote.getString("app_icon_overrides", "").orEmpty()).keys)
        assertFalse(remote.contains("lawnicons_disabled_packages"))
        assertFalse(local.contains("pending_app_icon_packages"))
        assertEquals("material_3", remote.getString("color_engine_id", null))
        ConfigManager.setColorEngineId("not_a_supported_engine")
        assertEquals("material_2025", ConfigManager.getColorEngineIdFromUi())
    }

    @Test
    fun borderPreferenceKeepsDefaultAndSurvivesOfflineEditsAndDelayedBinding() {
        assertEquals(1f, ConfigManager.generatedIconBorderRatio, 0f)
        ConfigManager.setGeneratedIconBorderRatio(0.37f)
        assertEquals(37, local.getInt("generated_icon_border_percent", -1))
        remote.edit().putInt("generated_icon_border_percent", 80).commit()
        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        assertEquals(37, remote.getInt("generated_icon_border_percent", -1))
        assertEquals(0.37f, ConfigManager.generatedIconBorderRatio, 0.001f)
        ConfigManager.setGeneratedIconBorderRatio(-1f)
        assertEquals(0f, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f)
        ConfigManager.setGeneratedIconBorderRatio(Float.NaN)
        assertEquals(1f, ConfigManager.getGeneratedIconBorderRatioFromUi(), 0f)
        assertEquals(100, local.getInt("generated_icon_border_percent", -1))
        assertEquals(local.all["generated_icon_border_percent"], remote.all["generated_icon_border_percent"])
    }

    @Test
    fun offlineMainlandChangesMergeIndependentlyAndAnExplicitAppChainCanRevertToItsGroup() {
        val pkg = "com.taobao.taobao"
        val key = ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN
        val regular = IconSourceChain(listOf(IconSource.NATIVE))
        val localMainland = IconSourceChain.MAINLAND_DEFAULT.withEnabled(IconSource.LAWNICONS, true)
            .move(IconSource.LAWNICONS, -4)
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getInheritedIconStyleFromUi("$pkg/Main").sourceChain)
        assertFalse(local.contains(key))
        ConfigManager.setMainlandIconSourceChain(localMainland)
        assertEquals(localMainland, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getEffectiveIconStyleFromUi("com.microsoft.emmx").sourceChain)
        remote.edit().putString(key, IconSourceChain.MAINLAND_DEFAULT.encode())
            .putString(ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN, regular.encode()).commit()
        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        for (prefs in listOf(local, remote)) {
            assertEquals(regular.encode(), prefs.getString(ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN, null))
            assertEquals(localMainland.encode(), prefs.getString(key, null))
        }
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(regular))
        assertEquals(regular, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
        assertEquals(localMainland, ConfigManager.getInheritedIconStyleFromUi(pkg).sourceChain)
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides())
        assertEquals(localMainland, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
        remote.edit().putString(key, "invalid").commit()
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getMainlandIconSourceChainFromUi())
        assertEquals(regular, ConfigManager.getDefaultIconSourceChainFromUi())
    }

    @Test
    fun pendingGameEditsSurviveRemoteMergeAndResetRestoresTheSameGroupForEveryRegion() {
        val key = ConfigManager.KEY_GAME_ICON_SOURCE_CHAIN
        val china = "com.tencent.tmgp.pubgmhd"
        val overseas = "com.tencent.ig"
        val disabled = IconSourceChain(emptySet())
        val custom = IconSourceChain(listOf(IconSource.NATIVE))
        val regional = IconSourceChain(listOf(IconSource.PERFECT_ICONS))
        assertEquals(IconSourceChain.GAME_DEFAULT, ConfigManager.getGameIconSourceChainFromUi())
        assertFalse(local.contains(key))
        ConfigManager.setGameIconSourceChain(disabled)
        remote.edit().putString(key, IconSourceChain.GAME_DEFAULT.encode())
            .putString(ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN, regional.encode()).commit()
        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
        for (prefs in listOf(local, remote)) {
            assertEquals(disabled.encode(), prefs.getString(key, null))
            assertEquals(regional.encode(), prefs.getString(ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN, null))
        }
        for (pkg in listOf(china, overseas)) {
            assertEquals(IconSourceGroup.GAME, ConfigManager.getIconSourceGroupFromUi("$pkg/.Main"))
            assertEquals(disabled, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
            ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(custom))
            assertEquals(custom, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
            assertEquals(disabled, ConfigManager.getInheritedIconStyleFromUi(pkg).sourceChain)
            ConfigManager.setAppIconOverrides(pkg, AppIconOverrides())
            assertEquals(disabled, ConfigManager.getEffectiveIconStyleFromUi(pkg).sourceChain)
        }
        remote.edit().putString(key, "invalid").commit()
        assertEquals(IconSourceChain.GAME_DEFAULT, ConfigManager.getGameIconSourceChainFromUi())
        assertEquals(regional, ConfigManager.getMainlandIconSourceChainFromUi())
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getDefaultIconSourceChainFromUi())
    }

    @Test
    fun removableSystemToolsStayExcludedWhenReinstalledAsDataApps() {
        val tools = listOf(
            "com.xiaomi.scanner", "com.miui.weather2", "com.miui.notes", "com.miui.compass",
            "com.miui.calculator", "com.xiaomi.midrop", "com.android.soundrecorder",
            "com.miui.screenrecorder", "com.miui.gallery", "com.android.deskclock",
            "com.xiaomi.calendar", "com.android.providers.downloads.ui",
        )
        for (pkg in tools + listOf("com.miui.notes.extra", "org.example.notes", "com.xiaomi.example")) {
            val app = ApplicationInfo().apply {
                packageName = pkg
                flags = ApplicationInfo.FLAG_INSTALLED
                sourceDir = "/data/app/~~id/$pkg/base.apk"
            }
            try {
                assertEquals(pkg, pkg !in tools, IconSourceGroups.isNonSystemApp(app))
                IconSourceGroups.observe(pkg, app)
                assertEquals(pkg, pkg !in tools, IconSourceGroups.isNonSystemApp("$pkg/.Main", allowLookup = false))
            } finally {
                IconSourceGroups.invalidate(pkg)
            }
        }
        val incomplete = ApplicationInfo()
        assertFalse(IconSourceGroups.isNonSystemApp(incomplete, "com.miui.notes"))
        assertFalse(IconSourceGroups.isNonSystemApp(incomplete))
        val other = ApplicationInfo().apply { packageName = "org.example.other" }
        assertFalse(IconSourceGroups.isNonSystemApp(other, "org.example.different"))
        for (path in listOf("/system/app", "/system_ext/priv-app", "/product/data-app", "/vendor/app", "/apex")) {
            other.sourceDir = "$path/Tool/base.apk"
            assertFalse(path, IconSourceGroups.isNonSystemApp(other))
        }
        other.sourceDir = "/data/app/Tool/base.apk"
        other.publicSourceDir = "/product/app/Tool/base.apk"
        assertFalse(IconSourceGroups.isNonSystemApp(other))
        other.publicSourceDir = "/productivity/app/Tool/base.apk"
        assertTrue(IconSourceGroups.isNonSystemApp(other))
    }

    @Test
    fun removableListOnlyReadsTheRomsNamedPackageArray() {
        val xml = """
            <resources>
                <string-array name="other"><item>org.example.other</item></string-array>
                <string-array name="removable_apk_list">
                    <item> com.example.romtool </item>
                    <item>com.example.second</item>
                    <item>com.example.second</item>
                    <item></item>
                </string-array>
                <string-array name="removable_apk_path_list"><item>/product/data-app/Tool.apk</item></string-array>
            </resources>
        """.trimIndent()
        assertEquals(setOf("com.example.romtool", "com.example.second"),
            xml.byteInputStream().use(HyperOsPreinstalledApps::readRemovablePackages))
    }

    @Test
    fun solidFillNeedsKnownNonSystemMetadataIndependentOfSourceGroup() {
        for (identity in listOf(null, "", "unknown", "framework:123", "missing.example/.Launcher")) {
            assertFalse(IconSourceGroups.isNonSystemApp(identity, allowLookup = false))
        }
        for (pkg in listOf("com.example.thirdparty", "com.tencent.tmgp.sgame", "com.taobao.taobao")) {
            val app = ApplicationInfo().apply { packageName = pkg }
            try {
                val system = ApplicationInfo.FLAG_SYSTEM
                val updated = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                for (flag in listOf(0, system, updated, system or updated, 0)) {
                    app.flags = flag or ApplicationInfo.FLAG_INSTALLED
                    IconSourceGroups.observe(pkg, app)
                    assertEquals(flag == 0, IconSourceGroups.isNonSystemApp(app))
                    assertEquals(flag == 0, IconSourceGroups.isNonSystemApp("$pkg/.Main", allowLookup = false))
                }
                CacheManager.invalidatePackage(pkg)
                assertFalse(IconSourceGroups.isNonSystemApp(pkg, allowLookup = false))
            } finally {
                IconSourceGroups.invalidate(pkg)
            }
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun platformGameCategoryAndLegacyFlagAreRememberedOnlyUntilThePackageChanges() {
        val pkg = "org.example.newgame"
        val app = ApplicationInfo().apply { packageName = pkg }
        try {
            app.category = ApplicationInfo.CATEGORY_GAME
            assertEquals(IconSourceGroup.GAME, IconSourceGroups.observe(pkg, app))
            assertEquals(IconSourceChain.GAME_DEFAULT,
                ConfigManager.getEffectiveIconStyleFromUi("$pkg/.Main", allowPackageLookup = false).sourceChain)
            app.category = ApplicationInfo.CATEGORY_UNDEFINED
            assertEquals(IconSourceGroup.OTHER, IconSourceGroups.observe(pkg, app))
            app.flags = ApplicationInfo.FLAG_IS_GAME
            assertEquals(IconSourceGroup.GAME, IconSourceGroups.observe(pkg, app))
            assertEquals(IconSourceGroup.GAME, IconSourceGroups.resolve(pkg, allowLookup = false))
            CacheManager.invalidatePackage(pkg)
            assertEquals(IconSourceGroup.OTHER, IconSourceGroups.resolve(pkg, allowLookup = false))
        } finally {
            IconSourceGroups.invalidate(pkg)
        }
    }

    @Test
    fun readingOrBindingFreshPreferencesDoesNotCreateAnExplicitOldOrNewChoice() {
        val key = ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getDefaultIconSourceChainFromUi())
        bindRemote()
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getEffectiveIconStyle(null).sourceChain)
        for (prefs in listOf(local, remote)) {
            assertFalse(prefs.contains(key))
            assertFalse(prefs.contains("default_icon_source_style"))
            assertFalse(prefs.contains("lawnicons_enabled"))
        }
        for ((flag, id) in listOf(true to "lawnicons", false to "native_generated")) {
            remote.edit().putBoolean("lawnicons_enabled", flag).commit()
            assertEquals(legacyIconSourceChain(id), ConfigManager.getDefaultIconSourceChainFromUi())
        }
        for (id in listOf("native", "native_generated", "lawnicons", "generated")) {
            remote.edit().putString("default_icon_source_style", id).commit()
            assertEquals(legacyIconSourceChain(id), ConfigManager.getDefaultIconSourceChainFromUi())
        }
        val reordered = IconSourceChain.DEFAULT.move(IconSource.GENERATED, -2).withEnabled(IconSource.NATIVE, false)
        ConfigManager.setDefaultIconSourceChain(reordered)
        assertEquals(reordered, ConfigManager.getDefaultIconSourceChainFromUi())
        assertEquals(reordered.encode(), remote.getString(key, null))
    }

    @Test
    fun remoteSourcesMigrateIntoBothStoresAndOfflineSourceEditsWinOnRebind() {
        val key = ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN
        local.edit().putString(key, IconSourceChain.DEFAULT.encode()).commit()
        remote.edit().putString("default_icon_source_style", "lawnicons")
            .putBoolean("lawnicons_enabled", false).commit()
        bindRemote()
        val old = requireNotNull(legacyIconSourceChain("lawnicons"))
        for (prefs in listOf(local, remote)) {
            assertEquals(old.encode(), prefs.getString(key, null))
            assertFalse(prefs.contains("default_icon_source_style"))
            assertFalse(prefs.contains("lawnicons_enabled"))
        }
        field("uiRemotePrefs").set(null, null)
        val custom = IconSourceChain(listOf(IconSource.PERFECT_ICONS, IconSource.NATIVE))
        ConfigManager.setDefaultIconSourceChain(custom)
        bindRemote()
        assertEquals(custom, ConfigManager.getDefaultIconSourceChainFromUi())
        assertEquals(custom.encode(), remote.getString(key, null))
    }

    @Test
    fun anOlderRemoteSwitchDoesNotEraseAnExplicitLocalStyleOrGeometry() {
        val pkg = "com.example.legacy"
        local.edit().putString("default_icon_source_style", "generated")
            .putString("app_icon_overrides", AppIconOverridesCodec.encode(mapOf(
                pkg to AppIconOverrides(roundnessPercent = 70),
                "com.example.other" to AppIconOverrides(sizePercent = 25),
            ))).commit()
        remote.edit().putBoolean("lawnicons_enabled", true)
            .putStringSet("lawnicons_disabled_packages", setOf(pkg)).commit()
        bindRemote()
        assertEquals(legacyIconSourceChain("generated"), ConfigManager.getDefaultIconSourceChainFromUi())
        assertEquals(AppIconOverrides(legacyIconSourceChain("native_generated"), roundnessPercent = 70),
            ConfigManager.getAppIconOverridesFromUi(pkg))
        assertEquals(AppIconOverrides(sizePercent = 25), ConfigManager.getAppIconOverridesFromUi("com.example.other"))
    }

    @Test
    fun editsMadeAcrossTheUpgradeReplayTheAlreadyPendingTable() {
        local.edit().putString("app_icon_overrides", "app.first\tnative\t\t45\t")
            .putStringSet("pending_remote_keys", setOf("app_icon_overrides")).commit()
        ConfigManager.setAppIconOverrides("app.second", AppIconOverrides(IconSourceChain.DEFAULT))
        remote.edit().putString("app_icon_overrides", "app.first\tgenerated\t\t10\t").commit()
        bindRemote()
        assertEquals(AppIconOverrides(legacyIconSourceChain("native"), sizePercent = 45),
            ConfigManager.getAppIconOverridesFromUi("app.first"))
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getAppIconOverridesFromUi("app.second").sourceChain)
    }

    @Test
    fun sourceAndPerAppOverridesSurviveOfflineBindingAndResetIndependently() {
        val other = "com.example.other"
        val old = "com.example.old"
        local.edit().putBoolean("lawnicons_enabled", false)
            .putStringSet("lawnicons_disabled_packages", setOf(old, other)).commit()
        val direct = requireNotNull(legacyIconSourceChain("native_generated"))
        assertEquals(direct, ConfigManager.getDefaultIconSourceChainFromUi())
        assertEquals(direct, ConfigManager.getAppIconOverridesFromUi(old).sourceChain)
        val custom = IconSourceChain(listOf(IconSource.PERFECT_ICONS, IconSource.GENERATED))
        ConfigManager.setDefaultIconSourceChain(custom)
        ConfigManager.setIconRoundnessPercent(37)
        ConfigManager.setIconSizePercent(66)
        ConfigManager.setAppIconOverrides("$old/Main",
            ConfigManager.getAppIconOverridesFromUi(old).copy(sizePercent = 0, borderPercent = 0))
        bindRemote()
        assertEquals(custom.encode(), remote.getString(ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN, null))
        assertEquals(local.all["app_icon_overrides"], remote.all["app_icon_overrides"])
        assertEquals(EffectiveIconStyle(direct, 37, 0, 0), ConfigManager.getEffectiveIconStyle("$old/Main"))
        ConfigManager.setAppIconOverrides(old, AppIconOverrides())
        assertFalse(ConfigManager.getAppIconOverridesFromUi(old).hasOverrides)
        assertEquals(EffectiveIconStyle(custom, 37, 66, 100), ConfigManager.getEffectiveIconStyle(old))
        assertEquals(direct, ConfigManager.getAppIconOverridesFromUi(other).sourceChain)
    }

    @Test
    fun savedLegacyGeometryKeepsItsEffectiveSourceUntilTheUserEditsOrResetsIt() {
        val pkg = "com.example.old"
        for (id in listOf("native", "lawnicons", "generated")) {
            local.edit().clear().putStringSet("lawnicons_disabled_packages", setOf(pkg))
                .putString("app_icon_overrides", "$pkg\t$id\t\t42\t").commit()
            val migrated = ConfigManager.getAppIconOverridesFromUi(pkg)
            val expected = legacyIconSourceChain(if (id == "generated") id else "native_generated")
            assertEquals(AppIconOverrides(expected, sizePercent = 42), migrated)
            val geometry = migrated.copy(roundnessPercent = 65)
            ConfigManager.setAppIconOverrides(pkg, geometry)
            assertEquals(expected, ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
            val custom = IconSourceChain(listOf(IconSource.LAWNICONS, IconSource.PERFECT_ICONS))
            ConfigManager.setAppIconOverrides(pkg, geometry.copy(sourceChain = custom))
            assertEquals(custom, ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
            ConfigManager.setAppIconOverrides(pkg, geometry.copy(sourceChain = null))
            assertEquals(IconSourceChain.DEFAULT, ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
            assertEquals(AppIconOverrides(roundnessPercent = 65, sizePercent = 42),
                ConfigManager.getAppIconOverridesFromUi(pkg))
        }
    }

    @Test
    fun drawableAndLargeIconCloneKeepPackageGeometryAndFollowOnlyItsOverrides() {
        val pkg = "com.example.geometry"
        ConfigManager.setIconRoundnessPercent(0)
        ConfigManager.setIconSizePercent(0)
        ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(roundnessPercent = 100, sizePercent = 100))
        val mask = Bitmap.createBitmap(64, 64, Bitmap.Config.ALPHA_8)
        val drawable = ThemedIconBuilder.drawable(ThemedIconBuilder.Recipe(mask, 0, Color.RED,
            MaskStrategy.SOURCE_NATIVE, identity = "$pkg/Main")).drawable
        val clone = drawable.forLargeIcon(200, 200).constantState.newDrawable()
        fun draw(): Bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
            clone.setBounds(0, 0, 200, 200)
            clone.draw(Canvas(it))
        }
        try {
            draw().also { assertEquals(0, Color.alpha(it.getPixel(40, 4))); it.recycle() }
            ConfigManager.setIconRoundnessPercent(70)
            draw().also { assertEquals(0, Color.alpha(it.getPixel(40, 4))); it.recycle() }
            ConfigManager.setAppIconOverrides(pkg, AppIconOverrides(roundnessPercent = 0, sizePercent = 100))
            draw().also { assertEquals(255, Color.alpha(it.getPixel(40, 4))); it.recycle() }
        } finally { mask.recycle() }
    }

    private fun bindRemote() {
        ConfigManager::class.java.getDeclaredMethod("reconcileUiPreferences", SharedPreferences::class.java)
            .apply { isAccessible = true }.invoke(ConfigManager, remote)
        field("uiRemotePrefs").set(null, remote)
    }

    private fun listen(listener: (String?) -> Unit) {
        listeners += listener
        ConfigManager.addOnConfigChangedListener(listener)
    }

    private fun refreshWallpaperColorSettings() {
        ConfigManager::class.java.getDeclaredMethod("updateUiWallpaperColorSettings")
            .apply { isAccessible = true }.invoke(ConfigManager)
    }

    @Suppress("UNCHECKED_CAST")
    private fun serviceState() = field("mutableServiceState").get(null) as MutableStateFlow<Any?>

    @Suppress("UNCHECKED_CAST")
    private fun configListeners() = field("configListeners").get(null) as MutableSet<(String?) -> Unit>

    private fun field(name: String) = ConfigManager::class.java.getDeclaredField(name).apply {
        isAccessible = true
    }
}
