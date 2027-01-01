package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratedArtworkRenderingInstrumentedTest {
    @Test fun calculatorKeepsBothEndsWithIndependentAndFollowingRoundness() {
        val mask = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        for (top in listOf(10f, 74f)) canvas.drawRect(10f, top, 90f, top + 16f, Paint())
        val style = EffectiveIconStyle(IconSourceChain.DEFAULT, 100, 100, 100)
        try {
            for (source in listOf(MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_SEPARATED)) {
                val recipe = ThemedIconBuilder.Recipe(mask, Color.WHITE, Color.BLACK, source,
                    tonal = true, identity = "com.miui.calculator/.Calculator")
                for (follow in listOf(false, true)) for (target in listOf(null) + ArtworkCutoutTarget.entries) {
                    val settings = style.copy(generatedArtworkRoundnessPercent = if (follow) 0 else 100,
                        generatedArtworkFollowIconRoundness = follow, artworkCutout = target != null,
                        artworkCutoutTarget = target ?: ArtworkCutoutTarget.WALLPAPER)
                    val icon = ThemedIconBuilder.drawable(recipe, settings, dynamicColors = false).drawable
                    val output = render(icon, 240, 240)
                    try {
                        val mark = when (target) {
                            null, ArtworkCutoutTarget.ICON_BACKGROUND_SOLID -> Color.WHITE
                            ArtworkCutoutTarget.WALLPAPER -> Color.TRANSPARENT
                            ArtworkCutoutTarget.ICON_BACKGROUND -> Color.BLACK
                            ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT -> Color.rgb(128, 128, 128)
                        }
                        val plate = Color.BLACK
                        if (target == ArtworkCutoutTarget.ICON_BACKGROUND) {
                            for (y in listOf(58, 181)) {
                                assertTrue((39 until 50).any { output.getPixel(it, y) != plate })
                                assertTrue((190..200).any { output.getPixel(it, y) != plate })
                            }
                        }
                        for (x in listOf(50, 189)) for (y in listOf(58, 181)) {
                            assertEquals("the full length of each bar is visible", mark, output.getPixel(x, y))
                        }
                        assertEquals("the end is still rounded", plate, output.getPixel(44, 44))
                        assertEquals("the gap stays open", plate, output.getPixel(120, 120))
                    } finally { output.recycle() }
                }
            }
        } finally { mask.recycle() }
    }

    @Test fun roundingAffectsInnerArtworkAndKeepsPlateAlphaAndSourceAcrossPalettes() {
        val mask = squareMask()
        val original = requireNotNull(mask.copy(Bitmap.Config.ARGB_8888, false))
        try {
            for ((foreground, background) in listOf(Color.BLACK to Color.LTGRAY, Color.WHITE to Color.DKGRAY)) {
                val images = listOf(0f, 0.25f, 0.5f).map { radius ->
                    render(drawable(mask, foreground, background, radius), 240, 240)
                }
                try {
                    val pixels = images.map { image -> IntArray(240 * 240).also { image.getPixels(it, 0, 240, 0, 0, 240, 240) } }
                    for (i in pixels[0].indices) for (image in 1..2) {
                        assertEquals("outer plate coverage is independent of inner roundness",
                            Color.alpha(pixels[0][i]), Color.alpha(pixels[image][i]))
                    }
                    assertFalse("intermediate roundness changes the inner corners", images[0].sameAs(images[1]))
                    assertFalse("circle changes intermediate corners", images[1].sameAs(images[2]))
                    for (image in images) assertEquals("center tone is retained", foreground, image.getPixel(120, 120))
                    assertTrue("cached source is unchanged", original.sameAs(mask))
                } finally { images.forEach(Bitmap::recycle) }
            }
        } finally { original.recycle(); mask.recycle() }
    }

    @Test fun nativeAndLawniconsIgnoreArtworkShapeAndClonesRetainRoundedGeneratedGeometry() {
        val mask = squareMask()
        try {
            val nativeDefault = render(drawable(mask, Color.BLACK, Color.LTGRAY, 0f, generated = false), 240, 240)
            val nativeRounded = render(drawable(mask, Color.BLACK, Color.LTGRAY, 0.5f, generated = false), 240, 240)
            try { assertTrue("authored monochrome resource is unchanged", nativeDefault.sameAs(nativeRounded)) }
            finally { nativeDefault.recycle(); nativeRounded.recycle() }
            for ((width, height) in listOf(240 to 240, 480 to 240, 240 to 480)) for (border in listOf(0f, 0.5f, 1f)) {
                val icon = drawable(mask, Color.BLACK, Color.LTGRAY, 0.5f, border).forLargeIcon(width, height)
                val output = render(icon, width, height)
                val clone = render(icon.constantState.newDrawable(), width, height)
                try { assertTrue("clones keep rounded artwork at $width x $height and border $border", output.sameAs(clone)) }
                finally { output.recycle(); clone.recycle() }
            }
        } finally { mask.recycle() }
    }

    @Test fun alphaOnlyMasksAndTonalMasksUseTheSameRoundedFootprint() {
        val tonal = squareMask()
        val alpha = MaskBitmapIO.create(MaskBitmapIO.read(tonal), tonal.width, tonal.height)
        try {
            val alphaIcon = render(drawable(alpha, Color.WHITE, Color.DKGRAY, 0.5f), 240, 240)
            val tonalIcon = render(ColoredMonochromeDrawable(tonal, Color.WHITE, Color.DKGRAY,
                roundnessPercent = 100, sizePercent = 100, dynamicColors = false,
                adjustGeneratedBorder = true, tonal = true, generatedArtworkRadiusFraction = 0.5f), 240, 240)
            try { assertTrue("alpha and white tonal masks retain the same artwork", alphaIcon.sameAs(tonalIcon)) }
            finally { alphaIcon.recycle(); tonalIcon.recycle() }
        } finally { tonal.recycle(); alpha.recycle() }
    }

    private fun drawable(mask: Bitmap, foreground: Int, background: Int, radius: Float,
                         border: Float = 1f, generated: Boolean = true) = ColoredMonochromeDrawable(
        mask, foreground, background, roundnessPercent = 100, sizePercent = 100, dynamicColors = false,
        generatedBorderRatio = border, adjustGeneratedBorder = generated, generatedArtworkRadiusFraction = radius,
    )

    private fun squareMask() = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRect(20f, 20f, 80f, 80f, Paint().apply { color = Color.WHITE })
    }

    private fun render(drawable: Drawable, width: Int, height: Int) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(it))
        }
}
