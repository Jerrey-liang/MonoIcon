package com.jerrey.monoicon.config

import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.hook.isStaleSuggestion
import com.jerrey.monoicon.theme.render.LauncherPrewarmStart
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerExperimentsTest {
    @Test fun onlyHyperOs3ReadsSavedFlags() {
        fun allowed(build: String, property: String = "") = HyperOs4Environment.majorVersion(build, property) == 3
        assertTrue(allowed("OS3.0.309", "V4.0"))
        assertTrue(allowed("vendor.incremental", "V3.1"))
        for (build in listOf("OS2.0", "OS4.0", "OS30.0", "OS3beta", "unknown", "")) {
            var reads = 0
            val state = DrawerExperiments.load(allowed(build)) { reads++; true }
            assertEquals(build, 0, reads)
            assertEquals(build, DrawerExperiments(), state)
        }
    }

    @Test fun missingAndUnreadableSettingsAreDisabledIndependently() {
        assertEquals(DrawerExperiments(), DrawerExperiments.load(true) { false })
        assertEquals(DrawerExperiments(), DrawerExperiments.load(true) { error("No framework") })
        val suggestions = DrawerExperiments.load(true) {
            if (it == DrawerExperiments.PREWARM) error("Invalid type")
            true
        }
        assertTrue(suggestions.suggestions)
        assertFalse(suggestions.prewarm)
        assertEquals(2218, suggestions.maskSize(2218))
        assertEquals(12L, suggestions.cacheBudget(192L))
    }

    @Test fun prewarmingCapsOversizedMasksAndIncreasesTheBudget() {
        val state = DrawerExperiments.load(true) { it == DrawerExperiments.PREWARM }
        assertFalse(state.suggestions)
        assertEquals(192, state.maskSize(192))
        assertEquals(512, state.maskSize(512))
        assertEquals(512, state.maskSize(2218))
        assertEquals(32L, state.cacheBudget(192L))
    }

    @Test fun coldPrewarmStartsAfterBothPalettePublicationAndInitialSeedInvalidation() {
        val start = LauncherPrewarmStart()
        val colors = CompletableFuture<Unit>()
        val events = mutableListOf<String>()
        start.afterReady { events += "prewarm" }
        assertTrue(events.isEmpty())
        start.palettePublished(colors)
        assertTrue(events.isEmpty())
        events += "clear"
        colors.complete(Unit)
        assertEquals(listOf("clear", "prewarm"), events)
        start.palettePublished(null)
        assertEquals(listOf("clear", "prewarm"), events)
    }

    @Test fun aLateViewAndCustomColorsDoNotRequireAnExtraWallpaperEvent() {
        val custom = LauncherPrewarmStart()
        var starts = 0
        custom.palettePublished(null)
        custom.afterReady { starts++ }
        assertEquals(1, starts)
        val cached = LauncherPrewarmStart()
        cached.palettePublished(CompletableFuture.completedFuture(Unit))
        cached.afterReady { starts++ }
        assertEquals(2, starts)
    }

    @Test fun onlyAConfirmedRebindSuppressesTheOldSuggestionCallback() {
        data class AppInfo(val name: String)
        val original = AppInfo("first")
        fun stale(tag: Any?) = isStaleSuggestion(AppInfo::class.java, original, tag)
        assertFalse(stale(original))
        assertFalse(stale(null))
        assertFalse(stale(Any()))
        assertFalse(isStaleSuggestion(AppInfo::class.java, null, original))
        assertTrue(stale(AppInfo("second")))
        assertTrue(stale(original.copy()))
    }
}
