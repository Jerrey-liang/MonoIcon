package com.jerrey.monoicon.hook

import android.content.res.Configuration
import org.junit.Assert.assertEquals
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
}
