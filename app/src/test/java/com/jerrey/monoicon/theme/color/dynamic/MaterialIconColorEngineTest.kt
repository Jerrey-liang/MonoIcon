package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.material2025.dynamiccolor.ColorSpec
import com.jerrey.monoicon.material2025.dynamiccolor.ColorSpecs
import com.jerrey.monoicon.material2025.dynamiccolor.DynamicScheme
import com.jerrey.monoicon.material2025.dynamiccolor.Variant
import com.jerrey.monoicon.material2025.hct.Hct
import com.jerrey.monoicon.material2025.palettes.TonalPalette
import com.jerrey.monoicon.material2025.scheme.SchemeTonalSpot
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MaterialIconColorEngineTest {
    private val seed = 0xFF4285F4.toInt()

    @Test
    fun persistedEngineIdsAndDefaultRemainStable() {
        assertEquals("material_2025", IconColorEngineId.MATERIAL_2025.id)
        assertEquals("material_3", IconColorEngineId.MATERIAL_3.id)
        assertEquals("android_wallpaper", IconColorEngineId.ANDROID_WALLPAPER.id)
        assertEquals(IconColorEngineId.MATERIAL_2025, IconColorEngineId.DEFAULT)
        assertEquals(IconColorEngineId.MATERIAL_3, IconColorEngineId.fromId("material_3"))
        assertEquals(IconColorEngineId.ANDROID_WALLPAPER, IconColorEngineId.fromId("android_wallpaper"))
        for (unknown in listOf(null, "", "future_engine")) {
            assertEquals(IconColorEngineId.MATERIAL_2025, IconColorEngineId.fromId(unknown))
        }
    }

    @Test
    fun runtimeAppliesTheSavedEngineOnlyWhenRootSuppliesTheSeed() {
        val androidEngine = IconColorEngineId.ANDROID_WALLPAPER
        val systemSeed = 0xFFFF0000.toInt()
        val root = WallpaperSnapshot(null, null, WallpaperStatus.UNAVAILABLE, rootColor = seed,
            systemColorsResolved = true, rootColorsFromAndroid = true)
        val system = root.copy(systemColor = systemSeed)
        val pending = root.copy(systemColorsResolved = false)

        fun request(wallpaper: WallpaperSnapshot, mode: WallpaperColorMode, engine: IconColorEngineId = androidEngine) =
            PixelMonetColorEngine.colorsForSnapshot(wallpaper, false, mode, "tonal_spot", engine).request

        assertEquals(IconColorEngineId.DEFAULT, request(system, WallpaperColorMode.SYSTEM_FIRST).engine)
        assertEquals(IconColorEngineId.DEFAULT, request(system, WallpaperColorMode.SYSTEM_ONLY, IconColorEngineId.MATERIAL_3).engine)
        assertEquals(IconColorEngineId.DEFAULT, request(pending, WallpaperColorMode.SYSTEM_FIRST).engine)
        assertEquals(systemSeed, request(system, WallpaperColorMode.SYSTEM_FIRST).sourceColor)
        assertEquals(androidEngine, request(root, WallpaperColorMode.SYSTEM_FIRST).engine)
        assertEquals(seed, request(root, WallpaperColorMode.SYSTEM_FIRST).sourceColor)
        assertEquals(androidEngine, request(system, WallpaperColorMode.ROOT_ONLY).engine)
        assertEquals(seed, request(system, WallpaperColorMode.ROOT_ONLY).sourceColor)
    }

    @Test
    fun bothEnginesUseOfficialPalettesForEveryVariantAndAppearance() {
        val sourceHct = Hct.fromInt(seed)
        val platform = DynamicScheme.Platform.PHONE
        val specifications = mapOf(
            IconColorEngineId.MATERIAL_3 to ColorSpec.SpecVersion.SPEC_2021,
            IconColorEngineId.MATERIAL_2025 to ColorSpec.SpecVersion.SPEC_2025,
        )
        for ((engine, specVersion) in specifications) {
            val spec = ColorSpecs.get(specVersion)
            for (variant in Variant.entries) {
                for (dark in listOf(false, true)) {
                    val actual = MaterialIconColorEngine.iconColorsForSource(seed, dark, variant, engine)
                    val primary = spec.getPrimaryPalette(variant, sourceHct, dark, platform, 0.0)
                    val secondary = spec.getSecondaryPalette(variant, sourceHct, dark, platform, 0.0)
                    val message = "${engine.id} $variant dark=$dark"
                    assertEquals(message, primary.tone(if (dark) 80 else 30), actual.foreground)
                    assertEquals(message, if (dark) secondary.tone(20) else primary.tone(90), actual.background)
                    assertArrayEquals(message, tones(primary), actual.palette.accent1.tones)
                    assertArrayEquals(message, tones(secondary), actual.palette.accent2.tones)
                    assertArrayEquals(message,
                        tones(spec.getTertiaryPalette(variant, sourceHct, dark, platform, 0.0)), actual.palette.accent3.tones)
                    assertArrayEquals(message,
                        tones(spec.getNeutralPalette(variant, sourceHct, dark, platform, 0.0)), actual.palette.neutral1.tones)
                    assertArrayEquals(message,
                        tones(spec.getNeutralVariantPalette(variant, sourceHct, dark, platform, 0.0)), actual.palette.neutral2.tones)
                }
            }
        }
    }

    @Test
    fun expressiveEngineSwitchChangesBothIconColors() {
        for (dark in listOf(false, true)) {
            val material3 = MaterialIconColorEngine.iconColorsForSource(
                seed, dark, Variant.EXPRESSIVE, IconColorEngineId.MATERIAL_3,
            )
            val material2025 = MaterialIconColorEngine.iconColorsForSource(
                seed, dark, Variant.EXPRESSIVE, IconColorEngineId.MATERIAL_2025,
            )
            assertNotEquals("foreground dark=$dark", material2025.foreground, material3.foreground)
            assertNotEquals("background dark=$dark", material2025.background, material3.background)
        }
    }

    @Test
    fun defaultEngineUsesMaterial2025IconTones() {
        for (dark in listOf(false, true)) {
            val reference = SchemeTonalSpot(
                Hct.fromInt(seed), dark, 0.0, ColorSpec.SpecVersion.SPEC_2025, DynamicScheme.Platform.PHONE,
            )
            val actual = MaterialIconColorEngine.iconColorsForSource(seed, dark)
            val explicit = MaterialIconColorEngine.iconColorsForSource(seed, dark, engine = IconColorEngineId.MATERIAL_2025)
            assertEquals(reference.primaryPalette.tone(if (dark) 80 else 30), actual.foreground)
            assertEquals(if (dark) reference.secondaryPalette.tone(20) else reference.primaryPalette.tone(90), actual.background)
            assertEquals(actual.foreground, explicit.foreground)
            assertEquals(actual.background, explicit.background)
        }
        assertEquals(Variant.TONAL_SPOT, Material2025ColorEngine.variantFromId(null))
        assertEquals(Variant.TONAL_SPOT, Material2025ColorEngine.variantFromId("future_variant"))
    }

    @Test
    fun cacheRequestIncludesEveryColorInput() {
        val request = IconColorRequest(seed, false, Variant.TONAL_SPOT, IconColorEngineId.MATERIAL_2025)
        assertEquals(request, request.copy())
        assertNotEquals(request, request.copy(engine = IconColorEngineId.MATERIAL_3))
        assertNotEquals(request, request.copy(variant = Variant.EXPRESSIVE))
        assertNotEquals(request, request.copy(sourceColor = 0xFFFF0000.toInt()))
        assertNotEquals(request, request.copy(dark = true))
    }

    private fun tones(palette: TonalPalette): IntArray =
        intArrayOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 95, 99, 100).map(palette::tone).toIntArray()
}
