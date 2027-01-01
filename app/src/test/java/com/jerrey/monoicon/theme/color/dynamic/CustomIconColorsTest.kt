package com.jerrey.monoicon.theme.color.dynamic

import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CustomIconColorsTest {
    private val wallpaper = WallpaperSnapshot(null, 0xff34a853.toInt(), WallpaperStatus.READY,
        rootColor = 0xff457cce.toInt(), systemColorsResolved = true)
    private val custom = CustomIconColors(0xffdd5500.toInt(), lightForeground = 0xff102030.toInt(),
        darkBackground = 0xff000000.toInt())

    @Test fun seedAndOptionalRolesRoundTripIndependently() {
        assertEquals(custom, CustomIconColors.decode(custom.encode()))
        assertEquals("dd5500,102030,-,-,000000", custom.encode())
        assertEquals("000001,ffffff,-,000000,-", CustomIconColors(1, 0xffffff, darkForeground = 0).encode())
        assertEquals(CustomIconColors(), CustomIconColors.decode("broken"))
        assertEquals(CustomIconColors(), CustomIconColors.decode("00000G,-,-,-,-"))
        assertEquals(custom, CustomIconColors.decode("DD5500,102030,+00000,badhex,000000"))
        assertEquals(CustomIconColors(), CustomIconColors.decode("f".repeat(35)))
    }

    @Test fun everyEngineAndVariantGeneratesBothModesUsingOnlyTheChosenSeed() {
        assertFalse(WallpaperColorMode.CUSTOM.needsRoot(null))
        assertFalse(wallpaper.usesRootColors(WallpaperColorMode.CUSTOM))
        assertEquals(emptyList<Int>(), wallpaper.seedColors(WallpaperColorMode.CUSTOM))
        for (engine in IconColorEngineId.entries) for (variant in Material2025ColorEngine.VariantId.entries) {
            for (dark in listOf(false, true)) {
                val result = PixelMonetColorEngine.colorsForSnapshot(
                    wallpaper, dark, WallpaperColorMode.CUSTOM, variant.id, engine, custom,
                )
                val generated = MaterialIconColorEngine.iconColorsForSource(
                    custom.seed, dark, Material2025ColorEngine.variantFromId(variant.id), engine,
                )
                assertEquals(custom.seed, result.request.sourceColor)
                assertEquals(engine, result.request.engine)
                assertEquals(if (dark) generated.foreground else custom.lightForeground, result.colors.foreground)
                assertEquals(if (dark) custom.darkBackground else generated.background, result.colors.background)
            }
        }
    }

    @Test fun changingOneRoleInvalidatesTheCachedPairWithoutChangingWallpaperModes() {
        fun resolve(colors: CustomIconColors, mode: WallpaperColorMode = WallpaperColorMode.CUSTOM) =
            PixelMonetColorEngine.colorsForSnapshot(wallpaper, false, mode, "neutral", IconColorEngineId.DEFAULT, colors)
        val original = resolve(custom)
        val changed = custom.copy(lightBackground = 0xffabcdef.toInt())
        val next = resolve(changed)
        assertNotEquals(original.request, next.request)
        assertEquals(original.colors.foreground, next.colors.foreground)
        assertEquals(changed.lightBackground, next.colors.background)
        assertEquals(original.colors.background, resolve(custom).colors.background)
        for (mode in WallpaperColorMode.entries - WallpaperColorMode.CUSTOM) {
            assertEquals(resolve(custom, mode).request, resolve(changed, mode).request)
            assertEquals(wallpaper.seedColor(mode), resolve(custom, mode).request.sourceColor)
        }
    }
}
