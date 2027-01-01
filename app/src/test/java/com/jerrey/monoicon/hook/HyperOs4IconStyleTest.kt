package com.jerrey.monoicon.hook

import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HyperOs4IconStyleTest {
    private val original = HyperOs4IconStyle(
        "pixel_default", "material_2025", "tonal_spot", false, IconSourceChain.DEFAULT,
    )

    @Test fun containedBorderInvalidatesPreviouslyExportedIcons() {
        // Published v8 signature for these settings, before complete-artwork containment.
        val previousExport = "c9c0030331d99ea4bd0b8057c1044eaf2465be717a6e7fd5e8b6c694f160d702"
        assertNotEquals(previousExport, original.signature())
    }

    @Test fun changingAnAppSelectionRequiresNewExportEvenWhenPaletteIsUnchanged() {
        val appChain = original.sourceChain.withEnabled(IconSource.LAWNICONS, false)
        val excluded = original.copy(appOverrides = mapOf("com.example.app" to AppIconOverrides(sourceChain = appChain)))
        assertNotEquals(original.signature(), excluded.signature())
        assertEquals(original.signature(), excluded.copy(appOverrides = emptyMap()).signature())
    }

    @Test fun preferenceSetIterationOrderDoesNotInvalidateAnOtherwiseIdenticalGeneration() {
        val chain = IconSourceChain(enabled = original.sourceChain.enabled.toList().reversed().toSet())
        assertEquals(original.signature(), original.copy(sourceChain = chain).signature())
    }

    @Test fun mainlandSortingAndEnabledSourcesInvalidateAnExportIndependently() {
        val regional = original.mainlandSourceChain
        val moved = original.copy(mainlandSourceChain = regional.move(IconSource.NATIVE, -2))
        val disabled = original.copy(mainlandSourceChain = regional.withEnabled(IconSource.PERFECT_ICONS, false))
        assertEquals(3, listOf(original, moved, disabled).map { it.signature() }.toSet().size)
        assertEquals(IconSourceChain.DEFAULT, moved.sourceChain)
        assertEquals(original.signature(), moved.copy(mainlandSourceChain = regional).signature())
    }

    @Test fun changingGamePriorityAloneRequiresANewExport() {
        val games = original.gameSourceChain
        val moved = original.copy(gameSourceChain = games.move(IconSource.LAWNICONS, 1))
        val disabled = original.copy(gameSourceChain = games.withEnabled(IconSource.LAWNICONS, false))
        assertEquals(3, listOf(original, moved, disabled).map { it.signature() }.toSet().size)
        assertEquals(IconSourceChain.DEFAULT, moved.sourceChain)
        assertEquals(IconSourceChain.MAINLAND_DEFAULT, moved.mainlandSourceChain)
        assertEquals(original.signature(), disabled.copy(gameSourceChain = games).signature())
    }

    @Test fun switchingEngineOrVariantInvalidatesEvenVariantsWithMatchingColorOutput() {
        assertNotEquals(original.signature(), original.copy(engine = "material_3").signature())
        assertNotEquals(original.signature(), original.copy(variant = "monochrome").signature())
        assertNotEquals(original.signature(), original.copy(circle = true).signature())
    }

    @Test fun eachGeometryControlRequiresNewImagesWithTheSamePalette() {
        val baseline = original.copy(circle = true, roundnessPercent = 0, sizePercent = 0)
        assertNotEquals(baseline.signature(), baseline.copy(roundnessPercent = 50).signature())
        assertNotEquals(baseline.signature(), baseline.copy(roundnessPercent = 100).signature())
        assertNotEquals(baseline.signature(), baseline.copy(sizePercent = 50).signature())
        assertNotEquals(baseline.signature(), baseline.copy(sizePercent = 100).signature())
    }

    @Test fun shrinkingGeneratedBorderRequiresNewImagesEvenWithTheSamePaletteAndGeometry() {
        assertNotEquals(original.signature(), original.copy(generatedBorderPercent = 50).signature())
        assertNotEquals(original.signature(), original.copy(generatedBorderPercent = 0).signature())
        assertEquals(original.signature(), original.copy(generatedBorderPercent = 100).signature())
    }

    @Test fun artworkRoundnessAndFollowingOuterCornersInvalidateExportedImages() {
        assertNotEquals(original.signature(), original.copy(generatedArtworkRoundnessPercent = 50).signature())
        assertNotEquals(original.signature(), original.copy(generatedArtworkFollowIconRoundness = true).signature())
        assertEquals(original.copy(generatedArtworkRoundnessPercent = 100).signature(),
            original.copy(generatedArtworkRoundnessPercent = 150).signature())
    }

    @Test fun globalPriorityAndEveryPerAppParameterInvalidateExports() {
        val moved = original.sourceChain.move(IconSource.PERFECT_ICONS, -1)
        val disabled = original.sourceChain.withEnabled(IconSource.PERFECT_ICONS, false)
        assertNotEquals(original.signature(), original.copy(sourceChain = moved).signature())
        assertNotEquals(original.signature(), original.copy(sourceChain = disabled).signature())
        assertNotEquals(original.signature(), original.copy(artworkCutout = true).signature())
        val solid = original.copy(artworkCutout = true)
        assertEquals(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, solid.artworkCutoutTarget)
        val targets = ArtworkCutoutTarget.entries
        assertEquals(targets.size, targets.map { solid.copy(artworkCutoutTarget = it).signature() }.distinct().size)
        val translucent = solid.copy(artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT)
        assertNotEquals(translucent.signature(), translucent.copy(artworkCutoutTransparency = 20).signature())
        assertEquals(translucent.copy(artworkCutoutTransparency = 0).signature(),
            translucent.copy(artworkCutoutTransparency = -1).signature())
        for (override in listOf(AppIconOverrides(sourceChain = moved), AppIconOverrides(artwork = IconArtwork.HYPER_OS),
            AppIconOverrides(roundnessPercent = 10), AppIconOverrides(sizePercent = 0),
            AppIconOverrides(borderPercent = 0), AppIconOverrides(generatedArtworkRoundnessPercent = 50),
            AppIconOverrides(generatedArtworkFollowIconRoundness = false), AppIconOverrides(artworkCutout = false),
            AppIconOverrides(artworkCutoutTransparency = 40),
            AppIconOverrides(artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND))) {
            assertNotEquals(original.signature(), original.copy(appOverrides = mapOf("com.example.a" to override)).signature())
        }
        val a = "com.example.a" to AppIconOverrides(sizePercent = 60)
        val b = "com.example.b" to AppIconOverrides(sourceChain = disabled)
        assertEquals(original.copy(appOverrides = linkedMapOf(a, b)).signature(),
            original.copy(appOverrides = linkedMapOf(b, a)).signature())
    }
}
