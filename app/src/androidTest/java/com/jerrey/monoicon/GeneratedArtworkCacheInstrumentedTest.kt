package com.jerrey.monoicon

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jerrey.monoicon.cache.MonochromeCache
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ArtworkMasks
import com.jerrey.monoicon.theme.render.GeneratedArtworkCache
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratedArtworkCacheInstrumentedTest {
    @Test
    fun unknownSourceCannotShareAGeneratedLuminanceCacheEntry() {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        fun key(source: Int) = MonochromeCache.shared.buildKey("theme", "desktop", "demo.app", bitmap, source)
        assertNotNull(key(MaskStrategy.SOURCE_LUMINANCE))
        assertNull(key(-1))
        assertNull(key(Int.MAX_VALUE))
    }

    @Test
    fun solidMaskCannotBeCreatedForAuthoredOrUnknownSourcesEvenWhenCalledDirectly() {
        val alpha = ByteArray(32 * 32) { if (it % 32 in 6..25 && it / 32 in 6..25) 126 else 0 }
        val source = MaskBitmapIO.create(alpha, 32, 32)
        for (type in listOf(null, 0, -1, Int.MAX_VALUE, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_LAWNICONS,
            MaskStrategy.SOURCE_PERFECT_ICONS, MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)) {
            val masks = ArtworkMasks(type, nonSystemApp = true, identity = "demo.app")
            val outline = masks.outline(source)
            assertSame("source=$type", source, masks.solid(source))
            assertSame(outline, masks.outline(source))
        }
        assertSame(source, ArtworkMasks(MaskStrategy.SOURCE_SEPARATED, nonSystemApp = false, identity = "demo.app").solid(source))
        assertSame(source, ArtworkMasks(MaskStrategy.SOURCE_SEPARATED).solid(source))
        for (id in listOf(null, "unknown", "com.miui.notes/.Main", "com.xiaomi.calendar")) {
            assertSame(source, ArtworkMasks(MaskStrategy.SOURCE_SEPARATED, nonSystemApp = true, identity = id).solid(source))
        }
        val generated = ArtworkMasks(MaskStrategy.SOURCE_SEPARATED, nonSystemApp = true, identity = "demo.app").solid(source)
        assertEquals(255, MaskBitmapIO.read(generated)[16 * 32 + 16].toInt() and 255)
        assertArrayEquals(alpha, MaskBitmapIO.read(source))
    }

    @Test
    fun innerOutlineIsSharedByMaskAndRecomputedWhenTheRoundedShapeChanges() {
        val side = 127
        val alpha = ByteArray(side * side) { i ->
            if (i % side in 12..114 && i / side in 12..114) 255.toByte() else 0
        }
        val source = MaskBitmapIO.create(alpha, side, side)
        val rounded = requireNotNull(GeneratedArtworkCache(source).rounded(0.5f)).mask
        val masks = ArtworkMasks(MaskStrategy.SOURCE_AOSP_LEGACY, nonSystemApp = true, identity = "demo.app")
        val squareEdge = masks.outline(source)
        assertSame(squareEdge, masks.outline(source))
        val roundEdge = masks.outline(rounded)
        assertSame(roundEdge, masks.outline(rounded))
        assertNotSame(squareEdge, roundEdge)
        val corner = 12 * side + 12
        assertEquals(255, MaskBitmapIO.read(squareEdge)[corner].toInt() and 255)
        assertEquals(0, MaskBitmapIO.read(roundEdge)[corner].toInt())
        assertTrue(squareEdge.sameAs(masks.outline(source)))
        val solid = masks.solid(source)
        assertSame(solid, masks.solid(source))
        assertEquals(255, MaskBitmapIO.read(solid)[corner].toInt() and 255)
        assertEquals(0, MaskBitmapIO.read(masks.solid(rounded))[corner].toInt())
        assertTrue(squareEdge.sameAs(masks.outline(source)))
        assertArrayEquals(alpha, MaskBitmapIO.read(source))
    }

    @Test
    fun bindingsShareOnlyMatchingRadiiAndKeepPreviousFramesAlive() {
        val side = 63
        for (config in listOf(Bitmap.Config.ALPHA_8, Bitmap.Config.ARGB_8888)) {
            val source = Bitmap.createBitmap(side, side, config)
            source.eraseColor(0xff4381ac.toInt())
            val original = MaskBitmapIO.read(source)
            val cache = GeneratedArtworkCache(source)
            assertNull(cache.rounded(0f))
            val first = requireNotNull(cache.rounded(0.5f))
            assertSame(first, cache.rounded(0.5f))
            val second = requireNotNull(cache.rounded(0.1f))
            assertNotSame(first, second)
            assertSame(second, cache.rounded(0.1f))
            assertFalse(first.mask.isRecycled)
            assertEquals(config, first.mask.config)
            assertEquals(0, MaskBitmapIO.read(first.mask).first().toInt())
            assertArrayEquals(original, MaskBitmapIO.read(source))
            assertFalse(MaskBitmapIO.read(first.mask).contentEquals(MaskBitmapIO.read(second.mask)))
        }
    }
}
