package com.jerrey.monoicon.hook

import android.content.res.Configuration
import com.jerrey.monoicon.theme.NightModeWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOs4ConfigurationChangesTest {
    private val light = Configuration.UI_MODE_NIGHT_NO
    private val dark = Configuration.UI_MODE_NIGHT_YES

    @Test fun forcesOneRefreshForEachLightDarkTransition() {
        val changes = HyperOs4ConfigurationChanges(light or Configuration.UI_MODE_TYPE_NORMAL)
        assertEquals(HyperOs4ThemeSync.STYLE, changes.refreshReason(light or Configuration.UI_MODE_TYPE_DESK))
        assertEquals(HyperOs4ThemeSync.REFRESH_ICONS, changes.refreshReason(dark or Configuration.UI_MODE_TYPE_DESK))
        assertEquals(HyperOs4ThemeSync.STYLE, changes.refreshReason(dark or Configuration.UI_MODE_TYPE_DESK))
        assertEquals(HyperOs4ThemeSync.REFRESH_ICONS, changes.refreshReason(light or Configuration.UI_MODE_TYPE_NORMAL))
        assertEquals(HyperOs4ThemeSync.STYLE, changes.refreshReason(light or Configuration.UI_MODE_TYPE_NORMAL))
    }

    @Test fun unknownModeNeitherTriggersARefreshNorDiscardsTheLastKnownMode() {
        val changes = HyperOs4ConfigurationChanges(Configuration.UI_MODE_NIGHT_UNDEFINED)
        assertEquals(HyperOs4ThemeSync.STYLE, changes.refreshReason(light))
        assertEquals(HyperOs4ThemeSync.STYLE, changes.refreshReason(Configuration.UI_MODE_NIGHT_UNDEFINED))
        assertEquals(HyperOs4ThemeSync.REFRESH_ICONS, changes.refreshReason(dark))
    }

    @Test fun lateResourcesAfterAnEarlyBroadcastTriggerOnlyOneRefresh() {
        val changes = HyperOs4ConfigurationChanges(light)
        val reasons = listOf(light, dark, dark, dark).map(changes::refreshReason)
        assertEquals(1, reasons.count { it == HyperOs4ThemeSync.REFRESH_ICONS })
        assertEquals(HyperOs4ThemeSync.REFRESH_ICONS, reasons[1])
        assertTrue(NightModeWatch.INTERVAL_MS in 1L..15_000L)
    }

    @Test fun modeSwitchDuringRenderingRetriesImmediatelyWithNewMode() {
        var night = false
        val starts = mutableListOf<Boolean>()
        assertTrue(runWithModeRetry({ true }, { night }) { current ->
            starts += night
            assertTrue(current())
            night = true
            current()
        })
        assertEquals(listOf(false, true), starts)
    }

    @Test fun continuousSwitchesAreBoundedAndCancellationIsRespected() {
        var night = true
        var attempts = 0
        assertFalse(runWithModeRetry({ true }, { night }) { current ->
            attempts++
            night = !night
            current()
        })
        assertEquals(2, attempts)
        var active = true
        assertFalse(runWithModeRetry({ active }, { night }) { current ->
            attempts++
            night = !night
            active = false
            current()
        })
        assertEquals(3, attempts)
    }

    @Test fun unrelatedFailuresKeepNormalBackoff() {
        var attempts = 0
        assertFalse(runWithModeRetry({ true }, { false }) { current ->
            attempts++
            assertTrue(current())
            false
        })
        assertEquals(1, attempts)
    }
}
