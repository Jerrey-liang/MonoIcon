package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jerrey.monoicon.material2025.dynamiccolor.ColorSpec
import com.jerrey.monoicon.material2025.dynamiccolor.DynamicScheme
import com.jerrey.monoicon.material2025.hct.Hct
import com.jerrey.monoicon.material2025.scheme.SchemeExpressive
import com.jerrey.monoicon.material2025.scheme.SchemeTonalSpot
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperImagePolicy
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import java.lang.reflect.Field
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The launcher's Material palettes use the color reported by Android. */
@RunWith(AndroidJUnit4::class)
class LauncherOverlayColorInstrumentedTest {
    private val saved = mutableMapOf<Field, Any?>()
    private val images = mutableListOf<Bitmap>()

    @Before fun isolateRuntimePaletteCache() {
        for (name in listOf("cachedIconColors", "lastLoggedColors")) {
            val field = PixelMonetColorEngine::class.java.getDeclaredField(name).apply { isAccessible = true }
            saved[field] = field.get(null)
        }
        saved.keys.first { it.name == "cachedIconColors" }.set(null, null)
    }

    @After fun restoreRuntimeState() {
        saved.forEach { (field, value) -> field.set(null, value) }
        images.forEach(Bitmap::recycle)
    }

    @Test fun systemColorSuppliesMaterial2025TonesEvenWithoutAPreview() {
        val systemColor = 0xffa62b58.toInt()
        val wallpaper = snapshot(systemColor, image(Color.GREEN))
        assertEquals(systemColor, wallpaper.seedColor)
        val withoutImage = snapshot(systemColor)
        for (dark in listOf(false, true)) {
            val colors = calculate(wallpaper, dark, "tonal_spot")
            assertIconTones(SchemeTonalSpot(Hct.fromInt(systemColor), dark, 0.0, SPEC, PLATFORM), dark, colors)
            assertSame(colors, calculate(withoutImage, dark, "tonal_spot"))
        }
    }

    @Test fun changesInSystemColorAndVariantUpdateThePalette() {
        val red = snapshot(0xFFF44336.toInt())
        val blue = snapshot(BLUE)
        for (dark in listOf(false, true)) {
            val first = calculate(red, dark, "tonal_spot")
            val second = calculate(blue, dark, "tonal_spot")
            val expressive = calculate(blue, dark, "expressive")
            assertIconTones(SchemeTonalSpot(Hct.fromInt(red.seedColor), dark, 0.0, SPEC, PLATFORM), dark, first)
            assertIconTones(SchemeTonalSpot(Hct.fromInt(blue.seedColor), dark, 0.0, SPEC, PLATFORM), dark, second)
            assertIconTones(SchemeExpressive(Hct.fromInt(blue.seedColor), dark, 0.0, SPEC, PLATFORM), dark, expressive)
            assertNotEquals("new system color", first.foreground, second.foreground)
            assertNotEquals("new variant", second.foreground, expressive.foreground)
        }
    }

    @Test fun neutralSystemColorSuppliesTheSeed() {
        val wallpaper = snapshot(Color.GRAY)
        assertEquals(Color.GRAY, wallpaper.seedColor)
        for (dark in listOf(false, true)) {
            assertIconTones(SchemeTonalSpot(Hct.fromInt(wallpaper.seedColor), dark, 0.0, SPEC, PLATFORM),
                dark, calculate(wallpaper, dark, "tonal_spot"))
        }
    }

    @Test fun unavailableSystemColorUsesTheStableFallbackEvenWithAPreview() {
        val fallback = snapshot(null, image(Color.RED))
        val fallbackColor = WallpaperImagePolicy.STABLE_FALLBACK_COLOR
        assertEquals(fallbackColor, fallback.seedColor)
        for (dark in listOf(false, true)) {
            assertIconTones(SchemeTonalSpot(Hct.fromInt(fallbackColor), dark, 0.0, SPEC, PLATFORM),
                dark, calculate(fallback, dark, "tonal_spot"))
        }
    }

