package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ArtworkPalette
import com.jerrey.monoicon.theme.render.LiveIconArtwork
import com.jerrey.monoicon.theme.render.LiveIconFace
import com.jerrey.monoicon.theme.render.ArtworkMasks
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveIconArtworkInstrumentedTest {
    private val bounds = RectF(20f, 20f, 220f, 220f)

    @Test
    fun dialSeparatesCardinalNumeralsFromTheEightBatonsAndHands() {
        val bitmap = render(LiveIconArtwork.CLOCK)
        repeat(12) { mark ->
            val angle = Math.toRadians(mark * 30.0)
            val radius = if (mark % 3 == 0) 75 else 80
            val x = (120 + radius * sin(angle)).roundToInt()
            val y = (120 - radius * cos(angle)).roundToInt()
            var bright = 0
            for (dy in -10..10) for (dx in -10..10) {
                if (Color.green(bitmap.getPixel(x + dx, y + dy)) > 160) bright++
            }
            assertTrue("missing hour marker $mark", bright > 25)
        }
        assertEquals(Color.RED, bitmap.getPixel(120, 120))
        assertEquals(0, bitmap.getPixel(23, 23))
        val halfPastThree = render(LiveIconArtwork.CLOCK, now = instant(3, 30))
        assertEquals(Color.GREEN, halfPastThree.getPixel(120, 170))
        assertEquals(Color.GREEN, halfPastThree.getPixel(150, 128))
        val noon = render(LiveIconArtwork.CLOCK, now = instant(12, 0))
        assertEquals(Color.GREEN, noon.getPixel(120, 70))
        assertEquals(0, Color.green(noon.getPixel(120, 170)))
    }

    @Test
    fun cutoutRemovesInkFromThePlateAndLeavesItsCornersIntact() {
        val bitmap = render(LiveIconArtwork.CLOCK, cutout = true)
        assertEquals(0, Color.alpha(bitmap.getPixel(120, 120)))
        assertEquals(Color.GREEN, bitmap.getPixel(21, 21))
        assertEquals(Color.GREEN, bitmap.getPixel(0, 0))
    }

    @Test
    fun calendarHasTwoRowsAndWeatherKeepsItsSunAndCloudWithoutAReading() {
        val calendar = render(LiveIconArtwork.CALENDAR)
        assertTrue(calendar.ink(20, 140) > 100)
        assertTrue(calendar.ink(165, 220) > 100)
        val weather = render(LiveIconArtwork.WEATHER)
        assertTrue(weather.ink(20, 65) > 300)
        assertTrue(weather.ink(90, 180) > 9000)
        assertEquals(0, weather.ink(210, 240))
        assertTrue(Color.alpha(weather.getPixel(160, 70)) > 160)
        assertTrue(Color.alpha(weather.getPixel(120, 190)) > Color.alpha(weather.getPixel(120, 122)))
    }

    @Test
    fun zeroNegativeAndThreeDigitTemperaturesAreConfinedToTheFrontCloud() {
        for (cutout in listOf(false, true)) {
            val empty = render(LiveIconArtwork.WEATHER, cutout)
            for (reading in listOf(0, -8, 18, -100, 150)) {
                val image = render(LiveIconArtwork.WEATHER, cutout, degrees = reading)
                var typography = 0
                for (y in 0 until 240) for (x in 0 until 240) {
                    if (image.getPixel(x, y) == empty.getPixel(x, y)) continue
                    assertTrue("text escaped cloud at $reading degrees ($x,$y)", x in 37..203 && y in 125..191)
                    typography++
                }
                assertTrue("missing $reading degrees", typography > 300)
            }
        }
    }

    @Test
    fun innerOutlineHollowsTheDateAndCloudAndKeepsTheLiveDetailsReadable() {
        fun frame(kind: LiveIconArtwork, outline: Boolean, reading: Int? = null) =
            Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.GREEN)
                kind.draw(Canvas(this), bounds, Color.RED, false, plate = Color.GREEN,
                    now = instant(3, 30), temperature = reading, outline = outline)
            }
        val date = frame(LiveIconArtwork.CALENDAR, false)
        val outline = frame(LiveIconArtwork.CALENDAR, true)
        var hollow = 0
        var edges = 0
        for (y in 0 until 240) for (x in 0 until 240) {
            val before = date.getPixel(x, y)
            val after = outline.getPixel(x, y)
            if (y >= 150 || before == Color.GREEN) assertEquals(before, after)
            if (y < 150 && before == Color.RED) {
                if (after == Color.GREEN) hollow++
                if (after == Color.RED) edges++
            }
        }
        assertTrue(hollow > 100 && edges > 100)
        val sky = frame(LiveIconArtwork.WEATHER, true)
        assertEquals(Color.GREEN, sky.getPixel(120, 158))
        val weather = frame(LiveIconArtwork.WEATHER, true, -8)
        assertTrue((130..189).any { y -> (58..182).any { x -> weather.getPixel(x, y) == Color.RED } })
        val clock = frame(LiveIconArtwork.CLOCK, true)
        assertEquals(Color.RED, clock.getPixel(120, 170))
        assertEquals(Color.RED, clock.getPixel(150, 128))
        assertEquals(Color.GREEN, clock.getPixel(120, 120))
        assertTrue(date.sameAs(frame(LiveIconArtwork.CALENDAR, false)))
    }

    @Test
    fun solidSelectionKeepsTheOriginalGradientsOnBothStockSources() {
        for (kind in listOf(LiveIconArtwork.CLOCK, LiveIconArtwork.WEATHER)) {
            fun face(target: ArtworkCutoutTarget?, masks: ArtworkMasks? = null): Bitmap {
                val colors = ArtworkPalette(Color.RED, Color.GREEN, target, transparency = 100, masks = masks)
                val image = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                LiveIconFace().drawTile(kind, Canvas(image), 192, 184, 100, 100, colors.ink, colors.plate,
                    colors.throughToWallpaper, colors.outline)
                return image
            }
            val original = face(null)
            assertTrue(Color.green(original.getPixel(96, 80)) in 1..254)
            for (source in listOf(MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)) {
                val masks = ArtworkMasks(source, nonSystemApp = true, identity = "demo.app")
                assertTrue("$kind source=$source", original.sameAs(face(ArtworkCutoutTarget.ICON_BACKGROUND_SOLID, masks)))
            }
        }
    }

    @Test
    fun exportedFacesMatchTheLiveDialAndSkyAtBothPaddingLimits() {
        for (kind in listOf(LiveIconArtwork.CLOCK, LiveIconArtwork.WEATHER)) {
            for (target in listOf(null) + ArtworkCutoutTarget.entries) for (border in listOf(0, 100)) {
                val colors = ArtworkPalette(Color.RED, Color.GREEN, target, masks = ArtworkMasks(MaskStrategy.SOURCE_HYPER_OS))
                val direct = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(direct)
                canvas.drawCircle(96f, 96f, 92f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GREEN })
                canvas.clipPath(Path().apply { addCircle(96f, 96f, 92f, Path.Direction.CW) })
                val pad = 96f - 92f * kind.fraction(border / 100f)
                kind.draw(canvas, RectF(pad, pad, 192f - pad, 192f - pad), colors.ink, colors.throughToWallpaper,
                    plate = colors.plate, temperature = null, outline = colors.outline)
                val exported = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                LiveIconFace().drawTile(kind, Canvas(exported), 192, 184, 100, border, colors.ink, colors.plate,
                    cutout = colors.throughToWallpaper, outline = colors.outline)
                for (y in 0 until 192) for (x in 0 until 192) {
                    val distance = (x - 96) * (x - 96) + (y - 96) * (y - 96)
                    if (distance > 94 * 94) assertEquals(0, exported.getPixel(x, y))
                    if (distance > 90 * 90 || (kind == LiveIconArtwork.CLOCK && distance < 58 * 58)) continue
                    val expected = direct.getPixel(x, y)
                    val actual = exported.getPixel(x, y)
                    if (expected != actual) {
                        assertEquals("$kind at ($x,$y) target=$target border=$border", expected, actual)
                    }
                }
            }
        }
    }

    @Test
    fun repeatedDrawsShareOnePendingRefreshAndStoppedDrawingDoesNotReschedule() {
        fun exercise() {
            val callback = RecordingCallback()
            val host = ColorDrawable(Color.BLUE).apply { this.callback = callback }
            val canvas = Canvas(Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888))
            fun draw() = LiveIconArtwork.CALENDAR.draw(canvas, bounds, Color.RED, false, host)
            repeat(8) { draw() }
            assertEquals(1, callback.schedules)
            checkNotNull(callback.pending).run()
            assertEquals(1, callback.invalidations)
            assertEquals(1, callback.schedules)
            draw()
            assertEquals(2, callback.schedules)
            host.callback = null
            checkNotNull(callback.pending).run()
            draw()
            assertEquals(1, callback.invalidations)
            assertEquals(2, callback.schedules)
        }
        if (Looper.myLooper() === Looper.getMainLooper()) exercise()
        else InstrumentationRegistry.getInstrumentation().runOnMainSync { exercise() }
    }

    private class RecordingCallback : Drawable.Callback {
        var invalidations = 0
        var schedules = 0
        var pending: Runnable? = null

        override fun invalidateDrawable(who: Drawable) { invalidations++ }
        override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) {
            pending = what
            schedules++
        }
        override fun unscheduleDrawable(who: Drawable, what: Runnable) {
            if (pending === what) pending = null
        }
    }

    private fun instant(hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 12, 17, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun render(
        kind: LiveIconArtwork, cutout: Boolean = false, now: Long = instant(10, 9), degrees: Int? = null,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        if (cutout) bitmap.eraseColor(Color.GREEN)
        kind.draw(Canvas(bitmap), bounds, Color.RED, cutout, plate = Color.GREEN, now = now, temperature = degrees)
        return bitmap
    }

    private fun Bitmap.ink(top: Int, bottom: Int): Int {
        val pixels = IntArray(width * (bottom - top))
        getPixels(pixels, 0, width, 0, top, width, bottom - top)
        return pixels.count { Color.alpha(it) > 0 }
    }
}
