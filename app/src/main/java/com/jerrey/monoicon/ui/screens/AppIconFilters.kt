package com.jerrey.monoicon.ui.screens

import com.jerrey.monoicon.config.AppIconOverrides
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class OverrideFilter {
    ALL, DEFAULT, CUSTOM;
    fun matches(customized: Boolean) = this == ALL || (this == CUSTOM) == customized
}

internal enum class ResourceFilter {
    ALL, AVAILABLE, UNAVAILABLE;
    fun matches(available: Boolean) = this == ALL || (this == AVAILABLE) == available
}

/** All filters combine with AND; search matches either label or package. */
internal data class AppIconFilters(
    val sourcePriority: OverrideFilter = OverrideFilter.ALL,
    val roundness: OverrideFilter = OverrideFilter.ALL,
    val size: OverrideFilter = OverrideFilter.ALL,
    val border: OverrideFilter = OverrideFilter.ALL,
    val hyperOsArtwork: ResourceFilter = ResourceFilter.ALL,
    val native: ResourceFilter = ResourceFilter.ALL,
    val lawnicons: ResourceFilter = ResourceFilter.ALL,
    val perfectIcons: ResourceFilter = ResourceFilter.ALL,
    val artworkRoundness: OverrideFilter = OverrideFilter.ALL,
    val artworkFollowRoundness: OverrideFilter = OverrideFilter.ALL,
    val artworkCutout: OverrideFilter = OverrideFilter.ALL,
) {
    private val overrideCount =
        (sourcePriority != OverrideFilter.ALL).count() + (roundness != OverrideFilter.ALL).count() +
        (size != OverrideFilter.ALL).count() + (border != OverrideFilter.ALL).count() +
        (artworkRoundness != OverrideFilter.ALL).count() + (artworkFollowRoundness != OverrideFilter.ALL).count() +
        (artworkCutout != OverrideFilter.ALL).count()
    val activeCount: Int = overrideCount +
        (hyperOsArtwork != ResourceFilter.ALL).count() + (native != ResourceFilter.ALL).count() +
        (lawnicons != ResourceFilter.ALL).count() + (perfectIcons != ResourceFilter.ALL).count()
    val needsOverrides: Boolean get() = overrideCount != 0

    fun matches(app: LawniconsApp, overrides: AppIconOverrides, query: String): Boolean =
        matchesPrepared(app, overrides, query.trim())

    private fun matchesPrepared(app: LawniconsApp, overrides: AppIconOverrides?, search: String): Boolean {
        return (search.isEmpty() || app.label.contains(search, ignoreCase = true) ||
            app.packageName.contains(search, ignoreCase = true)) &&
            sourcePriority.matches(overrides?.sourceChain != null) && roundness.matches(overrides?.roundnessPercent != null) &&
            size.matches(overrides?.sizePercent != null) && border.matches(overrides?.borderPercent != null) &&
            artworkRoundness.matches(overrides?.generatedArtworkRoundnessPercent != null) &&
            artworkFollowRoundness.matches(overrides?.generatedArtworkFollowIconRoundness != null) &&
            artworkCutout.matches(overrides?.hasCutoutOverride == true) &&
            hyperOsArtwork.matches(app.hasHyperOsArtwork) &&
            native.matches(app.hasNativeMonochrome) && lawnicons.matches(app.hasLawnicons) &&
            perfectIcons.matches(app.hasPerfectIcons)
    }

    /** Caller supplies the trimmed query and runs the scan on a worker. */
    suspend fun filterApps(
        apps: List<LawniconsApp>,
        overrides: Map<String, AppIconOverrides>,
        search: String,
    ): List<LawniconsApp> {
        val job = currentCoroutineContext()
        job.ensureActive()
        if (activeCount == 0 && search.isEmpty()) return apps
        return buildList {
            apps.forEachIndexed { index, app ->
                if (index % 32 == 0) job.ensureActive()
                val override = if (needsOverrides) overrides[app.packageName] else null
                if (matchesPrepared(app, override, search)) add(app)
            }
            job.ensureActive()
        }
    }
}

private fun Boolean.count(): Int = if (this) 1 else 0
