package com.jerrey.monoicon

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.AppIconOverridesCodec
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.config.legacyIconSourceChain
import com.jerrey.monoicon.cache.MonochromeCache
import com.jerrey.monoicon.cache.CacheManager
import com.jerrey.monoicon.color.IconDrawableCache
import com.jerrey.monoicon.hook.RecentsIconCompat
import com.jerrey.monoicon.theme.IconContext
import com.jerrey.monoicon.theme.ThemeManager
import com.jerrey.monoicon.theme.color.dynamic.MaterialIconColorEngine
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ArtworkMasks
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot
import com.jerrey.monoicon.theme.render.LauncherIconRenderer
import com.jerrey.monoicon.theme.render.LauncherIconRequest
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfigManagerRefreshInstrumentedTest {
    private val values = ConcurrentHashMap<String, Any>()
    private val providerCalls = AtomicInteger()
    private val saved = mutableMapOf<String, Any?>()
    private lateinit var prefs: SharedPreferences
    private val timestampFields = listOf(
        "lastRefreshMs", "lastCircleRefreshMs", "lastWallpaperColorSettingsRefreshMs",
        "lastGeneratedIconBorderRefreshMs",
        "lastGeneratedArtworkAppearanceRefreshMs",
        "lastIconOverridesRefreshMs",
    )
    private val cachedDefaults = mapOf(
        "cachedEnabled" to true,
        "hookSafetyBlocked" to false,
        "cachedCircleIconsEnabled" to false,
        "cachedGeneratedArtworkFollowIconRoundness" to false,
    )

    @Before
    fun installRemotePreferences() {
        val provider = field("remotePrefsProvider")
        saved[provider.name] = provider.get(null)
        prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "getBoolean", "getString", "getStringSet", "getInt" -> values[arguments!![0] as String] ?: arguments[1]
                "getAll" -> values.toMap()
                "contains" -> values.containsKey(arguments!![0] as String)
                else -> error("Unexpected preference operation: ${method.name}")
            }
        } as SharedPreferences
        val testProvider: () -> SharedPreferences? = {
            providerCalls.incrementAndGet()
            prefs
        }
        provider.set(null, testProvider)
        timestampFields.forEach { name ->
            val timestamp = field(name).get(null) as AtomicLong
            saved[name] = timestamp.get()
            expire(name)
        }
        cachedDefaults.forEach { (name, default) ->
            val cached = field(name).get(null) as AtomicBoolean
            saved[name] = cached.get()
            cached.set(default)
        }
        listOf("cachedIconRoundness", "cachedIconSize", "cachedGeneratedIconBorder",
            "cachedGeneratedArtworkRoundness").forEach { name ->
            val cached = field(name).get(null) as AtomicInteger
            saved[name] = cached.get()
            cached.set(if (name == "cachedGeneratedIconBorder") 100 else 0)
        }
        mapOf("lastCircleValue" to false,
            "cachedWallpaperColorSettings" to ConfigManager.WallpaperColorSettings(),
            "cachedIconSourceSettings" to ConfigManager.IconSourceSettings())
            .forEach { (name, default) ->
                val previous = field(name)
                saved[name] = previous.get(null)
                previous.set(null, default)
            }
    }

    @After
    fun restoreConfiguration() {
        saved.forEach { (name, value) ->
            val target = field(name)
            val current = target.get(null)
            if (current is AtomicLong) current.set(value as Long)
            else if (current is AtomicBoolean) current.set(value as Boolean)
            else if (current is AtomicInteger) current.set(value as Int)
            else target.set(null, value)
        }
        val settings = ConfigManager.getWallpaperColorSettings()
        WallpaperSourceRepository.setColorOptions(settings.mode, settings.engine)
    }

    @Test
    fun hookOverridesRefreshBeforeRecipeLookupAndSurviveBinderFailure() {
        val generated = IconSourceChain(listOf(IconSource.GENERATED))
        val native = requireNotNull(legacyIconSourceChain("native"))
        values["default_icon_source_style"] = "native"
        values["icon_roundness_percent"] = 20
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(
            "com.example.a" to AppIconOverrides(generated, sizePercent = 0, borderPercent = 12),
        ))
        val effective = ConfigManager.getEffectiveIconStyle("com.example.a/Main")
        assertEquals(generated, effective.sourceChain)
        assertEquals(20, effective.roundnessPercent)
        assertEquals(0, effective.sizePercent)
        assertEquals(12, effective.borderPercent)
        assertEquals(native, ConfigManager.getEffectiveIconStyle("com.example.other").sourceChain)
        MonochromeCache.shared.put("override-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        values["app_icon_overrides"] = ""
        expire("lastIconOverridesRefreshMs")
        ConfigManager.refreshIconPreferences()
        assertEquals(null, MonochromeCache.shared.get("override-refresh-test"))
        assertEquals(native, ConfigManager.getEffectiveIconStyle("com.example.a").sourceChain)
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastIconOverridesRefreshMs")
        assertEquals(native, ConfigManager.getEffectiveIconStyle("com.example.a").sourceChain)
    }

    @Test
    fun cutoutRefreshesCachedDefaultsAndPreservesAnExplicitOptOut() {
        val pkg = "com.example.optout"
        assertFalse(ConfigManager.getEffectiveIconStyle(null).artworkCutout)
        values[ConfigManager.KEY_ARTWORK_CUTOUT] = true
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(pkg to AppIconOverrides(artworkCutout = false)))
        ConfigManager.invalidateHookIconPreferences()
        assertTrue(ConfigManager.getEffectiveIconStyle(null).artworkCutout)
        assertFalse(ConfigManager.getEffectiveIconStyle("$pkg/Main").artworkCutout)
        values.remove("app_icon_overrides")
        expire("lastIconOverridesRefreshMs")
        assertTrue(ConfigManager.getEffectiveIconStyle(pkg).artworkCutout)
        values.remove(ConfigManager.KEY_ARTWORK_CUTOUT)
        expire("lastIconOverridesRefreshMs")
        assertFalse(ConfigManager.getEffectiveIconStyle(pkg).artworkCutout)
    }

    @Test
    fun freshRemoteDefaultsUseSolidWhileLegacyAppSwitchesInheritWallpaper() {
        val pkg = "app.legacy"
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        assertEquals(solid, ConfigManager.getEffectiveIconStyle(null).artworkCutoutTarget)
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(pkg to AppIconOverrides(artworkCutout = true)))
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(ArtworkCutoutTarget.WALLPAPER, ConfigManager.getEffectiveIconStyle(pkg).activeCutout)
        values[ConfigManager.KEY_ARTWORK_CUTOUT_TARGET] = solid.id
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(solid, ConfigManager.getEffectiveIconStyle(pkg).activeCutout)
        assertFalse(ConfigManager.getEffectiveIconStyle(null).artworkCutout)
    }

    @Test
    fun targetOnlyRefreshUpdatesCachedDefaultsAndPreservesAnExplicitWallpaperOverride() {
        val key = ConfigManager.KEY_ARTWORK_CUTOUT_TARGET
        val wallpaper = ArtworkCutoutTarget.WALLPAPER
        val background = ArtworkCutoutTarget.ICON_BACKGROUND
        val pkg = "app.custom"
        values[ConfigManager.KEY_ARTWORK_CUTOUT] = true
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(
            pkg to AppIconOverrides(artworkCutoutTarget = wallpaper),
        ))
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyle(null).activeCutout)
        values[key] = background.id
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(background, ConfigManager.getEffectiveIconStyle(null).activeCutout)
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyle("$pkg/Main").activeCutout)
        values[key] = "unknown"
        expire("lastIconOverridesRefreshMs")
        assertEquals(wallpaper, ConfigManager.getEffectiveIconStyle(null).activeCutout)
    }

    @Test
    fun existingDrawableSwitchesCutoutTargetsWithoutChangingPaletteOrBounds() {
        val field = paletteField("palette")
        val previous = field.get(null)
        val colors = MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false)
            .copy(foreground = Color.RED, background = Color.GREEN)
        val mask = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(24f, 24f, 40f, 40f, Paint().apply { color = Color.WHITE })
        val drawable = ColoredMonochromeDrawable(mask, colors.foreground, colors.background,
            roundnessPercent = 0, sizePercent = 0, identity = "app.dynamic")
        drawable.setBounds(0, 0, 64, 64)
        val frame = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        fun checkFrame(target: ArtworkCutoutTarget, center: Int, transparency: Int = 50) {
            values[ConfigManager.KEY_ARTWORK_CUTOUT_TARGET] = target.id
            values[ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY] = transparency
            ConfigManager.invalidateHookIconPreferences()
            frame.eraseColor(Color.BLUE)
            drawable.draw(Canvas(frame))
            assertEquals(center, frame.getPixel(32, 32))
            assertEquals(Color.GREEN, frame.getPixel(16, 32))
        }
        try {
            field.set(null, colors)
            values[ConfigManager.KEY_ARTWORK_CUTOUT] = true
            checkFrame(ArtworkCutoutTarget.WALLPAPER, Color.BLUE)
            checkFrame(ArtworkCutoutTarget.ICON_BACKGROUND, Color.GREEN)
            assertTrue((23..26).any { Color.red(frame.getPixel(it, 32)) > 0 })
            val translucent = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
            checkFrame(translucent, Color.rgb(128, 127, 0))
            checkFrame(translucent, Color.GREEN, transparency = 100)
            checkFrame(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, Color.RED, transparency = 100)
            checkFrame(translucent, Color.RED, transparency = 0)
            checkFrame(ArtworkCutoutTarget.WALLPAPER, Color.BLUE)
            values[ConfigManager.KEY_ARTWORK_CUTOUT] = false
            checkFrame(ArtworkCutoutTarget.ICON_BACKGROUND, Color.RED)
        } finally {
            field.set(null, previous)
        }
    }

    @Test
    fun remoteSolidFillOnExistingDrawablesUsesTheBoundSourceAndRestoresNativeCoverage() {
        val field = paletteField("palette")
        val previous = field.get(null)
        val colors = MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false)
        val mask = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(20f, 20f, 44f, 44f, Paint().apply { color = 0x80ffffff.toInt() })
        val generated = MaskStrategy.SOURCE_AOSP_ADAPTIVE
        val sources = listOf(null, -1, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_LAWNICONS,
            MaskStrategy.SOURCE_PERFECT_ICONS, MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY, generated)
        val pkg = "app.dynamic"
        val icons = sources.map { source ->
            ColoredMonochromeDrawable(mask, colors.foreground, colors.background,
                roundnessPercent = 0, sizePercent = 100, identity = "$pkg/.Main",
                masks = ArtworkMasks(source, nonSystemApp = true, identity = pkg))
                .apply { setBounds(0, 0, 64, 64) }
        }
        fun draw(target: ArtworkCutoutTarget?): List<Bitmap> {
            values[ConfigManager.KEY_ARTWORK_CUTOUT] = target != null
            values[ConfigManager.KEY_ARTWORK_CUTOUT_TARGET] = (target ?: ArtworkCutoutTarget.DEFAULT).id
            ConfigManager.invalidateHookIconPreferences()
            return icons.map { icon -> Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { icon.draw(Canvas(it)) } }
        }
        try {
            field.set(null, colors)
            val app = ApplicationInfo().apply { packageName = pkg }
            IconSourceGroups.observe(pkg, app)
            val original = draw(null)
            val outlined = draw(ArtworkCutoutTarget.ICON_BACKGROUND)
            val solid = draw(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
            val restored = draw(null)
            for ((i, source) in sources.withIndex()) {
                assertFalse(original[i].sameAs(outlined[i]))
                assertEquals("source=$source", source != generated, original[i].sameAs(solid[i]))
                assertTrue(original[i].sameAs(restored[i]))
            }
            assertEquals(colors.foreground, solid.last().getPixel(32, 32))
            for (flag in listOf(ApplicationInfo.FLAG_SYSTEM, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) {
                app.flags = flag
                IconSourceGroups.observe(pkg, app)
                assertTrue(original.last().sameAs(draw(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID).last()))
                app.flags = 0
                IconSourceGroups.observe(pkg, app)
                assertTrue(solid.last().sameAs(draw(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID).last()))
            }
            IconSourceGroups.invalidate(pkg)
            assertTrue(original.last().sameAs(draw(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID).last()))
        } finally {
            IconSourceGroups.invalidate(pkg)
            field.set(null, previous)
        }
    }

    @Test
    fun desktopRebindFolderAndRecentsOnlyFillGeneratedUserApps() {
        val pkg = "com.example.solidfill"
        val id = "$pkg/.Main"
        val request = LauncherIconRequest(id, android.os.Process.myUserHandle(), 320, 0)
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply {
            density = Bitmap.DENSITY_NONE
            eraseColor(Color.rgb(0, 128, 223))
            Canvas(this).drawRect(24f, 24f, 72f, 72f, Paint().apply { color = 0x80ffffff.toInt() })
        }
        val raw = BitmapDrawable(InstrumentationRegistry.getInstrumentation().targetContext.resources, bitmap)
        fun render(icon: Drawable) = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also {
            icon.setBounds(0, 0, 96, 96)
            icon.draw(Canvas(it))
        }
        values[ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN] = IconSourceChain(listOf(IconSource.GENERATED)).encode()
        values[ConfigManager.KEY_ARTWORK_CUTOUT_TARGET] = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID.id
        try {
            for (flags in listOf(0, ApplicationInfo.FLAG_SYSTEM, ApplicationInfo.FLAG_UPDATED_SYSTEM_APP, null)) {
                CacheManager.invalidatePackage(pkg)
                if (flags != null) IconSourceGroups.observe(pkg, ApplicationInfo().apply {
                    packageName = pkg
                    this.flags = flags
                })
                values[ConfigManager.KEY_ARTWORK_CUTOUT] = false
                ConfigManager.invalidateHookIconPreferences()
                ConfigManager.refreshIconPreferences()
                val captured = checkNotNull(LauncherIconRenderer.capture(request) { raw })
                IconDrawableCache.put(id, captured)
                val isolated = checkNotNull(captured.constantState).newDrawable().mutate()
                val warmed = checkNotNull(LauncherIconRenderer.capturedRecipe(request, isolated))
                fun desktop() = checkNotNull(LauncherIconRenderer.buildCaptured(request, captured))
                val first = desktop()
                assertTrue(warmed.mask === first.mask)
                val rebound = desktop()
                assertTrue(first.mask === rebound.mask)
                val folder = ThemeManager.currentTheme.generateIcon(raw, id, IconContext.FOLDER_PREVIEW)
                val icons = mapOf(
                    "desktop" to first,
                    "rebind" to rebound,
                    "folder" to ThemedIconBuilder.drawable(checkNotNull(ThemedIconBuilder.recipe(folder, id))),
                    "recents" to checkNotNull(ThemedIconBuilder.build(
                        RecentsIconCompat.sourceDrawable(id, ColorDrawable(Color.WHITE)), id)),
                )
                val off = icons.mapValues { render(it.value.drawable) }
                values[ConfigManager.KEY_ARTWORK_CUTOUT] = true
                ConfigManager.invalidateHookIconPreferences()
                for ((path, icon) in icons) {
                    assertEquals(IconSource.GENERATED, MaskStrategy.iconSource(icon.source))
                    assertEquals("$path flags=$flags", flags != 0, off.getValue(path).sameAs(render(icon.drawable)))
                }
            }
        } finally {
            CacheManager.invalidatePackage(pkg)
        }
    }

    @Test
    fun remoteSourceDefaultsAndLegacyChoicesMatchUiSemanticsWithoutWritingPreferences() {
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getEffectiveIconStyle(null).sourceChain)
        assertFalse(values.containsKey(ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN))
        for ((flag, id) in listOf(true to "lawnicons", false to "native_generated")) {
            values["lawnicons_enabled"] = flag
            expire("lastIconOverridesRefreshMs")
            assertEquals(legacyIconSourceChain(id), ConfigManager.getEffectiveIconStyle(null).sourceChain)
        }
        for (mode in listOf("native", "native_generated", "lawnicons", "generated")) {
            values["default_icon_source_style"] = mode
            expire("lastIconOverridesRefreshMs")
            assertEquals(legacyIconSourceChain(mode), ConfigManager.getEffectiveIconStyle(null).sourceChain)
        }
        val reordered = IconSourceChain.DEFAULT.move(IconSource.LAWNICONS, -2).withEnabled(IconSource.NATIVE, false)
        values[ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN] = reordered.encode()
        expire("lastIconOverridesRefreshMs")
        assertEquals(reordered, ConfigManager.getEffectiveIconStyle(null).sourceChain)
    }

    @Test
    fun remoteMainlandOrderSurvivesPerAppEditsAndBinderOutages() {
        val pkg = "com.tencent.mm"
        val regular = IconSourceChain(listOf(IconSource.NATIVE))
        val regional = IconSourceChain(listOf(IconSource.LAWNICONS))
        val custom = IconSourceChain(listOf(IconSource.GENERATED))
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, ConfigManager.getEffectiveIconStyle("$pkg/Main").sourceChain)
        assertEquals(IconSourceChain.DEFAULT, ConfigManager.getEffectiveIconStyle("com.microsoft.emmx").sourceChain)
        values[ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN] = regular.encode()
        values[ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN] = regional.encode()
        ConfigManager.invalidateHookIconPreferences()
        val source = ConfigManager.getEffectiveIconStyle(pkg)
        assertEquals(regional, source.sourceChain)
        assertEquals(regular, ConfigManager.getEffectiveIconStyle("com.microsoft.emmx/App").sourceChain)
        assertTrue(source === ConfigManager.getEffectiveIconStyle("$pkg/Main"))
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(
            pkg to AppIconOverrides(sourceChain = custom), "com.taobao.taobao" to AppIconOverrides(sizePercent = 22),
        ))
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(custom, ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
        val inherited = ConfigManager.getEffectiveIconStyle("com.taobao.taobao")
        assertEquals(regional, inherited.sourceChain)
        assertEquals(22, inherited.sizePercent)
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastIconOverridesRefreshMs")
        assertEquals(regional, ConfigManager.getEffectiveIconStyle("com.jingdong.app.mall").sourceChain)
    }

    @Test
    fun remoteGameChainAppliesAcrossRegionsWithIndependentOverridesAndBinderRecovery() {
        val china = "com.miHoYo.Yuanshen"
        val global = "com.tencent.ig"
        val games = IconSourceChain.GAME_DEFAULT.move(IconSource.NATIVE, -3)
        val custom = IconSourceChain(listOf(IconSource.GENERATED))
        val off = IconSourceChain(emptySet())
        assertEquals(IconSourceChain.GAME_DEFAULT, ConfigManager.getEffectiveIconStyle("$china/.Main").sourceChain)
        values[ConfigManager.KEY_GAME_ICON_SOURCE_CHAIN] = games.encode()
        values[ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN] = off.encode()
        values[ConfigManager.KEY_DEFAULT_ICON_SOURCE_CHAIN] = off.encode()
        ConfigManager.invalidateHookIconPreferences()
        val current = ConfigManager.getEffectiveIconStyle(global)
        assertEquals(games, current.sourceChain)
        assertTrue(current === ConfigManager.getEffectiveIconStyle("$china/.Main"))
        assertEquals(off, ConfigManager.getEffectiveIconStyle("com.taobao.taobao").sourceChain)
        assertEquals(off, ConfigManager.getEffectiveIconStyle("com.microsoft.emmx").sourceChain)
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(china to AppIconOverrides(custom)))
        expire("lastIconOverridesRefreshMs")
        assertEquals(custom, ConfigManager.getEffectiveIconStyle(china).sourceChain)
        assertEquals(games, ConfigManager.getEffectiveIconStyle(global).sourceChain)
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastIconOverridesRefreshMs")
        assertEquals(games, ConfigManager.getEffectiveIconStyle("com.mojang.minecraftpe").sourceChain)
    }

    @Test
    fun remotePerAppSourceChangesAndLegacyExclusionsResolveThroughOneSnapshot() {
        val pkg = "com.example.source"
        values["default_icon_source_style"] = "lawnicons"
        values["lawnicons_disabled_packages"] = setOf(pkg)
        val direct = requireNotNull(legacyIconSourceChain("native_generated"))
        for (mode in listOf("", "native", "lawnicons")) {
            values["app_icon_overrides"] = "$pkg\t$mode\t\t60\t"
            expire("lastIconOverridesRefreshMs")
            val effective = ConfigManager.getEffectiveIconStyle("$pkg/.Main")
            assertEquals(direct, effective.sourceChain)
            assertEquals(60, effective.sizePercent)
        }
        val selected = IconSourceChain(listOf(IconSource.PERFECT_ICONS, IconSource.LAWNICONS))
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(pkg to AppIconOverrides(selected)))
        expire("lastIconOverridesRefreshMs")
        assertEquals(selected, ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(emptyMap())
        expire("lastIconOverridesRefreshMs")
        assertEquals(legacyIconSourceChain("lawnicons"), ConfigManager.getEffectiveIconStyle(pkg).sourceChain)
    }

    @Test
    fun concurrentHooksRefreshEachFlagOnce() {
        val readers = listOf(
            ConfigManager::isEnabled to true,
            ConfigManager::isCircleIconsEnabled to false,
        )
        val executor = Executors.newFixedThreadPool(8)
        try {
            readers.forEachIndexed { index, (read, expected) ->
                expire(timestampFields[index])
                providerCalls.set(0)
                val start = CountDownLatch(1)
                val results = List(32) {
                    executor.submit<Boolean> {
                        start.await()
                        read()
                    }
                }
                start.countDown()
                results.forEach { assertEquals(expected, it.get(5, TimeUnit.SECONDS)) }
                assertEquals("one preference read per refresh window", 1, providerCalls.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun safetyLatchOverridesEnabledPreferencesAndCacheRefresh() {
        values["enabled"] = true
        values["safety_blocked"] = true
        expire("lastRefreshMs")
        assertFalse(ConfigManager.isEnabled())
        values["safety_blocked"] = false
        expire("lastRefreshMs")
        assertTrue(ConfigManager.isEnabled())
        ConfigManager.disableForHooks()
        expire("lastRefreshMs")
        assertFalse("a blocked process requires a new process, not a preference refresh", ConfigManager.isEnabled())
    }

    @Test
    fun remoteFailureRetainsPreviouslyObservedSafetyDisable() {
        values["safety_blocked"] = true
        assertFalse(ConfigManager.isEnabled())
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastRefreshMs")
        assertFalse(ConfigManager.isEnabled())
        val missing: () -> SharedPreferences? = { null }
        field("remotePrefsProvider").set(null, missing)
        expire("lastRefreshMs")
        assertFalse(ConfigManager.isEnabled())
    }

    @Test
    fun notificationIconsIgnoreLegacyOptOutWithoutReadingRemotePreferences() {
        values["notification_icons"] = false
        providerCalls.set(0)
        repeat(32) { assertTrue(ConfigManager.isNotificationIconsEnabled()) }
        assertEquals(0, providerCalls.get())
    }

    @Test
    fun enabledRetainsItsOneSecondCacheAndThemeVariantRemainLive() {
        assertTrue(ConfigManager.isEnabled())
        values["enabled"] = false
        assertTrue("the current one-second window is retained", ConfigManager.isEnabled())
        expire("lastRefreshMs")
        assertFalse(ConfigManager.isEnabled())

        assertEquals("pixel_default", ConfigManager.getThemeId())
        assertEquals("tonal_spot", ConfigManager.getVariantId())
        values["theme_id"] = "test_theme"
        values["variant_id"] = "expressive"
        assertEquals("test_theme", ConfigManager.getThemeId())
        assertEquals("expressive", ConfigManager.getVariantId())
    }

    @Test
    fun perAppAndEngineRefreshClearCachedMasksBeforeRecipeLookup() {
        values["lawnicons_enabled"] = true
        values["lawnicons_disabled_packages"] = setOf("app.disabled")
        assertFalse(usesLawnicons("app.disabled"))
        assertTrue(usesLawnicons("app.new"))
        values["lawnicons_disabled_packages"] = emptySet<String>()
        assertFalse("cached choice remains during the refresh window", usesLawnicons("app.disabled"))
        MonochromeCache.shared.put("per-app-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        expire("lastIconOverridesRefreshMs")
        ConfigManager.refreshIconPreferences()
        assertTrue(usesLawnicons("app.disabled"))
        assertEquals(0, MonochromeCache.shared.size)

        values["color_engine_id"] = "material_3"
        MonochromeCache.shared.put("engine-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        expire("lastWallpaperColorSettingsRefreshMs")
        ConfigManager.refreshIconPreferences()
        assertEquals("material_3", ConfigManager.getColorEngineId())
        assertEquals(0, MonochromeCache.shared.size)

        values["color_engine_id"] = "material_2025"
        assertEquals("material_3", ConfigManager.getColorEngineId())
        ConfigManager.invalidateHookIconPreferences()
        assertEquals("material_2025", ConfigManager.getColorEngineId())

        values["wallpaper_color_mode"] = "system_first"
        values["color_engine_id"] = "android_wallpaper"
        ConfigManager.invalidateHookIconPreferences()
        val settings = ConfigManager.getWallpaperColorSettings()
        assertEquals("system_first", settings.mode.id)
        assertEquals("android_wallpaper", settings.engine.id)
    }

    @Test
    fun unavailableRemotePreferencesRetainAppChoicesAndEngine() {
        values["lawnicons_enabled"] = true
        values["lawnicons_disabled_packages"] = setOf("app.disabled")
        values["color_engine_id"] = "material_3"
        assertFalse(usesLawnicons("app.disabled"))
        assertEquals("material_3", ConfigManager.getColorEngineId())
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastIconOverridesRefreshMs")
        expire("lastWallpaperColorSettingsRefreshMs")
        assertFalse(usesLawnicons("app.disabled"))
        assertEquals("material_3", ConfigManager.getColorEngineId())
    }

    @Test
    fun geometryMigratesLegacyCircleAndInvalidatesCachedIconsAtIntermediateValues() {
        values["circle_icons"] = true
        assertEquals(100, ConfigManager.getIconRoundnessPercent())
        assertEquals(0, ConfigManager.getIconSizePercent())
        values["icon_roundness_percent"] = 46
        values["icon_size_percent"] = 73
        MonochromeCache.shared.put("geometry-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(46, ConfigManager.getIconRoundnessPercent())
        assertEquals(73, ConfigManager.getIconSizePercent())
        assertEquals(0, MonochromeCache.shared.size)
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastCircleRefreshMs")
        assertEquals(46, ConfigManager.getIconRoundnessPercent())
        assertEquals(73, ConfigManager.getIconSizePercent())
    }

    @Test
    fun borderRefreshInvalidatesMasksAndRetainsTheLastValueWhenBinderFails() {
        assertEquals(1f, ConfigManager.generatedIconBorderRatio, 0f)
        values["generated_icon_border_percent"] = 37
        assertEquals("the current refresh window remains cached", 1f, ConfigManager.generatedIconBorderRatio, 0f)
        MonochromeCache.shared.put("border-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(0.37f, ConfigManager.generatedIconBorderRatio, 0.001f)
        assertEquals(0, MonochromeCache.shared.size)
        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastGeneratedIconBorderRefreshMs")
        assertEquals(0.37f, ConfigManager.generatedIconBorderRatio, 0.001f)
    }

    @Test
    fun generatedArtworkAppearanceRefreshesTogetherAndRetainsLastValuesOnFailure() {
        assertEquals(0, ConfigManager.getGeneratedArtworkRoundnessPercent())
        assertFalse(ConfigManager.getGeneratedArtworkFollowIconRoundness())
        values["generated_artwork_roundness_percent"] = 65
        values["generated_artwork_follow_icon_roundness"] = true
        assertEquals("the current refresh window remains cached", 0,
            ConfigManager.getGeneratedArtworkRoundnessPercent())
        MonochromeCache.shared.put("artwork-refresh-test", Bitmap.createBitmap(4, 4, Bitmap.Config.ALPHA_8))
        ConfigManager.invalidateHookIconPreferences()
        assertEquals(65, ConfigManager.getGeneratedArtworkRoundnessPercent())
        assertTrue(ConfigManager.getGeneratedArtworkFollowIconRoundness())
        assertEquals(0, MonochromeCache.shared.size)

        values["icon_roundness_percent"] = 20
        values["app_icon_overrides"] = AppIconOverridesCodec.encode(mapOf(
            "com.example.artwork" to AppIconOverrides(roundnessPercent = 80,
                generatedArtworkRoundnessPercent = 10,
                generatedArtworkFollowIconRoundness = false),
        ))
        expire("lastCircleRefreshMs")
        expire("lastIconOverridesRefreshMs")
        val effective = ConfigManager.getEffectiveIconStyle("com.example.artwork/Main")
        assertEquals(10, effective.generatedArtworkRoundnessPercent)
        assertFalse(effective.generatedArtworkFollowIconRoundness)
        assertEquals(0.05f, effective.generatedArtworkRadiusFraction, 0.0001f)

        val unavailable: () -> SharedPreferences? = { error("Binder unavailable") }
        field("remotePrefsProvider").set(null, unavailable)
        expire("lastGeneratedArtworkAppearanceRefreshMs")
        assertEquals(65, ConfigManager.getGeneratedArtworkRoundnessPercent())
        assertTrue(ConfigManager.getGeneratedArtworkFollowIconRoundness())
    }

    @Test
    fun launcherPalettePreferenceListenerImmediatelyRefreshesArtworkAppearanceAndInvalidatesDrawables() {
        assertEquals(0, ConfigManager.getGeneratedArtworkRoundnessPercent())
        assertFalse(ConfigManager.getGeneratedArtworkFollowIconRoundness())

        @Suppress("UNCHECKED_CAST")
        val drawables = paletteField("drawables").get(null) as MutableMap<Drawable, Unit>
        val invalidationPosted = paletteField("invalidationPosted").get(null) as AtomicBoolean
        val invalidations = Semaphore(0)
        // Drawable holds only a weak reference. Keep the observer alive across
        // all invalidations, as an attached launcher view would be.
        val observer = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { invalidations.release() }
            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
            override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
        }
        val drawable = ColorDrawable(Color.TRANSPARENT).apply { callback = observer }
        val previousDrawables = synchronized(drawables) { drawables.toMap().also { drawables.clear() } }
        val previousInvalidationPosted = invalidationPosted.getAndSet(false)
        val listener = paletteField("prefsListener").get(null) as
            SharedPreferences.OnSharedPreferenceChangeListener
        try {
            synchronized(drawables) { drawables[drawable] = Unit }
            listOf(
                Triple("generated_artwork_roundness_percent", 65, true),
                Triple("generated_artwork_follow_icon_roundness", 25, false),
                Triple(ConfigManager.KEY_MAINLAND_ICON_SOURCE_CHAIN, 35, true),
                Triple(ConfigManager.KEY_ARTWORK_CUTOUT, 25, false),
                Triple(ConfigManager.KEY_ARTWORK_CUTOUT_TARGET, 25, false),
                Triple(ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY, 25, false),
            ).forEach { (key, roundness, follow) ->
                values["generated_artwork_roundness_percent"] = roundness
                values["generated_artwork_follow_icon_roundness"] = follow
                val targetChanged = key == ConfigManager.KEY_ARTWORK_CUTOUT_TARGET
                val transparencyChanged = key == ConfigManager.KEY_ARTWORK_CUTOUT_TRANSPARENCY
                val cutout = key == ConfigManager.KEY_ARTWORK_CUTOUT || targetChanged || transparencyChanged
                if (targetChanged) values[key] = ArtworkCutoutTarget.ICON_BACKGROUND.id
                if (transparencyChanged) values[key] = 73
                values[ConfigManager.KEY_ARTWORK_CUTOUT] = cutout
                listener.onSharedPreferenceChanged(prefs, key)
                assertEquals(roundness, ConfigManager.getGeneratedArtworkRoundnessPercent())
                assertEquals(follow, ConfigManager.getGeneratedArtworkFollowIconRoundness())
                assertEquals(cutout, ConfigManager.getEffectiveIconStyle(null).artworkCutout)
                if (targetChanged) {
                    assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND, ConfigManager.getEffectiveIconStyle(null).activeCutout)
                }
                if (transparencyChanged) {
                    assertEquals(73, ConfigManager.getEffectiveIconStyle(null).artworkCutoutTransparency)
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertTrue("$key must invalidate observed drawables",
                    invalidations.tryAcquire(5, TimeUnit.SECONDS))
            }
        } finally {
            synchronized(drawables) {
                drawables.clear()
                drawables.putAll(previousDrawables)
            }
            invalidationPosted.set(previousInvalidationPosted)
            drawable.callback = null
            java.lang.ref.Reference.reachabilityFence(observer)
        }
    }

    private fun usesLawnicons(pkg: String): Boolean =
        IconSource.LAWNICONS in ConfigManager.getEffectiveIconStyle(pkg).sourceChain.enabled

    private fun expire(name: String) {
        (field(name).get(null) as AtomicLong).set(SystemClock.elapsedRealtime() - 1_000L)
    }

    private fun field(name: String) = ConfigManager::class.java.getDeclaredField(name).apply {
        isAccessible = true
    }

    private fun paletteField(name: String) = LauncherPaletteSnapshot::class.java.getDeclaredField(name).apply {
        isAccessible = true
    }
}
