package com.jerrey.monoicon.hook

import android.content.res.Configuration
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.withNightMode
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
        assertTrue(NightModeWatch.INTERVAL_MS in 1L..5_000L)
    }

    @Test fun coldWorkerUsesSystemTargetUntilLocalResourcesCatchUp() {
        val target = DisplayModeTarget()
        assertTrue(target.accept(dark = true, observedAt = 100, now = 500))
        assertEquals(true, target.resolve(false, 600))
        assertEquals(true, target.resolve(null, 700))
        assertEquals(true, target.resolve(true, 800))
        // Local configuration can now advance before the next signal arrives.
        assertEquals(false, target.resolve(false, 900))
        assertFalse(target.accept(dark = true, observedAt = 100, now = 950))
    }

    @Test fun delayedBroadcastCannotUndoANewerSwitchOrPinAnOldMode() {
        val target = DisplayModeTarget()
        assertTrue(target.accept(dark = true, observedAt = 100, now = 100))
        assertTrue(target.accept(dark = false, observedAt = 200, now = 200))
        assertFalse(target.accept(dark = true, observedAt = 150, now = 300))
        assertFalse(target.accept(dark = true, observedAt = 301, now = 300))
        assertEquals(false, target.resolve(true, 2_000))
        assertEquals(true, target.resolve(true, 30_200))
        assertFalse(target.accept(dark = false, observedAt = 250, now = 40_000))
        assertFalse(target.accept(dark = false, observedAt = -1, now = 2_000))
    }

    @Test fun restartedWorkerRejectsDelayedSignalsOnlyWithinTheCurrentBoot() {
        val restarted = DisplayModeTarget()
        restarted.restore(savedAt = 450, savedBoot = 8, boot = 8, now = 800)
        assertFalse(restarted.accept(dark = true, observedAt = 400, now = 900))
        assertFalse(restarted.accept(dark = false, observedAt = 450, now = 900))
        // Restoring a timestamp must never pin yesterday's palette.
        assertEquals(false, restarted.resolve(false, 901))
        assertTrue(restarted.accept(dark = true, observedAt = 902, now = 904))
        for (boot in listOf(9, -1)) {
            val afterBoot = DisplayModeTarget()
            afterBoot.restore(savedAt = 450, savedBoot = 8, boot = boot, now = 800)
            assertTrue(afterBoot.accept(dark = true, observedAt = 400, now = 900))
        }
    }

    @Test fun aMissingReturnEventCanBeCorrectedBeforeTheSwitchDeadline() {
        val target = DisplayModeTarget()
        assertTrue(target.accept(dark = true, observedAt = 100, now = 200))
        val settled = 100 + DisplayModeTarget.SETTLE_MS
        assertTrue(settled < 10_000)
        assertFalse(target.needsCorrection(100, true, false, settled - 1))
        assertTrue(target.needsCorrection(100, true, false, settled))
        assertFalse(target.needsCorrection(100, true, null, settled))
        assertFalse(target.needsCorrection(100, true, true, settled))
        assertEquals(false, target.resolve(false, settled))
        assertTrue(target.accept(dark = false, observedAt = settled, now = settled))
        assertFalse(target.needsCorrection(100, true, false, settled + 1))
    }

    @Test fun duplicateBindingsStayAliveUntilTheBroadcastWorkCompletes() {
        val deliveries = DisplayModeDeliveries()
        val completions = mutableListOf<() -> Unit>()
        var replies = 0
        deliveries.submit(true, true, null) { completions += it }
        deliveries.submit(true, false, { replies++ }) { completions += it }
        deliveries.submit(true, true, { replies++ }) { completions += it }
        assertEquals(1, completions.size)
        assertEquals(0, replies)
        completions.single().invoke()
        assertEquals(2, replies)
        deliveries.submit(true, false, { replies++ }) { completions += it }
        assertEquals(3, replies)
        assertEquals(1, completions.size)
    }

    @Test fun oldCompletionCannotReleaseBindingsForANewerSwitch() {
        val deliveries = DisplayModeDeliveries()
        val completions = mutableListOf<() -> Unit>()
        var replies = 0
        for (dark in listOf(true, false, true)) {
            deliveries.submit(dark, true, { replies++ }) { completions += it }
        }
        assertEquals(3, completions.size)
        completions[1]()
        completions[0]()
        assertEquals(0, replies)
        completions[2]()
        completions[2]()
        assertEquals(3, replies)
    }

    @Test fun modeOverridePreservesNonNightResourceQualifiers() {
        val desk = Configuration.UI_MODE_TYPE_DESK
        assertEquals(desk or dark, withNightMode(desk or light, true))
        assertEquals(desk or light, withNightMode(desk or dark, false))
        assertEquals(desk or light, withNightMode(desk or light, null))
        assertEquals(desk or light, withNightMode(desk, false))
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
