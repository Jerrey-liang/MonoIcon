package com.jerrey.monoicon.ui.screens

import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIconFiltersTest {
    private val app = LawniconsApp("com.Example.camera", "Camera 相机", "com.Example.camera/Main", true, false)

    @Test
    fun artworkFieldsDistinguishExplicitZeroAndFalseFromInheritance() {
        val explicit = AppIconOverrides(generatedArtworkRoundnessPercent = 0, generatedArtworkFollowIconRoundness = false,
            artworkCutout = false)
        for (filter in OverrideFilter.entries) {
            val targetOnly = AppIconOverrides(artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND)
            assertEquals(filter != OverrideFilter.DEFAULT, AppIconFilters(artworkCutout = filter).matches(app, targetOnly, ""))
            for (filters in listOf(AppIconFilters(artworkRoundness = filter), AppIconFilters(artworkFollowRoundness = filter),
                AppIconFilters(artworkCutout = filter))) {
                assertEquals(filter != OverrideFilter.ALL, filters.needsOverrides)
                assertEquals(filter != OverrideFilter.CUSTOM, filters.matches(app, AppIconOverrides(), ""))
                assertEquals(filter != OverrideFilter.DEFAULT, filters.matches(app, explicit, ""))
            }
        }
        val both = AppIconFilters(artworkRoundness = OverrideFilter.CUSTOM, artworkFollowRoundness = OverrideFilter.CUSTOM)
        assertEquals(2, both.activeCount)
        assertTrue(both.matches(app, explicit, ""))
        assertFalse(both.matches(app, explicit.copy(generatedArtworkFollowIconRoundness = null), ""))
    }

    @Test
    fun workerScanPreservesOrderAndInheritsMissingOverridesWithoutAllocatingDefaults() = runBlocking {
        val inherited = app.copy(packageName = "com.example.inherited", label = "Camera inherited")
        val custom = app.copy(packageName = "com.example.custom", label = "Camera custom")
        val unmatched = app.copy(packageName = "com.example.other", label = "Gallery")
        val sorted = listOf(custom, inherited, unmatched, app)
        val overrides = mapOf(custom.packageName to AppIconOverrides(sizePercent = 100))
        assertSame(sorted, AppIconFilters().filterApps(sorted, overrides, ""))
        assertEquals(listOf(inherited, app), AppIconFilters(size = OverrideFilter.DEFAULT)
            .filterApps(sorted, overrides, "CaMeRa"))
        assertEquals(listOf(custom), AppIconFilters(size = OverrideFilter.CUSTOM)
            .filterApps(sorted, overrides, "CaMeRa"))
    }

    @Test
    fun supersededScanChecksCancellationBeforeVisitingTheWholeList() {
        var visited = 0
        try {
            runBlocking {
                val scope = this
                val apps = object : AbstractList<LawniconsApp>() {
                    override val size = 512
                    override fun get(index: Int): LawniconsApp {
                        visited++
                        if (index == 0) scope.cancel()
                        return app
                    }
                }
                AppIconFilters().filterApps(apps, emptyMap(), "Camera")
            }
            throw AssertionError("A canceled filter must not return a result")
        } catch (_: CancellationException) {
            assertTrue("Visited $visited entries despite cancellation", visited in 1..32)
        }
    }

    @Test
    fun searchesLabelAndPackageIgnoringCaseAndOuterWhitespace() {
        val filters = AppIconFilters()
        for (query in listOf("", "  ", "相机", "camera", "  COM.example  ")) {
            assertTrue(query, filters.matches(app, AppIconOverrides(), query))
        }
        assertFalse(filters.matches(app, AppIconOverrides(), "gallery"))
    }

    @Test
    fun eachParameterDistinguishesInheritanceFromAnExplicitDefaultValue() {
        val custom = AppIconOverrides(IconSourceChain.DEFAULT, 0, 100, 100)
        for (filter in OverrideFilter.entries) {
            val matchesDefault = filter != OverrideFilter.CUSTOM
            val matchesCustom = filter != OverrideFilter.DEFAULT
            for (filters in listOf(AppIconFilters(sourcePriority = filter), AppIconFilters(roundness = filter),
                AppIconFilters(size = filter), AppIconFilters(border = filter))) {
                assertEquals(matchesDefault, filters.matches(app, AppIconOverrides(), ""))
                assertEquals(matchesCustom, filters.matches(app, custom, ""))
            }
        }
    }

    @Test
    fun hyperOsArtworkFilterUsesAvailabilityRegardlessOfTheSelectedArtwork() = runBlocking {
        val dual = app.copy(packageName = "com.example.dual", hasHyperOsArtwork = true)
        val apps = listOf(app, dual)
        val filter = AppIconFilters(hyperOsArtwork = ResourceFilter.AVAILABLE)
        assertEquals(1, filter.activeCount)
        assertFalse(filter.needsOverrides)
        assertEquals(listOf(dual), filter.filterApps(apps, emptyMap(), ""))
        assertEquals(listOf(app), filter.copy(hyperOsArtwork = ResourceFilter.UNAVAILABLE)
            .filterApps(apps, emptyMap(), ""))
        assertSame(apps, filter.copy(hyperOsArtwork = ResourceFilter.ALL).filterApps(apps, emptyMap(), ""))
        assertTrue(filter.matches(dual, AppIconOverrides(artwork = IconArtwork.APK), ""))
        assertFalse(filter.matches(app, AppIconOverrides(artwork = IconArtwork.HYPER_OS), ""))
    }

    @Test
    fun settingsAndResourceFiltersIntersectInsteadOfReplacingEachOther() {
        val filters = AppIconFilters(sourcePriority = OverrideFilter.CUSTOM, roundness = OverrideFilter.DEFAULT,
            size = OverrideFilter.CUSTOM, border = OverrideFilter.DEFAULT,
            hyperOsArtwork = ResourceFilter.UNAVAILABLE,
            native = ResourceFilter.AVAILABLE, lawnicons = ResourceFilter.UNAVAILABLE,
            perfectIcons = ResourceFilter.UNAVAILABLE)
        val value = AppIconOverrides(sourceChain = IconSourceChain(enabled = emptySet()), sizePercent = 35)
        assertEquals(8, filters.activeCount)
        assertTrue(filters.matches(app, value, "相机"))
        assertFalse(filters.matches(app.copy(hasHyperOsArtwork = true), value, "相机"))
        assertFalse(filters.matches(app.copy(hasLawnicons = true), value, ""))
        assertFalse(filters.matches(app.copy(hasNativeMonochrome = false), value, ""))
        assertFalse(filters.matches(app.copy(hasPerfectIcons = true), value, ""))
        assertFalse(filters.matches(app, value.copy(roundnessPercent = 0), ""))
        assertFalse(filters.matches(app, value.copy(sizePercent = null), ""))
        assertFalse(filters.matches(app, value.copy(borderPercent = 100), ""))
        assertFalse(filters.matches(app, value, "wrong package"))
    }

    @Test
    fun eachResourceFilterSupportsAllAvailableAndUnavailable() {
        for (filter in ResourceFilter.entries) {
            assertEquals(filter != ResourceFilter.UNAVAILABLE,
                AppIconFilters(native = filter).matches(app, AppIconOverrides(), ""))
            assertEquals(filter != ResourceFilter.AVAILABLE,
                AppIconFilters(lawnicons = filter).matches(app, AppIconOverrides(), ""))
            assertEquals(filter != ResourceFilter.UNAVAILABLE,
                AppIconFilters(perfectIcons = filter).matches(app.copy(hasPerfectIcons = true), AppIconOverrides(), ""))
            assertEquals(filter != ResourceFilter.AVAILABLE,
                AppIconFilters(perfectIcons = filter).matches(app, AppIconOverrides(), ""))
        }
        assertEquals(0, AppIconFilters().activeCount)
    }

    @Test
    fun resourceCoverageDoesNotChangeWhenTheSelectedSourceChanges() {
        val nativeOnly = AppIconFilters(native = ResourceFilter.AVAILABLE, lawnicons = ResourceFilter.UNAVAILABLE)
        val lawniconsOnly = AppIconFilters(native = ResourceFilter.UNAVAILABLE, lawnicons = ResourceFilter.AVAILABLE)
        val perfect = AppIconFilters(perfectIcons = ResourceFilter.AVAILABLE)
        for (source in IconSource.entries) {
            val settings = AppIconOverrides(sourceChain = IconSourceChain(enabled = setOf(source)))
            assertTrue(nativeOnly.matches(app, settings, ""))
            assertFalse(lawniconsOnly.matches(app, settings, ""))
            val mapped = app.copy(hasNativeMonochrome = false, hasLawnicons = true)
            assertTrue(lawniconsOnly.matches(mapped, settings, ""))
            assertFalse(nativeOnly.matches(mapped, settings, ""))
            assertTrue(perfect.matches(mapped.copy(hasPerfectIcons = true), settings, ""))
            assertFalse(perfect.matches(mapped, settings, ""))
        }
    }
}
