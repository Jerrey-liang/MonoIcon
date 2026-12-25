package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PerfectIconStore
import com.jerrey.monoicon.theme.mask.PerfectIcons
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class PerfectIconLayersInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun bundledCatalogMatchesExactPackage() {
        assertTrue(PerfectIcons.isSupported(context, "com.eg.android.AlipayGphone"))
        assertTrue(PerfectIcons.isSupported(context, "ru.aaaaaacj.installer"))
        assertFalse(PerfectIcons.isSupported(context, "com.eg.android.alipaygphone"))
        assertFalse(PerfectIcons.isSupported(context, "com.eg.android.AlipayGphone/.OtherActivity"))
    }

    @Test fun foregroundIsAvailableOnTheFirstLookupWithoutNetworkOrAProvider() {
        val name = "com.eg.android.AlipayGphone"
        val first = requireNotNull(PerfectIcons.mask(context, name, 192))
        assertEquals(192, first.width)
        assertTrue(first.sameAs(requireNotNull(PerfectIcons.mask(context, name, 192))))
        assertNull(PerfectIcons.mask(context, "missing.fixture.package", 192))
    }

    @Test fun themedPlateShowsThroughTheForegroundRegardlessOfUpstreamBackground() {
        val foreground = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            for (y in 8 until 24) for (x in 8 until 24) {
                if (x in 14..17 && y in 14..17) continue
                val tone = if (x < 16) 255 else 0
                setPixel(x, y, Color.argb(if (y < 12) 128 else 255, tone, tone, tone))
            }
        }
        val background = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val encodedForeground = png(foreground)
        fun mask() = requireNotNull(PerfectIcons.decodeForeground(
            PerfectIconStore.Layers(png(background), encodedForeground),
        ).clippedMask(96))
        val plain = mask()
        for (y in 0 until background.height) for (x in 0 until background.width) {
            background.setPixel(x, y, if ((x / 8 + y / 8) % 2 == 0) Color.MAGENTA else Color.YELLOW)
        }
        val patterned = mask()
        assertTrue(plain.sameAs(patterned))
        assertEquals(Bitmap.Config.ARGB_8888, patterned.config)
        assertEquals(0, Color.alpha(patterned.getPixel(48, 48)))
        assertEquals(128, Color.alpha(patterned.getPixel(32, 22)))
        assertEquals(Color.WHITE, patterned.getPixel(32, 48))
        assertEquals(Color.BLACK, patterned.getPixel(64, 48))

        val appearance = EffectiveIconStyle(IconSourceChain.DEFAULT, roundnessPercent = 0, sizePercent = 100,
            borderPercent = 100)
        val light = Color.rgb(242, 225, 251)
        val dark = Color.rgb(48, 32, 55)
        for ((glyph, plate) in listOf(dark to light, light to dark)) {
            val recipe = ThemedIconBuilder.Recipe(patterned, glyph, plate, MaskStrategy.SOURCE_PERFECT_ICONS, tonal = true)
            val drawable = ThemedIconBuilder.drawable(recipe, appearance, dynamicColors = false).drawable
            val result = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(Canvas(result))
            assertEquals(plate, result.getPixel(4, 48))
            assertEquals(plate, result.getPixel(48, 48))
            assertNotEquals(result.getPixel(32, 48), result.getPixel(64, 48))
            result.recycle()
        }
    }

    @Test fun emptyAndFlatForegroundsLetTheNextSourceSupplyTheGlyph() {
        val background = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
            for (y in 8 until 16) for (x in 8 until 16) setPixel(x, y, Color.WHITE)
        }
        val encodedBackground = png(background)
        val foreground = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        for (color in listOf(Color.TRANSPARENT, Color.WHITE, Color.BLACK)) {
            foreground.eraseColor(color)
            val pair = PerfectIconStore.Layers(encodedBackground, png(foreground))
            assertNull(PerfectIcons.decodeForeground(pair).clippedMask(96))
        }
    }

    private fun png(bitmap: Bitmap) = ByteArrayOutputStream().use { out ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        out.toByteArray()
    }
}
