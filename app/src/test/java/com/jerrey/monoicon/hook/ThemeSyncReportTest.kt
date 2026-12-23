package com.jerrey.monoicon.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSyncReportTest {
    @Test
    fun persistedReportKeepsStageAndMultilineCause() {
        val report = ThemeSyncReport("error", ThemeSyncStage.INSTALL_ICONS, "Archive replacement failed\nPermission denied")

        assertEquals(report, ThemeSyncReport.parse(report.encode()))
    }

    @Test
    fun legacyStatusKeepsItsCause() {
        assertEquals(
            ThemeSyncReport("error", cause = "Root access denied"),
            ThemeSyncReport.parse("error\nRoot access denied"),
        )
        assertEquals(ThemeSyncReport("active"), ThemeSyncReport.parse("active"))
    }

    @Test
    fun unknownStagePreservesTheRawDetail() {
        val detail = "stage=NEW_STAGE\nOriginal reason"

        assertEquals(ThemeSyncReport("error", cause = detail), ThemeSyncReport.parse("error\n$detail"))
    }

    private fun restore(value: String, time: Long = 101, saved: Long = 10, conflict: Boolean = false,
                        paused: Boolean = false) =
        ThemeSyncSnapshot.restore(value, time, saved, 10, false, conflict, paused)

    @Test fun anOlderCompletionOrFailureCannotReplaceANewerRefreshStatus() {
        for (result in listOf(
            ThemeSyncReport("error", ThemeSyncStage.SCHEDULE),
            ThemeSyncReport("error", ThemeSyncStage.CHECK_ARCHIVE),
            ThemeSyncReport("refresh", ThemeSyncStage.REFRESH_ICONS),
            ThemeSyncReport("refresh", ThemeSyncStage.REFRESH_LARGE_ICONS),
            ThemeSyncReport("interrupted", ThemeSyncStage.RENDER_ICONS),
        )) {
            assertFalse(result.canPublish(request = "old", pending = "new"))
            assertFalse(result.canPublish(request = null, pending = "new"))
            assertTrue(result.canPublish(request = "new", pending = "new"))
            assertTrue(result.canPublish(request = null, pending = null))
        }
        for (state in listOf("active", "inactive")) {
            assertFalse(ThemeSyncReport(state).canPublish(request = "old", pending = "new"))
            assertTrue(ThemeSyncReport(state).canPublish(request = "old", pending = null))
        }
    }

    @Test fun pendingRequestsDoNotConcealSafetyInterlocksOrDeliveryFailures() {
        assertTrue(ThemeSyncReport("conflict").canPublish(request = "old", pending = "new"))
        assertTrue(ThemeSyncReport("rejected").canPublish(request = null, pending = "new"))
        assertTrue(ThemeSyncReport("error", ThemeSyncStage.DELIVER_JOB).canPublish(request = null, pending = "new"))
    }

    @Test fun staleStatusFromEarlierInstallationAndUnversionedErrorsAreDiscarded() {
        assertEquals("waiting", restore("error\nInvalid theme component name", time = 0).report.state)
        assertEquals("waiting", restore("error\nInvalid theme component name").report.state)
        assertEquals("waiting", restore("error\nstage=RENDER_ICONS\nstale", saved = 9).report.state)
        assertEquals("waiting", restore("active", saved = 9).report.state)
        val latest = restore("error\nstage=INSTALL_ICONS\nDisk full")
        assertTrue(latest.historical)
        assertEquals(101L, latest.recordedAt)
        assertEquals("Disk full", latest.report.cause)
    }

    @Test fun anUpgradeDoesNotLiftTheThemeValidationOrRecoveryLock() {
        assertEquals("conflict", restore("error\nold", time = 0, conflict = true).report.state)
        assertEquals("rejected", restore("active", saved = 9, paused = true).report.state)
        assertEquals("rejected", restore("active", conflict = true, paused = true).report.state)
    }

    @Test fun userCheckCanReplaceOldFailuresWithoutLettingObserverEventsHideLiveFailures() {
        val error = restore("error\nstage=RENDER_ICONS\nBad input")
        assertFalse(error.acceptsInspection(userRequested = false, repairedMode = true))
        assertTrue(error.acceptsInspection(userRequested = true, repairedMode = false))
        val refresh = restore("refresh\nstage=REFRESH_ICONS\nfailed")
        assertFalse(refresh.acceptsInspection(userRequested = false, repairedMode = false))
        assertTrue(refresh.acceptsInspection(userRequested = false, repairedMode = true))
        assertTrue(restore("error\nstage=CHECK_ARCHIVE\nsu").acceptsInspection(false, false))
        assertFalse(restore("interrupted\nstage=RENDER_ICONS\nstopped").acceptsInspection(false, true))
    }
}
