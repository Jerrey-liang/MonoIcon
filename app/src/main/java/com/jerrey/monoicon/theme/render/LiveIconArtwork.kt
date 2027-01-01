package com.jerrey.monoicon.theme.render

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Ordinary icon foregrounds. The caller owns the plate, clipping and isolated layer. */
internal enum class LiveIconArtwork {
    CLOCK, CALENDAR, WEATHER;

    /** Leave space for long weekdays and for the lower corners of the weather cloud. */
    fun fraction(border: Float): Float {
        val maximum = when (this) {
            CLOCK -> 0.97f
            CALENDAR -> 0.71f
            WEATHER -> 0.82f
        }
        val normal = when (this) {
            CLOCK -> 0.735f
            CALENDAR -> 0.70f
            WEATHER -> 0.74f
        }
        return maximum + (normal - maximum) * border.coerceIn(0f, 1f)
    }

    companion object {
        fun forPackage(packageName: String): LiveIconArtwork? = when (packageName) {
            "com.android.deskclock" -> CLOCK
            "com.android.calendar", "com.xiaomi.calendar" -> CALENDAR
            "com.miui.weather2" -> WEATHER
            else -> null
        }

        fun initialize(context: Context) = LiveIconArtworkUpdates.initialize(context)

        // Export and preview workers must never mutate the launcher's paint or metrics.
        private val painters = ThreadLocal.withInitial(::LivePainter)
    }

    fun draw(
        canvas: Canvas, bounds: RectF, ink: Int, cutout: Boolean, host: Drawable? = null,
        plate: Int = Color.WHITE, now: Long = System.currentTimeMillis(),
        temperature: Int? = LiveIconArtworkUpdates.temperature, outline: Boolean = false,
    ) {
        val side = minOf(bounds.width(), bounds.height())
        if (side <= 0f) return
        val painter = painters.get()!!
        painter.checkEnvironment(snapshot = host == null)
        val save = canvas.save()
        try {
            canvas.translate(bounds.centerX() - side / 2f, bounds.centerY() - side / 2f)
            canvas.scale(side / 100f, side / 100f)
            painter.paint.color = if (cutout) Color.BLACK else ink
            painter.paint.blendMode = if (cutout) BlendMode.DST_OUT else BlendMode.SRC_OVER
            if (this != CALENDAR) painter.face.draw(this, canvas, ink, plate, cutout, compact = side < 56f,
                outline = outline)
            val deadline = when (this) {
                CLOCK -> painter.clock(canvas, now)
                CALENDAR -> painter.calendar(canvas, now, if (outline) plate else null)
                WEATHER -> {
                    if (temperature != null) painter.weather(canvas, temperature, if (outline) ink else plate)
                    0L // The provider and its cache determine the next weather refresh.
                }
            }
            if (host != null) LiveIconArtworkUpdates.watch(host, this, now, deadline)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}

internal class LiveClockTime(now: Long, zone: ZoneId) {
    private val time = Instant.ofEpochMilli(now).atZone(zone)
    val minuteAngle = time.minute * 6f
    val hourAngle = time.hour % 12 * 30f + time.minute * 0.5f
    val nextMinute = now + 60_000L - Math.floorMod(now, 60_000L)
}

internal class LiveCalendarDate(now: Long, zone: ZoneId, locale: Locale) {
    private val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = NumberFormat.getIntegerInstance(locale).format(date.dayOfMonth)
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    val shortWeekday = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val nextDay = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

private class LivePainter {
    val face by lazy(LazyThreadSafetyMode.NONE) { LiveIconFace() }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        textSize = 100f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val day = Label()
    private val weekday = Label()
    private val degrees = Label()
    private var time: LiveClockTime? = null
    private var date: LiveCalendarDate? = null
    private var temperature: Int? = null
    private var locale = Locale.getDefault()
    private var zone = ZoneId.systemDefault()
    private var revision = LiveIconArtworkUpdates.revision

    fun checkEnvironment(snapshot: Boolean) {
        val current = Locale.getDefault()
        val latest = LiveIconArtworkUpdates.revision
        // Previews and exports do not register a launcher timezone receiver.
        val currentZone = if (snapshot || revision != latest) ZoneId.systemDefault() else zone
        if (locale != current || revision != latest || zone != currentZone) {
            locale = current
            zone = currentZone
            revision = latest
            time = null
            date = null
            temperature = null
        }
    }

    fun clock(canvas: Canvas, now: Long): Long {
        val hands = time?.takeIf { now in (it.nextMinute - 60_000L) until it.nextMinute }
            ?: LiveClockTime(now, zone).also { time = it }
        face.hands(canvas, hands)
        return hands.nextMinute
    }

    fun calendar(canvas: Canvas, now: Long, interior: Int?): Long {
        val current = date?.takeIf { now in it.start until it.nextDay }
            ?: LiveCalendarDate(now, zone, locale).also {
                date = it
                day.measure(paint, it.day, 96f, 60f)
                if (weekday.measure(paint, it.weekday, 98f, 27f) < 18f) {
                    weekday.measure(paint, it.shortWeekday, 98f, 27f)
                }
            }
        day.draw(canvas, paint, 30f, interior)
        weekday.draw(canvas, paint, 86f)
        return current.nextDay
    }

    fun weather(canvas: Canvas, reading: Int, plate: Int) {
        paint.color = plate
        paint.blendMode = BlendMode.SRC_OVER
        if (temperature != reading) {
            temperature = reading
            degrees.measure(paint, NumberFormat.getIntegerInstance(locale).format(reading) + "°",
                LiveIconFace.TEMPERATURE_WIDTH, LiveIconFace.TEMPERATURE_HEIGHT)
        }
        degrees.draw(canvas, paint, LiveIconFace.TEMPERATURE_Y)
    }

    /** Center the visible glyphs, including fonts with asymmetric leading or side bearings. */
    private class Label {
        private val bounds = Rect()
        private var value = ""
        private var scale = 1f
        private var inside: Path? = null

        fun measure(paint: Paint, text: String, width: Float, height: Float): Float {
            value = text
            inside = null
            paint.getTextBounds(text, 0, text.length, bounds)
            scale = minOf(width / bounds.width().coerceAtLeast(1), height / bounds.height().coerceAtLeast(1))
            return scale * bounds.height()
        }

        fun draw(canvas: Canvas, paint: Paint, centerY: Float, interior: Int? = null) {
            val save = canvas.save()
            canvas.translate(50f, centerY)
            canvas.scale(scale, scale)
            val x = -bounds.exactCenterX()
            val y = -bounds.exactCenterY()
            canvas.drawText(value, x, y, paint)
            if (interior != null) {
                val path = inside ?: run {
                    val glyph = Path()
                    paint.getTextPath(value, 0, value.length, x, y, glyph)
                    artworkInterior(glyph, LiveIconFace.DAY_STROKE / scale).also { inside = it }
                }
                val ink = paint.color
                paint.color = interior
                canvas.drawPath(path, paint)
                paint.color = ink
            }
            canvas.restoreToCount(save)
        }
    }
}
