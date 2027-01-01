package com.jerrey.monoicon.theme.render

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.sin

/** Keep the exact exterior rasterization, then fill only this inset area with the plate color. */
internal fun artworkInterior(shape: Path, width: Float): Path {
    val band = Path()
    val stroke = Paint().apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f * width
    }
    stroke.getFillPath(shape, band)
    return Path().apply { op(shape, band, Path.Op.DIFFERENCE) }
}

/** Fixed artwork is shared between the launcher canvas and the exported theme.
 * All drawing coordinates are relative to a centered 100-unit square. */
internal class LiveIconFace {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
        textSize = 17.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
    }
    private val cloud = Path().apply {
        moveTo(23f, 93f)
        cubicTo(10.3f, 93f, 0f, 82.8f, 0f, 70f)
        cubicTo(0f, 59.2f, 7.5f, 50.1f, 18f, 47.7f)
        cubicTo(20.9f, 35f, 31.5f, 26f, 45.4f, 26f)
        cubicTo(59.2f, 26f, 70.5f, 35.4f, 73.2f, 48.8f)
        cubicTo(87.2f, 46.7f, 100f, 56.1f, 100f, 70.5f)
        cubicTo(100f, 83f, 89.8f, 93f, 77.3f, 93f)
        close()
    }
    private val sheen = Path().apply {
        moveTo(27f, 47f)
        cubicTo(31.2f, 36.8f, 41.8f, 31.9f, 52f, 35f)
    }
    // Build the gap into the sun itself. Painting over the cloud outline would
    // otherwise add a second border to a transparent or clipped surface.
    private val sun = Path().apply {
        val clearance = Path()
        detail.style = Paint.Style.FILL_AND_STROKE
        detail.strokeWidth = 8f
        detail.getFillPath(cloud, clearance)
        addCircle(68f, 31f, 17.8f, Path.Direction.CW)
        op(clearance, Path.Op.DIFFERENCE)
    }
    private val cloudInside by lazy(LazyThreadSafetyMode.NONE) { artworkInterior(cloud, 3.25f) }
    private val sunInside by lazy(LazyThreadSafetyMode.NONE) { artworkInterior(sun, 3.25f) }
    private val numerals = arrayOf("12", "3", "6", "9")
    private val numeralY = FloatArray(4).apply {
        val bounds = Rect()
        for (i in numerals.indices) {
            detail.getTextBounds(numerals[i], 0, numerals[i].length, bounds)
            this[i] = -bounds.exactCenterY()
        }
    }
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var tint: Int? = null
    private lateinit var dialGradient: Shader
    private lateinit var cloudGradient: Shader
    private lateinit var sunGradient: Shader

    private fun tint(color: Int, amount: Int): Int = (color and 0xffffff) or (amount shl 24)

    private fun prepare(fg: Int, bg: Int, cutout: Boolean) {
        val color = if (cutout) Color.BLACK else fg
        if (tint != color) {
            tint = color
            dialGradient = LinearGradient(25f, 0f, 68f, 96f, tint(color, 199), color, Shader.TileMode.CLAMP)
            cloudGradient = LinearGradient(38f, 27f, 60f, 92f, tint(color, 192), color, Shader.TileMode.CLAMP)
            sunGradient = LinearGradient(62f, 15f, 77f, 48f, color, tint(color, 134), Shader.TileMode.CLAMP)
        }
        ink.color = color
        ink.blendMode = if (cutout) BlendMode.DST_OUT else BlendMode.SRC_OVER
        ink.style = Paint.Style.FILL
        ink.shader = null
        detail.color = bg
        detail.style = Paint.Style.FILL
        hand.color = bg
    }

    fun draw(
        kind: LiveIconArtwork, canvas: Canvas, fg: Int, bg: Int, cutout: Boolean, compact: Boolean,
        outline: Boolean = false,
    ) {
        prepare(fg, bg, cutout)
        when (kind) {
            LiveIconArtwork.CLOCK -> {
                dial(canvas, compact, outline)
                if (outline) {
                    hand.color = fg
                    ink.color = bg
                }
            }
            LiveIconArtwork.WEATHER -> sky(canvas, outline)
            LiveIconArtwork.CALENDAR -> error("The calendar has no fixed artwork")
        }
    }

    /** Draw the exported resting surface without hands or a stale temperature. */
    fun drawTile(
        kind: LiveIconArtwork, canvas: Canvas, size: Int, plate: Int, roundness: Int, border: Int,
        fg: Int, bg: Int, cutout: Boolean, outline: Boolean = false,
    ) {
        val inset = (size - plate) / 2f
        val tile = RectF(inset, inset, size - inset, size - inset)
        val radius = plate * IconAppearance(roundness, 100).radiusFraction()
        val pad = (size - plate * kind.fraction(border / 100f)) / 2f
        val glyph = RectF(pad, pad, size - pad, size - pad)
        val side = glyph.width()
        val saved = canvas.save()
        try {
            canvas.drawRoundRect(tile, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
            canvas.clipPath(Path().apply { addRoundRect(tile, radius, radius, Path.Direction.CW) })
            canvas.translate(glyph.centerX() - side / 2f, glyph.centerY() - side / 2f)
            canvas.scale(side / 100f, side / 100f)
            draw(kind, canvas, fg, bg, cutout, compact = side < 56f, outline = outline)
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    private fun dial(canvas: Canvas, compact: Boolean, outline: Boolean) {
        ink.shader = dialGradient
        canvas.drawCircle(50f, 50f, 50f, ink)
        if (outline) {
            canvas.drawCircle(50f, 50f, 46.9f, detail)
            detail.color = ink.color
        }
        ink.shader = null
        if (!compact && !outline) {
            detail.style = Paint.Style.STROKE
            detail.alpha = 50
            detail.strokeWidth = 1f
            canvas.drawCircle(50f, 50f, 47.9f, detail)
            detail.style = Paint.Style.FILL
        }
        detail.alpha = 223
        detail.strokeWidth = 3.5f
        canvas.drawLines(batons, detail)
        if (compact) {
            detail.alpha = 255
            detail.strokeWidth = 5.3f
            canvas.drawLines(cardinals, detail)
        } else {
            detail.alpha = 117
            detail.strokeWidth = 1.9f
            canvas.drawPoints(minutes, detail)
            detail.alpha = 255
            val r = 37.5f
            canvas.drawText(numerals[0], 50f, 50f - r + numeralY[0], detail)
            canvas.drawText(numerals[1], 50f + r, 50f + numeralY[1], detail)
            canvas.drawText(numerals[2], 50f, 50f + r + numeralY[2], detail)
            canvas.drawText(numerals[3], 50f - r, 50f + numeralY[3], detail)
        }
    }

    fun hands(canvas: Canvas, time: LiveClockTime) {
        val saved = canvas.save()
        canvas.translate(50f, 50f)
        canvas.rotate(time.minuteAngle)
        hand.strokeWidth = MINUTE_WIDTH
        canvas.drawLine(0f, 1f, 0f, -MINUTE_LENGTH, hand)
        canvas.rotate(time.hourAngle - time.minuteAngle)
        hand.strokeWidth = HOUR_WIDTH
        canvas.drawLine(0f, 1f, 0f, -HOUR_LENGTH, hand)
        canvas.drawCircle(0f, 0f, HUB, hand)
        canvas.drawCircle(0f, 0f, PIN, ink)
        canvas.restoreToCount(saved)
    }

    private fun sky(canvas: Canvas, outline: Boolean) {
        ink.shader = null
        ink.strokeWidth = 4.1f
        canvas.drawLines(rays, ink)
        ink.shader = sunGradient
        canvas.drawPath(sun, ink)
        ink.shader = cloudGradient
        canvas.drawPath(cloud, ink)
        if (outline) {
            canvas.drawPath(sunInside, detail)
            canvas.drawPath(cloudInside, detail)
            detail.color = ink.color
        }
        detail.style = Paint.Style.STROKE
        detail.strokeWidth = 3.2f
        detail.alpha = 118
        canvas.drawPath(sheen, detail)
    }

    companion object {
        // Clockwise from twelve. Store paths once so each frame only submits
        // a single draw call per weight, even on a hardware recording canvas.
        private val batons = marks(50f, 50f, (0 until 360 step 30).filter { it % 90 != 0 }, 42f, 37.5f)
        private val cardinals = marks(50f, 50f, 0 until 360 step 90, 42f, 34f)
        private val minutes = marks(50f, 50f,
            (0 until 360 step 6).filter { it % 30 != 0 && it % 90 in 18..72 }, 43f)
        private val rays = marks(68f, 31f, -65..110 step 35, 24f, 28.5f)

        private fun marks(cx: Float, cy: Float, angles: Iterable<Int>, vararg radii: Float): FloatArray {
            val points = FloatArray(angles.count() * radii.size * 2)
            var index = 0
            for (angle in angles) {
                val radians = Math.toRadians(angle.toDouble())
                val dx = sin(radians).toFloat()
                val dy = -cos(radians).toFloat()
                for (radius in radii) {
                    points[index++] = cx + dx * radius
                    points[index++] = cy + dy * radius
                }
            }
            return points
        }

        const val MINUTE_WIDTH = 4.2f
        const val MINUTE_LENGTH = 27.5f
        const val HOUR_WIDTH = 6.5f
        const val HOUR_LENGTH = 18f
        const val HUB = 5.8f
        const val PIN = 2.4f
        const val DAY_STROKE = 2
        const val TEMPERATURE_Y = 69f
        const val TEMPERATURE_WIDTH = 78f
        const val TEMPERATURE_HEIGHT = 30f
    }
}
