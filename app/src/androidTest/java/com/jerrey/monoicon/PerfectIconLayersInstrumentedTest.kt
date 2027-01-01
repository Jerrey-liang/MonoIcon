package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.material2025.dynamiccolor.Variant
import com.jerrey.monoicon.theme.color.dynamic.MaterialIconColorEngine
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PerfectIconStore
import com.jerrey.monoicon.theme.mask.PerfectIcons
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import com.jerrey.monoicon.ui.screens.IconStyleExample
import com.jerrey.monoicon.ui.screens.IconStylePreviewRepository
import kotlinx.coroutines.runBlocking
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

    @Test fun shoppingAppForegroundsKeepTheirEntireCenteredFootprintWithoutAnAdaptiveCrop() {
        for (name in listOf("com.jingdong.app.mall", "com.tmall.wireless", "com.taobao.taobao",
            "com.xunmeng.pinduoduo", "com.eg.android.AlipayGphone")) {
            val mask = requireNotNull(PerfectIcons.mask(context, name, 192))
            try {
                val pixels = IntArray(192 * 192)
                mask.getPixels(pixels, 0, 192, 0, 0, 192, 192)
                val visible = pixels.indices.filter { Color.alpha(pixels[it]) >= 32 }
                assertTrue(name, visible.isNotEmpty())
                val left = visible.minOf { it % 192 }
                val right = visible.maxOf { it % 192 }
                val top = visible.minOf { it / 192 }
                val bottom = visible.maxOf { it / 192 }
                assertEquals(name, 191f, (left + right).toFloat(), 3f)
                assertEquals(name, 191f, (top + bottom).toFloat(), 3f)
                assertTrue(name, maxOf(right - left, bottom - top) + 1 in 141..147)
                if (name == "com.jingdong.app.mall") {
                    // The original dog extends to the bottom and is nearly as tall as wide.
                    assertTrue("the dog keeps its lower body", bottom - top >= 130)
                }
            } finally { mask.recycle() }
        }
    }

    @Test fun aDetachedBadgeCannotReplaceTheMainGlyphOrTurnAPlateIntoASquare() {
        val badge = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val plate = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        try {
            for (y in 64 until 78) for (x in 64 until 78) badge.setPixel(x, y, Color.WHITE)
            val encoded = png(badge)
            fun mask() = PerfectIcons.decodeForeground(PerfectIconStore.Layers(png(plate), encoded)).clippedMask(96)
            plate.eraseColor(Color.BLUE)
            assertNull(mask())
            for (y in 24 until 72) for (x in 24 until 72) {
                if (x !in 36 until 60 || y !in 36 until 60) plate.setPixel(x, y, Color.WHITE)
            }
            val recovered = requireNotNull(mask())
            try {
                assertEquals(0, Color.alpha(recovered.getPixel(48, 48)))
                assertEquals(255, Color.alpha(recovered.getPixel(48, 20)))
                assertEquals(0, Color.alpha(recovered.getPixel(0, 0)))
            } finally { recovered.recycle() }
        } finally {
            badge.recycle()
            plate.recycle()
        }
    }

    @Test fun completeIllustrationsSurviveEmptyForegroundsAndPublisherBadgesInBothThemes() {
        for (name in listOf("com.miHoYo.Yuanshen", "com.tencent.tmgp.pubgmhd", "com.netease.dwrg")) {
            val mask = requireNotNull(PerfectIcons.mask(context, name, 192))
            try {
                assertEquals(name, Bitmap.Config.ARGB_8888, mask.config)
                assertEquals(name, 0, Color.alpha(mask.getPixel(24, 24)))
                assertEquals(name, 255, Color.alpha(mask.getPixel(96, 96)))
                val center = (50..140 step 3).flatMap { y -> (50..140 step 3).map { x -> x to y } }
                val (lo, hi) = center.sortedBy { (x, y) -> Color.red(mask.getPixel(x, y)) }
                    .let { it.first() to it.last() }
                for ((ink, plate) in listOf(Color.WHITE to Color.BLACK, Color.BLACK to Color.WHITE)) {
                    val output = render(themed(mask, ink, plate))
                    try {
                        fun red(point: Pair<Int, Int>): Int {
                            fun scaled(value: Int) = (96f + (value - 96) * 0.65f / 0.75f).toInt()
                            return Color.red(output.getPixel(scaled(point.first), scaled(point.second)))
                        }
                        assertTrue(name, red(hi) > red(lo))
                    } finally { output.recycle() }
                }
            } finally { mask.recycle() }
        }
    }

    @Test fun illustratedCoversLoseOnlyTheExteriorMatte() {
        for (name in listOf("com.ilongyuan.cytus.ly", "com.tencent.fvb")) {
            val mask = requireNotNull(PerfectIcons.mask(context, name, 192))
            try {
                // Detail should reach the left part of the motif. The original
                // baked-in white frame would leave this whole strip uniform.
                val strip = (32..45).flatMap { x ->
                    (64..128).map { y -> Color.red(mask.getPixel(x, y)) }
                }
                assertTrue(name, strip.max() - strip.min() > 36)
                assertEquals(name, 0, Color.alpha(mask.getPixel(24, 24)))
                assertEquals(name, 255, Color.alpha(mask.getPixel(96, 96)))
            } finally { mask.recycle() }
        }
    }

    @Test fun multipleCornerStickersDoNotHideTheGameAndSmallWordmarksRemainReadable() {
        for (name in listOf("com.tencent.tmgp.sgame", "com.tencent.tmgp.cf", "com.tencent.tmgp.projectg")) {
            val mask = requireNotNull(PerfectIcons.mask(context, name, 192))
            try {
                assertEquals(name, 255, Color.alpha(mask.getPixel(96, 96)))
                assertEquals(name, 0, Color.alpha(mask.getPixel(4, 4)))
            } finally { mask.recycle() }
        }
        val text = requireNotNull(PerfectIcons.mask(context, "com.xiyou.english", 192))
        try {
            val columns = (0 until 192).filter { x ->
                (0 until 192).any { y -> Color.alpha(text.getPixel(x, y)) >= 96 }
            }
            assertTrue(columns.last() - columns.first() >= 138)
        } finally { text.recycle() }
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

    @Test fun dominantInkFollowsThePaletteAndDetailStaysVisibleAcrossVariants() {
        for (body in listOf(Color.BLACK, Color.WHITE)) {
            val mask = detailedMask(body)
            try {
                for (dark in listOf(false, true)) for (variant in Variant.entries) {
                    val colors = MaterialIconColorEngine.iconColorsForSource(0xff6250aa.toInt(), dark, variant)
                    val icon = render(themed(mask, colors.foreground, colors.background))
                    try {
                        val label = "body=$body dark=$dark variant=$variant"
                        assertEquals(label, colors.foreground, icon.getPixel(70, 96))
                        assertEquals("hole $label", colors.background, icon.getPixel(96, 96))
                        assertEquals("margin $label", colors.background, icon.getPixel(30, 96))
                        val detail = icon.getPixel(122, 96)
                        assertTrue("detail against plate $label", ColorUtils.calculateContrast(detail, colors.background) >= 3.0)
                        assertTrue("detail against ink $label", ColorUtils.calculateContrast(detail, colors.foreground) >= 2.0)
                    } finally { icon.recycle() }
                }
            } finally { mask.recycle() }
        }
    }

    @Test fun aBoundLauncherIconFollowsDayNightChangesWithoutReplacingItsMask() {
        val mask = detailedMask(Color.BLACK)
        val light = MaterialIconColorEngine.iconColorsForSource(0xff6250aa.toInt(), dark = false)
        val dark = MaterialIconColorEngine.iconColorsForSource(0xff6250aa.toInt(), dark = true)
        val recipe = ThemedIconBuilder.Recipe(
            mask, light.foreground, light.background, MaskStrategy.SOURCE_PERFECT_ICONS, tonal = true,
        )
        val palette = LauncherPaletteSnapshot::class.java.getDeclaredField("palette").apply { isAccessible = true }
        val original = palette.get(null)
        try {
            val drawable = ThemedIconBuilder.drawable(recipe).drawable
            for (colors in listOf(light, dark, light)) {
                palette.set(null, colors)
                val frame = render(drawable)
                try {
                    assertEquals(colors.foreground, frame.getPixel(80, 96))
                    assertEquals(colors.background, frame.getPixel(96, 96))
                } finally { frame.recycle() }
            }
        } finally {
            palette.set(null, original)
            mask.recycle()
        }
    }

    @Test fun previewAndClonedLargeTileUseTheSameForegroundAndFixedMargin() = runBlocking {
        val mask = detailedMask(Color.BLACK)
        val colors = MaterialIconColorEngine.iconColorsForSource(0xff4285f4.toInt(), dark = true)
        val example = IconStyleExample("perfect", null, mask, MaskStrategy.SOURCE_PERFECT_ICONS, tonal = true)
        val preview = IconStylePreviewRepository.renderExamples(
            listOf(example), colors, 100, 100, generatedIconBorderRatio = 0f, generatedArtworkRadiusFraction = 0.5f,
        ).single()
        val drawable = themed(mask, colors.foreground, colors.background)
        val launcher = render(drawable)
        val tile = render(drawable.forLargeIcon(384, 192).constantState.newDrawable(), width = 384)
        try {
            assertTrue("generated-only controls must not change the preview", preview.sameAs(launcher))
            for (x in listOf(30, 70, 96, 122, 162)) {
                assertEquals("no stretching or re-tinting at $x", launcher.getPixel(x, 96), tile.getPixel(x + 96, 96))
            }
        } finally {
            listOf(tile, launcher, preview, mask).forEach(Bitmap::recycle)
        }
    }

    private fun detailedMask(body: Int): Bitmap {
        val foreground = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 16 until 48) for (x in 16 until 48) {
            if (x in 30..33 && y in 30..33) continue
            val detail = x in 37..42 && y in 28..35
            foreground.setPixel(x, y, if (detail) body xor 0x00ffffff else body)
        }
        val bytes = png(foreground)
        foreground.recycle()
        return requireNotNull(PerfectIcons.decodeForeground(PerfectIconStore.Layers(bytes, bytes)).clippedMask(192))
    }

    private fun themed(mask: Bitmap, glyph: Int, plate: Int) = ThemedIconBuilder.drawable(
        ThemedIconBuilder.Recipe(mask, glyph, plate, MaskStrategy.SOURCE_PERFECT_ICONS, tonal = true),
        EffectiveIconStyle(IconSourceChain.DEFAULT, roundnessPercent = 100, sizePercent = 100, borderPercent = 100),
        dynamicColors = false,
    ).drawable

    private fun render(drawable: Drawable, width: Int = 192) =
        Bitmap.createBitmap(width, 192, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, width, 192)
            drawable.draw(Canvas(it))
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
