package com.jerrey.monoicon

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.color.dynamic.MaterialIconColorEngine
import com.jerrey.monoicon.theme.mask.MaskBitmapIO
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.adjustsGeneratedBorder
import com.jerrey.monoicon.ui.screens.IconStyleExample
import com.jerrey.monoicon.ui.screens.IconStylePreviewRepository
import com.jerrey.monoicon.ui.screens.LawniconsApp
import com.jerrey.monoicon.ui.screens.LawniconsAppsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconStylePreviewRepositoryInstrumentedTest {
    private val generatedOnly = IconSourceChain(enabled = setOf(IconSource.GENERATED))
    private val nativeThenGenerated = generatedOnly.withEnabled(IconSource.NATIVE, true)
    private val nativeThenLawnicons = nativeThenGenerated.withEnabled(IconSource.LAWNICONS, true)
        .move(IconSource.LAWNICONS, -1)
    private val lawniconsFirst = nativeThenLawnicons.move(IconSource.LAWNICONS, -2)

    @Test
    fun liveFrameReusesOnlyIconsUnaffectedByTheSliderAndMatchesTheStandaloneRenderer() = runBlocking {
        val mask = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(4f, 4f, 28f, 28f, Paint().apply { color = Color.WHITE })
        val examples = listOf(
            IconStyleExample("original", null, mask, null),
            IconStyleExample("native", null, mask, MaskStrategy.SOURCE_NATIVE),
            IconStyleExample("generated", null, mask, MaskStrategy.SOURCE_AOSP_LEGACY, nonSystemApp = true),
        )
        val colors = IconThemeColors(Color.BLACK, Color.WHITE, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val renderer = IconStylePreviewRepository.FrameRenderer(examples)
        val first = renderer.render(colors, 50, 100, 1f, 0f)
        val border = renderer.render(colors, 50, 100, 0.5f, 0.2f)
        assertSame(mask, border[0].asAndroidBitmap())
        assertSame(first[0], border[0])
        assertSame(first[1], border[1])
        assertNotSame(first[2], border[2])

        val geometry = renderer.render(colors, 80, 100, 0.5f, 0.2f)
        assertSame(border[0], geometry[0])
        assertNotSame(border[1], geometry[1])
        assertNotSame(border[2], geometry[2])
        val cutout = renderer.render(colors, 80, 100, 0.5f, 0.2f, ArtworkCutoutTarget.WALLPAPER)
        val repeated = renderer.render(colors, 80, 100, 0.5f, 0.2f, ArtworkCutoutTarget.WALLPAPER)
        val background = renderer.render(colors, 80, 100, 0.5f, 0.2f, ArtworkCutoutTarget.ICON_BACKGROUND)
        val cached = renderer.render(colors, 80, 100, 0.5f, 0.2f, ArtworkCutoutTarget.ICON_BACKGROUND, 75)
        val fade = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT
        val half = renderer.render(colors, 80, 100, 0.5f, 0.2f, fade)
        val faint = renderer.render(colors, 80, 100, 0.5f, 0.2f, fade, 75)
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        val filled = renderer.render(colors, 80, 100, 0.5f, 0.2f, solid, 100)
        val filledAgain = renderer.render(colors, 80, 100, 0.5f, 0.2f, solid, 0)
        val off = renderer.render(colors, 80, 100, 0.5f, 0.2f)
        assertSame(filled[1], off[1])
        assertNotSame(filled[2], off[2])
        assertSame(geometry[0], cutout[0])
        assertSame(geometry[0], background[0])
        assertSame(geometry[0], filled[0])
        for (index in 1..2) {
            assertNotSame(geometry[index], cutout[index])
            assertSame(cutout[index], repeated[index])
            assertEquals(255, Color.alpha(geometry[index].asAndroidBitmap().getPixel(96, 96)))
            assertEquals(0, Color.alpha(cutout[index].asAndroidBitmap().getPixel(96, 96)))
            assertNotSame(cutout[index], background[index])
            assertSame(background[index], cached[index])
            assertEquals(colors.background, background[index].asAndroidBitmap().getPixel(96, 96))
            assertEquals(colors.background, background[index].asAndroidBitmap().getPixel(5, 96))
            val outlined = background[index].asAndroidBitmap()
            assertTrue((6..90).any { Color.red(outlined.getPixel(it, 96)) < 128 })
            assertNotSame(background[index], half[index])
            assertNotSame(half[index], faint[index])
            assertTrue(Color.red(half[index].asAndroidBitmap().getPixel(96, 96)) in 127..128)
            assertTrue(Color.red(faint[index].asAndroidBitmap().getPixel(96, 96)) in 190..192)
            assertEquals(colors.background, faint[index].asAndroidBitmap().getPixel(5, 96))
            assertSame(filled[index], filledAgain[index])
            assertEquals(colors.foreground, filled[index].asAndroidBitmap().getPixel(96, 96))
            assertEquals(colors.background, filled[index].asAndroidBitmap().getPixel(5, 96))
        }
        val expected = IconStylePreviewRepository.renderExamples(examples, colors, 80, 100, 0.5f, 0.2f)
        try {
            expected.indices.forEach { assertTrue(expected[it].sameAs(geometry[it].asAndroidBitmap())) }
        } finally {
            expected.forEach(Bitmap::recycle)
        }
    }

    @Test
    fun mixedSolidPreviewReusesEveryNonGeneratedFrameAndPreservesItsCoverage() = runBlocking {
        val mask = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(12f, 12f, 52f, 52f, Paint().apply { color = 0x80ffffff.toInt() })
        val sources = listOf(null, 0, Int.MAX_VALUE, MaskStrategy.SOURCE_NATIVE, MaskStrategy.SOURCE_LAWNICONS,
            MaskStrategy.SOURCE_PERFECT_ICONS, MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)
        val generated = MaskStrategy.SOURCE_AOSP_LEGACY
        val examples = sources.map { IconStyleExample("demo.$it", null, mask, it, nonSystemApp = true) } +
            listOf(IconStyleExample("demo.system", null, mask, generated, nonSystemApp = false),
                IconStyleExample("com.miui.notes/.Main", null, mask, generated, nonSystemApp = true),
                IconStyleExample("com.xiaomi.scanner", null, mask, generated, nonSystemApp = true),
                IconStyleExample("unknown", null, mask, generated, nonSystemApp = true),
                IconStyleExample("demo.unknown", null, mask, generated),
                IconStyleExample("framework:1", null, mask, generated, nonSystemApp = true),
                IconStyleExample("demo.sample", null, mask, generated, bundledSample = true, nonSystemApp = true),
                IconStyleExample("demo.user", null, mask, generated, nonSystemApp = true))
        val renderer = IconStylePreviewRepository.FrameRenderer(examples)
        val colors = MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false)
        val off = renderer.render(colors, 40, 100, 1f, 0f)
        val filled = renderer.render(colors, 40, 100, 1f, 0f, ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, 100)
        for (i in 0 until examples.lastIndex) assertSame(examples[i].identity, off[i], filled[i])
        assertSame(mask, filled.first().asAndroidBitmap())
        assertNotSame(off.last(), filled.last())
        assertTrue(off.last().asAndroidBitmap().getPixel(96, 96) != colors.foreground)
        assertEquals(colors.foreground, filled.last().asAndroidBitmap().getPixel(96, 96))
    }

    @Test
    fun borderOnlyPreviewContainsOnlyDesktopGeneratedApps() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        val desktopComponents = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.ResolveInfoFlags.of(0),
        ).filter { it.activityInfo?.let { info ->
            // The query excludes disabled components. ActivityInfo.enabled is
            // the manifest default, even for a launcher alias enabled at runtime.
            info.applicationInfo.enabled && info.exported
        } == true }.mapTo(mutableSetOf()) {
            ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString()
        }
        assertTrue("The module provides a real desktop candidate", desktopComponents.any {
            ComponentName.unflattenFromString(it)?.packageName == context.packageName
        })

        val chains = listOf(
            generatedOnly, nativeThenGenerated, nativeThenLawnicons, lawniconsFirst,
            IconSourceChain(enabled = setOf(IconSource.HYPER_OS)),
            IconSourceChain(enabled = setOf(IconSource.NATIVE)),
            IconSourceChain(enabled = emptySet()),
        )
        for (chain in chains) {
            val examples = IconStylePreviewRepository.loadExamples(context, chain, generatedBorderOnly = true)
            assertTrue("$chain keeps the real result count instead of filling samples", examples.size <= 6)
            assertTrue("$chain contains only installed launcher activities affected by the border", examples.all {
                it.identity in desktopComponents && !it.bundledSample && it.generatedBorderSupported
            })
            if (chain == generatedOnly) assertTrue(examples.isNotEmpty())
            if (IconSource.GENERATED !in chain.enabled && IconSource.HYPER_OS !in chain.enabled) assertTrue(examples.isEmpty())
        }
    }

    @Test
    fun disabledLawniconsIsSkippedEvenAfterThePackCacheWasPopulated() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        IconStylePreviewRepository.loadExamples(context, lawniconsFirst)
        val examples = IconStylePreviewRepository.loadExamples(context, nativeThenGenerated)
        assertEquals(6, examples.size)
        assertTrue(examples.none { it.iconSource == IconSource.LAWNICONS || it.bundledSample })
    }

    @Test
    fun nativeThenLawniconsAndDirectGenerationKeepTheirMasksSeparate() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = LawniconsAppsRepository.loadLauncherApps(context).firstOrNull {
            it.hasLawnicons && !it.hasNativeMonochrome
        }
        assertNotNull("The device provides a launcher app with only a Lawnicons authored resource", app)
        val candidate = requireNotNull(app)
        val pack = IconStylePreviewRepository.loadAppExample(context, candidate, lawniconsFirst).single()
        assertEquals(MaskStrategy.SOURCE_LAWNICONS, pack.source)
        val direct = IconStylePreviewRepository.loadAppExample(context, candidate, nativeThenGenerated).single()
        assertEquals(IconSource.GENERATED, direct.iconSource)
        val native = IconStylePreviewRepository.loadAppExample(context, candidate, nativeThenLawnicons).single()
        assertEquals(MaskStrategy.SOURCE_LAWNICONS, native.source)
        val directAgain = IconStylePreviewRepository.loadAppExample(context, candidate, nativeThenGenerated).single()
        val nativeAgain = IconStylePreviewRepository.loadAppExample(context, candidate, nativeThenLawnicons).single()
        assertEquals(direct.source, directAgain.source)
        assertTrue(direct.bitmap.sameAs(directAgain.bitmap))
        assertEquals(MaskStrategy.SOURCE_LAWNICONS, nativeAgain.source)
        assertTrue(native.bitmap.sameAs(nativeAgain.bitmap))
    }

    @Test
    fun generatedOnlyDoesNotReuseAnAuthoredMask() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lawnicons = IconStylePreviewRepository.loadExamples(context, lawniconsFirst)
        assertTrue("Lawnicons includes a real bundle example", lawnicons.any { it.iconSource == IconSource.LAWNICONS })
        IconStylePreviewRepository.loadExamples(context, nativeThenLawnicons)
        IconStylePreviewRepository.loadExamples(context, nativeThenGenerated)

        val generated = IconStylePreviewRepository.loadExamples(context, generatedOnly)
        assertEquals("The same six-icon preview is retained", 6, generated.size)
        assertTrue("Authored sources and their samples are skipped", generated.all {
            !it.bundledSample && (it.iconSource == IconSource.GENERATED || it.iconSource == null)
        })
    }

    @Test
    fun explicitArtworkAndAutomaticModeHaveIndependentCachedPreviews() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val candidate = LawniconsAppsRepository.loadLauncherApps(context).firstOrNull { it.hasHyperOsArtwork }
        assumeNotNull(candidate)
        val app = requireNotNull(candidate)
        val disabled = IconSourceChain(enabled = emptySet())
        suspend fun preview(artwork: IconArtwork?) =
            IconStylePreviewRepository.loadAppExample(context, app, disabled, artwork).single()
        val automatic = preview(null)
        val apk = preview(IconArtwork.APK)
        val stock = preview(IconArtwork.HYPER_OS)
        assertEquals(null, automatic.iconSource)
        assertEquals(IconSource.GENERATED, apk.iconSource)
        assertEquals(IconSource.HYPER_OS, stock.iconSource)
        assertTrue(stock.generatedBorderSupported)
        val preferred = IconStylePreviewRepository.loadAppExample(context, app, IconSourceChain.DEFAULT).single()
        assertEquals(IconSource.HYPER_OS, preferred.iconSource)
        assertTrue(stock.bitmap.sameAs(preferred.bitmap))
        assertNotSame(apk, stock)
        assertSame(automatic, preview(null))
        assertSame(stock, preview(IconArtwork.HYPER_OS))
        assertSame(apk, preview(IconArtwork.APK))
    }

    @Test
    fun originalFallbackRetainsItsColorsWhenAllSourcesAreDisabled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = LawniconsAppsRepository.loadLauncherApps(context).first { it.packageName == context.packageName }
        val disabled = IconSourceChain(enabled = emptySet())
        val examples = IconStylePreviewRepository.loadAppExample(context, app, disabled)
        val original = examples.single()
        assertEquals(null, original.source)
        val colors = IconThemeColors(Color.BLUE, Color.RED, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val preview = IconStylePreviewRepository.renderExamples(examples, colors, 100, 0, 0f, 0.5f).single()
        try {
            assertTrue(original.bitmap.sameAs(preview))
            assertTrue(Color.alpha(preview.getPixel(preview.width / 2, preview.height / 2)) > 0)
        } finally {
            preview.recycle()
        }
    }

    @Test
    fun artworkRadiusReachesGeneratedPreviewWithoutChangingOuterShapeOrAuthoredIcons() = runBlocking {
        val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(48f, 48f, 144f, 144f, Paint().apply { color = Color.WHITE })
        val examples = listOf(
            IconStyleExample("generated", null, mask, MaskStrategy.SOURCE_AOSP_LEGACY),
            IconStyleExample("native", null, mask, MaskStrategy.SOURCE_NATIVE),
            IconStyleExample("lawnicons", null, mask, MaskStrategy.SOURCE_LAWNICONS),
            IconStyleExample("perfect-icons", null, mask, MaskStrategy.SOURCE_PERFECT_ICONS),
        )
        val colors = IconThemeColors(Color.BLUE, Color.RED, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val frames = mutableListOf<List<Bitmap>>()
        try {
            for (radius in listOf(0f, 0.25f, 0.5f)) {
                frames += IconStylePreviewRepository.renderExamples(examples, colors, 100, 100, 1f, radius)
            }
            fun area(bitmap: Bitmap): Int {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                return pixels.count { it == Color.BLUE }
            }
            assertTrue("Increasing the inner radius rounds away square corners", area(frames[0][0]) > area(frames[1][0]))
            assertTrue("The circle endpoint rounds the inner artwork further", area(frames[1][0]) > area(frames[2][0]))
            for (frame in frames) {
                assertEquals(Color.BLUE, frame[0].getPixel(96, 96))
                assertEquals(Color.RED, frame[0].getPixel(96, 16))
                for (y in 0 until 192) for (x in 0 until 192) {
                    assertEquals("Artwork radius preserves outer alpha at $x,$y",
                        Color.alpha(frames[0][0].getPixel(x, y)), Color.alpha(frame[0].getPixel(x, y)))
                }
                for (index in 1 until examples.size) assertTrue("Authored source $index ignores artwork radius", frames[0][index].sameAs(frame[index]))
            }
        } finally {
            frames.flatten().forEach(Bitmap::recycle)
            mask.recycle()
        }
    }

    @Test
    fun borderPreviewEnlargesGeneratedArtworkInsideAnUnchangedOuterContour() = runBlocking {
        val mask = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawRect(48f, 48f, 144f, 144f, Paint().apply { color = Color.WHITE })
        val examples = listOf(
            IconStyleExample("generated", null, mask, MaskStrategy.SOURCE_AOSP_LEGACY),
            IconStyleExample("native", null, mask, MaskStrategy.SOURCE_NATIVE),
            IconStyleExample("lawnicons", null, mask, MaskStrategy.SOURCE_LAWNICONS),
            IconStyleExample("perfect-icons", null, mask, MaskStrategy.SOURCE_PERFECT_ICONS),
        )
        val colors = IconThemeColors(Color.BLUE, Color.RED, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val full = IconStylePreviewRepository.renderExamples(examples, colors, 100, 100, 1f)
        val reduced = IconStylePreviewRepository.renderExamples(examples, colors, 100, 100, 0.5f)
        val none = IconStylePreviewRepository.renderExamples(examples, colors, 100, 100, 0f)
        try {
            fun foregroundArea(bitmap: Bitmap): Int {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                return pixels.count { it == Color.BLUE }
            }
            assertTrue("less border enlarges the preview artwork", foregroundArea(full[0]) < foregroundArea(reduced[0]))
            assertTrue("zero border has the largest artwork", foregroundArea(reduced[0]) < foregroundArea(none[0]))
            for (frame in listOf(full, reduced, none)) {
                assertEquals(Color.BLUE, frame[0].getPixel(96, 96))
                for (y in 0 until 192) for (x in 0 until 192) {
                    assertEquals("preview border preserves outer alpha at $x,$y",
                        Color.alpha(full[0].getPixel(x, y)), Color.alpha(frame[0].getPixel(x, y)))
                }
            }
            // The square starts at y=34 by default and y=28 when fitted inside the circle.
            assertEquals("default preview retains exterior plate", Color.RED, full[0].getPixel(96, 31))
            assertEquals("zero border brings artwork into the old margin", Color.BLUE, none[0].getPixel(96, 31))
            assertEquals("the fitted square still has room for its corners", Color.RED, none[0].getPixel(96, 16))
            assertTrue("Perfect Icons share the default generated margin", full[0].sameAs(full[3]))
            for (index in 1 until examples.size) {
                assertTrue("Authored source $index keeps its plate", full[index].sameAs(reduced[index]))
                assertTrue("Authored source $index keeps its plate", full[index].sameAs(none[index]))
            }
        } finally {
            (full + reduced + none).forEach(Bitmap::recycle)
            mask.recycle()
        }
    }

    @Test
    fun singleSparseSilhouettePreviewUsesTheSameAdjustableBorderAsTheLauncher() = runBlocking {
        val alpha = ByteArray(100 * 100).also {
            for (y in 42 until 58) for (x in 25 until 40) {
                it[y * 100 + x] = -1
                it[y * 100 + 99 - x] = -1
            }
        }
        val mask = MaskBitmapIO.create(alpha, 100, 100)
        val colors = IconThemeColors(Color.BLUE, Color.RED, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val sources = listOf(MaskStrategy.SOURCE_AOSP_ADAPTIVE_SILHOUETTE,
            MaskStrategy.SOURCE_FOREGROUND, MaskStrategy.SOURCE_LUMINANCE)
        try {
            for (source in sources) {
                val example = IconStyleExample("generated.sparse", "Sparse", mask, source)
                val artworkAreas = mutableListOf<Int>()
                for (ratio in listOf(1f, 0.5f, 0f)) {
                    val preview = IconStylePreviewRepository.renderExamples(listOf(example), colors, 37, 72, ratio).single()
                    val launcher = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                    val drawable = ColoredMonochromeDrawable(
                        mask, colors.foreground, colors.background,
                        roundnessPercent = 37, sizePercent = 72, dynamicColors = false,
                        generatedBorderRatio = ratio, adjustGeneratedBorder = adjustsGeneratedBorder(source),
                    )
                    drawable.setBounds(0, 0, 192, 192)
                    drawable.draw(Canvas(launcher))
                    try {
                        assertTrue("single-app preview and launcher share source=$source border=$ratio", preview.sameAs(launcher))
                        assertEquals("the two motifs stay disconnected", colors.background, preview.getPixel(96, 96))
                        val pixels = IntArray(192 * 192)
                        preview.getPixels(pixels, 0, 192, 0, 0, 192, 192)
                        artworkAreas += pixels.count { it == colors.foreground }
                    } finally { preview.recycle(); launcher.recycle() }
                }
                assertTrue("generated source=$source grows with less padding: $artworkAreas",
                    artworkAreas[0] < artworkAreas[1] && artworkAreas[1] < artworkAreas[2])
            }
        } finally { mask.recycle() }
    }

    @Test
    fun realAppDetailPreviewsReuseOneGeneratedMaskWhileOnlyTheInteriorBorderChanges() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        val colors = IconThemeColors(Color.BLUE, Color.RED, MaterialIconColorEngine.iconColorsForSource(Color.BLUE, dark = false).palette)
        val normalizedDefaultFraction = 0.65f
        val defaultMetrics = mutableMapOf<String, Pair<Float, Float>>()
        fun bounds(bitmap: Bitmap, contains: (Int) -> Boolean): Rect {
            var left = bitmap.width
            var top = bitmap.height
            var right = 0
            var bottom = 0
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                if (!contains(bitmap.getPixel(x, y))) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
            }
            return Rect(left, top, right, bottom)
        }
        fun artworkBounds(bitmap: Bitmap): Rect {
            val contrast = maxOf(
                kotlin.math.abs(Color.red(colors.foreground) - Color.red(colors.background)),
                kotlin.math.abs(Color.green(colors.foreground) - Color.green(colors.background)),
                kotlin.math.abs(Color.blue(colors.foreground) - Color.blue(colors.background)),
            )
            // Tonal white maps only 20% away from the plate, so alpha=32 can
            // differ by about six channel levels instead of equalling BLUE.
            val visibleDelta = maxOf(2, contrast * 32 / (255 * 5))
            return bounds(bitmap) { pixel ->
                Color.alpha(pixel) >= 128 && maxOf(
                    kotlin.math.abs(Color.red(pixel) - Color.red(colors.background)),
                    kotlin.math.abs(Color.green(pixel) - Color.green(colors.background)),
                    kotlin.math.abs(Color.blue(pixel) - Color.blue(colors.background)),
                ) >= visibleDelta
            }
        }
        for (packageName in listOf("tv.danmaku.bili", "com.shizi.tool.p3")) {
            val component = pm.getLaunchIntentForPackage(packageName)?.component
            assertNotNull("$packageName must be installed with a launcher activity", component)
            val identity = requireNotNull(component).flattenToString()
            val examples = IconStylePreviewRepository.loadAppExample(
                context,
                LawniconsApp(packageName, packageName, identity),
                generatedOnly,
            )
            assertEquals("$packageName contributes exactly one real detail preview", 1, examples.size)
            val example = examples.single()
            assertEquals(identity, example.identity)
            assertEquals(false, example.bundledSample)
            assertTrue("$packageName must use an adjustable generated source, got ${example.source}",
                example.generatedBorderSupported)

            // loadAppExample owns this cached mask. Keep it alive and reuse it for every setting;
            // only locally rendered outputs and the independent snapshot may be recycled.
            val savedMask = requireNotNull(example.bitmap.copy(
                example.bitmap.config ?: Bitmap.Config.ARGB_8888, false))
            val rendered = mutableListOf<Bitmap>()
            try {
                val default100 = IconStylePreviewRepository.renderExamples(
                    examples, colors, roundnessPercent = 100, sizePercent = 0,
                ).single().also(rendered::add)
                val border100 = IconStylePreviewRepository.renderExamples(
                    examples, colors, roundnessPercent = 100, sizePercent = 0,
                    generatedIconBorderRatio = 1f,
                ).single().also(rendered::add)
                val border50 = IconStylePreviewRepository.renderExamples(
                    examples, colors, roundnessPercent = 100, sizePercent = 0,
                    generatedIconBorderRatio = 0.5f,
                ).single().also(rendered::add)
                val border0 = IconStylePreviewRepository.renderExamples(
                    examples, colors, roundnessPercent = 100, sizePercent = 0,
                    generatedIconBorderRatio = 0f,
                ).single().also(rendered::add)
                val userSize100 = IconStylePreviewRepository.renderExamples(
                    examples, colors, roundnessPercent = 100, sizePercent = 100,
                    generatedIconBorderRatio = 1f,
                ).single().also(rendered::add)

                assertTrue("$packageName default argument selects the explicit normalized 100% border",
                    default100.sameAs(border100))
                assertSameAlpha(border100, border50, "$packageName 100% to 50%")
                assertSameAlpha(border100, border0, "$packageName 100% to 0%")
                assertEquals("$packageName circular preview keeps transparent corners", 0,
                    Color.alpha(border100.getPixel(0, 0)))
                assertEquals("$packageName circular preview keeps its opaque centre", 255,
                    Color.alpha(border100.getPixel(border100.width / 2, border100.height / 2)))

                assertMeaningfulContentChange(border100, border50, "$packageName 100% to 50%")
                assertMeaningfulContentChange(border50, border0, "$packageName 50% to 0%")
                val plate = bounds(border100) { Color.alpha(it) >= 128 }
                val defaultArtwork = artworkBounds(border100)
                val zeroArtwork = artworkBounds(border0)
                assertTrue("$packageName normalized default artwork must be visible", !defaultArtwork.isEmpty)
                val plateCenterX = plate.exactCenterX()
                val plateCenterY = plate.exactCenterY()
                val maximumCenteredExtent = 2f * maxOf(
                    plateCenterX - defaultArtwork.left, defaultArtwork.right - plateCenterX,
                    plateCenterY - defaultArtwork.top, defaultArtwork.bottom - plateCenterY,
                )
                val minimumGap = minOf(
                    defaultArtwork.left - plate.left, plate.right - defaultArtwork.right,
                    defaultArtwork.top - plate.top, plate.bottom - defaultArtwork.bottom,
                ).toFloat()
                val plateShortSide = minOf(plate.width(), plate.height()).toFloat()
                assertEquals("$packageName default uses the common maximum centered artwork extent",
                    normalizedDefaultFraction * plateShortSide, maximumCenteredExtent, 2f)
                assertEquals("$packageName default uses the common minimum exterior margin",
                    (1f - normalizedDefaultFraction) * plateShortSide / 2f, minimumGap, 2f)
                defaultMetrics[packageName] = maximumCenteredExtent to minimumGap

                val zeroMaximumExtent = 2f * maxOf(
                    plateCenterX - zeroArtwork.left, zeroArtwork.right - plateCenterX,
                    plateCenterY - zeroArtwork.top, zeroArtwork.bottom - plateCenterY,
                )
                assertTrue("$packageName 0% retains cover-fit beyond the normalized default",
                    zeroMaximumExtent > maximumCenteredExtent)

                val maskPixels = IntArray(example.bitmap.width * example.bitmap.height)
                example.bitmap.getPixels(maskPixels, 0, example.bitmap.width, 0, 0,
                    example.bitmap.width, example.bitmap.height)
                val maximumAlpha = maskPixels.maxOf { Color.alpha(it) }
                val sourceThreshold = minOf(32, maximumAlpha)
                val sourceBounds = bounds(example.bitmap) { Color.alpha(it) >= sourceThreshold }
                val sourceExtent = maxOf(
                    example.bitmap.width / 2f - sourceBounds.left,
                    sourceBounds.right - example.bitmap.width / 2f,
                    example.bitmap.height / 2f - sourceBounds.top,
                    sourceBounds.bottom - example.bitmap.height / 2f,
                )
                val baseScale = minOf(plate.width().toFloat() / example.bitmap.width,
                    plate.height().toFloat() / example.bitmap.height)
                val defaultScale = normalizedDefaultFraction * plateShortSide /
                    (2f * sourceExtent * baseScale)
                assertEquals("$packageName normalized default preserves the source horizontal center",
                    plateCenterX + (sourceBounds.exactCenterX() - example.bitmap.width / 2f) *
                        baseScale * defaultScale,
                    defaultArtwork.exactCenterX(), 2f)
                assertEquals("$packageName normalized default preserves the source vertical center",
                    plateCenterY + (sourceBounds.exactCenterY() - example.bitmap.height / 2f) *
                        baseScale * defaultScale,
                    defaultArtwork.exactCenterY(), 2f)
                assertTrue("$packageName whole-icon coverage changes only when icon size changes",
                    opaqueArea(userSize100) > opaqueArea(border100))
                assertTrue("$packageName rendering must not edit the cached generated mask",
                    savedMask.sameAs(example.bitmap))
            } finally {
                rendered.forEach(Bitmap::recycle)
                savedMask.recycle()
            }
        }
        val bilibili = requireNotNull(defaultMetrics["tv.danmaku.bili"])
        val shizi = requireNotNull(defaultMetrics["com.shizi.tool.p3"])
        assertEquals("real app defaults share one maximum centered artwork extent",
            bilibili.first, shizi.first, 2f)
        assertEquals("real app defaults share one minimum exterior margin",
            bilibili.second, shizi.second, 2f)
    }

    private fun assertSameAlpha(expected: Bitmap, actual: Bitmap, label: String) {
        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        for (y in 0 until expected.height) for (x in 0 until expected.width) {
            assertEquals("$label preserves outer alpha at $x,$y",
                Color.alpha(expected.getPixel(x, y)), Color.alpha(actual.getPixel(x, y)))
        }
    }

    private fun assertMeaningfulContentChange(first: Bitmap, second: Bitmap, label: String) {
        var changed = 0
        for (y in 0 until first.height) for (x in 0 until first.width) {
            if (first.getPixel(x, y) != second.getPixel(x, y)) changed++
        }
        assertTrue("$label changes real rendered content: $changed",
            changed > first.width * first.height / 100)
    }

    private fun opaqueArea(image: Bitmap): Int {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return pixels.count { Color.alpha(it) == 255 }
    }
}

/** Tests recycle their outputs, so each frame must own its bitmaps. */
internal suspend fun IconStylePreviewRepository.renderExamples(
    examples: List<IconStyleExample>,
    colors: IconThemeColors,
    roundnessPercent: Int,
    sizePercent: Int,
    generatedIconBorderRatio: Float = 1f,
    generatedArtworkRadiusFraction: Float = 0f,
): List<Bitmap> = IconStylePreviewRepository.FrameRenderer(examples).render(
    colors, roundnessPercent, sizePercent, generatedIconBorderRatio, generatedArtworkRadiusFraction,
).map { checkNotNull(it.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)) }