    @Test fun runtimeUsesOnlyThePaletteAllowedByTheSelectedSource() {
        val system = 0xFFF44336.toInt()
        val root = BLUE
        val fallback = WallpaperImagePolicy.STABLE_FALLBACK_COLOR
        val both = snapshot(system).copy(rootColor = root)
        val rootOnly = snapshot(null).copy(rootColor = root, systemColorsResolved = true)
        val cases = listOf(
            Triple(both, WallpaperColorMode.SYSTEM_FIRST, system),
            Triple(rootOnly, WallpaperColorMode.SYSTEM_FIRST, root),
            Triple(both, WallpaperColorMode.SYSTEM_ONLY, system),
            Triple(rootOnly, WallpaperColorMode.SYSTEM_ONLY, fallback),
            Triple(both, WallpaperColorMode.ROOT_ONLY, root),
            Triple(snapshot(system), WallpaperColorMode.ROOT_ONLY, fallback),
        )
        for ((wallpaper, mode, expectedSeed) in cases) {
            val colors = calculate(wallpaper, false, "tonal_spot", mode = mode)
            assertIconTones(SchemeTonalSpot(Hct.fromInt(expectedSeed), false, 0.0, SPEC, PLATFORM), false, colors)
        }
    }

    @Test fun runtimeCacheIncludesEngineVariantAndDarkModeWithoutExternalInvalidation() {
        val wallpaper = snapshot(null).copy(rootColor = BLUE)
        fun root(dark: Boolean, variant: String, engine: IconColorEngineId = IconColorEngineId.MATERIAL_2025) =
            calculate(wallpaper, dark, variant, engine, WallpaperColorMode.ROOT_ONLY)
        val light = root(false, "expressive")
        assertSame(light, root(false, "expressive"))
        val dark = root(true, "expressive")
        assertSame(dark, root(true, "expressive"))
        assertNotEquals("dark mode", light.foreground, dark.foreground)
        for (isDark in listOf(false, true)) {
            val original = root(isDark, "expressive")
            val material3 = root(isDark, "expressive", IconColorEngineId.MATERIAL_3)
            assertSame(material3, root(isDark, "expressive", IconColorEngineId.MATERIAL_3))
            assertIconTones(SchemeExpressive(Hct.fromInt(BLUE), isDark, 0.0,
                ColorSpec.SpecVersion.SPEC_2021, PLATFORM), isDark, material3)
            assertNotEquals("specification foreground", original.foreground, material3.foreground)
            assertNotEquals("specification background", original.background, material3.background)
            val restored = root(isDark, "expressive")
            assertEquals(original.foreground, restored.foreground)
            assertEquals(original.background, restored.background)
            val tonal = root(isDark, "tonal_spot")
            assertNotEquals("variant", restored.foreground, tonal.foreground)
        }
    }

    private fun calculate(wallpaper: WallpaperSnapshot, dark: Boolean, variant: String,
        engine: IconColorEngineId = IconColorEngineId.MATERIAL_2025,
        mode: WallpaperColorMode = WallpaperColorMode.DEFAULT): IconThemeColors {
        return PixelMonetColorEngine.colorsForSnapshot(wallpaper, dark, mode, variant, engine).colors
    }

    private fun image(color: Int): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        .apply { eraseColor(color); images += this }

    private fun snapshot(systemColor: Int?, image: Bitmap? = null): WallpaperSnapshot = WallpaperSnapshot(
        bitmap = image,
        systemColor = systemColor,
        status = if (image != null) WallpaperStatus.READY else WallpaperStatus.UNAVAILABLE,
    )

    private fun assertIconTones(reference: DynamicScheme, dark: Boolean, actual: IconThemeColors) {
        assertEquals(reference.primaryPalette.tone(if (dark) 80 else 30), actual.foreground)
        assertEquals(if (dark) reference.secondaryPalette.tone(20) else reference.primaryPalette.tone(90), actual.background)
    }

    private companion object {
        const val BLUE = 0xFF4285F4.toInt()
        val SPEC = ColorSpec.SpecVersion.SPEC_2025
        val PLATFORM = DynamicScheme.Platform.PHONE
    }
}
