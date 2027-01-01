package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.LiveIconArtwork
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtworkRenderingInstrumentedTest {
    private val ink = 0xff5a4310.toInt()
    private val base = 0xfffadeac.toInt()
    private val wallpaper = 0xff174f70.toInt()
    private val style = EffectiveIconStyle(IconSourceChain.DEFAULT, 25, 100, 100)

    private fun sample(lightMark: Boolean = true): Bitmap {
        val source = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        source.eraseColor(if (lightMark) Color.rgb(24, 72, 151) else Color.rgb(252, 251, 248))
        Canvas(source).drawRect(32f, 32f, 96f, 96f, Paint().apply { color = if (lightMark) Color.WHITE else Color.BLACK })
        val raw = BitmapDrawable(InstrumentationRegistry.getInstrumentation().targetContext.resources, source)
        val strategy = AospMonochromeMaskStrategy(1f, IconSourceChain(listOf(IconSource.GENERATED)), 192)
        val result = requireNotNull(strategy.generate(raw, "org.sample/.Launcher", true))
        assertEquals(MaskStrategy.SOURCE_SEPARATED, result.source)
        assertTrue(result.tonal)
        assertFalse(source.isRecycled)
        return requireNotNull(result.mask)
    }

    private fun icon(
        mask: Bitmap, cutout: Boolean, source: Int = MaskStrategy.SOURCE_SEPARATED,
        id: String? = "org.sample/.Launcher", fg: Int = ink, bg: Int = base, tonal: Boolean = true,
        target: ArtworkCutoutTarget = ArtworkCutoutTarget.WALLPAPER,
        transparency: Int = 50,
        nonSystemApp: Boolean = true,
    ): ColoredMonochromeDrawable {
        val recipe = ThemedIconBuilder.Recipe(mask, fg, bg, source, tonal, id, nonSystemApp)
        return ThemedIconBuilder.drawable(recipe, style.copy(artworkCutout = cutout, artworkCutoutTarget = target,
            artworkCutoutTransparency = transparency), dynamicColors = false).drawable
    }

    @Test
    fun staleUserFlagCannotEnableSolidFillForRemovableToolsOrAnonymousRecipes() {
        val mask = sample()
        val target = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        for (id in listOf(null, "unknown", "com.miui.notes/.Main", "com.xiaomi.scanner", "org.example.notes")) {
            val normal = icon(mask, false, id = id)
            val solid = icon(mask, true, id = id, target = target, nonSystemApp = true)
            val blocked = id != "org.example.notes"
            assertEquals(id, blocked, draw(normal).sameAs(draw(solid)))
            assertEquals(id, blocked, draw(normal).sameAs(draw(solid.constantState.newDrawable())))
            assertEquals(id, blocked, draw(normal.forLargeIcon(384, 192), width = 384)
                .sameAs(draw(solid.forLargeIcon(384, 192), width = 384)))
        }
    }

    private fun draw(drawable: Drawable, under: Int = 0, width: Int = 192): Bitmap {
        val bitmap = Bitmap.createBitmap(width, 192, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(under)
        drawable.setBounds(0, 0, width, 192)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    @Test fun drawableLayersAreSeparatedBeforeWrappingWithoutChangingTheirOriginalBounds() {
        val layers = LayerDrawable(arrayOf(ColorDrawable(Color.BLUE), ColorDrawable(Color.WHITE))).apply {
            setLayerInset(1, 40, 40, 40, 40)
            setBounds(8, 4, 88, 84)
        }
        val before = layers.copyBounds()
        val strategy = AospMonochromeMaskStrategy(1f, IconSourceChain(listOf(IconSource.GENERATED)), 160)
        val result = requireNotNull(strategy.generate(layers, "org.sample/.Layers", true))
        assertEquals(MaskStrategy.SOURCE_SEPARATED, result.source)
        assertEquals(before, layers.bounds)
        val mask = requireNotNull(result.mask)
        assertEquals(0, Color.alpha(mask.getPixel(16, 16)))
        assertEquals(Color.BLACK, mask.getPixel(80, 80))
    }

    @Test fun lightAndDarkOriginalsHaveTheSameMotifAcrossBothPalettePolarities() {
        for (light in listOf(true, false)) {
            val mask = sample(light)
            assertEquals(0, Color.alpha(mask.getPixel(8, 8)))
            for ((fg, bg) in listOf(ink to base, base to ink)) {
                val image = draw(icon(mask, false, fg = fg, bg = bg))
                // Sample the plate outside the soft shadow, at the center of a straight edge.
                assertEquals(bg, image.getPixel(5, 96))
                assertEquals(fg, image.getPixel(96, 96))
                // Count the half-coverage edge of the filtered bitmap, including antialiasing.
                val contrast = kotlin.math.abs(Color.red(fg) - Color.red(bg))
                val row = (0 until 192).filter {
                    kotlin.math.abs(Color.red(image.getPixel(it, 96)) - Color.red(bg)) * 2 >= contrast
                }
                assertTrue("default motif width ${row.size}", row.size in 121..127)
                // An odd number of covered pixel centers on an even canvas rounds to either side.
                assertEquals(95.5f, (row.first() + row.last()) / 2f, 0.5f)
            }
        }
    }

    @Test fun cutoutPreservesTheBackingCanvasCornersFolderClonesAndDoubleWidthTiles() {
        val original = icon(sample(), true)
        for (item in listOf(original, original.constantState.newDrawable())) {
            assertEquals(0, draw(item).getPixel(96, 96))
            val image = draw(item, wallpaper)
            assertEquals(wallpaper, image.getPixel(96, 96))
            assertEquals(base, image.getPixel(14, 96))
            assertEquals(wallpaper, image.getPixel(0, 0))
        }
        val wide = original.forLargeIcon(384, 192)
        val wideImage = draw(wide, wallpaper, 384)
        assertEquals(wallpaper, wideImage.getPixel(192, 96))
        assertEquals(base, wideImage.getPixel(96, 96))
        assertEquals(base, wideImage.getPixel(288, 96))
        assertNull(wide.liveArtwork)
    }

    @Test fun cutoutPreservesTranslucentGrayStrokesWithoutMutatingTheOriginal() {
        val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(30f, 30f, 162f, 162f, Paint().apply { color = Color.argb(128, 128, 128, 128) })
        val originalPixel = mask.getPixel(96, 96)
        val drawable = icon(mask, true)
        for (item in listOf(drawable, drawable.constantState.newDrawable())) {
            // Half coverage at the midpoint of the 100% to 20% tone ramp.
            assertTrue(Color.alpha(draw(item).getPixel(96, 96)) in 177..179)
        }
        assertEquals(originalPixel, mask.getPixel(96, 96))
    }

    @Test fun backgroundCutoutRevealsThePlateOnBothPalettesAndKeepsTheIconSilhouette() {
        val mask = sample()
        for ((fg, bg) in listOf(ink to base, base to ink)) {
            val original = icon(mask, true, fg = fg, bg = bg, target = ArtworkCutoutTarget.ICON_BACKGROUND)
            val normal = draw(icon(mask, false, fg = fg, bg = bg))
            assertTrue(normal.sameAs(draw(icon(mask, false, fg = fg, bg = bg, target = ArtworkCutoutTarget.ICON_BACKGROUND))))
            for ((item, width) in listOf(original to 192, original.constantState.newDrawable() to 192,
                original.forLargeIcon(384, 192) to 384)) {
                val result = draw(item, wallpaper, width)
                assertEquals(bg, result.getPixel(width / 2, 96))
                assertEquals(bg, result.getPixel(14, 96))
                val left = (0 until width / 2).filter { result.getPixel(it, 96) != bg }
                assertTrue("only the inner contour remains along this radius", left.size in 1..10)
                assertTrue("the stroke follows the original artwork", left.all { width / 2 - it in 51..67 })
                assertEquals(wallpaper, result.getPixel(0, 0))
                item.alpha = 128
                val faded = draw(item, width = width)
                assertEquals(128, Color.alpha(faded.getPixel(width / 2, 96)))
                assertEquals(128, Color.alpha(faded.getPixel(14, 96)))
                assertEquals(0, Color.alpha(faded.getPixel(0, 0)))
            }
        }
    }

    @Test fun partialCoverageSurvivesOnTheInsideEdgeWithoutOpeningAHole() {
        val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(30f, 30f, 162f, 162f, Paint().apply { color = Color.argb(128, 128, 128, 128) })
        val transparent = draw(icon(mask, true))
        val colored = draw(icon(mask, true, fg = Color.BLACK, bg = Color.WHITE,
            target = ArtworkCutoutTarget.ICON_BACKGROUND))
        assertEquals(Color.WHITE, colored.getPixel(96, 96))
        assertEquals(Color.WHITE, colored.getPixel(14, 96))
        val edge = (14..96).minBy { Color.red(colored.getPixel(it, 96)) }
        assertTrue(Color.red(colored.getPixel(edge, 96)) in 175..182)
        assertEquals(255, Color.alpha(colored.getPixel(edge, 96)))
        assertEquals(Color.alpha(transparent.getPixel(edge, 96)).toFloat(),
            Color.red(colored.getPixel(edge, 96)).toFloat(), 1f)
    }

    @Test fun solidFillRemovesOpacityGradientsButPreservesHolesOnClonesAndWideTiles() {
        val coverage = ByteArray(192 * 192) { i ->
            val x = i % 192
            val y = i / 192
            if (x !in 28..163 || y !in 28..163 || x in 86..105 && y in 80..111) 0
            else (128 + x * 3 / 4).toByte()
        }
        val mask = MaskBitmapIO.create(coverage, 192, 192)
        for ((fg, bg) in listOf(ink to base, base to ink)) {
            val original = icon(mask, true, MaskStrategy.SOURCE_AOSP_ADAPTIVE, fg = fg, bg = bg, tonal = false,
                target = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, transparency = 100)
            for ((item, width) in listOf(original to 192, original.constantState.newDrawable() to 192,
                original.forLargeIcon(384, 192) to 384)) {
                val output = draw(item, wallpaper, width)
                val center = width / 2
                assertEquals(wallpaper, output.getPixel(0, 0))
                assertEquals(bg, output.getPixel(center, 96))
                assertEquals(bg, output.getPixel(center - 80, 96))
                for (x in center - 58..center + 58) assertEquals(fg, output.getPixel(x, 64))
                item.alpha = 128
                val faded = draw(item, width = width)
                assertEquals(128, Color.alpha(faded.getPixel(center, 64)))
                assertEquals(128, Color.alpha(faded.getPixel(center, 96)))
            }
        }
        assertArrayEquals(coverage, MaskBitmapIO.read(mask))
        val normal = draw(icon(mask, false, MaskStrategy.SOURCE_AOSP_ADAPTIVE, tonal = false))
        assertNotEquals(normal.getPixel(52, 64), normal.getPixel(140, 64))
    }

    @Test fun solidFillRespectsEveryMaskSourceOnClonesAndWideTiles() {
        val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { color = Color.argb(164, 130, 130, 130) }
        Canvas(mask).drawCircle(96f, 96f, 62f, paint)
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        val generated = listOf(MaskStrategy.SOURCE_FOREGROUND, MaskStrategy.SOURCE_LUMINANCE,
            MaskStrategy.SOURCE_SEPARATED, MaskStrategy.SOURCE_AOSP_LEGACY,
            MaskStrategy.SOURCE_AOSP_ADAPTIVE, MaskStrategy.SOURCE_AOSP_ADAPTIVE_SILHOUETTE)
        val other = listOf(-1, Int.MAX_VALUE, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_PERFECT_ICONS,
            MaskStrategy.SOURCE_LAWNICONS, MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)
        for (source in generated + other) for (nonSystemApp in listOf(false, true)) {
            val original = icon(mask, false, source, nonSystemApp = nonSystemApp)
            val selected = icon(mask, true, source, target = solid, transparency = 100, nonSystemApp = nonSystemApp)
            for ((a, b, width) in listOf(Triple(original, selected, 192),
                Triple(original.constantState.newDrawable(), selected.constantState.newDrawable(), 192),
                Triple(original.forLargeIcon(384, 192), selected.forLargeIcon(384, 192), 384))) {
                val normal = draw(a, wallpaper, width)
                val actual = draw(b, wallpaper, width)
                if (source in generated && nonSystemApp) {
                    assertEquals(ink, actual.getPixel(width / 2, 96))
                    assertFalse(actual.sameAs(normal))
                } else {
                    assertTrue("source=$source nonSystemApp=$nonSystemApp", actual.sameAs(normal))
                }
            }
        }
    }

    @Test fun translucentArtworkFadesAcrossTheEntireRangeWithoutChangingThePlateOrItsAlpha() {
        val mask = sample()
        val target = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
        for ((fg, bg) in listOf(ink to base, base to ink)) {
            for (transparency in listOf(0, 1, 25, 50, 73, 99, 100)) {
                val original = icon(mask, true, fg = fg, bg = bg, target = target, transparency = transparency)
                for ((item, width) in listOf(original to 192, original.constantState.newDrawable() to 192,
                    original.forLargeIcon(384, 192) to 384)) {
                    val result = draw(item, wallpaper, width)
                    val center = result.getPixel(width / 2, 96)
                    for (shift in listOf(0, 8, 16)) {
                        val expected = ((fg ushr shift and 255) * (100 - transparency) +
                            (bg ushr shift and 255) * transparency) / 100f
                        assertEquals("transparency $transparency", expected, (center ushr shift and 255).toFloat(), 1.5f)
                    }
                    assertEquals(bg, result.getPixel(14, 96))
                    assertEquals(wallpaper, result.getPixel(0, 0))
                    item.alpha = 128
                    val faded = draw(item, width = width)
                    assertEquals(128, Color.alpha(faded.getPixel(width / 2, 96)))
                    assertEquals(128, Color.alpha(faded.getPixel(14, 96)))
                    result.recycle()
                    faded.recycle()
                }
            }
        }
    }

    @Test fun weatherCloudKeepsItsSurroundAndOnlyFadesOrOutlinesInsideTheOriginalShape() {
        val mask = sample()
        val id = "com.miui.weather2/.Weather"
        for ((fg, bg) in listOf(ink to base, base to ink)) {
            fun weather(target: ArtworkCutoutTarget, amount: Int = 50) =
                draw(icon(mask, true, MaskStrategy.SOURCE_HYPER_OS, id, fg, bg, target = target,
                    transparency = amount), wallpaper)
            val punched = weather(ArtworkCutoutTarget.WALLPAPER)
            val outlined = weather(ArtworkCutoutTarget.ICON_BACKGROUND)
            val translucent = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
            val opaque = weather(translucent, 0)
            val solid = weather(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, 100)
            val half = weather(translucent)
            val empty = weather(translucent, 100)
            for (image in listOf(punched, outlined, opaque, solid, half, empty)) {
                assertEquals(bg, image.getPixel(52, 50))
                assertEquals(wallpaper, image.getPixel(0, 0))
            }
            // Inside the cloud, clear of the optional temperature label.
            assertNotEquals(bg, punched.getPixel(36, 124))
            assertEquals(bg, outlined.getPixel(36, 124))
            assertTrue((145..160).any { outlined.getPixel(96, it) != bg })
            assertEquals(bg, empty.getPixel(36, 124))
            val normal = draw(icon(mask, false, MaskStrategy.SOURCE_HYPER_OS, id, fg, bg), wallpaper)
            assertTrue(normal.sameAs(solid))
            assertEquals((Color.red(bg) + Color.red(opaque.getPixel(36, 124))) / 2f,
                Color.red(half.getPixel(36, 124)).toFloat(), 2f)
            assertTrue((30..160).all { empty.getPixel(96, it) == bg })
        }
    }

    @Test fun fullTransparencyLeavesExactlyThePlateForAllLiveIcons() {
        val mask = sample()
        val blank = Bitmap.createBitmap(192, 192, Bitmap.Config.ALPHA_8)
        for ((fg, bg) in listOf(ink to base, base to ink)) {
            val plate = draw(icon(blank, false, MaskStrategy.SOURCE_NATIVE, fg = fg, bg = bg, tonal = false))
            for (pkg in listOf("com.miui.weather2", "com.android.deskclock", "com.android.calendar")) {
                val live = icon(mask, true, MaskStrategy.SOURCE_HYPER_OS, pkg, fg, bg,
                    target = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT, transparency = 100)
                assertNotNull(live.liveArtwork)
                assertTrue(pkg, plate.sameAs(draw(live)))
            }
        }
    }

    @Test fun aMaskWithoutAPlateRetainsItsTintForEitherCutoutTarget() {
        val mask = sample()
        for (target in ArtworkCutoutTarget.entries) {
            val result = draw(icon(mask, true, MaskStrategy.SOURCE_NATIVE, bg = Color.TRANSPARENT,
                tonal = false, target = target), wallpaper)
            assertEquals(ink, result.getPixel(96, 96))
            assertEquals(wallpaper, result.getPixel(14, 96))
        }
    }

    @Test fun lightPlateHasASoftShadowWithoutAddingPixelsToTheHoleOrTheOutside() {
        val mask = sample()
        val ordinary = draw(icon(mask, false))
        val cutout = draw(icon(mask, true))
        val profile = (164..181).map { y -> Color.red(ordinary.getPixel(96, y)) }
        assertTrue("shadow softens away from the mark $profile", profile.first() < profile.last())
        assertTrue("blur must not be a shifted solid copy", profile.distinct().size >= 5)
        assertTrue((164..181).all { cutout.getPixel(96, it) == base })
        assertEquals(0, Color.alpha(ordinary.getPixel(0, 0)))
    }

    @Test fun fadesApplyOnceAndThePlateNeverBleedsBackIntoHoles() {
        val mask = sample()
        val drawable = icon(mask, true)
        drawable.alpha = 128
        val image = draw(drawable)
        assertEquals(128, Color.alpha(image.getPixel(12, 96)))
        assertEquals(0, Color.alpha(image.getPixel(96, 96)))
        assertEquals(255, Color.alpha(mask.getPixel(96, 96)))
        assertEquals(ink, draw(icon(mask, false)).getPixel(96, 96))
        assertEquals(wallpaper, draw(drawable, wallpaper).getPixel(96, 96))
    }

    @Test fun authoredAndPerfectIconsUseTheirOwnCoverageAndPrimaryTone() {
        for (source in listOf(MaskStrategy.SOURCE_LAWNICONS, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_PERFECT_ICONS)) {
            for (primary in listOf(Color.WHITE, Color.BLACK)) {
                val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(mask)
                val paint = Paint()
                paint.color = primary
                canvas.drawCircle(96f, 96f, 60f, paint)
                val perfect = source == MaskStrategy.SOURCE_PERFECT_ICONS
                if (perfect) {
                    paint.color = if (primary == Color.WHITE) Color.BLACK else Color.WHITE
                    canvas.drawCircle(123f, 96f, 11f, paint)
                    paint.alpha = 128
                    canvas.drawCircle(69f, 96f, 11f, paint.apply { blendMode = android.graphics.BlendMode.SRC })
                }
                val output = draw(icon(mask, true, source, tonal = perfect))
                assertEquals(0, Color.alpha(output.getPixel(96, 96)))
                assertEquals(base, output.getPixel(10, 96))
                val filled = draw(icon(mask, true, source, tonal = perfect, target = ArtworkCutoutTarget.ICON_BACKGROUND))
                assertEquals(base, filled.getPixel(96, 96))
                assertEquals(base, filled.getPixel(10, 96))
                assertTrue((24..48).any { filled.getPixel(it, 96) != base })
                val solid = draw(icon(mask, true, source, tonal = perfect, target = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID))
                assertTrue(solid.sameAs(draw(icon(mask, false, source, tonal = perfect))))
                if (perfect) {
                    assertTrue(Color.alpha(output.getPixel(123, 96)) in 198..209)
                    assertTrue(Color.alpha(output.getPixel(69, 96)) in 226..232)
                    assertEquals(255, Color.alpha(filled.getPixel(123, 96)))
                    assertEquals(base, filled.getPixel(69, 96))
                    assertTrue((72..88).any { filled.getPixel(it, 96) != base })
                }
            }
        }
    }

    @Test fun onlySelectedStockOrdinaryIconsUseLiveArtworkAndTheClockCanBePunchedOut() {
        val id = "com.android.deskclock/.Clock"
        for (source in listOf(MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_SEPARATED)) {
            assertNull(icon(sample(), false, source, id).liveArtwork)
        }
        val clock = icon(sample(), true, MaskStrategy.SOURCE_HYPER_OS, id)
        assertEquals(LiveIconArtwork.CLOCK, clock.liveArtwork)
        assertNull(clock.forLargeIcon(384, 192).liveArtwork)
        assertEquals(0, Color.alpha(draw(clock).getPixel(96, 96)))
        assertEquals(wallpaper, draw(clock, wallpaper).getPixel(96, 96))
        assertEquals(ink, draw(icon(sample(), false, MaskStrategy.SOURCE_HYPER_OS, id)).getPixel(96, 96))
        val outlined = draw(icon(sample(), true, MaskStrategy.SOURCE_HYPER_OS, id,
            target = ArtworkCutoutTarget.ICON_BACKGROUND))
        assertEquals(base, outlined.getPixel(96, 96))
        assertEquals(base, outlined.getPixel(14, 96))
        assertTrue((22..29).any { outlined.getPixel(it, 96) != base })
    }
}
