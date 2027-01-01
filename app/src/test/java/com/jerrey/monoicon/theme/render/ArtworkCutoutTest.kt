package com.jerrey.monoicon.theme.render

import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.theme.mask.MaskStrategy
import org.junit.Assert.*
import org.junit.Test

class ArtworkCutoutTest {
    @Test fun unknownSourcesAreNeverReportedAsGenerated() {
        for (unknown in listOf(Int.MIN_VALUE, -1, 0, Int.MAX_VALUE)) {
            assertNull(MaskStrategy.iconSource(unknown))
        }
    }

    @Test fun solidFillRequiresBothANonSystemAppAndAResolvedGeneratedSource() {
        val generated = listOf(MaskStrategy.SOURCE_FOREGROUND, MaskStrategy.SOURCE_LUMINANCE,
            MaskStrategy.SOURCE_AOSP_ADAPTIVE, MaskStrategy.SOURCE_AOSP_LEGACY,
            MaskStrategy.SOURCE_AOSP_ADAPTIVE_SILHOUETTE, MaskStrategy.SOURCE_SEPARATED)
        val other = listOf(null, -1, 0, Int.MAX_VALUE, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_LAWNICONS,
            MaskStrategy.SOURCE_PERFECT_ICONS, MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)
        for (target in listOf(null) + ArtworkCutoutTarget.entries) {
            for (source in generated + other) for (nonSystemApp in listOf(false, true)) {
                val masks = ArtworkMasks(source, nonSystemApp = nonSystemApp, identity = "demo.app")
                val expected = target.takeUnless {
                    it == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID && (source in other || !nonSystemApp)
                }
                assertEquals(expected, target.forSource(masks))
                val palette = ArtworkPalette(-1, 0xff000000.toInt(), target, masks = masks)
                assertEquals(expected, palette.target)
                assertEquals(expected != null, palette.cutout)
                assertEquals(expected == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, palette.solid)
                val refreshed = palette.withCutout(null, 0).copy(foreground = 0xff333333.toInt()).withCutout(target, 100)
                assertEquals(expected, refreshed.target)
                assertSame(refreshed, refreshed.withCutout(target, 100))
            }
        }
        assertNull(ArtworkPalette(-1, -1, ArtworkCutoutTarget.ICON_BACKGROUND_SOLID).target)
    }

    @Test fun onlyTranslucentArtworkMixesTheTwoColors() {
        val foreground = 0xff204060.toInt()
        val background = 0xffc8c8c8.toInt()
        for (target in listOf(null) + ArtworkCutoutTarget.entries) {
            val palette = ArtworkPalette(foreground, background, target,
                masks = ArtworkMasks(MaskStrategy.SOURCE_AOSP_ADAPTIVE, nonSystemApp = true, identity = "demo.app"))
            assertEquals(background, palette.plate)
            assertEquals(target == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, palette.solid)
            assertEquals(target == ArtworkCutoutTarget.ICON_BACKGROUND, palette.outline)
            assertEquals(target == ArtworkCutoutTarget.WALLPAPER, palette.throughToWallpaper)
            if (target == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT) {
                assertEquals(0xff748494.toInt(), palette.ink)
                assertEquals(0xff9ea6ae.toInt(), palette.copy(transparency = 75).ink)
                assertEquals(foreground, palette.copy(transparency = -1).ink)
                assertEquals(background, palette.copy(transparency = 115).ink)
            } else {
                assertEquals(foreground, palette.ink)
                assertEquals(foreground, palette.copy(transparency = 100).ink)
            }
            val bare = palette.copy(background = 0)
            assertFalse(bare.cutout)
            assertFalse(bare.solid)
            assertEquals(foreground, bare.ink)
        }
    }

    @Test fun removableToolsRejectSolidEvenWithStaleMetadataButKeepOtherCutouts() {
        val blocked = listOf(null, "", "unknown", "framework:12", "com.miui.notes", "com.miui.notes/.Main",
            "com.xiaomi.scanner/.Scanner", "com.android.deskclock")
        for (id in blocked + listOf("com.miui.notes.extra", "org.example.notes/.Main")) {
            val masks = ArtworkMasks(MaskStrategy.SOURCE_SEPARATED, nonSystemApp = true, identity = id)
            for (effect in ArtworkCutoutTarget.entries) {
                val expected = effect.takeUnless { id in blocked && it == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID }
                assertEquals(id, expected, effect.forSource(masks))
            }
        }
    }

    @Test fun outlineFollowsTheInsideOfSolidAndPartiallyCoveredEdgesAtEveryResolution() {
        for (width in listOf(31, 192, 641)) {
            val height = width - 2
            val alpha = ByteArray(width * height)
            val inset = width / 5
            for (y in inset until height - inset) {
                alpha.fill(255.toByte(), y * width + inset, (y + 1) * width - inset)
            }
            val row = width * (height / 2)
            alpha[row + inset] = 94
            alpha[row + width / 2] = 0
            val original = alpha.copyOf()
            val edge = ArtworkMasks.innerEdge(alpha, width, height)
            assertArrayEquals(original, alpha)
            assertEquals(94, edge[row + inset].toInt())
            assertEquals(0, edge[row + width / 3].toInt())
            assertEquals(0, edge[row + width / 2].toInt())
            assertEquals(255, edge[row + width / 2 - 1].toInt() and 255)
            assertTrue(edge.indices.all { (edge[it].toInt() and 255) <= (alpha[it].toInt() and 255) })
        }
    }

    @Test fun narrowAndFullBleedStrokesStayVisible() {
        assertArrayEquals(byteArrayOf(76), ArtworkMasks.innerEdge(byteArrayOf(76), 1, 1))
        val alpha = ByteArray(81) { 230.toByte() }
        val outline = ArtworkMasks.innerEdge(alpha, 9, 9)
        assertEquals(230, outline[0].toInt() and 255)
        assertEquals(230, outline.last().toInt() and 255)
        assertEquals(0, outline[40].toInt())
        val line = ByteArray(96 * 96) { if (it % 96 == 41) 110 else 0 }
        assertArrayEquals(line, ArtworkMasks.innerEdge(line, 96, 96))
    }
}
