package com.jerrey.monoicon.theme.render

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveIconArtworkTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun onlyExactSystemPackagesAreAnimated() {
        assertEquals(LiveIconArtwork.CLOCK, LiveIconArtwork.forPackage("com.android.deskclock"))
        assertEquals(LiveIconArtwork.CALENDAR, LiveIconArtwork.forPackage("com.android.calendar"))
        assertEquals(LiveIconArtwork.CALENDAR, LiveIconArtwork.forPackage("com.xiaomi.calendar"))
        assertEquals(LiveIconArtwork.WEATHER, LiveIconArtwork.forPackage("com.miui.weather2"))
        assertNull(LiveIconArtwork.forPackage("com.miui.weather2.pro"))
        assertNull(LiveIconArtwork.forPackage("com.android.calendar/.Launcher"))
        assertNull(LiveIconArtwork.forPackage("com.google.android.calendar"))
    }

    @Test
    fun hourHandAdvancesWithMinutesAndTicksAlignToWallTime() {
        val now = millis("2026-12-17T12:15:48.025Z")
        val clock = LiveClockTime(now, shanghai)
        assertEquals(247.5f, clock.hourAngle, 0f)
        assertEquals(90f, clock.minuteAngle, 0f)
        assertEquals(millis("2026-12-17T12:16:00Z"), clock.nextMinute)
        val midnight = LiveClockTime(millis("2026-12-17T16:00:00Z"), shanghai)
        assertEquals(0f, midnight.hourAngle, 0f)
        assertEquals(0f, midnight.minuteAngle, 0f)
        assertEquals(millis("2026-12-17T16:01:00Z"), midnight.nextMinute)
    }

    @Test
    fun dateAndWeekdayFollowLocalMidnightAndLocale() {
        val now = millis("2026-12-17T15:59:59.999Z")
        val date = LiveCalendarDate(now, shanghai, Locale.SIMPLIFIED_CHINESE)
        assertEquals("17", date.day)
        assertEquals("星期四", date.weekday)
        assertEquals(now + 1, date.nextDay)
        val next = LiveCalendarDate(date.nextDay, shanghai, Locale.US)
        assertEquals("18", next.day)
        assertEquals("Friday", next.weekday)
        assertEquals("Fri", next.shortWeekday)
    }

    @Test
    fun dateDeadlineHandlesDaylightSavingTime() {
        val ny = ZoneId.of("America/New_York")
        val spring = LiveCalendarDate(millis("2026-03-08T12:00:00Z"), ny, Locale.US)
        val fall = LiveCalendarDate(millis("2026-11-01T12:00:00Z"), ny, Locale.US)
        assertEquals(23 * 3_600_000L, spring.nextDay - spring.start)
        assertEquals(25 * 3_600_000L, fall.nextDay - fall.start)
    }

    @Test
    fun missingOrInvalidWeatherDoesNotBecomeFreezingTemperature() {
        for (input in listOf(null, "", "  ", "--", "N/A", "NaN", "9999", "-9999")) {
            assertNull(LiveIconArtworkUpdates.parseTemperature(input))
        }
        assertEquals(0, LiveIconArtworkUpdates.parseTemperature("0"))
        assertEquals(-7, LiveIconArtworkUpdates.parseTemperature(" -7 "))
        assertEquals(18, LiveIconArtworkUpdates.parseTemperature("18.0"))
    }

    private fun millis(timestamp: String) = Instant.parse(timestamp).toEpochMilli()
}
