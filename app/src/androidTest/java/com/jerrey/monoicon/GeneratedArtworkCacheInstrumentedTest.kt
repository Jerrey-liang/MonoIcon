package com.jerrey.monoicon

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.render.GeneratedArtworkCache
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratedArtworkCacheInstrumentedTest {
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
