package com.jerrey.monoicon.theme.wallpaper

import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperImagePolicyTest {
    private val systemColor = 0xffa62b58.toInt()
    private val rootColor = 0xff277b55.toInt()

    @Test fun systemColorSuppliesTheSeedWithoutAnImage() {
        val snapshot = WallpaperSnapshot(null, systemColor, WallpaperStatus.UNAVAILABLE)
        assertEquals(systemColor, snapshot.seedColor)
    }

    @Test fun missingSystemColorUsesTheStableFallback() {
        val snapshot = WallpaperSnapshot(null, null, WallpaperStatus.UNAVAILABLE)
        assertEquals(WallpaperImagePolicy.STABLE_FALLBACK_COLOR, snapshot.seedColor)
    }

    @Test fun colorModesUseTheSelectedSeedAndKeepStrictChoicesIndependent() {
        val both = WallpaperSnapshot(
            null, systemColor, WallpaperStatus.UNAVAILABLE, rootColor, systemColorsResolved = true,
        )
        val systemOnly = both.copy(rootColor = null)
        val rootOnly = both.copy(systemColor = null)
        val neither = rootOnly.copy(rootColor = null)
        val fallback = WallpaperImagePolicy.STABLE_FALLBACK_COLOR

        assertEquals(systemColor, both.seedColor(WallpaperColorMode.SYSTEM_FIRST))
        assertEquals(systemColor, systemOnly.seedColor(WallpaperColorMode.SYSTEM_FIRST))
        assertEquals(rootColor, rootOnly.seedColor(WallpaperColorMode.SYSTEM_FIRST))
        assertEquals(fallback, neither.seedColor(WallpaperColorMode.SYSTEM_FIRST))
        assertEquals(systemColor, both.seedColor(WallpaperColorMode.SYSTEM_ONLY))
        assertEquals(fallback, rootOnly.seedColor(WallpaperColorMode.SYSTEM_ONLY))
        assertEquals(rootColor, both.seedColor(WallpaperColorMode.ROOT_ONLY))
        assertEquals(fallback, systemOnly.seedColor(WallpaperColorMode.ROOT_ONLY))
    }

    @Test fun eachModeKeepsTheCompleteOrderedSeedListFromOneSource() {
        val otherSystemColor = 0xff765528.toInt()
        val otherRootColor = 0xff74278c.toInt()
        val both = WallpaperSnapshot(
            null, systemColor, WallpaperStatus.READY, rootColor,
            systemSecondaryColors = listOf(otherSystemColor),
            rootSecondaryColors = listOf(otherRootColor),
            systemColorsResolved = true,
        )
        val fromSystem = listOf(systemColor, otherSystemColor)
        val fromRoot = listOf(rootColor, otherRootColor)

        assertEquals(fromSystem, both.seedColors(WallpaperColorMode.SYSTEM_FIRST))
        assertEquals(fromSystem, both.seedColors(WallpaperColorMode.SYSTEM_ONLY))
        assertEquals(fromRoot, both.seedColors(WallpaperColorMode.ROOT_ONLY))
        assertEquals(fromRoot, both.copy(systemColor = null).seedColors(WallpaperColorMode.SYSTEM_FIRST))
        assertTrue(both.copy(systemColor = null).seedColors(WallpaperColorMode.SYSTEM_ONLY).isEmpty())
        assertTrue(both.copy(rootColor = null).seedColors(WallpaperColorMode.ROOT_ONLY).isEmpty())
    }

    @Test fun rootIsRequestedOnlyForTheConfiguredFallbackOrRootMode() {
        assertFalse(WallpaperColorMode.SYSTEM_ONLY.needsRoot(systemColor))
        assertFalse(WallpaperColorMode.SYSTEM_ONLY.needsRoot(null))
        assertFalse(WallpaperColorMode.SYSTEM_FIRST.needsRoot(systemColor))
        assertTrue(WallpaperColorMode.SYSTEM_FIRST.needsRoot(null))
        assertTrue(WallpaperColorMode.ROOT_ONLY.needsRoot(systemColor))
        assertTrue(WallpaperColorMode.ROOT_ONLY.needsRoot(null))
        assertEquals(WallpaperColorMode.SYSTEM_ONLY, WallpaperColorMode.fromId(null))
        assertEquals(WallpaperColorMode.SYSTEM_ONLY, WallpaperColorMode.fromId("unknown"))
        WallpaperColorMode.entries.forEach { assertEquals(it, WallpaperColorMode.fromId(it.id)) }
    }

    @Test fun systemFirstUsesRootOnlyAfterTheSystemColorRead() {
        val loading = WallpaperSnapshot(null, null, WallpaperStatus.LOADING, rootColor)
        val fallback = loading.copy(systemColorsResolved = true, rootColor = null, rootColorLoading = true)
        val unavailable = fallback.copy(rootColorLoading = false)
        val system = fallback.copy(systemColor = systemColor)

        assertFalse(loading.usesRootColors(WallpaperColorMode.SYSTEM_FIRST))
        assertTrue(fallback.usesRootColors(WallpaperColorMode.SYSTEM_FIRST))
        assertTrue(unavailable.usesRootColors(WallpaperColorMode.SYSTEM_FIRST))
        assertFalse(system.usesRootColors(WallpaperColorMode.SYSTEM_FIRST))
        assertTrue(loading.usesRootColors(WallpaperColorMode.ROOT_ONLY))
        assertFalse(unavailable.usesRootColors(WallpaperColorMode.SYSTEM_ONLY))
        assertTrue(loading.seedColors(WallpaperColorMode.SYSTEM_FIRST).isEmpty())
    }

    @Test fun rootSeedSelectionRequiresTheRequestedExtractionMethod() {
        val material = WallpaperSnapshot(null, null, WallpaperStatus.READY, rootColor)
        val android = material.copy(rootColorsFromAndroid = true)
        val mode = WallpaperColorMode.ROOT_ONLY

        assertEquals(listOf(rootColor), material.seedColors(mode, IconColorEngineId.MATERIAL_2025))
        assertEquals(rootColor, material.seedColor(mode, IconColorEngineId.MATERIAL_3))
        assertTrue(material.seedColors(mode, IconColorEngineId.ANDROID_WALLPAPER).isEmpty())
        assertEquals(rootColor, android.seedColor(mode, IconColorEngineId.ANDROID_WALLPAPER))
        assertEquals(WallpaperImagePolicy.STABLE_FALLBACK_COLOR, android.seedColor(mode, IconColorEngineId.MATERIAL_2025))
    }

    @Test fun returningFromCustomColorsDeliversUnchangedWallpaperSeedsOnce() {
        val system = WallpaperSnapshot(null, systemColor, WallpaperStatus.READY, systemColorsResolved = true)
        val root = system.copy(systemColor = null, rootColor = rootColor)
        for ((mode, snapshot) in listOf(
            WallpaperColorMode.SYSTEM_ONLY to system,
            WallpaperColorMode.SYSTEM_FIRST to system,
            WallpaperColorMode.SYSTEM_FIRST to root,
            WallpaperColorMode.ROOT_ONLY to root.copy(rootColorsFromAndroid = true),
        )) {
            val history = WallpaperColorHistory()
            history.sourceChanged(mode)
            assertTrue(history.recordEffective(snapshot, mode))
            assertFalse(history.recordEffective(snapshot, mode))
            history.sourceChanged(WallpaperColorMode.CUSTOM)
            history.sourceChanged(mode)
            assertTrue(mode.id, history.recordEffective(snapshot, mode))
            assertFalse(history.recordEffective(snapshot, mode))
        }
    }

    @Test fun theProviderRepublishesRootColorsAfterCustomModeWithoutDuplicateUpdates() {
        val history = WallpaperColorHistory()
        val shared = WallpaperColorProvider.Colors(root = listOf(rootColor))
        assertTrue(history.recordShared(shared))
        history.sourceChanged(WallpaperColorMode.ROOT_ONLY)
        assertFalse(history.recordShared(shared))
        history.sourceChanged(WallpaperColorMode.CUSTOM)
        history.sourceChanged(WallpaperColorMode.ROOT_ONLY)
        assertTrue(history.recordShared(shared))
        assertFalse(history.recordShared(shared))
        assertTrue(history.recordShared(shared.copy(rootFromAndroid = true)))
    }

    @Test fun quantizationPrefersTheImageColorAndRespectsTransparency() {
        val gray = 0xff777777.toInt()
        val pixels = IntArray(256) { if (it < 224) rootColor else gray }
        assertEquals(listOf(rootColor), WallpaperImagePolicy.seedsFromPixels(pixels))
        assertEquals(listOf(gray), WallpaperImagePolicy.seedsFromPixels(IntArray(100) { gray }))
        assertTrue(WallpaperImagePolicy.seedsFromPixels(IntArray(100) { 0x00777777 }).isEmpty())
    }

    @Test fun quantizationPreservesDistinctWallpaperHues() {
        val red = 0xffff0000.toInt()
        val green = 0xff00ff00.toInt()
        val blue = 0xff0000ff.toInt()
        val pixels = IntArray(256) { when {
            it < 176 -> red
            it < 224 -> green
            else -> blue
        } }
        val seeds = WallpaperImagePolicy.seedsFromPixels(pixels)

        assertEquals(red, seeds.first())
        assertEquals(setOf(red, green, blue), seeds.toSet())
    }

    @Test fun previewsStayWithinImageBoundsEvenForExtremeAspectRatios() {
        for ((width, height) in listOf(1 to Int.MAX_VALUE, Int.MAX_VALUE to 1, Int.MAX_VALUE to Int.MAX_VALUE, 1080 to 2400)) {
            val (imageWidth, imageHeight) = WallpaperImagePolicy.dimensions(
                width, height, WallpaperImagePolicy.MAX_IMAGE_EDGE, WallpaperImagePolicy.MAX_IMAGE_PIXELS,
            )
            assertTrue(imageWidth > 0 && imageHeight > 0)
            assertTrue(maxOf(imageWidth, imageHeight) <= WallpaperImagePolicy.MAX_IMAGE_EDGE)
            assertTrue(imageWidth.toLong() * imageHeight <= WallpaperImagePolicy.MAX_IMAGE_PIXELS)
        }
    }
}
