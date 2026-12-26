package com.jerrey.monoicon.ui.liquid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidProfileTest {
    @Test fun pressIsBoundedForCompactAndWideControls() {
        assertEquals(0f, pressGrowth(0f, 16f), 0f)
        assertEquals(0.25f, pressGrowth(42f, 16f), 0f)
        assertEquals(16f, 320f * pressGrowth(320f, 16f), 0.001f)
    }

    @Test fun pullFollowsTheFingerInEitherDirectionAndStaysWithinTheLimit() {
        assertEquals(0f, pressPull(40f, 0f), 0f)
        assertEquals(0f, pressPull(0f, 32f), 0f)
        val small = pressPull(1f, 32f)
        val large = pressPull(1000f, 32f)
        assertTrue(small > 0f && large > small && large < 7f)
        assertEquals(-large, pressPull(-1000f, 32f), 0f)
        assertEquals(2f * small, pressPull(2f, 64f), 0.001f)
    }

    @Test fun panelsIncreaseFrostAndAdaptTintToTheTheme() {
        assertTrue(LiquidProfile.Button.blurDp < LiquidProfile.Menu.blurDp)
        assertTrue(LiquidProfile.Menu.blurDp < LiquidProfile.Alert.blurDp)
        for (profile in LiquidProfile.entries) {
            val day = profile.optics(dark = false)
            val night = profile.optics(dark = true)
            assertTrue(day.cover in 0f..1f && night.cover in 0f..1f)
            assertTrue(day.contrast >= 0f && night.contrast < 0f)
        }
    }
}
