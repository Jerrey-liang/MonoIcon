package com.jerrey.monoicon.hook

import org.junit.Assert.assertEquals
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
}
